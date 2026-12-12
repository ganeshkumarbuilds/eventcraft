# EventCraft

EventCraft is an event ticket booking project for the Incubyte Software Craftsperson Apprenticeship assessment. Its objectives are to develop a maintainable application, demonstrate genuine test-driven development, and keep an auditable history of AI assistance.

## Current status

Phase 1 provides a Spring Boot application, a PostgreSQL integration smoke test, and a React shell displaying the project name. Ticketing workflows are scheduled for later phases.

Phase 2 has reached the database schema Green checkpoint. Flyway V1 creates users, events and bookings. All 24 PostgreSQL contract tests and the application smoke test passed in both the focused run and the full Maven verification. See the [core schema](docs/core-schema.md).

Phase 3 has reached persistence Green. The user, event and booking packages contain JPA entities and Spring Data repositories mapped to Flyway V1. They support canonical email and event-code lookups and retrieval of bookings for one user. All eight focused persistence cases passed against disposable PostgreSQL, and the full backend build passed all 33 tests. Authentication and booking workflows belong to future phases.

## Technology

The Java 21 backend uses Maven, Spring MVC, Spring Security with OAuth2 resource server and JWT libraries, Spring Data JPA, Hibernate, Jakarta Validation, Flyway, PostgreSQL and springdoc OpenAPI. JUnit Jupiter, Mockito, MockMvc, Testcontainers and JaCoCo support backend testing.

The JavaScript frontend uses React, Vite and Tailwind CSS. React Router, Axios and Lucide React are available for later features. Vitest runs component tests with jsdom and React Testing Library.

## Local setup on Windows

Install a JDK (21 or 25), Node.js 24 LTS with npm, Git, PowerShell and Docker Desktop with Compose and Linux containers enabled. The backend includes the Maven Wrapper. Run the following from the repository root in PowerShell.

1. On a fresh checkout, run `Copy-Item .env.example .env` if `.env` does not exist. Configure `POSTGRES_DB`, `POSTGRES_USER` and `POSTGRES_PASSWORD` in the local file. Choose a private password. For an existing volume, use its initialized database, role and password. Changing Compose variables does not rotate an existing PostgreSQL role's password.
2. Start PostgreSQL and check its health.

   ```powershell
   docker compose up -d postgres
   docker compose ps
   ```

3. Start the backend.

   ```powershell
   powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\backend\start-local.ps1
   ```

   The launcher asks Compose to resolve the root environment file, reads the PostgreSQL service settings in memory, and passes them to Maven through the process environment. It restores the prior environment when it exits. Keep resolved Compose output private. Spring connects to the loopback port 5433. Flyway owns the schema history and Hibernate validates mappings. The HTTP server defaults to port 8080 with Spring Security enabled.

4. Start the frontend in a second terminal.

   ```powershell
   cd frontend
   npm.cmd ci
   npm.cmd run dev
   ```

   Open the local URL printed by Vite. Stop either development process with Ctrl+C. Use `docker compose stop postgres` to stop the database while retaining its volume.

## Build and test

Maven Surefire selects the `test` profile and excludes inherited datasource and Flyway connection variables from its test JVM. Each database test suite supplies JDBC and Flyway connection details from its own PostgreSQL Testcontainer. The default `dev` profile supplies the loopback URL only for development. The development launcher explicitly selects `dev` and checks for conflicting connection variables.

From the repository root, use the wrapper in the backend directory.

```powershell
cd backend
.\mvnw.cmd compile
.\mvnw.cmd test
.\mvnw.cmd clean verify
```

The integration test starts a disposable PostgreSQL 17 container on a dynamically assigned port. Docker must be available. Spring Boot obtains test connection details from the container, so the suite can run without the root environment file or the development database. A successful verify produces a JAR in `backend/target/`, Surefire output in `target/surefire-reports/` and a JaCoCo report in `target/site/jacoco/` relative to the backend.

From a second terminal at the repository root, run the frontend checks.

```powershell
cd frontend
npm.cmd ci
npm.cmd test
npm.cmd run build
```

Vite writes production assets to `frontend/dist/`.

## Production PostgreSQL on Neon

The `prod` profile requires `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME` and `SPRING_DATASOURCE_PASSWORD`. Startup checks all three before creating its Hikari pool. Each application instance can use up to four direct connections, with zero minimum idle, a one-minute idle timeout and a 30-second acquisition timeout. Budget four connections per replica when sizing a deployment.

### Prepare local credentials

