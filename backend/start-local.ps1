# Compose resolves quoting and interpolation exactly as it does for PostgreSQL.
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
$previous = @{}
try {
    $connectionKeys = @(
        'SPRING_DATASOURCE_URL', 'SPRING_DATASOURCE_USERNAME', 'SPRING_DATASOURCE_PASSWORD',
        'SPRING_FLYWAY_URL', 'SPRING_FLYWAY_USER', 'SPRING_FLYWAY_PASSWORD'
    )
    $securityKeys = @(
        'EVENTCRAFT_SECURITY_JWT_SIGNING_KEY',
        'EVENTCRAFT_SECURITY_JWT_ISSUER',
        'EVENTCRAFT_SECURITY_JWT_AUDIENCE',
        'EVENTCRAFT_SECURITY_JWT_ACCESS_TOKEN_TTL_SECONDS',
        'EVENTCRAFT_SECURITY_CORS_ALLOWED_ORIGINS',
        'EVENTCRAFT_ADMIN_BOOTSTRAP_ENABLED',
        'EVENTCRAFT_ADMIN_BOOTSTRAP_NAME',
        'EVENTCRAFT_ADMIN_BOOTSTRAP_EMAIL',
        'EVENTCRAFT_ADMIN_BOOTSTRAP_PASSWORD'
    )
    foreach ($key in ($connectionKeys + $securityKeys)) {
        if ([Environment]::GetEnvironmentVariable($key, 'Process')) {
            throw "Clear $key from this shell before using the development launcher."
        }
    }

    $environmentFile = Join-Path $PSScriptRoot '..\.env'
    if (!(Test-Path -LiteralPath $environmentFile)) {
        throw 'The root .env file is required for local development.'
    }
    $localEnvironment = @{}
    foreach ($line in Get-Content -Encoding UTF8 -LiteralPath $environmentFile) {
        $trimmedLine = $line.Trim()
        if ($trimmedLine -and !$trimmedLine.StartsWith('#')) {
            $separator = $trimmedLine.IndexOf('=')
            if ($separator -gt 0) {
                $key = $trimmedLine.Substring(0, $separator).Trim()
                if ($securityKeys -contains $key) {
                    $value = $trimmedLine.Substring($separator + 1).Trim()
                    if ($value.Length -ge 2 -and
                        (($value.StartsWith('"') -and $value.EndsWith('"')) -or
                            ($value.StartsWith("'") -and $value.EndsWith("'")))) {
                        $value = $value.Substring(1, $value.Length - 2)
                    }
                    $localEnvironment[$key] = $value
                }
            }
        }
    }
    foreach ($key in @(
                'EVENTCRAFT_SECURITY_JWT_SIGNING_KEY',
                'EVENTCRAFT_SECURITY_JWT_ISSUER',
                'EVENTCRAFT_SECURITY_JWT_AUDIENCE',
                'EVENTCRAFT_SECURITY_CORS_ALLOWED_ORIGINS')) {
        if ([string]::IsNullOrWhiteSpace($localEnvironment[$key])) {
            throw "Missing required local security setting $key in the root .env file."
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
    foreach ($key in $securityKeys) {
        if ($localEnvironment.ContainsKey($key)) {
            $previous[$key] = [Environment]::GetEnvironmentVariable($key, 'Process')
            [Environment]::SetEnvironmentVariable($key, $localEnvironment[$key], 'Process')
        }
    }
    & .\mvnw.cmd '-Dspring-boot.run.profiles=dev' spring-boot:run
    if ($LASTEXITCODE -ne 0) { throw 'Backend startup failed.' }
} finally {
    foreach ($key in $previous.Keys) {
        [Environment]::SetEnvironmentVariable($key, $previous[$key], 'Process')
    }
    Pop-Location
}
