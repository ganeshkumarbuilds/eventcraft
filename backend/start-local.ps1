# Compose resolves quoting and interpolation exactly as it does for PostgreSQL.
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
$previous = @{}
try {
    $config = docker compose -f ../docker-compose.yml --env-file ../.env config --format json | ConvertFrom-Json
    if ($LASTEXITCODE -ne 0) { throw 'Compose could not resolve the database configuration.' }
    foreach ($key in 'POSTGRES_DB', 'POSTGRES_USER', 'POSTGRES_PASSWORD') {
        $value = $config.services.postgres.environment.$key
        if ([string]::IsNullOrEmpty($value)) { throw "Missing required setting $key." }
        $previous[$key] = [Environment]::GetEnvironmentVariable($key, 'Process')
        [Environment]::SetEnvironmentVariable($key, $value, 'Process')
    }
    & .\mvnw.cmd spring-boot:run
    if ($LASTEXITCODE -ne 0) { throw 'Backend startup failed.' }
} finally {
    foreach ($key in $previous.Keys) {
        [Environment]::SetEnvironmentVariable($key, $previous[$key], 'Process')
    }
    Pop-Location
}
