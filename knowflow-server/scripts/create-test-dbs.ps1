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
$testDatabases = @("knowflow_test", "knowflow_migration_test", "knowflow_rabbit_test")

foreach ($dbName in $testDatabases) {
    $exists = docker compose exec -T postgres psql -U $dbUser -d postgres -tAc `
        "SELECT 1 FROM pg_database WHERE datname = '$dbName'"

    if (($exists | Out-String).Trim() -ne "1") {
        Write-Host "Creating $dbName..." -ForegroundColor Cyan
        docker compose exec -T postgres psql -U $dbUser -d postgres -c "CREATE DATABASE $dbName OWNER $dbUser"
    } else {
        Write-Host "$dbName already exists." -ForegroundColor DarkGray
    }
}

Write-Host ""
Write-Host "Test databases are ready:" -ForegroundColor Green
docker compose exec -T postgres psql -U $dbUser -d postgres -Atc `
    "SELECT datname FROM pg_database WHERE datname IN ('knowflow_test','knowflow_migration_test','knowflow_rabbit_test') ORDER BY datname"
