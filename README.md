# EventCraft

EventCraft lets people discover upcoming events, book tickets, review their history and cancel before the event starts. Administrators manage upcoming events and inventory. This repository contains the React client and Spring Boot API for the Incubyte Software Craftsperson Apprenticeship assessment.

![EventCraft landing page](screenshots/production/landing.png)

[Local setup](#local-setup-on-windows) | [Frontend guide](#frontend-guide) | [API](#phase-4-authentication-api-green) | [Test reports](test-reports/README.md) | [Requirements and audit](docs/requirements-traceability.md) | [My AI Usage](#my-ai-usage)

See the [Render, Neon and Vercel deployment guide](docs/deployment.md) for production preparation, environment variables and post-deployment checks. Production startup requires approval and runs Flyway.

## Live application

[Open EventCraft](https://eventcraft-mu.vercel.app) | [Render API host](https://eventcraft-backend-n0hq.onrender.com) | [Verification checklist](docs/production-verification.md)

Vercel serves the React SPA. It calls the Render Spring Boot modular monolith over HTTPS at `https://eventcraft-backend-n0hq.onrender.com/api`. PostgreSQL on Neon stores accounts, events and bookings. The API root is protected. Start with the frontend. Sign up to enter Discover automatically, use the filters, book tickets and review or cancel eligible bookings in My bookings. Administrator access is separate.

After inactivity the server may need a minute to start. Reads and authentication requests time out after 75 seconds, other writes after 30 seconds. Use Retry for a failed list request. If a booking or cancellation response is lost, check My bookings before submitting again. If registration is uncertain, try logging in first. The client does not replay writes automatically.

### Fictional demonstration catalogue

Only an authorized production administrator should run this command in a private terminal at the repository root with Python 3.11 or newer.

```powershell
python -B scripts/demo.py --production
```

Enter the administrator email and password at the hidden prompts. Alternatively inject `EVENTCRAFT_DEMO_ADMIN_EMAIL` and `EVENTCRAFT_DEMO_ADMIN_PASSWORD` through a private process environment. The script uses only the fixed HTTPS Render host. It authenticates, checks ADMIN, lists upcoming events and posts missing records. It never updates, deletes or adds inventory. No SQL or startup seeding is involved.

The 16 fictional [Demo] listings span eight categories and begin 35 to 98 days after creation at Indian local times. DEMO-HYD starts with 120 seats at ₹750 each. Two tickets total ₹1,500. DEMO-BAT starts sold out and DEMO-LAUGH starts with three seats. Existing codes or matching names are skipped. An interrupted run can be repeated after checking inventory. A duplicate code on a hidden past event stops the run safely. Changing both a code and its name removes the matching identifiers. Review such edits before rerunning. The catalogue does not automatically roll forward.

## Verification at a glance

Application revision `e60a230` passed **191 backend, 26 frontend and 3 offline provisioning tests**. Backend JaCoCo coverage was 93.2% for lines and 71.8% for branches. The Vite production build and Docker build passed. [Current evidence](test-reports/readiness/) includes dependency findings. [Production screenshots](screenshots/production/) show [desktop](screenshots/production/landing.png), [mobile](screenshots/production/mobile.png), [registration](screenshots/production/registration.png) and [login](screenshots/production/login.png). The live production customer journey passed for synthetic-account registration, automatic login, refresh, a 2-ticket booking and cancellation. Live discovery confirmed all 16 `[Demo]` listings. Administrator-only production operations remain credential-gated.

### Earlier clean-clone check

A clean clone of application commit `8fcdd34` passed **191 backend tests** and **20 frontend tests**. The Vite production build succeeded. JaCoCo measured **93.2% backend line coverage**. [Reproduce these results](test-reports/README.md) without a root environment file, production credentials or a persistent development database. Docker is required for the PostgreSQL tests. The [local browser walkthrough](#phase-7-verification) records a separate integration run.

## Current status

Phase 1 established a Spring Boot application, a PostgreSQL integration smoke test and a React shell.

Phase 2 has reached the database schema Green checkpoint. Flyway V1 creates users, events and bookings. All 24 PostgreSQL contract tests and the application smoke test passed in both the focused run and the full Maven verification. See the [core schema](docs/core-schema.md).

Phase 3 has reached persistence Green. The user, event and booking packages contain JPA entities and Spring Data repositories mapped to Flyway V1. They support canonical email and event-code lookups and retrieval of bookings for one user. All eight focused persistence cases passed against disposable PostgreSQL, and the full backend build passed all 33 tests.

Phase 4 has reached authentication Green. Registration creates an ordinary user. Login issues a signed, short-lived JWT. Stateless security protects the approved user and administrator routes. Passwords are BCrypt-hashed, API errors use safe problem responses, CORS is restricted to configured exact origins, and administrator bootstrap is opt-in. The phase adds no event or booking business operations and does not change Flyway V1.

Phase 5 implements authenticated upcoming event discovery and search, plus administrator creation, metadata updates, deletion and seat additions.

Phase 6 implements ticket booking, personal history and owner-only cancellation. Inventory updates and booking changes commit together.

## Technology

The Java 21 backend uses Maven, Spring MVC, Spring Security with OAuth2 resource server and JWT libraries, Spring Data JPA, Hibernate, Jakarta Validation, Flyway, PostgreSQL and springdoc OpenAPI. JUnit Jupiter, Mockito, MockMvc, Testcontainers and JaCoCo support backend testing.

The JavaScript frontend uses React, Vite, Tailwind CSS v4, React Router, Axios and Lucide React. Vitest runs component tests with jsdom and React Testing Library.

## Frontend guide

Phase 7 integrates all eleven endpoints. Pages live in `frontend/src`. `App.jsx` defines the routes, `Layout.jsx` handles navigation and role guards, and `Session.jsx` provides authentication context. `api.js` centralizes requests, timeouts, Bearer headers and ProblemDetail handling. Shared form, feedback, dialog and request helpers live in `common.jsx`.

| Route | Access and behavior |
| --- | --- |
| `/` | Public introduction and illustrative categories. Selecting a category preserves the filter through login. |
| `/register`, `/login` | Register an ordinary account, then log in. Password confirmation stays in the browser. |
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

The database starts empty. Registration creates a USER account. For event creation, follow [administrator provisioning](#administrator-provisioning) with a distinct email and restart with bootstrap disabled. Sign in as that administrator, create a future event with a unique code and at least one seat, then log out. Sign in as the customer, open Discover and book a ticket. Check My bookings, cancel before the start time and return to Discover to confirm the updated availability.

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

## Phase 4 Authentication API (GREEN)

### Registration

`POST /api/auth/register` is public and accepts `name`, `email` and `password`. Trim the name and email, normalize email to lowercase, and validate the email format. Passwords must be nonblank, at least 12 Unicode code points and at most 72 UTF-8 bytes. Passwords are used exactly as submitted. BCrypt uses cost 12. Ignore caller-supplied role and password-hash fields, and always assign `USER`.

Return `201 Created` with only `id`, `name`, `email` and `role`. Return `400 Bad Request` for invalid input and `409 Conflict` for duplicate email, including case variants. Use a consistent RFC 9457 `ProblemDetail` response and never include persistence details or password material.

### Login and access tokens

`POST /api/auth/login` is public and accepts `email` and `password`. Normalize email as for registration and use BCrypt to verify credentials. Return `200 OK` with `accessToken`, `tokenType: "Bearer"`, `expiresIn` (seconds) and the same safe user representation. Return the same generic `401 Unauthorized` problem for unknown email and wrong password.

The token uses Spring Security's JWT support with HS256, a Base64-encoded external key of at least 256 bits, a configured issuer and audience, the stable numeric user ID as `sub`, and the `role`, `iat` and `exp` claims. The default lifetime is 60 minutes and configuration is limited to 1–86400 seconds. Validate signature, issuer, audience, numeric subject, role and expiration; accept only HS256. Store signing material in deployment secrets, never source control. The tests use a distinct synthetic key supplied only to the test profile.

### Authorization and errors

| Access | Method and path |
| --- | --- |
| Public | POST /api/auth/register and POST /api/auth/login |
| USER or ADMIN | GET /api/events, GET /api/events/search, POST /api/events/{id}/book, GET /api/bookings/me and POST /api/bookings/{id}/cancel |
| ADMIN | POST /api/events, PUT /api/events/{id}, DELETE /api/events/{id} and POST /api/events/{id}/add-seats |

Spring Security maps the signed role to a ROLE_ authority and denies all other paths, including API documentation. The booking service enforces ownership for both roles. Nimbus validates HS256 signatures and token claims with zero clock skew. Keep clocks synchronized. Role changes take effect on a new login. Previously issued tokens retain their claims until expiry. Refresh and individual token revocation are outside this phase.

Bearer authentication uses the Authorization header. Browsers do not automatically attach this credential, so the stateless filter chain disables CSRF protection. Form login and HTTP Basic are inactive. CORS allows exact origins without credentials. Authentication and authorization errors use application/problem+json with type, title, status and detail. An instance path may also be present. Invalid or oversized inputs return 400. Unknown accounts and wrong passwords return the same 401 detail. Missing or invalid tokens return 401 and insufficient privileges return 403.

### Administrator provisioning

Set `EVENTCRAFT_ADMIN_BOOTSTRAP_ENABLED=true` for one authorized startup. The default is false. When explicitly enabled, require `EVENTCRAFT_ADMIN_BOOTSTRAP_NAME`, `EVENTCRAFT_ADMIN_BOOTSTRAP_EMAIL` and `EVENTCRAFT_ADMIN_BOOTSTRAP_PASSWORD` from a secret manager or private local environment. Fail startup if configuration is incomplete. Create an administrator only if the email is absent, store a BCrypt hash, and never log the supplied password or hash. If the email already belongs to a `USER`, leave that account unchanged; do not elevate it. Verify through a private login that the returned user role is ADMIN. Keep the token private. Set the flag to false, remove the bootstrap credentials and restart. Repeated startup leaves existing accounts intact. This narrow bootstrap has a one-time operational secret-handling cost but avoids a public role-escalation API or hardcoded credentials.

Keep credential verification behind authentication services and a narrowly scoped user-package verifier; do not add a public password-hash accessor to `User`. Use request/response DTOs and focused `ProblemDetail` exception handling. The authentication suite uses its original route probes. Its test-only MVC configuration prefixes the event controller in that context to avoid duplicate mappings. The event suite exercises the real controller with signed JWTs and disposable PostgreSQL.

## Phase 5 event API

All routes require a bearer token. USER and ADMIN can read events. Only ADMIN can write.

| Request | Expected success |
| --- | --- |
| POST /api/events | 201 with the created event |
| GET /api/events and GET /api/events/search | 200 with an array of events |
| PUT /api/events/{id} | 200 with updated metadata and current inventory |
| DELETE /api/events/{id} | 204 with an empty body |
| POST /api/events/{id}/add-seats | 200 with the updated event |

Creation takes `eventCode`, `name`, `venue`, `category`, `dateTime`, `ticketPrice` and `seatsAvailable`. Responses add the generated `id`. Administrators may record past events. Metadata PUT takes the first six fields and ignores stale seat counts. Additions take a positive integer `seats`. Invalid quantities and integer overflow return 400. Metadata updates, deletion and seat additions acquire the same pessimistic write lock on the event row until transaction completion. The lock serializes competing inventory writes. Metadata updates preserve booking totals and the original creation time. V1 protects unique codes and referenced events, including cancelled bookings. These conflicts return 409. Missing IDs return a 404 problem.

Both reads include sold-out events and require a start strictly after now, ordered by start and then ID. Combine filters with AND. Ignore blank text. Match name and venue as case-insensitive substrings with literal percent and underscore characters, and category by case-insensitive equality. The inclusive bounds are ISO timestamps with offsets for `startDate` and `endDate`, and nonnegative amounts for `minPrice` and `maxPrice`.

Example creation request for `POST /api/events`

```json
{
  "eventCode": " music-001 ",
  "name": "Live Music Festival",
  "venue": "City Convention Centre",
  "category": "Concert",
  "dateTime": "2035-01-15T18:00:00+05:30",
  "ticketPrice": 499.00,
  "seatsAvailable": 150
}
```

Example 201 response

```json
{
  "id": 42,
  "eventCode": "MUSIC-001",
  "name": "Live Music Festival",
  "venue": "City Convention Centre",
  "category": "Concert",
  "dateTime": "2035-01-15T12:30:00Z",
  "ticketPrice": 499.00,
  "seatsAvailable": 150
}
```

Use the same metadata for `PUT /api/events/42`, omitting inventory. Send `{"seats": 50}` to `POST /api/events/42/add-seats` to increase the example availability to 200. Prices allow 17 integer digits and two fractional digits. Zero prices and sold-out records are valid. Deletion returns 409 for any confirmed or cancelled booking reference.

For example, `GET /api/events/search?name=music&venue=city&category=concert&maxPrice=500&startDate=2035-01-01T00:00:00Z` returns a JSON array. PostgreSQL evaluates the filters through JPA specifications. Substring searches use literal character positions, so user input cannot introduce LIKE wildcards. Empty searches return an empty array when nothing matches.

## Phase 6 booking API

Run `.\mvnw.cmd -B -ntp "-Dtest=BookingApiRedTest" test` from `backend` with Docker running. The suite uses a disposable PostgreSQL 17 container and a fixed UTC event clock.

Both USER and ADMIN act only on their own bookings. The verified JWT subject determines the account. Client identity, price, total and status fields cannot override server values.

| Request | Success |
| --- | --- |
| `POST /api/events/{id}/book` with `{"tickets":2}` | 201 with the persisted CONFIRMED booking |
| `GET /api/bookings/me` | 200 with a personal array, including past events and cancelled bookings, ordered by bookedAt descending then id descending. Empty history returns `[]`. |
| `POST /api/bookings/{id}/cancel` | 200 with the retained CANCELLED booking and its original ID, timestamp and total |

Each booking response contains only `id`, `eventId`, `eventCode`, `eventName`, `venue`, `category`, `eventDateTime`, `tickets`, `totalPrice`, `bookedAt` and `status`. Event metadata may reflect later edits. The total always comes from the booking.

Errors use ProblemDetail. Malformed JSON or a missing, fractional, nonpositive or out-of-range integer quantity returns 400. Missing or invalid JWTs return 401. Cancelling another person's booking returns 403 even for an administrator. Missing events or bookings return 404. Insufficient seats, an event starting now or earlier, repeat cancellation and either overflow below return 409.

### Transaction boundaries

Each operation below runs in one transaction. Both acquire the event write lock through `findByIdForUpdate` before checking the event start against the shared clock or changing inventory.

- Booking checks current availability, including sales of the final seat. Multiply the locked ticket price by the quantity using BigDecimal. Allow zero and reject totals outside NUMERIC(19,2) before writing. Decrement inventory and insert the confirmed booking together.
- Cancellation resolves the event ID first, locks the event, then locks and reloads the booking to avoid stale state. Recheck existence, ownership, status and start time. Check integer capacity before restoring the original quantity and marking the booking cancelled.

The tests coordinate simultaneous HTTP requests with a barrier and bounded waits. Two rollback cases add a deferred foreign key only in the disposable database to force a commit failure, then remove it. Flyway V1 stays unchanged.

## Phase 7 verification

| Check | Recorded result |
| --- | --- |
| `npm.cmd test` in frontend | 20 passed across two Vitest files. The journey tests use a mocked Axios adapter. |
| `npm.cmd run build` in frontend | Vite production build succeeded. No lint script is configured. |
| `.\mvnw.cmd -B -ntp clean verify` in backend | 191 passed, zero failures, errors or skips, using PostgreSQL Testcontainers. |
| JaCoCo line coverage | 467/501 overall (93.2%) and 76/77 for booking (98.7%). Frontend coverage was not measured. |

Chrome exercised the running Vite client, development API and local PostgreSQL using dedicated review records. The journey registered and signed in a customer, confirmed the administrator route redirect and API 403 for that customer, then signed in a separately provisioned administrator. Bootstrap was disabled and temporary fields removed before the development restart.

The administrator created a demo event. Searching with all seven filters returned it. Booking two tickets at ₹499.95 returned ₹999.90 and changed availability from 30 to 28. The booking persisted across reload. Cancellation restored 30 seats. The administrator changed the venue and added five seats. The referenced event could not be deleted. A separate unreferenced event was deleted. Dedicated local records remain in development only. The first administrator login check ran too early to confirm provisioning. The retry used a fresh random identity. A count after verification found two local review administrators. Their temporary credentials were discarded. Provision a separate account using the instructions above for interactive use.

The browser check compared document and viewport widths at 375, 768 and 1440 pixels and verified Escape dismissal and focus return for the ticket dialog. These checks are not a full accessibility audit. Screenshots below came from that run, before final copy and keyboard navigation refinements.

| Account | Discovery | Management |
| --- | --- | --- |
| [Registration](screenshots/registration.png) | [Desktop events](screenshots/events.png) | [Admin dashboard](screenshots/admin.png) |
| [Login](screenshots/login.png) | [Mobile events](screenshots/mobile-events.png) | [Event creation](screenshots/create-event.png) |
| [Personal history](screenshots/bookings.png) | [Booking dialog](screenshots/booking.png) | [Landing page](screenshots/landing.png) |

## My AI Usage

The project history credits Codex, ChatGPT and GitHub Copilot. The phase notes below describe documented Codex work. ChatGPT and GitHub Copilot are credited in assisted commit trailers where this assistant used them. The author still needs to verify specific contributions against the original conversations. Saved request files in **prompts/** are partial evidence. Complete histories require author review and inclusion before submission.

### Assistance by phase

Codex assisted with workspace inspection, dependency selection, backend and frontend initialization, smoke tests, verification commands and documentation. The original Phase 1 request is preserved in `prompts/phase-1-request.txt`.

For Phase 2 Red, Codex drafted the schema proposal, wrote and ran the PostgreSQL contract tests, and checked the existing smoke test. The original request is preserved in `prompts/phase-2-request.txt`.

For schema Green, Codex implemented Flyway V1, ran the existing tests, applied the migration through the local launcher and verified the development schema and volume. The original request is saved in `prompts/phase-2-green-request.txt`.

For Phase 3 Red, Codex wrote the JPA persistence tests and ran the backend suite. The Phase 3 brief is preserved in `prompts/phase-3-request.txt`.

For Phase 3 Green, Codex implemented the entities, enums and repositories, ran the committed tests, and documented the mapping and audit decisions. The original request is saved in `prompts/phase-3-green-request.txt`.

For the Neon configuration, Codex separated database profiles, added pre-connection checks and offline tests, verified Git secret exclusions, and documented manual connectivity verification and deployment.

For Phase 4 RED, Codex inspected the committed Neon configuration and persistence model, documented the proposed authentication contract, and added PostgreSQL Testcontainers API/security and administrator-bootstrap tests. No authentication implementation was added. The backend baseline command `.\mvnw.cmd test` passed all 42 existing tests. The focused command `.\mvnw.cmd -Dtest=AuthenticationApiRedTest,AdminBootstrapRedTest test` ran 41 tests: 2 passed, 39 failed, 0 errors and 0 skipped. The full `.\mvnw.cmd test` run executed 83 tests: 44 passed, 39 failed, 0 errors and 0 skipped; all original 42 still passed. Failures are early contract REDs: Spring Security's current default rejects public auth requests and every bearer token with 401 (the default response body is empty), and no administrator bootstrap creates an account or rejects incomplete enabled configuration. Thus login, registration validation, JWT claim validation and role-specific 403 behavior were not reached or demonstrated. The supplied Phase 4 request is preserved in `prompts/phase-4-red-request.txt`; this is a request copy, not a complete conversation export. The complete AI conversation history remains outstanding.

For Phase 4 Green, Codex reviewed and completed the existing authentication draft, corrected Unicode password counting, added missing-account BCrypt work, hardened token validation and handled concurrent bootstrap inserts. The draft already supplied numeric subjects for valid tokens and the required bootstrap name. The additional tests cover malformed JSON, unsupported roles, supplementary characters and the administrator password byte limit. The focused suite passed 52 cases. Full Maven verification passed 94 cases with zero failures, errors or skips, including the original 42. The original request is in `prompts/phase-4-green-request.txt`.

For Phase 5 RED, Codex wrote and ran the event API tests using MockMvc, signed JWTs and disposable PostgreSQL. All 94 prior cases and six new authorization cases passed. The remaining 54 event cases failed at missing routes. The supplied brief is preserved in `prompts/phase-5-red-request.txt`.

For Phase 5 GREEN, Codex implemented the six event endpoints, validation, database filters and transactional locking. Codex isolated the authentication probes in their test context and ran both suites. All 60 event cases passed. Maven clean verify passed 154 tests including all 94 previous cases, with zero failures, errors or skips. The original request is in `prompts/phase-5-green-request.txt`.

For Phase 6 RED, Codex inspected the event locking and authentication probes, wrote the booking integration tests, documented the proposed API and ran both Maven suites. Three JWT rejection cases passed and 34 cases failed at absent booking routes. The full run passed all 154 previous tests, with 157 passes and 34 failures overall, zero errors and zero skips. Booking rules, races and rollback remain unverified. The original request is in `prompts/phase-6-red-request.txt`.

For Phase 6 GREEN, Codex implemented the three booking endpoints, event-first locking, ownership checks, price capture and inventory updates. Codex isolated the new controller in the authentication probe context and ran the unchanged booking suite. All 37 focused cases passed. Maven clean verify passed all 191 cases with zero failures, errors or skips. The approval request is in `prompts/phase-6-green-request.txt`.

For Phase 7, Codex inspected the backend contracts, configured local development authentication, wrote the frontend tests and implemented the React UI and API client. The original smoke test passed and 16 new tests failed against the shell. After implementation, a redirect race surfaced in the login test. Fixing it brought the suite to 17 passes. Three additional regression cases cover duplicate submission, registration conflict and large decimal totals. Codex ran the build and backend verification, used temporary Playwright tooling for local Chrome checks, captured screenshots and updated this guide. The original [Phase 7 request](prompts/phase-7-request.txt) is a partial record.

For Phase 8, Codex reviewed the assessment requirements, checked Git history, inspected security and credential handling, tested a fresh clone, preserved test reports and prepared the requirements matrix. Codex also located local session records and prepared private review copies of visible messages and attachments.

For Phase 10, Codex checked the hosting settings, prepared the backend Docker image definition and Vercel routing, and wrote the deployment guide. Codex ran the regression suites, inspected the build inputs and executable JAR, and verified the image on ports 10000 and 8080 with disposable PostgreSQL. The smoke test used the development profile on an isolated network. Hosted production startup remains untested.

For the registration and production readiness changes, Codex added automatic login and the ticket favicon, wrote the opt-in Python demo tool and tests, aligned category links, improved connection feedback and fixed a logout race. Codex ran regression suites, scanned dependencies, exercised customer and admin journeys in isolated Chrome sessions and reviewed the public deployment. ChatGPT and Codex are credited in the assisted commits. The author still needs to review the submission records and complete the reflection.

### Personal reflection

Reserved for the project author.
