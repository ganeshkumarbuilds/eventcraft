# Project instructions

EventCraft is a modular monolithic event ticket booking project for the Incubyte Software Craftsperson Apprenticeship assessment. Work only on the phase the author explicitly requests. Inspect the workspace and Git status before changing files. Stop at the agreed phase boundary.

## Stack and design

- Target Java 21. Use stable Spring Boot 3.5.x, Maven Wrapper, MVC, Security, JWT, Data JPA, Hibernate, Jakarta Validation, PostgreSQL 17, Flyway and OpenAPI. Verify version compatibility before upgrades.
- Use React, Vite, JavaScript, Tailwind CSS, React Router, Axios and Lucide React. Use Vitest and React Testing Library for component behavior.
- Use Docker Compose for local infrastructure and Git/GitHub for version control. GitHub Actions belongs to a future authorized phase.
- Keep new business capabilities in cohesive feature packages under com.eventcraft. Separate HTTP handling, use cases and persistence where responsibilities differ. Define API DTOs and validate input at the boundary. Keep persistence entities internal.
- Prefer constructor injection, descriptive names, explicit dependencies and small methods. Reuse existing behavior. Add abstractions when they solve a present problem. Write original implementation code. Do not copy implementations from other repositories or previous projects.

## Test-driven development

1. Agree on one observable behavior and write the smallest meaningful test for it. Execute it and inspect the failure. Resolve infrastructure failures before recording Red.
2. Pause at Red for author review and a genuine commit opportunity. Make the minimum correct change and run the focused test and relevant suite.
3. Pause at Green. Refactor with the tests passing, rerun them and pause for review. Preserve actual output and honest checkpoints. Never reconstruct timestamps, Git history, coverage or test results.

Use JUnit 5 and Mockito for isolated logic, MockMvc for request validation and authorization, and real PostgreSQL Testcontainers for database semantics. Keep tests independent of local credentials and developer data. Test failure paths, ownership checks and concurrent updates when those features enter scope. Use JaCoCo to inspect coverage. Do not disable security or skip failing tests to obtain a passing build.

## Security and persistence

- Keep credentials, signing keys and local environment files outside Git and logs. Never print resolved Compose configuration or environment values. Preserve the existing loopback database binding and named volume.
- Enforce access control on the server. When authentication enters scope, validate JWTs and enforce roles and booking ownership. Treat client checks as user-interface behavior. Do not enable blanket anonymous access.
- Apply versioned Flyway SQL migrations in backend/src/main/resources/db/migration when a domain change is authorized. Leave applied migrations intact and add a new migration for corrections. Keep Hibernate schema validation enabled and Flyway clean disabled. Never reset the development database to make tests pass.
- Future booking and cancellation changes must be atomic. Test seat limits under concurrency, price preservation, event start time, cancellation ownership, duplicate cancellations and restoration of seats.

## Commands

Use the default `dev` profile with the local launcher and Docker PostgreSQL on loopback port 5433. Run backend tests through the wrapper. Surefire selects `test` and excludes persistent database credentials. Every database integration test must provide a disposable PostgreSQL Testcontainer with `@ServiceConnection` for JDBC and Flyway.

Use `prod` only for the direct Neon JDBC endpoint. Inject `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME` and `SPRING_DATASOURCE_PASSWORD` through deployment secrets or the README's local Docker env-file command. Preserve TLS and JDBC channel binding. Never print or commit either private env file. Use only placeholders in the tracked examples. Obtain explicit approval before a production connection, profile startup or migration. Production startup runs Flyway before Hibernate validates the schema.

From the root, use `docker compose up -d postgres`, `docker compose ps` and `powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\backend\start-local.ps1` for local backend development. In backend, run `.\mvnw.cmd compile`, `.\mvnw.cmd test` and `.\mvnw.cmd clean verify`. Docker is required for integration tests.

In frontend, use `npm.cmd ci` for a clean install, `npm.cmd run dev` for development, `npm.cmd test` for component tests and `npm.cmd run build` for the production bundle.

## Git and AI records

Obtain explicit approval before creating commits, rewriting history or pushing. Keep each change reviewable. Every AI-assisted commit must accurately describe the assistance in its body and include the applicable co-author trailers, including `Co-authored-by: Codex <AI@users.noreply.github.com>` for Codex and any other actual AI collaborators.

Preserve complete original conversation exports or verbatim copies in prompts/. Apply only permitted redactions for sensitive information. Identify partial source material accurately and never synthesize missing turns. Keep the author's personal reflections in their own words and record only screenshots and test evidence actually obtained.
