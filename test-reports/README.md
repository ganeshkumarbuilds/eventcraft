# Regression evidence

[Current production readiness results](readiness/README.md) supplement the preserved Phase 8 evidence.

## Phase 8 regression evidence

A fresh clone of public `origin/main` at `8fcdd344e34e7baf84767f06ad6b82d756abde7d` was tested on 13 December 2026. The clone had no private environment files or installed project dependencies. Local tool caches and Docker images were available. The audit changes affect documentation, reports and ignore rules only.

| Suite | Passed | Failed | Errors | Skipped |
| --- | ---: | ---: | ---: | ---: |
| [PostgreSQL schema](surefire/com.eventcraft.CoreSchemaTest.txt) | 24 | 0 | 0 | 0 |
| [Application startup](surefire/com.eventcraft.EventCraftApplicationTest.txt) | 1 | 0 | 0 | 0 |
| [JPA persistence](surefire/com.eventcraft.JpaPersistenceTest.txt) | 8 | 0 | 0 | 0 |
| [Administrator bootstrap](surefire/com.eventcraft.auth.AdminBootstrapRedTest.txt) | 4 | 0 | 0 | 0 |
| [Authentication](surefire/com.eventcraft.auth.AuthenticationApiRedTest.txt) | 48 | 0 | 0 | 0 |
| [Production configuration guards](surefire/com.eventcraft.config.ProductionDatabaseConfigurationTest.txt) | 9 | 0 | 0 | 0 |
| [Event management](surefire/com.eventcraft.event.EventApiRedTest.txt) | 60 | 0 | 0 | 0 |
| [Booking](surefire/com.eventcraft.booking.BookingApiRedTest.txt) | 37 | 0 | 0 | 0 |
| **Backend** | **191** | **0** | **0** | **0** |
| [Frontend Vitest](vitest.json) | 20 | 0 | 0 | 0 |

The eight Surefire summaries match the executed XML testcase counts. The original class names retain their TDD checkpoint names. The published summaries exclude system properties and logs. Vitest JSON contains the original test outcomes with two absolute file names replaced by repository-relative names. The React tests mock HTTP. See the [earlier Chrome journey](../docs/development-history.md#phase-7-verification) for live local integration evidence.

[JaCoCo CSV](jacoco.csv) records 467 of 501 lines (93.2%) and 148 of 206 branches (71.8%) across the backend. The booking package covers 76 of 77 lines (98.7%). Frontend coverage was not collected. The production build succeeded. The [npm audit result](npm-audit.json) lists zero known vulnerabilities at the time of the check. No lint script is defined.

## Reproduce on Windows

Use Docker Desktop with Linux containers, Node 24 and Java. The audited machine used JDK 25.0.4.1 targeting Java 21, Maven Wrapper 3.9.16, Node 24.19.0, npm 11.17.0 and Docker Engine 29.7.2. From a fresh repository root in PowerShell run the following commands. Stop if any command fails.

```powershell
docker compose --env-file .env.example config --quiet
cd backend
.\mvnw.cmd -B -ntp clean verify
cd ..\frontend
npm.cmd ci
npm.cmd test
npm.cmd test -- --reporter=default --reporter=json --outputFile.json=vitest.json
npm.cmd run build
npm.cmd audit --json | Out-File -Encoding utf8 audit.json
```

Maven reported BUILD SUCCESS. Both frontend runs passed the same 20 cases. Count each case once. Raw results are in `backend/target/surefire-reports`, `backend/target/site/jacoco` and the two local JSON files in `frontend`. Review raw reports for local paths and environment metadata before sharing. Compose validation checks configuration syntax. The test suite provisions disposable databases independently of the local development launcher.
