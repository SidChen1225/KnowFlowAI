param(
    [switch]$RemoveVolumes
)

$ErrorActionPreference = "Stop"
Set-Location (Join-Path $PSScriptRoot "..")

if ($RemoveVolumes) {
    Write-Host "Stopping KnowFlow infrastructure and deleting database volumes..." -ForegroundColor Yellow
    docker compose down -v
} else {
    Write-Host "Stopping KnowFlow infrastructure. Data volumes are preserved." -ForegroundColor Cyan
    docker compose down
}

if ($LASTEXITCODE -ne 0) {
    throw "docker compose down failed with exit code $LASTEXITCODE"
}
Write-Host "Stopped." -ForegroundColor Green
