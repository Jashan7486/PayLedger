$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot
if (!(Test-Path ".env")) {
    $random = [Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $bytes = New-Object byte[] 32
        $random.GetBytes($bytes)
        $jwt = [Convert]::ToBase64String($bytes)
        $random.GetBytes($bytes)
        $db = [Convert]::ToBase64String($bytes)
        @("JWT_SECRET=$jwt","DB_PASSWORD=$db") | Set-Content -Encoding ASCII ".env"
    } finally { $random.Dispose() }
}
docker compose up --build -d db api web
exit $LASTEXITCODE
