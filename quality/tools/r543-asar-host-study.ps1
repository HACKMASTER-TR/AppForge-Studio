param(
    [Parameter(Mandatory=$true)][string]$Study,
    [Parameter(Mandatory=$true)][string]$Work,
    [Parameter(Mandatory=$true)][string]$Evidence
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
    [IO.File]::WriteAllBytes($carrier,[byte[]]::new(64))
    node "$app/scripts/append-smoke-payload.cjs" $carrier
    if ($LASTEXITCODE -ne 0) { throw 'Payload fixture creation failed' }
    $env:PORTABLE_EXECUTABLE_FILE=$carrier
    $env:LOCALAPPDATA="$Work/localappdata"
    New-Item -ItemType Directory $env:LOCALAPPDATA | Out-Null
    $env:APPFORGE_HOST_SMOKE_EXIT='1'
    $value='R543_ASAR_PERSISTENCE'
    for ($n=1;$n -le 2;$n++) {
        $env:APPFORGE_HOST_SMOKE_FILE="$Evidence/smoke-$n.json"
        if ($n -eq 1) { $env:APPFORGE_HOST_SMOKE_WRITE_VALUE=$value }
        else { Remove-Item Env:APPFORGE_HOST_SMOKE_WRITE_VALUE -ErrorAction SilentlyContinue }
        $process=Start-Process -FilePath $exe -PassThru
        if (-not $process.WaitForExit(90000)) {
            Stop-Process -Id $process.Id -Force -ErrorAction SilentlyContinue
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
    $report.status='PASS'
    Write-Host 'R543_ASAR_DIRECTORY_HOST=PASS PORTABLE_EXE=NOT_IMPLEMENTED ACTIVATION=NO'
} catch {
    $report.error=$_.Exception.Message
    throw
} finally {
    $report | ConvertTo-Json -Depth 8 | Set-Content "$Evidence/report.json" -Encoding utf8
}
