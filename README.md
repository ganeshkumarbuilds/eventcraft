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

## My AI Usage

Codex assisted with workspace inspection, dependency selection, backend and frontend initialization, smoke tests, verification commands and documentation. The original Phase 1 request is preserved in `prompts/phase-1-request.txt`. Save the original session export in `prompts/` when available.

Personal reflections are reserved for the project author.

For Phase 2 Red, Codex drafted the schema proposal, wrote and ran the PostgreSQL contract tests, and checked the existing smoke test. The original request is preserved in `prompts/phase-2-request.txt`.

For schema Green, Codex implemented Flyway V1, ran the existing tests, applied the migration through the local launcher and verified the development schema and volume. The original request is saved in `prompts/phase-2-green-request.txt`. A full conversation export remains outstanding.

For Phase 3 Red, Codex wrote the JPA persistence tests and ran the backend suite. The Phase 3 brief is preserved in `prompts/phase-3-request.txt`.

For Phase 3 Green, Codex implemented the entities, enums and repositories, ran the committed tests, and documented the mapping and audit decisions. The original request is saved in `prompts/phase-3-green-request.txt`.
