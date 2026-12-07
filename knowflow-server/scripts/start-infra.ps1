$ErrorActionPreference = "Stop"

Set-Location (Join-Path $PSScriptRoot "..")

if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    throw "Docker CLI was not found. Start Docker Desktop and retry."
}

if (-not (Test-Path ".env")) {
    Copy-Item ".env.example" ".env"
    Write-Host "Created .env from .env.example. Review credentials before production use." -ForegroundColor Yellow
}

Write-Host "Starting KnowFlow infrastructure (PostgreSQL + pgvector, Redis, RabbitMQ)..." -ForegroundColor Cyan
docker compose up -d --wait

if ($LASTEXITCODE -ne 0) {
    throw "docker compose failed with exit code $LASTEXITCODE"
}

docker compose ps
Write-Host ""
Write-Host "PostgreSQL: localhost:5432" -ForegroundColor Green
Write-Host "Redis:      localhost:6380" -ForegroundColor Green
Write-Host "RabbitMQ:   localhost:5672 (management http://localhost:15672)" -ForegroundColor Green
Write-Host "Run .\scripts\verify-infra.ps1 to validate PostgreSQL, Redis and RabbitMQ." -ForegroundColor Green
