<#
.SYNOPSIS
    Starts the FinMind local Docker Compose environment using the selected profile.
.EXAMPLE
    .\scripts\dev-up.ps1 -Profile infra
    .\scripts\dev-up.ps1 -Profile core -Build
    .\scripts\dev-up.ps1 -Profile full -Observability -Build
#>
[CmdletBinding()]
param(
    [ValidateSet("infra", "core", "full")]
    [string]$Profile = "infra",
    [switch]$Observability,
    [switch]$Build
)

$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path -Parent $PSScriptRoot
$ComposeFile = Join-Path $RepoRoot "infra\docker\docker-compose.yml"
$EnvLocal = Join-Path $RepoRoot "infra\docker\.env.local"
$EnvExample = Join-Path $RepoRoot "infra\docker\.env.example"

$EnvFile = if (Test-Path $EnvLocal) { $EnvLocal } else { $EnvExample }
Write-Host "Starting FinMind local stack (profile: $Profile, env: $EnvFile)..." -ForegroundColor Cyan

$argsList = @("compose", "--env-file", $EnvFile, "-f", $ComposeFile, "--profile", $Profile)
if ($Observability) {
    $argsList += @("--profile", "obs")
}
$argsList += @("up", "-d")
if ($Build) {
    $argsList += "--build"
}

& docker @argsList
if ($LASTEXITCODE -ne 0) {
    exit $LASTEXITCODE
}

& docker compose --env-file $EnvFile -f $ComposeFile ps
