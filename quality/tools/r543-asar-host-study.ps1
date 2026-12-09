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
        npm ci --ignore-scripts --strict-peer-deps --engine-strict --no-audit --no-fund --registry=https://registry.npmjs.org/
        if ($LASTEXITCODE -ne 0) { throw 'npm ci failed' }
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
        $response=[IO.Path]::GetFullPath((Join-Path $Work 'launcher.rsp'))
        @(
            '/nologo'
            '/target:exe'
            '/platform:x64'
            '/optimize+'
            ('/out:"'+$launcher+'"')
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
        $first="$Work/portable-first.exe"
        Copy-Item $portableBase $first
        node "$app/scripts/append-smoke-payload.cjs" $first
        if ($LASTEXITCODE -ne 0) { throw 'Portable payload append failed' }
        node $parser $first
        if ($LASTEXITCODE -ne 0) { throw 'Portable payload parser failed' }
        New-Item -ItemType Directory "$Work/relocated" | Out-Null
        $second="$Work/relocated/renamed.exe"
        Copy-Item $first $second
        # Sign only a disposable copy with a CI-only certificate; never use a
        # production signing key or publish this certificate/EXE.
        $signed="$Work/relocated/signed.exe"
        Copy-Item $first $signed
        $cert=$null
        $thumb=$null
        try {
            $cert=New-SelfSignedCertificate -Type CodeSigningCert -Subject "CN=AppForge R543 CI $([Guid]::NewGuid())" -CertStoreLocation 'Cert:\CurrentUser\My' -NotAfter (Get-Date).AddDays(1)
            $thumb=$cert.Thumbprint
            $public="$Work/ci-test.cer"
            Export-Certificate -Cert $cert -FilePath $public | Out-Null
            Import-Certificate -FilePath $public -CertStoreLocation 'Cert:\CurrentUser\Root' | Out-Null
            $sdk=Join-Path ${env:ProgramFiles(x86)} 'Windows Kits\10\bin'
            $signTool=Get-ChildItem $sdk -Directory | Sort-Object Name -Descending | ForEach-Object { Join-Path $_.FullName 'x64\signtool.exe' } | Where-Object { Test-Path $_ } | Select-Object -First 1
            if (-not $signTool) { throw 'SignTool unavailable' }
            & $signTool sign /fd SHA256 /sha1 $thumb /s My $signed
            if ($LASTEXITCODE -ne 0) { throw 'CI signing failed' }
            & $signTool verify /pa /v $signed
            if ($LASTEXITCODE -ne 0) { throw 'CI signature verification failed' }
            $signature=Get-AuthenticodeSignature -LiteralPath $signed
            if ($signature.Status -ne 'Valid' -or $signature.SignerCertificate.Thumbprint -ne $thumb) { throw 'Signature identity mismatch' }
            $report.authenticode='CI_TEST_SIGNATURE_VERIFIED'
            $report.signedExeSha256=(Get-FileHash -Algorithm SHA256 $signed).Hash.ToLowerInvariant()
            node $parser $signed
            if ($LASTEXITCODE -ne 0) { throw 'Signed payload parser failed' }
        } finally {
            if ($thumb) {
                Remove-Item -LiteralPath "Cert:\CurrentUser\Root\$thumb" -ErrorAction SilentlyContinue
                Remove-Item -LiteralPath "Cert:\CurrentUser\My\$thumb" -DeleteKey -ErrorAction SilentlyContinue
            }
        }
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
            if (@(Get-ChildItem "$env:LOCALAPPDATA/AppForgeStudio" -Directory -Filter 'ResearchLauncher-*' -ErrorAction SilentlyContinue).Count -ne 0) { throw 'Launcher cleanup failed' }
            if ($n -eq 1) { $portableData=$result.userDataPath }
            elseif ($portableData -ne $result.userDataPath) { throw 'Relocation changed user data identity' }
        }
        $report.portableExe='UNSIGNED_RESEARCH_PASS'
        $report.portableRelocation='PASS'
        $report.portablePersistence='PASS'
        $report.frameworkPrerequisite='DOTNET_FRAMEWORK_4_X'
        $report.signedPayloadLaunch='PASS'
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
