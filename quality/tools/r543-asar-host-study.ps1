param(
    [Parameter(Mandatory=$true)][string]$Study,
    [Parameter(Mandatory=$true)][string]$Work,
    [Parameter(Mandatory=$true)][string]$Evidence,
    [switch]$PortableStudy
)
$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path "$PSScriptRoot/../..").Path
$Study = (Resolve-Path $Study).Path
if (Test-Path $Work) { throw 'Fresh workspace required' }
New-Item -ItemType Directory $Work,$Evidence | Out-Null
$report = [ordered]@{
    scope='WINDOWS_DIRECTORY_HOST_ONLY'; source=(git -C $repo rev-parse HEAD)
    electron='45.6.2'; asar='4.3.4'; admZip='0.6.1'
    portableExe='NOT_IMPLEMENTED'; physicalAcceptance='NOT_RUN'; activation='NO'
    status='FAIL'
}
try {
    $lockPath=Join-Path $Study 'package-lock.json'
    $lock=Get-Content $lockPath -Raw | ConvertFrom-Json -AsHashtable
    $hash=(Get-FileHash -Algorithm SHA256 $lockPath).Hash.ToLowerInvariant()
    if ($hash -ne '738555a7ec8af163647434dddd5ac99e8a9b4c2056f8703541957da490efed35') { throw 'Lock identity' }
    $report.lockSha256=$hash
    $expected=@{'adm-zip'='0.6.1'; 'electron'='45.6.2'; '@electron/asar'='4.3.4'}
    foreach ($name in $expected.Keys) {
        if ($lock.packages["node_modules/$name"].version -ne $expected[$name]) { throw "Pin mismatch: $name" }
    }
    $count=0
    foreach ($key in $lock.packages.Keys) {
        if ($key -eq '') { continue }
        $row=$lock.packages[$key]
        if ($row.version -notmatch '^\d+\.\d+\.\d+(\+[0-9A-Za-z.-]+)?$' -or
            $row.resolved -notmatch '^https://registry\.npmjs\.org/' -or
            $row.integrity -notmatch '^sha512-[A-Za-z0-9+/]+={0,2}$' -or
            -not $row.license) { throw "Source gate: $key" }
        $count++
    }
    if ($count -ne 23) { throw 'Unexpected dependency count' }
    $report.lockEntries=$count
    Push-Location $Study
    try {
        $cache=Join-Path $Work 'npm-cache'
        $timer=[Diagnostics.Stopwatch]::StartNew()
        npm ci --cache $cache --ignore-scripts --strict-peer-deps --engine-strict --no-audit --no-fund --registry=https://registry.npmjs.org/
        if ($LASTEXITCODE -ne 0) { throw 'npm ci failed' }
        $report.npmColdMs=$timer.ElapsedMilliseconds
        $timer.Restart()
        npm ci --offline --cache $cache --ignore-scripts --strict-peer-deps --engine-strict --no-audit --no-fund --registry=https://registry.npmjs.org/
        if ($LASTEXITCODE -ne 0) { throw 'Offline npm replay failed' }
        $report.npmOfflineMs=$timer.ElapsedMilliseconds
        npm ls --all --json | Set-Content (Join-Path $Evidence 'npm-tree.json') -Encoding utf8
        if ($LASTEXITCODE -ne 0) { throw 'Offline npm graph mismatch' }
        $report.npmOfflineReplay='PASS'
    } finally { Pop-Location }
    if ((Get-FileHash -Algorithm SHA256 $lockPath).Hash.ToLowerInvariant() -ne $hash) { throw 'Lock mutated' }
    $report.npmCi='PASS'

    # Assemble unchanged AppForge host source and only runtime adm-zip.
    $app=Join-Path $Work 'app'
    New-Item -ItemType Directory $app,(Join-Path $app 'node_modules'),(Join-Path $app 'scripts') | Out-Null
    foreach ($name in @('main.cjs','payload.cjs','storage.cjs')) {
        Copy-Item "$repo/windows-host/$name" "$app/$name"
    }
    Copy-Item "$repo/windows-host/scripts/append-smoke-payload.cjs" "$app/scripts/"
    Copy-Item "$Study/node_modules/adm-zip" "$app/node_modules/adm-zip" -Recurse
    $original=Get-Content "$repo/windows-host/package.json" -Raw | ConvertFrom-Json
    @{name=$original.name; version=$original.version; main=$original.main; private=$true} |
        ConvertTo-Json | Set-Content "$app/package.json" -Encoding utf8
    $asar=Join-Path $Work 'app.asar'
    & "$Study/node_modules/.bin/asar.cmd" pack $app $asar
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path $asar)) { throw 'ASAR pack failed' }
    $report.asarSha256=(Get-FileHash -Algorithm SHA256 $asar).Hash.ToLowerInvariant()

    # Download official Electron distribution independently of npm lifecycle hooks.
    $base='https://github.com/electron/electron/releases/download/v45.6.2'
    $name='electron-v45.6.2-win32-x64.zip'
    Invoke-WebRequest "$base/SHASUMS256.txt" -OutFile "$Work/SHASUMS256.txt"
    $line=@(Get-Content "$Work/SHASUMS256.txt" | Where-Object {$_ -match ('^[a-fA-F0-9]{64}\s+\*?'+[regex]::Escape($name)+'$')})
    if ($line.Count -ne 1) { throw 'Publisher checksum missing or ambiguous' }
    $expectedSha=($line[0] -split '\s+')[0].ToLowerInvariant()
    Invoke-WebRequest "$base/$name" -OutFile "$Work/$name"
    $actual=(Get-FileHash -Algorithm SHA256 "$Work/$name").Hash.ToLowerInvariant()
    if ($actual -ne $expectedSha) { throw 'Electron distribution checksum mismatch' }
    $report.electronArchiveSha256=$actual
    $report.electronChecksumScope='PUBLISHER_RELEASE_CHECKSUM'
    Expand-Archive -LiteralPath "$Work/$name" -DestinationPath "$Work/electron"
    $exe="$Work/electron/electron.exe"
    if (-not (Test-Path $exe)) { throw 'Electron exe missing' }
    Copy-Item $asar "$Work/electron/resources/app.asar"
    $default="$Work/electron/resources/default_app.asar"
    if (Test-Path $default) { Remove-Item -LiteralPath $default }
    # Synthetic carrier exercises exactly the existing payload reader.
    # It is NOT executable and is not the proposed portable launcher.
    $carrier="$Work/fixture-carrier.bin"
    # The existing payload reader requires MZ even for a synthetic carrier.
    # Keep e_lfanew zero: this is a parser fixture, not an actual PE.
    $fixtureHeader=[byte[]]::new(64)
    $fixtureHeader[0]=0x4d
    $fixtureHeader[1]=0x5a
    [IO.File]::WriteAllBytes($carrier,$fixtureHeader)
    node "$app/scripts/append-smoke-payload.cjs" $carrier
    if ($LASTEXITCODE -ne 0) { throw 'Payload fixture creation failed' }
    $parser=Join-Path $app 'verify-carrier.cjs'
    @'
