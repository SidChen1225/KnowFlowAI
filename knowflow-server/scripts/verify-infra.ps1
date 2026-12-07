$ErrorActionPreference = "Stop"
Set-Location (Join-Path $PSScriptRoot "..")

$config = @{}
Get-Content ".env" | ForEach-Object {
    if ($_ -match "^\s*([^#][^=]*)=(.*)$") {
        $config[$matches[1].Trim()] = $matches[2].Trim()
    }
}
if (-not $config.ContainsKey("POSTGRES_USER")) {
    throw ".env is missing POSTGRES_USER. Run .\scripts\start-infra.ps1 first."
}

$dbUser = $config["POSTGRES_USER"]
$dbName = $config["POSTGRES_DB"]
$redisPassword = $config["REDIS_PASSWORD"]

Write-Host "=== Container status ===" -ForegroundColor Cyan
docker compose ps

Write-Host ""
Write-Host "=== PostgreSQL / pgvector ===" -ForegroundColor Cyan
docker compose exec -T postgres psql -U $dbUser -d $dbName -c "SELECT version();"
docker compose exec -T postgres psql -U $dbUser -d $dbName -c "SELECT extname, extversion FROM pg_extension ORDER BY extname;"
docker compose exec -T postgres psql -U $dbUser -d $dbName -c "SELECT table_name FROM information_schema.tables WHERE table_schema = current_schema() ORDER BY table_name;"

if ($LASTEXITCODE -ne 0) {
    throw "PostgreSQL verification failed. Run .\scripts\start-infra.ps1 first."
}

Write-Host "Note: if the vector extension or tables are absent, start the backend once so Flyway can migrate." -ForegroundColor DarkGray

Write-Host ""
Write-Host "=== Redis ===" -ForegroundColor Cyan
docker compose exec -T redis redis-cli --no-auth-warning -a $redisPassword ping

if ($LASTEXITCODE -ne 0) {
    throw "Redis verification failed. Run .\scripts\start-infra.ps1 first."
}

Write-Host ""
Write-Host "=== RabbitMQ ===" -ForegroundColor Cyan
docker compose exec -T rabbitmq rabbitmq-diagnostics -q ping
if ($LASTEXITCODE -ne 0) {
    throw "RabbitMQ verification failed. Run .\scripts\start-infra.ps1 first."
}

Write-Host ""
Write-Host "Infrastructure verification passed." -ForegroundColor Green
