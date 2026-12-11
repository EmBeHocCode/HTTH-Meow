param([Parameter(Mandatory=$true)][string]$BuilderPath)
$ErrorActionPreference = 'Stop'
$beeCache = Join-Path $env:GITHUB_WORKSPACE 'Library/bee_cache'
New-Item -ItemType Directory -Path $beeCache -Force | Out-Null
$builderRoot = (Resolve-Path -LiteralPath $BuilderPath).Path
$configPath = Join-Path $builderRoot 'dist/unity-config/services-config.json.template'
$config = Get-Content -LiteralPath $configPath -Raw | ConvertFrom-Json
if ($config.clientConnectTimeoutSec -ne 5 -or $config.clientHandshakeTimeoutSec -ne 10) {
    throw 'Pinned builder licensing defaults changed; inspect before applying this adjustment.'
}
# Unity documents 60s/30s as the defaults for 2020.3 and later. The GameCI
# template instead cuts startup off after 5s, causing activation exit 199.
$config.clientConnectTimeoutSec = 60
$config.clientHandshakeTimeoutSec = 30
$config | ConvertTo-Json | Set-Content -LiteralPath $configPath -Encoding utf8NoBOM

# If startup still fails, expose only relevant diagnostic lines. Do not publish
# raw licensing logs, tokens, account information or license contents.
$activationPath = Join-Path $builderRoot 'dist/platforms/windows/activate.ps1'
$diagnostics = @'

if ($ACTIVATION_EXIT_CODE -ne 0) {
    $diagnosticPath = Join-Path $env:LOCALAPPDATA 'Unity/Unity.Licensing.Client.log'
    if (Test-Path -LiteralPath $diagnosticPath) {
        Write-Output 'Licensing startup error diagnostics:'
        Get-Content -LiteralPath $diagnosticPath -Tail 100 |
            Where-Object { $_ -match 'exception|fatal|error|failed|timed.out|terminated' -and $_ -notmatch 'token|password|serial|authorization|cookie|session|machine|developerdata' } |
            ForEach-Object { $_ -replace '[\w.+-]+@[\w.-]+\.[a-zA-Z]{2,}', '<email>' }
    } else {
        Write-Output 'Licensing client produced no diagnostic file.'
    }
}
'@
Add-Content -LiteralPath $activationPath -Value $diagnostics -Encoding utf8
Write-Output 'Licensing startup timeout adjusted to 60s; handshake timeout adjusted to 30s.'
