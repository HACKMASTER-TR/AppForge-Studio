param(
    [Parameter(Mandatory=$true)][string]$Target,
    [Parameter(Mandatory=$true)][string]$Evidence
)
$ErrorActionPreference='Stop'
$ProgressPreference='SilentlyContinue'
$subject="CN=AppForge R543 CI $([Guid]::NewGuid())"
$subject | Set-Content -LiteralPath "$Evidence/subject.txt"
$thumb=$null
function Stage([string]$Name) {
    $line="$(Get-Date -Format o) $Name"
    Write-Host $line
    Add-Content -LiteralPath "$Evidence/stages.log" -Value $line
}
try {
    Stage 'CERT_CREATE_BEGIN'
    $cert=New-SelfSignedCertificate -Type CodeSigningCert -Subject $subject -CertStoreLocation 'Cert:\CurrentUser\My' -NotAfter (Get-Date).AddDays(1) -Provider 'Microsoft Software Key Storage Provider' -KeyAlgorithm RSA -KeyLength 2048 -HashAlgorithm SHA256
    $thumb=$cert.Thumbprint
    $thumb | Set-Content -LiteralPath "$Evidence/thumbprint.txt"
    Stage 'CERT_CREATE_PASS'
    $public=Join-Path $Evidence 'ci-test.cer'
    Export-Certificate -Cert $cert -FilePath $public | Out-Null
    Stage 'ROOT_IMPORT_BEGIN'
    Import-Certificate -FilePath $public -CertStoreLocation 'Cert:\CurrentUser\Root' | Out-Null
    Stage 'ROOT_IMPORT_PASS'
    $sdk=Join-Path ${env:ProgramFiles(x86)} 'Windows Kits\10\bin'
    $signTool=Get-ChildItem $sdk -Directory | Sort-Object Name -Descending | ForEach-Object { Join-Path $_.FullName 'x64\signtool.exe' } | Where-Object { Test-Path $_ } | Select-Object -First 1
    if (-not $signTool) { throw 'SignTool unavailable' }
    Stage 'SIGN_BEGIN'
    & $signTool sign /fd SHA256 /sha1 $thumb /s My $Target
    if ($LASTEXITCODE -ne 0) { throw 'CI signing failed' }
    Stage 'SIGN_PASS'
    Stage 'SIGNTOOL_VERIFY_BEGIN'
    & $signTool verify /pa /v $Target
    if ($LASTEXITCODE -ne 0) { throw 'CI signature verification failed' }
    Stage 'SIGNTOOL_VERIFY_PASS'
    Stage 'AUTHENTICODE_BEGIN'
    $signature=Get-AuthenticodeSignature -LiteralPath $Target
    if ($signature.Status -ne 'Valid' -or $signature.SignerCertificate.Thumbprint -ne $thumb) { throw 'Signature identity mismatch' }
    Stage 'AUTHENTICODE_PASS'
    @{status='PASS'; thumbprint=$thumb; sha256=(Get-FileHash -Algorithm SHA256 $Target).Hash.ToLowerInvariant()} |
        ConvertTo-Json | Set-Content -LiteralPath "$Evidence/signature.json"
} finally {
    Stage 'CERT_CLEANUP_BEGIN'
    if ($thumb) {
        Remove-Item -LiteralPath "Cert:\CurrentUser\Root\$thumb" -ErrorAction Stop
        Remove-Item -LiteralPath "Cert:\CurrentUser\My\$thumb" -DeleteKey -ErrorAction Stop
    }
    Stage 'CERT_CLEANUP_PASS'
}
