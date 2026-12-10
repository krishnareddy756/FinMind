<#
.SYNOPSIS
    Stops the FinMind local Docker Compose stack. Use -RemoveVolumes to reset local databases.
.EXAMPLE
    .\scripts\dev-down.ps1
    .\scripts\dev-down.ps1 -RemoveVolumes
#>
[CmdletBinding()]
param(
    [switch]$RemoveVolumes
)

$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path -Parent $PSScriptRoot
$ComposeFile = Join-Path $RepoRoot "infra\docker\docker-compose.yml"
$EnvLocal = Join-Path $RepoRoot "infra\docker\.env.local"
$EnvExample = Join-Path $RepoRoot "infra\docker\.env.example"
$EnvFile = if (Test-Path $EnvLocal) { $EnvLocal } else { $EnvExample }

$argsList = @("compose", "--env-file", $EnvFile, "-f", $ComposeFile, "--profile", "full", "--profile", "obs", "down")
if ($RemoveVolumes) {
    Write-Warning "Removing FinMind Docker volumes (all local PostgreSQL/Redis/RabbitMQ data will be wiped)."
    $argsList += "-v"
}

& docker @argsList
exit $LASTEXITCODE