1. In the Neon console, choose **Connect**, select the intended branch, database and role, and turn **Connection pooling** off. Select the JDBC format. [Neon connection instructions](https://neon.com/docs/connect/connect-from-any-app)
2. From the repository root, create the file only if it is missing.

   ```powershell
   if (!(Test-Path -LiteralPath .env.production)) { Copy-Item .env.production.example .env.production }
   git check-ignore -v .env.production
   ```

3. Edit the three values privately. Use the direct host and database in the JDBC URL. Put the role and password in their separate variables. Preserve the TLS mode supplied by Neon and use the JDBC spelling `channelBinding=require`. The generic PostgreSQL URI uses `channel_binding`; pgJDBC uses camel case. The profile accepts `sslmode=require`, `verify-ca`, or `verify-full`. Keep any additional required JDBC options. [pgJDBC connection properties](https://jdbc.postgresql.org/documentation/use/)
4. Use one literal, unquoted `NAME=value` per line for Docker's `--env-file`. Limit access to the file and the Docker daemon to trusted users. Keep the file out of images, build contexts, support bundles and shared logs. Spring Boot does not read this file automatically.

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

For a hosted deployment, inject the same three variables from the platform secret store, select `SPRING_PROFILES_ACTIVE=prod`, and run the packaged JAR on Java 21. Supply a role with the privileges needed for the approved Flyway migrations. Use the application's primary datasource for Flyway.

## Phase 4 Authentication API (proposed; RED only)

The following is the target contract for the authentication phase. Authentication, authorization and administrator provisioning are not implemented yet.

### Registration

`POST /api/auth/register` is public and accepts `name`, `email` and `password`. Trim the name and email, normalize email to lowercase, and validate the email format. Passwords must be 12–128 characters; do not trim passwords. Ignore or reject caller-supplied role and password-hash fields, and always assign `USER`.

Return `201 Created` with only `id`, `name`, `email` and `role`. Return `400 Bad Request` for invalid input and `409 Conflict` for duplicate email, including case variants. Use a consistent RFC 9457 `ProblemDetail` response and never include persistence details or password material.

### Login and access tokens

`POST /api/auth/login` is public and accepts `email` and `password`. Normalize email as for registration and use BCrypt to verify credentials. Return `200 OK` with `accessToken`, `tokenType: "Bearer"`, `expiresIn` (seconds) and the same safe user representation. Return the same generic `401 Unauthorized` problem for unknown email and wrong password.

The proposed token uses Spring Security's JWT support with HS256, a Base64-encoded external key of at least 256 bits, a configured issuer and audience, the stable user ID as `sub`, and only necessary claims (`role`, `iat`, `exp`). The proposed lifetime is 60 minutes. Validate signature, issuer, audience and expiration; accept only HS256. Store signing material in deployment secrets, never source control. The tests use a distinct synthetic key supplied only to the test profile.

### Authorization and errors

Only registration and login are public. Require authentication for `GET /api/events`, `GET /api/events/search`, `POST /api/events/{id}/book`, `GET /api/bookings/me` and `POST /api/bookings/{id}/cancel`. Require `ADMIN` for `POST /api/events`, `PUT /api/events/{id}`, `DELETE /api/events/{id}` and `POST /api/events/{id}/add-seats`. Return a consistent problem response for `401` and `403`. Booking ownership remains a service-layer responsibility when booking workflows are implemented.

Authentication is stateless and uses `Authorization: Bearer`. There is currently no Actuator dependency or health endpoint. Keep API documentation limited to development/test or explicitly restricted in production. Configure CORS for exact frontend origins; allow only valid preflight requests for those origins, methods and headers. Do not use wildcard origins with credentials or blanket anonymous access.

### Administrator provisioning proposal

Use an opt-in startup bootstrap, disabled by default. When explicitly enabled, require `EVENTCRAFT_ADMIN_BOOTSTRAP_EMAIL` and `EVENTCRAFT_ADMIN_BOOTSTRAP_PASSWORD` from a secret manager or private local environment. Fail startup if configuration is incomplete. Create an administrator only if the email is absent, store a BCrypt hash, and never log the supplied password or hash. If the email already belongs to a `USER`, leave that account unchanged; do not elevate it. After initial provisioning, disable the bootstrap and remove its secret. This narrow bootstrap has a one-time operational secret-handling cost but avoids a public role-escalation API or hardcoded credentials.

Keep credential verification behind authentication services and a narrowly scoped persistence projection; do not add a public password-hash accessor to `User`. Use request/response DTOs and focused `ProblemDetail` exception handling. Test-only probe routes exercise authorization on the approved API paths without implementing event or booking business behavior.

## My AI Usage

Codex assisted with workspace inspection, dependency selection, backend and frontend initialization, smoke tests, verification commands and documentation. The original Phase 1 request is preserved in `prompts/phase-1-request.txt`. Save the original session export in `prompts/` when available.

Personal reflections are reserved for the project author.

For Phase 2 Red, Codex drafted the schema proposal, wrote and ran the PostgreSQL contract tests, and checked the existing smoke test. The original request is preserved in `prompts/phase-2-request.txt`.

For schema Green, Codex implemented Flyway V1, ran the existing tests, applied the migration through the local launcher and verified the development schema and volume. The original request is saved in `prompts/phase-2-green-request.txt`. A full conversation export remains outstanding.

For Phase 3 Red, Codex wrote the JPA persistence tests and ran the backend suite. The Phase 3 brief is preserved in `prompts/phase-3-request.txt`.

For Phase 3 Green, Codex implemented the entities, enums and repositories, ran the committed tests, and documented the mapping and audit decisions. The original request is saved in `prompts/phase-3-green-request.txt`.

For the Neon configuration, Codex separated database profiles, added pre-connection checks and offline tests, verified Git secret exclusions, and documented manual connectivity verification and deployment.

For Phase 4 RED, Codex inspected the committed Neon configuration and persistence model, documented the proposed authentication contract, and added PostgreSQL Testcontainers API/security and administrator-bootstrap tests. No authentication implementation was added. The backend baseline command `.\mvnw.cmd test` passed all 42 existing tests. The focused command `.\mvnw.cmd -Dtest=AuthenticationApiRedTest,AdminBootstrapRedTest test` ran 41 tests: 2 passed, 39 failed, 0 errors and 0 skipped. The full `.\mvnw.cmd test` run executed 83 tests: 44 passed, 39 failed, 0 errors and 0 skipped; all original 42 still passed. Failures are early contract REDs: Spring Security's current default rejects public auth requests and every bearer token with 401 (the default response body is empty), and no administrator bootstrap creates an account or rejects incomplete enabled configuration. Thus login, registration validation, JWT claim validation and role-specific 403 behavior were not reached or demonstrated. The supplied Phase 4 request is preserved in `prompts/phase-4-red-request.txt`; this is a request copy, not a complete conversation export. The complete AI conversation history remains outstanding.
