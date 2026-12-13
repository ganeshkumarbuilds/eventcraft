# EventCraft setup and operations

[Quick start](../README.md#local-installation) · [Local setup](#local-setup-on-windows) · [Production database](#production-postgresql-on-neon) · [Production catalogue](#fictional-demonstration-catalogue)

## Frontend guide

Phase 7 integrates all eleven endpoints. Pages live in `frontend/src`. `App.jsx` defines the routes, `Layout.jsx` handles navigation and role guards, and `Session.jsx` provides authentication context. `api.js` centralizes requests, timeouts, Bearer headers and ProblemDetail handling. Shared form, feedback, dialog and request helpers live in `common.jsx`.

| Route | Access and behavior |
| --- | --- |
| `/` | Public introduction and eight category shortcuts. Selecting a category preserves the filter through login. |
| `/register`, `/login` | Register an ordinary account. Automatic login opens Events. If sign-in fails, use the login form. Password confirmation stays in the browser. |
| `/events` | Signed-in customers and administrators can filter by name, venue, exact category, local date range and price. Choose a quantity and confirm the server's returned total. |
| `/bookings` | Review personal history in server order, filter by status and cancel eligible reservations after confirmation. |
| `/admin` | Administrators can create events, edit metadata, increase capacity or confirm deletion. Counts cover the loaded upcoming events only. Booking history prevents deletion. |

Vite uses `http://localhost:5173` with a strict port. It forwards `/api` to `http://127.0.0.1:8080`. For a different API, set `VITE_API_BASE_URL` to its public base **including** `/api` before starting Vite or building. Vite embeds these values in client code. Never put credentials or signing keys in them. A host serving the built app needs SPA history fallback to `index.html` and either a same-origin API proxy or an independently configured API with the exact allowed frontend origin.

The client stores the access token, user summary and expiry in tab-scoped sessionStorage to survive refresh. Same-origin JavaScript can read that storage, so an XSS vulnerability could expose the token. Logout, expiry and authenticated 401 responses clear the session. With storage unavailable, sign-in lasts only in memory. There is no token refresh. Spring Security and booking ownership checks remain authoritative.

Dates display in the browser's timezone. Admin forms convert local timestamps to ISO instants. Search includes both local calendar days from midnight through 23:59:59.999999, using the local offset at each boundary. Pending searches are debounced and replaced requests are aborted. INR is a display convention because the API has no currency field. Estimates use integer paise and the receipt uses the stored server total. Use a modern browser supporting JSON reviver source text for exact large decimals.

The API lists upcoming events only. Past events disappear from management but remain in booking history. Availability refreshes after operations and can change before confirmation. There is no checkout or payment collection. The [concert photograph](https://images.unsplash.com/photo-1506157786151-b8491531f063?w=1800&q=85) is bundled locally under the [Unsplash license](https://unsplash.com/license).

## Local setup on Windows

Start from a fresh checkout in PowerShell. Skip this block if already in the repository.

```powershell
git clone https://github.com/ganeshkumarbuilds/eventcraft.git
cd eventcraft
```

Use free ports 5433 (PostgreSQL), 8080 (API) and 5173 (Vite). The first build needs network access for dependencies and container images. The production profile is unnecessary for local development.

Install a JDK (21 or 25), Node.js 24 LTS with npm, Git, PowerShell and Docker Desktop with Compose and Linux containers enabled. The backend includes the Maven Wrapper. Run the following from the repository root in PowerShell.

1. On a fresh checkout, run `Copy-Item .env.example .env` if `.env` does not exist. Configure the database values and replace the JWT signing-key placeholder with a Base64-encoded random key of at least 32 bytes. Keep all values private. For an existing volume, use its initialized database, role and password. Changing Compose variables does not rotate an existing PostgreSQL role's password.
2. Start PostgreSQL and check its health.

   ```powershell
   docker compose up -d postgres
   docker compose ps
   ```

3. Start the backend.

   ```powershell
   powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\backend\start-local.ps1
   ```

   The launcher asks Compose to resolve the root environment file, reads the PostgreSQL settings and authentication values in memory, and passes them to Maven through the process environment. It restores the prior environment when it exits. Keep resolved Compose output private. Spring connects to the loopback port 5433. Flyway owns the schema history and Hibernate validates mappings. The HTTP server defaults to port 8080 with Spring Security enabled.

4. Start the frontend in a second terminal.

   ```powershell
   cd frontend
   npm.cmd ci
   npm.cmd run dev
   ```

   Open the local URL printed by Vite. Stop either development process with Ctrl+C. Use `docker compose stop postgres` to stop the database while retaining its volume.

### First booking on a new database

The database starts empty. Registration creates a USER account. For event creation, follow [administrator provisioning](api.md#administrator-provisioning) with a distinct email and restart with bootstrap disabled. Sign in as that administrator, create a future event with a unique code and at least one seat, then log out. Sign in as the customer, open Discover and book a ticket. Check My bookings, cancel before the start time and return to Discover to confirm the updated availability.

### Local signing key

For an existing checkout, keep your database entries and add the missing security settings from the example. Use a fresh key for each environment. From the repository root run this PowerShell block once to append a key to an existing UTF-8 development file with no signing-key entry. If the example placeholder exists, remove just its line first. The command writes the key directly to the ignored file.

```powershell
if (Select-String -LiteralPath .env -Pattern '^\s*EVENTCRAFT_SECURITY_JWT_SIGNING_KEY\s*=' -Quiet -ErrorAction Stop) {
    throw 'A signing-key entry already exists.'
}
$bytes = New-Object byte[] 32
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
try {
    $rng.GetBytes($bytes)
    Add-Content -LiteralPath .env -Encoding UTF8 -Value ([Environment]::NewLine + 'EVENTCRAFT_SECURITY_JWT_SIGNING_KEY=' + [Convert]::ToBase64String($bytes))
} finally {
    $rng.Dispose()
    [Array]::Clear($bytes, 0, $bytes.Length)
}
```

Use `EVENTCRAFT_SECURITY_JWT_ISSUER=https://eventcraft.local`, `EVENTCRAFT_SECURITY_JWT_AUDIENCE=eventcraft-api` and `EVENTCRAFT_SECURITY_CORS_ALLOWED_ORIGINS=http://localhost:5173` locally. Separate multiple exact origins with commas. Optionally set `EVENTCRAFT_SECURITY_JWT_ACCESS_TOKEN_TTL_SECONDS=3600`. Use separate deployment secrets and the deployed frontend's HTTPS origin for production.

## Build and test

Maven Surefire selects the `test` profile and excludes inherited datasource, Flyway and authentication-secret environment variables from its test JVM. The test-only JWT signing key is synthetic and is stored only under test resources. Each database test suite supplies JDBC and Flyway connection details from its own PostgreSQL Testcontainer. The default `dev` profile supplies the loopback URL only for development. The development launcher explicitly selects `dev` and checks for conflicting connection variables.

From the repository root, use the wrapper in the backend directory.

```powershell
cd backend
.\mvnw.cmd compile
.\mvnw.cmd test
.\mvnw.cmd clean verify
```

Integration tests start disposable PostgreSQL 17 containers on dynamically assigned ports. Docker must be available. Spring Boot obtains test connection details from the container, so the suite can run without the root environment file or the development database. A successful verify produces a JAR in `backend/target/`, Surefire output in `target/surefire-reports/` and a JaCoCo report in `target/site/jacoco/` relative to the backend.

From a second terminal at the repository root, run the frontend checks.

```powershell
cd frontend
npm.cmd ci
npm.cmd test
npm.cmd run build
```

Vite writes production assets to `frontend/dist/`.

## Production PostgreSQL on Neon

The `prod` profile requires `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME` and `SPRING_DATASOURCE_PASSWORD`. For authentication configure `EVENTCRAFT_SECURITY_JWT_SIGNING_KEY`, `EVENTCRAFT_SECURITY_JWT_ISSUER`, `EVENTCRAFT_SECURITY_JWT_AUDIENCE`, `EVENTCRAFT_SECURITY_JWT_ACCESS_TOKEN_TTL_SECONDS` and `EVENTCRAFT_SECURITY_CORS_ALLOWED_ORIGINS`. The TTL is optional and defaults to 3600 seconds. The signing key must be Base64 that decodes to at least 32 random bytes; use a stable issuer, the API audience, a TTL no greater than 86400 seconds, and exact frontend origins. Startup checks the datasource before creating its Hikari pool and validates authentication settings before serving requests. Each application instance can use up to four direct connections, with zero minimum idle, a one-minute idle timeout and a 30-second acquisition timeout. Budget four connections per replica when sizing a deployment.

### Prepare local credentials

1. In the Neon console, choose **Connect**, select the intended branch, database and role, and turn **Connection pooling** off. Select the JDBC format. [Neon connection instructions](https://neon.com/docs/connect/connect-from-any-app)
2. From the repository root, create the file only if it is missing.

   ```powershell
   if (!(Test-Path -LiteralPath .env.production)) { Copy-Item .env.production.example .env.production }
   git check-ignore -v .env.production
   ```

3. Edit the three values privately. Use the direct host and database in the JDBC URL. Put the role and password in their separate variables. Preserve the TLS mode supplied by Neon and use the JDBC spelling `channelBinding=require`. The generic PostgreSQL URI uses `channel_binding`; pgJDBC uses camel case. The profile accepts `sslmode=require`, `verify-ca`, or `verify-full`. Keep any additional required JDBC options. [pgJDBC connection properties](https://jdbc.postgresql.org/documentation/use/)
4. Use one literal, unquoted `NAME=value` per line for Docker's `--env-file`. Include all required datasource and security settings. Leave `EVENTCRAFT_ADMIN_BOOTSTRAP_ENABLED=false` unless explicitly provisioning the initial administrator; when enabled, supply its name, email and password privately. Limit access to the file and the Docker daemon to trusted users. Keep the file out of images, build contexts, support bundles and shared logs. Spring Boot does not read this file automatically.

### Verify connectivity independently of Flyway

When ready to authorize a read-only check, use a PostgreSQL JDBC client such as DBeaver. This checks the credential set without starting EventCraft.

1. Create a PostgreSQL connection, select **Connect by URL**, and enter the JDBC URL from your private file. Enter the role and password in the client's separate authentication fields. Leave password saving off.
2. Select **Test Connection**. A successful handshake with `channelBinding=require` verifies that the driver negotiated channel binding. Open a SQL editor on that connection and run:

   ```sql
   SELECT ssl AS encrypted FROM pg_stat_ssl WHERE pid = pg_backend_pid();
   ```

3. Confirm one row with `encrypted = true`, then disconnect. This check requires no application tables and runs no migration.

### Start or deploy after migration approval

An application start with `prod` enables Flyway. On an empty production database it applies V1, then Hibernate validates the mappings. Use this step only after approving migration on the selected branch. Flyway clean stays disabled. Let Flyway create the tables.

For a local production-profile run, build with `.\mvnw.cmd clean verify` from `backend`. From the repository root, pass the ignored file directly to Docker. Credentials remain outside the command line and the parent shell.

```powershell
$jar = (Resolve-Path backend/target/eventcraft-0.0.1-SNAPSHOT.jar).Path
docker run --rm --env-file .env.production -e SPRING_PROFILES_ACTIVE=prod -p 127.0.0.1:8080:8080 --mount "type=bind,source=$jar,target=/app.jar,readonly" eclipse-temurin:21-jre java -jar /app.jar
```

For a hosted deployment, inject the database and security variables from the platform secret store, select `SPRING_PROFILES_ACTIVE=prod`, and run the packaged JAR on Java 21. Supply a role with the privileges needed for the approved Flyway migrations. Use the application's primary datasource for Flyway.

## Fictional demonstration catalogue

Only an authorized production administrator should run this command in a private terminal at the repository root with Python 3.11 or newer.

```powershell
python -B scripts/demo.py --production
```

Enter the administrator email and password at the hidden prompts. Alternatively inject `EVENTCRAFT_DEMO_ADMIN_EMAIL` and `EVENTCRAFT_DEMO_ADMIN_PASSWORD` through a private process environment. The script uses only the fixed HTTPS Render host. It authenticates, checks ADMIN, lists upcoming events and posts missing records. It never updates, deletes or adds inventory. No SQL or startup seeding is involved.

The 16 fictional [Demo] listings span eight categories and begin 35 to 98 days after creation at Indian local times. DEMO-HYD starts with 120 seats at ₹750 each. Two tickets total ₹1,500. DEMO-BAT starts sold out and DEMO-LAUGH starts with three seats. Existing codes or matching names are skipped. An interrupted run can be repeated after checking inventory. A duplicate code on a hidden past event stops the run safely. Changing both a code and its name removes the matching identifiers. Review such edits before rerunning. The catalogue does not automatically roll forward.