const { readPayloadMetadata } = require("./payload.cjs");
const result = readPayloadMetadata(process.argv[2]);
if (result.manifest.appId !== "com.appforge.windows.smoke" ||
    result.manifest.sourceMode !== "LOCAL") {
  throw new Error("Fixture payload identity mismatch");
}
console.log("R543_CARRIER_PARSER=PASS");
'@ | Set-Content $parser -Encoding utf8
    node $parser $carrier
    if ($LASTEXITCODE -ne 0) { throw 'Carrier parser preflight failed' }
    $report.carrierParser='PASS'
    $report.carrierSha256=(Get-FileHash -Algorithm SHA256 $carrier).Hash.ToLowerInvariant()
    $env:PORTABLE_EXECUTABLE_FILE=$carrier
    $env:ELECTRON_ENABLE_LOGGING='1'
    $env:ELECTRON_ENABLE_STACK_DUMPING='1'
    $env:LOCALAPPDATA="$Work/localappdata"
    New-Item -ItemType Directory $env:LOCALAPPDATA | Out-Null
    $env:APPFORGE_HOST_SMOKE_EXIT='1'
    $value='R543_ASAR_PERSISTENCE'
    for ($n=1;$n -le 2;$n++) {
        $env:APPFORGE_HOST_SMOKE_FILE="$Evidence/smoke-$n.json"
        if ($n -eq 1) { $env:APPFORGE_HOST_SMOKE_WRITE_VALUE=$value }
        else { Remove-Item Env:APPFORGE_HOST_SMOKE_WRITE_VALUE -ErrorAction SilentlyContinue }
        $process=Start-Process -FilePath $exe -WorkingDirectory "$Work/electron" -PassThru `
            -RedirectStandardOutput "$Evidence/electron-$n.stdout.log" `
            -RedirectStandardError "$Evidence/electron-$n.stderr.log"
        $report.launchAttempt=$n
        if (-not $process.WaitForExit(90000)) {
            # Terminate only the research process tree, never unrelated hosts.
            taskkill.exe /PID $process.Id /T /F 2>&1 | Out-File "$Evidence/timeout-$n.log"
            $report.timeout=$n
            throw "Electron smoke timeout $n"
        }
        if ($process.ExitCode -ne 0 -or -not (Test-Path $env:APPFORGE_HOST_SMOKE_FILE)) { throw "Smoke exit $n" }
        $result=Get-Content $env:APPFORGE_HOST_SMOKE_FILE -Raw | ConvertFrom-Json
        if ($result.payloadLoaded -ne $true -or $result.appId -ne 'com.appforge.windows.smoke' -or
            $result.storageValue -ne $value -or $result.smokeState.ready -ne $true -or
            [int]$result.smokeState.localStorageCount -ne $n -or [int]$result.smokeState.indexedDbCount -ne $n) {
            throw "Smoke persistence mismatch $n"
        }
        if (Test-Path $result.runtimeRoot) { throw "Runtime not cleaned $n" }
        if ($n -eq 1) { $dataPath=$result.userDataPath }
        elseif ($dataPath -ne $result.userDataPath) { throw 'Persistent identity changed' }
    }
    $report.directoryHost='PASS'
    $report.localStorage='PASS'
    $report.indexedDb='PASS'
    $report.runtimeCleanup='PASS'
    if ($PortableStudy) {
        # A separately compiled framework launcher, no Electron Builder/Packager.
        # The exact archive digest is compiled into its code.
        $runtimeZip="$Work/runtime-bundle.zip"
        Add-Type -AssemblyName System.IO.Compression.FileSystem
        [IO.Compression.ZipFile]::CreateFromDirectory("$Work/electron",$runtimeZip,[IO.Compression.CompressionLevel]::Optimal,$false)
        $runtimeSha=(Get-FileHash -Algorithm SHA256 $runtimeZip).Hash.ToLowerInvariant()
        $pin="$Work/RuntimePin.cs"
        "internal static class RuntimePin { internal const string Sha256 = ""$runtimeSha""; }" | Set-Content $pin -Encoding utf8
        $compiler="$env:WINDIR/Microsoft.NET/Framework64/v4.0.30319/csc.exe"
        if (-not (Test-Path $compiler)) { throw 'Framework compiler unavailable' }
        # Legacy Framework csc parses forward slashes in mixed paths as switches.
        # Resolve existing files to native absolute paths and use a response file.
        $launcher=[IO.Path]::GetFullPath((Join-Path $Work 'launcher.exe'))
        $source=(Get-Item -LiteralPath (Join-Path $repo 'windows-host/research/R543Launcher.cs')).FullName
        $pin=(Get-Item -LiteralPath $pin).FullName
        $icon=[IO.Path]::GetFullPath((Join-Path $Work 'launcher.ico'))
        python "$repo/quality/tools/r543-icon-fixture.py" $icon
        if ($LASTEXITCODE -ne 0 -or -not (Test-Path $icon)) { throw 'ICO fixture failed' }
        $response=[IO.Path]::GetFullPath((Join-Path $Work 'launcher.rsp'))
        @(
            '/nologo'
            '/target:exe'
            '/platform:x64'
            '/optimize+'
            ('/out:"'+$launcher+'"')
            ('/win32icon:"'+$icon+'"')
            '/reference:System.IO.Compression.dll'
            '/reference:System.IO.Compression.FileSystem.dll'
            ('"'+$source+'"')
            ('"'+$pin+'"')
        ) | Set-Content -LiteralPath $response -Encoding utf8BOM
        Copy-Item -LiteralPath $response -Destination "$Evidence/launcher.rsp"
        & $compiler ('@'+$response)
        if ($LASTEXITCODE -ne 0 -or -not (Test-Path $launcher)) { throw 'Launcher compilation failed' }
        $report.frameworkCompiler=(Get-Item $compiler).VersionInfo.FileVersion
        $report.runtimeZipSha256=$runtimeSha
        $report.launcherSha256=(Get-FileHash -Algorithm SHA256 $launcher).Hash.ToLowerInvariant()
        $portableBase="$Work/portable-base.exe"
        Copy-Item $launcher $portableBase
        $stream=[IO.File]::Open($portableBase,[IO.FileMode]::Append)
        try {
            $zipStream=[IO.File]::OpenRead($runtimeZip)
            try { $zipStream.CopyTo($stream); $length=[BitConverter]::GetBytes([long]$zipStream.Length) }
            finally { $zipStream.Dispose() }
            if ([BitConverter]::IsLittleEndian) { [Array]::Reverse($length) }
            $stream.Write($length,0,$length.Length)
            $magic=[Text.Encoding]::ASCII.GetBytes('AFHOSTZIP01!')
            $stream.Write($magic,0,$magic.Length)
        } finally { $stream.Dispose() }
        $report.baseHostSha256=(Get-FileHash -Algorithm SHA256 $portableBase).Hash.ToLowerInvariant()
        $report.baseHostBytes=(Get-Item $portableBase).Length
        Add-Type -AssemblyName System.Drawing
        $embedded=[System.Drawing.Icon]::ExtractAssociatedIcon($portableBase)
        if (-not $embedded) { throw 'PE icon extraction failed' }
        try {
            $bitmap=$embedded.ToBitmap()
            try { $bitmap.Save("$Evidence/embedded-icon.png",[System.Drawing.Imaging.ImageFormat]::Png) }
            finally { $bitmap.Dispose() }
        } finally { $embedded.Dispose() }
        $report.iconResource='EMBEDDED_ICON_EXTRACTED'

        $first="$Work/portable-first.exe"
        Copy-Item $portableBase $first
        node "$app/scripts/append-smoke-payload.cjs" $first
        if ($LASTEXITCODE -ne 0) { throw 'Portable payload append failed' }
        node $parser $first
        if ($LASTEXITCODE -ne 0) { throw 'Portable payload parser failed' }
        New-Item -ItemType Directory "$Work/relocated" | Out-Null
        $second="$Work/relocated/renamed.exe"
        Copy-Item $first $second
        # Isolate certificate/signature work in a bounded Windows PowerShell
        # process; capture exact stages even when a provider or verifier hangs.
        $signed=[IO.Path]::GetFullPath((Join-Path $Work 'relocated/signed.exe'))
        Copy-Item $first $signed
        $signEvidence=[IO.Path]::GetFullPath((Join-Path $Evidence 'signing'))
        New-Item -ItemType Directory $signEvidence | Out-Null
        $script=(Get-Item -LiteralPath (Join-Path $repo 'quality/tools/r543-sign-study.ps1')).FullName
        $psExe=Join-Path $env:WINDIR 'System32\WindowsPowerShell\v1.0\powershell.exe'
        $argsList=@('-NoLogo','-NoProfile','-NonInteractive','-File',('"'+$script+'"'),'-Target',('"'+$signed+'"'),'-Evidence',('"'+$signEvidence+'"'))
        Write-Host 'R543_SIGN_WORKER_BEGIN'
        # Start-Process can pass PS7 module paths unchanged to Desktop 5.1.
        # Set only the Windows system module roots for this child; restore parent.
        $previousModulePath=$env:PSModulePath
        $previousModuleCache=$env:PSModuleAnalysisCachePath
        $desktopModules=Join-Path (Split-Path -Parent $psExe) 'Modules'
        $systemModules=Join-Path $env:WINDIR 'System32\WindowsPowerShell\v1.0\Modules'
        $env:PSModulePath=(@($desktopModules,$systemModules) | Select-Object -Unique) -join ';'
        $env:PSModuleAnalysisCachePath=Join-Path $Work 'desktop-module-cache'
        try {
            $worker=Start-Process -FilePath $psExe -ArgumentList $argsList -PassThru -RedirectStandardOutput "$signEvidence/stdout.log" -RedirectStandardError "$signEvidence/stderr.log"
        } finally {
            $env:PSModulePath=$previousModulePath
            $env:PSModuleAnalysisCachePath=$previousModuleCache
        }
        if (-not $worker.WaitForExit(180000)) {
            taskkill.exe /PID $worker.Id /T /F 2>&1 | Out-File "$signEvidence/timeout.log"
            $report.authenticode='WORKER_TIMEOUT'
            if (Test-Path "$signEvidence/stages.log") { Get-Content "$signEvidence/stages.log" | Write-Host }
            throw 'Signing worker exceeded 180s; isolated CI runner only'
        }
        Get-Content "$signEvidence/stdout.log" | Write-Host
        Get-Content "$signEvidence/stderr.log" | Write-Host
        if ($worker.ExitCode -ne 0 -or -not (Test-Path "$signEvidence/signature.json")) { throw "Signing worker exit $($worker.ExitCode)" }
        $proof=Get-Content "$signEvidence/signature.json" -Raw | ConvertFrom-Json
        if ($proof.status -ne 'PASS' -or $proof.sha256 -ne (Get-FileHash -Algorithm SHA256 $signed).Hash.ToLowerInvariant()) { throw 'Signing proof mismatch' }
        $report.authenticode='CI_TEST_SIGNATURE_VERIFIED'
        $report.signedExeSha256=$proof.sha256
        node $parser $signed
        if ($LASTEXITCODE -ne 0) { throw 'Signed payload parser failed' }

        # Use the actual launched EXE identity; no synthetic carrier override.
        Remove-Item Env:PORTABLE_EXECUTABLE_FILE -ErrorAction SilentlyContinue
        $env:LOCALAPPDATA="$Work/portable-localappdata"
        New-Item -ItemType Directory $env:LOCALAPPDATA | Out-Null
        $value='R543_PORTABLE_PERSISTENCE'
        for ($n=1;$n -le 3;$n++) {
            $candidate=@($first,$second,$signed)[$n-1]
            $env:APPFORGE_HOST_SMOKE_FILE="$Evidence/portable-$n.json"
            if ($n -eq 1) { $env:APPFORGE_HOST_SMOKE_WRITE_VALUE=$value }
            else { Remove-Item Env:APPFORGE_HOST_SMOKE_WRITE_VALUE -ErrorAction SilentlyContinue }
            $process=Start-Process -FilePath $candidate -WorkingDirectory (Split-Path $candidate) -PassThru -RedirectStandardOutput "$Evidence/portable-$n.stdout.log" -RedirectStandardError "$Evidence/portable-$n.stderr.log"
            if (-not $process.WaitForExit(180000)) {
                taskkill.exe /PID $process.Id /T /F 2>&1 | Out-File "$Evidence/portable-timeout-$n.log"
                throw "Portable launch timeout $n"
            }
            if ($process.ExitCode -ne 0 -or -not (Test-Path $env:APPFORGE_HOST_SMOKE_FILE)) { throw "Portable exit $n code $($process.ExitCode)" }
            $result=Get-Content $env:APPFORGE_HOST_SMOKE_FILE -Raw | ConvertFrom-Json
            if ($result.payloadLoaded -ne $true -or $result.appId -ne 'com.appforge.windows.smoke' -or
                [IO.Path]::GetFullPath($result.portableExecutableFile) -ne [IO.Path]::GetFullPath($candidate) -or $result.storageValue -ne $value -or
                $result.smokeState.ready -ne $true -or [int]$result.smokeState.localStorageCount -ne $n -or
                [int]$result.smokeState.indexedDbCount -ne $n) { throw "Portable persistence mismatch $n" }
            if (Test-Path $result.runtimeRoot) { throw 'Payload cleanup failed' }
            $launchRoots=@(Get-Content "$Evidence/portable-$n.stdout.log" | Where-Object { $_ -like 'R543_LAUNCH_ROOT=*' })
            if ($launchRoots.Count -ne 1) { throw 'Launcher root trace missing' }
            $actualRoot=$launchRoots[0].Substring('R543_LAUNCH_ROOT='.Length)
            if (Test-Path -LiteralPath $actualRoot) { throw "Actual launcher directory not cleaned: $actualRoot" }

            if (@(Get-ChildItem "$env:LOCALAPPDATA/AppForgeStudio" -Directory -Filter 'ResearchLauncher-*' -ErrorAction SilentlyContinue).Count -ne 0) { throw 'Launcher cleanup failed' }
            if ($n -eq 1) { $portableData=$result.userDataPath }
            elseif ($portableData -ne $result.userDataPath) { throw 'Relocation changed user data identity' }
        }
        # Exercise two malformed copies without changing the verified source.
        Remove-Item Env:APPFORGE_HOST_SMOKE_WRITE_VALUE -ErrorAction SilentlyContinue
        foreach ($case in @('archive','footer')) {
            $bad="$Work/corrupt-$case.exe"
            Copy-Item $first $bad
            $f=[IO.File]::Open($bad,[IO.FileMode]::Open,[IO.FileAccess]::ReadWrite)
            try {
                if ($case -eq 'archive') { $f.Position=(Get-Item $launcher).Length+128 }
                else { $f.Position=$f.Length-1 }
                $position=$f.Position
                $byte=$f.ReadByte()
                if ($byte -lt 0) { throw 'Corruption fixture offset' }
                $f.Position=$position
                $f.WriteByte([byte]($byte -bxor 1))
            } finally { $f.Dispose() }
            $env:APPFORGE_HOST_SMOKE_FILE="$Evidence/rejected-$case.json"
            $process=Start-Process -FilePath $bad -PassThru -RedirectStandardOutput "$Evidence/rejected-$case.stdout.log" -RedirectStandardError "$Evidence/rejected-$case.stderr.log"
            if (-not $process.WaitForExit(120000)) { taskkill.exe /PID $process.Id /T /F | Out-Null; throw "Negative test timeout $case" }
            if ($process.ExitCode -ne 1 -or (Test-Path $env:APPFORGE_HOST_SMOKE_FILE)) { throw "Negative test accepted $case" }
            $expected=if ($case -eq 'archive') {'Runtime archive integrity'} else {'Project footer missing'}
            if (-not (Select-String -Path "$Evidence/rejected-$case.stderr.log" -SimpleMatch $expected -Quiet)) { throw "Unexpected rejection $case" }
            $launchRoots=@(Get-Content "$Evidence/rejected-$case.stdout.log" | Where-Object { $_ -like 'R543_LAUNCH_ROOT=*' })
            if ($launchRoots.Count -ne 1 -or (Test-Path -LiteralPath ($launchRoots[0].Substring('R543_LAUNCH_ROOT='.Length)))) { throw 'Negative case cleanup failed' }
            Remove-Item -LiteralPath $bad
        }
        # Same appId must retain one Electron owner, including relocated EXEs.
        $env:APPFORGE_HOST_SMOKE_EXIT='0'
        $env:APPFORGE_HOST_SMOKE_FILE="$Evidence/concurrent-owner.json"
        $owner=Start-Process -FilePath $first -PassThru -RedirectStandardOutput "$Evidence/concurrent-owner.stdout.log" -RedirectStandardError "$Evidence/concurrent-owner.stderr.log"
        try {
            $deadline=(Get-Date).AddSeconds(120)
            while (-not (Test-Path $env:APPFORGE_HOST_SMOKE_FILE)) {
                if ($owner.HasExited -or (Get-Date) -gt $deadline) { throw 'Concurrent owner did not initialize' }
                Start-Sleep -Milliseconds 200
            }
            $ownerResult=Get-Content $env:APPFORGE_HOST_SMOKE_FILE -Raw | ConvertFrom-Json
            if ($ownerResult.payloadLoaded -ne $true -or $ownerResult.storageValue -ne $value -or
                [int]$ownerResult.smokeState.localStorageCount -ne 4 -or [int]$ownerResult.smokeState.indexedDbCount -ne 4) { throw 'Owner storage mismatch' }
            $env:APPFORGE_HOST_SMOKE_EXIT='1'
            $env:APPFORGE_HOST_SMOKE_FILE="$Evidence/concurrent-secondary.json"
            $secondary=Start-Process -FilePath $second -PassThru -RedirectStandardOutput "$Evidence/concurrent-secondary.stdout.log" -RedirectStandardError "$Evidence/concurrent-secondary.stderr.log"
            if (-not $secondary.WaitForExit(120000)) { taskkill.exe /PID $secondary.Id /T /F | Out-Null; throw 'Secondary timed out' }
            if ($secondary.ExitCode -ne 0 -or (Test-Path $env:APPFORGE_HOST_SMOKE_FILE) -or $owner.HasExited) { throw 'Single-instance ownership failed' }
            $secondaryRoots=@(Get-Content "$Evidence/concurrent-secondary.stdout.log" | Where-Object { $_ -like 'R543_LAUNCH_ROOT=*' })
            if ($secondaryRoots.Count -ne 1 -or (Test-Path -LiteralPath ($secondaryRoots[0].Substring('R543_LAUNCH_ROOT='.Length)))) { throw 'Secondary extraction cleanup failed' }
            $report.concurrentSameApp='PASS'
            # Crash the Electron child tree, not an unrelated process or launcher.
            # The owner has already flushed its real browser state.
            Start-Sleep -Milliseconds 1000
            $childLines=@(Get-Content "$Evidence/concurrent-owner.stdout.log" | Where-Object { $_ -like 'R543_CHILD_PID=*' })
            if ($childLines.Count -ne 1) { throw 'Owner child identity missing' }
            $childId=[int]$childLines[0].Substring('R543_CHILD_PID='.Length)
            $child=Get-CimInstance Win32_Process -Filter "ProcessId=$childId"
            if (-not $child -or $child.ParentProcessId -ne $owner.Id -or $child.Name -ne 'electron.exe') { throw 'Owner child identity mismatch' }
            taskkill.exe /PID $childId /T /F | Out-Null
            if ($LASTEXITCODE -ne 0 -or -not $owner.WaitForExit(120000)) { throw 'Crash test process cleanup failed' }
            if ($owner.ExitCode -eq 0) { throw 'Forced child crash reported success' }
            $ownerRoots=@(Get-Content "$Evidence/concurrent-owner.stdout.log" | Where-Object { $_ -like 'R543_LAUNCH_ROOT=*' })
            if ($ownerRoots.Count -ne 1 -or (Test-Path -LiteralPath ($ownerRoots[0].Substring('R543_LAUNCH_ROOT='.Length)))) { throw 'Launcher failed to clean after child crash' }
        } finally {
            if (-not $owner.HasExited) { taskkill.exe /PID $owner.Id /T /F | Out-Null }
        }
        # Existing Electron payload materializer recreates its disposable site.
        # Inject a marker into the known fixture-only root to prove stale recovery.
        $staleRoot=$ownerResult.runtimeRoot
        if (-not $staleRoot -or (Split-Path -Parent $staleRoot) -notlike '*AppForgePortableHost') { throw 'Unexpected fixture runtime root' }
        New-Item -ItemType Directory -Force -Path $staleRoot | Out-Null
        Set-Content -LiteralPath (Join-Path $staleRoot 'r543-stale-fixture.txt') -Value 'stale'
        $env:APPFORGE_HOST_SMOKE_FILE="$Evidence/crash-recovery.json"
        $recovered=Start-Process -FilePath $first -PassThru -RedirectStandardOutput "$Evidence/crash-recovery.stdout.log" -RedirectStandardError "$Evidence/crash-recovery.stderr.log"
        if (-not $recovered.WaitForExit(120000)) { taskkill.exe /PID $recovered.Id /T /F | Out-Null; throw 'Recovery timed out' }
        if ($recovered.ExitCode -ne 0 -or -not (Test-Path $env:APPFORGE_HOST_SMOKE_FILE)) { throw 'Recovery launch failed' }
        $recovery=Get-Content $env:APPFORGE_HOST_SMOKE_FILE -Raw | ConvertFrom-Json
        if ($recovery.payloadLoaded -ne $true -or $recovery.storageValue -ne $value -or
            [int]$recovery.smokeState.localStorageCount -ne 5 -or [int]$recovery.smokeState.indexedDbCount -ne 5 -or
            (Test-Path -LiteralPath $staleRoot)) { throw 'Crash recovery state mismatch' }
        $report.electronChildCrashRecovery='PASS'
        $report.outerLauncherCrashRecovery='NOT_TESTED'
        $report.corruptArchive='REJECTED'
        $report.corruptFooter='REJECTED'
        $report.portableExe='SIGNED_AND_UNSIGNED_RESEARCH_PASS'
        $report.portableRelocation='PASS'
        $report.portablePersistence='PASS'
        $report.frameworkPrerequisite='DOTNET_FRAMEWORK_4_X'
        $report.signedPayloadLaunch='PASS'
        # Export the exact UNSIGNED generic host only after all acceptance steps.
        # Project packaging and icon mutation must precede any real signing.
        $export=Join-Path $Evidence 'candidate-host'
        New-Item -ItemType Directory $export | Out-Null
        Copy-Item -LiteralPath $portableBase -Destination (Join-Path $export 'AppForge-R543-Host-UNSIGNED.exe')
        if ((Get-FileHash (Join-Path $export 'AppForge-R543-Host-UNSIGNED.exe') -Algorithm SHA256).Hash.ToLowerInvariant() -ne $report.baseHostSha256) { throw 'Exported host hash mismatch' }
        @{schema=1; revision='R543-ASAR-RESEARCH'; source=$report.source; bytes=$report.baseHostBytes; sha256=$report.baseHostSha256; runtimeZipSha256=$report.runtimeZipSha256; activation='NO'; signing='UNSIGNED_GENERIC_HOST'} | ConvertTo-Json | Set-Content (Join-Path $export 'host-receipt.json') -Encoding utf8
        Write-Host 'R543_PORTABLE_RESEARCH=PASS ACTIVATION=NO'
    }
    $report.status='PASS'
    Write-Host "R543_ASAR_DIRECTORY_HOST=PASS PORTABLE_EXE=$($report.portableExe) ACTIVATION=NO"
} catch {
    $report.error=$_.Exception.Message
    throw
} finally {
    $report | ConvertTo-Json -Depth 8 | Set-Content "$Evidence/report.json" -Encoding utf8
}
