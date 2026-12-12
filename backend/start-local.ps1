# Compose resolves quoting and interpolation exactly as it does for PostgreSQL.
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
$previous = @{}
try {
    foreach ($key in 'SPRING_DATASOURCE_URL', 'SPRING_DATASOURCE_USERNAME', 'SPRING_DATASOURCE_PASSWORD',
                      'SPRING_FLYWAY_URL', 'SPRING_FLYWAY_USER', 'SPRING_FLYWAY_PASSWORD') {
        if ([Environment]::GetEnvironmentVariable($key, 'Process')) {
            throw "Clear $key from this shell before using the development launcher."
        }
    }
    $config = docker compose -f ../docker-compose.yml --env-file ../.env config --format json | ConvertFrom-Json
    if ($LASTEXITCODE -ne 0) { throw 'Compose could not resolve the database configuration.' }
    foreach ($key in 'POSTGRES_DB', 'POSTGRES_USER', 'POSTGRES_PASSWORD') {
        $value = $config.services.postgres.environment.$key
        if ([string]::IsNullOrEmpty($value)) { throw "Missing required setting $key." }
        $previous[$key] = [Environment]::GetEnvironmentVariable($key, 'Process')
        [Environment]::SetEnvironmentVariable($key, $value, 'Process')
    }
    & .\mvnw.cmd '-Dspring-boot.run.profiles=dev' spring-boot:run
    if ($LASTEXITCODE -ne 0) { throw 'Backend startup failed.' }
} finally {
    foreach ($key in $previous.Keys) {
        [Environment]::SetEnvironmentVariable($key, $previous[$key], 'Process')
    }
    Pop-Location
}
