<p align="center"><img src="frontend/public/favicon.svg" width="68" alt="EventCraft ticket"></p>

<h1 align="center">EventCraft</h1>
<p align="center"><strong>Discover. Book. Experience.</strong></p>
<p align="center">Find an event, reserve tickets and manage bookings as seat availability changes.</p>

<p align="center">
  <a href="backend/pom.xml"><img alt="Java 21" src="https://img.shields.io/badge/Java-21-6334DD?style=flat-square"></a>
  <a href="backend/pom.xml"><img alt="Spring Boot 3.5.16" src="https://img.shields.io/badge/Spring_Boot-3.5.16-367443?style=flat-square"></a>
  <a href="frontend/package.json"><img alt="React 19" src="https://img.shields.io/badge/React-19-16617A?style=flat-square"></a>
  <a href="docker-compose.yml"><img alt="Local PostgreSQL 17" src="https://img.shields.io/badge/PostgreSQL-17-335F88?style=flat-square"></a>
</p>
<p align="center">
  <a href="#testing-and-quality"><img alt="230 passes across separate runs" src="https://img.shields.io/badge/Separate_runs-230_passed-13745B?style=flat-square"></a>
  <a href="test-reports/readiness/jacoco.csv"><img alt="Backend lines 93.2 percent" src="https://img.shields.io/badge/Lines-93.2%25-6334DD?style=flat-square"></a>
  <a href="test-reports/readiness/jacoco.csv"><img alt="Backend branches 71.8 percent" src="https://img.shields.io/badge/Branches-71.8%25-6334DD?style=flat-square"></a>
</p>

<p align="center"><strong><a href="https://eventcraft-mu.vercel.app">Open the live application ↗</a></strong> &nbsp; · &nbsp; <a href="https://eventcraft-backend-n0hq.onrender.com">API host</a> &nbsp; · &nbsp; <a href="docs/production-verification.md">Live verification</a></p>

[Tour](#application-tour) · [Architecture](#architecture) · [API](#rest-api) · [Run locally](#local-installation) · [Tests](#testing-and-quality) · [Deployment](#production-deployment) · [My AI Usage](#my-ai-usage)

![EventCraft landing page with the event catalogue shortcuts](screenshots/production/landing.png)

## Overview

Two customers can see the same last seat. EventCraft checks availability again when the customer confirms, saves the agreed total and restores the seats exactly once on cancellation. Administrators can change future listings without erasing booking history.

Built with AI assistance for the **Incubyte Software Craftsperson Apprenticeship** Event Ticket Booking System assessment. The live catalogue is fictional. No money changes hands.

## Features

| Audience | What EventCraft supports |
| --- | --- |
| Customers | Register with automatic sign-in, filter upcoming events by name, venue, category, date and price, choose a ticket quantity, review the total and cancel eligible bookings from My bookings. |
| Administrators | Create and edit listings, increase inventory, review sold-out events and delete unreferenced listings. |
| Security | BCrypt password hashing, signed expiring JWTs, exact CORS origins, server-side roles and owner-only cancellation. |
| Engineering | Test-first changes, PostgreSQL row locks, transactional inventory, database constraints and versioned migrations. |

## Application tour

| Register · production | Sign in · production |
| --- | --- |
| ![Registration with password confirmation](screenshots/production/registration.png) | ![Customer login](screenshots/production/login.png) |
| **Discover events · local** | **Choose tickets · local** |
| ![Upcoming listings and availability](screenshots/events.png) | ![Ticket quantity and estimated total](screenshots/booking.png) |
| **My bookings · local** | **Administrator dashboard · local** |
| ![Confirmed booking and cancellation control](screenshots/bookings.png) | ![Administrator inventory controls](screenshots/admin.png) |

<details>
<summary>Mobile experience · production and local</summary>

<p align="center">
  <img src="screenshots/production/mobile.png" alt="Production mobile navigation and categories" width="200">
  <img src="screenshots/mobile-events.png" alt="Local mobile event discovery" width="200">
</p>

[Full production mobile catalogue](screenshots/production/mobile-events-live.png)

</details>

[Live catalogue](screenshots/production/events-live.png) · [Live cancellation](screenshots/production/cancelled-booking-live.png) · [Local event creation](screenshots/create-event.png)

## Architecture

One Spring Boot application on Render contains the authentication, user, event and booking modules. Vercel serves the React SPA.

```mermaid
flowchart TD
    UI["React SPA · Vercel"] -->|HTTPS REST /api| Security
    subgraph Render["Render · Spring Boot modular monolith"]
        Security["Spring Security · JWT and roles"] --> Controllers["MVC controllers · DTO validation"]
        Controllers --> Services["Services · business rules and transactions"]
        Services --> Repositories["Spring Data JPA · Hibernate"]
        Flyway["Flyway · startup migrations"]
    end
    Repositories -->|JDBC over TLS| DB[("Neon PostgreSQL")]
    Flyway --> DB
```

### Technology stack

| Layer | Implementation |
| --- | --- |
| Frontend | React 19.3.1, React Router 7.18.7, Vite 8.4.2, Tailwind CSS 4.3.5, Axios and Lucide |
| Backend | Java 21, Spring Boot 3.5.16, MVC, Jakarta Validation, Spring Data JPA and Maven Wrapper |
| Database | PostgreSQL 17 locally and in tests, Neon in production, Flyway and Hibernate schema validation |
| Security | Spring Security, OAuth2 resource server JWT verification, HS256 and BCrypt |
| Testing | JUnit Jupiter, Mockito, MockMvc, Testcontainers, JaCoCo, Vitest 5.1.2, React Testing Library and Python unittest |
| Deployment | Docker, Render and Vercel |

[Backend dependencies](backend/pom.xml) · [Frontend dependencies](frontend/package.json) · [Docker image](backend/Dockerfile)

### Engineering decisions

- **Two buyers, one seat.** [BookingService](backend/src/main/java/com/eventcraft/booking/BookingService.java) locks the event before checking inventory. A competing request sees the committed balance. A failed booking rolls back the seat change.
- **Two cancellation attempts.** The service locks the event and then the booking, checks ownership, status and start time, and restores inventory in the same transaction. This ordering prevents double restoration.
- **A price changes after booking.** The server multiplies the persisted price by the quantity using `BigDecimal`. History reads the stored total. The UI estimates in integer paise.
- **SOLID in practice.** Controllers validate DTOs, services own business decisions and repositories isolate queries. Constructor injection keeps dependencies explicit. A [central exception handler](backend/src/main/java/com/eventcraft/auth/ApiExceptionHandler.java) returns safe problem responses.

## Database design

```mermaid
erDiagram
    users ||--o{ bookings : makes
    events ||--o{ bookings : receives
    users {
        bigint id PK
        text name
        text email UK
        text password_hash
        text role
        timestamptz created_at
        timestamptz updated_at
    }
    events {
        bigint id PK
        text event_code UK
        text name
        text venue
        text category
        timestamptz date_time
        numeric ticket_price
        integer seats_available
        timestamptz created_at
        timestamptz updated_at
    }
    bookings {
        bigint id PK
        bigint user_id FK
        bigint event_id FK
        integer tickets
        numeric total_price
        timestamptz booked_at
        text status
    }
```

Emails are lowercase and event codes uppercase. Both are trimmed and unique. PostgreSQL enforces positive ticket counts, nonnegative seats and monetary amounts, and restricted deletion of referenced users and events. Prices use `numeric(19,2)`. Cancellation changes the status from `CONFIRMED` to `CANCELLED`.

[Core schema and indexes](docs/core-schema.md) · [Flyway V1](backend/src/main/resources/db/migration/V1__create_core_schema.sql)

## REST API

Base path **`/api`**. Signed-in routes accept USER and ADMIN bearer tokens. Booking history and cancellation are scoped to the authenticated owner, including administrators.

| Method | Path | Access | Operation |
| --- | --- | --- | --- |
| POST | `/auth/register` | Public | Create a USER account |
| POST | `/auth/login` | Public | Issue an expiring JWT |
| GET | `/events` | Signed in | List upcoming events, including sold-out listings |
| GET | `/events/search` | Signed in | Combine text, category, date and price filters |
| POST | `/events` | ADMIN | Create a listing |
| PUT | `/events/{id}` | ADMIN | Edit metadata while retaining seat inventory |
| DELETE | `/events/{id}` | ADMIN | Remove an unreferenced event |
| POST | `/events/{id}/add-seats` | ADMIN | Increase availability |
| POST | `/events/{id}/book` | Signed in | Reserve a positive whole number of tickets |
| GET | `/bookings/me` | Owner | Retrieve personal booking history |
| POST | `/bookings/{id}/cancel` | Owner | Cancel once before the event begins |

[Request examples, response formats and error contracts](docs/api.md)

## Local installation

Use Windows PowerShell, Git, JDK 21, Node.js 24 with npm and Docker Desktop running Linux containers with Compose. Reserve ports 5433, 8080 and 5173. The wrapper supplies Maven.

**1. Clone and configure**

```powershell
git clone https://github.com/ganeshkumarbuilds/eventcraft.git
Set-Location eventcraft
Copy-Item .env.example .env
```

Edit the ignored `.env` privately. Set the local database name, user and password. Replace the signing-key placeholder using the [local key instructions](docs/setup.md#local-signing-key). Keep the frontend origin at `http://localhost:5173`. Never put secrets into Vite variables.

**2. Start PostgreSQL and the API** from the repository root. Wait for PostgreSQL to be healthy before launching Spring Boot.

```powershell
docker compose up -d postgres
docker compose ps
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\backend\start-local.ps1
```

**3. Start React** in a second terminal at the repository root.

```powershell
Set-Location frontend
npm.cmd ci
npm.cmd run dev
```

Open [localhost:5173](http://localhost:5173). Vite proxies `/api` to port 8080. A new local database starts empty. For [administrator provisioning](docs/api.md#administrator-provisioning), use a distinct email and private bootstrap values for one startup. Disable bootstrap, remove the temporary fields and restart before creating a future event. Register a separate customer to book it.

[Detailed setup, profiles and shutdown](docs/setup.md) · [Frontend behavior](docs/setup.md#frontend-guide)

## Testing and quality

**230 passes across separate runs.** The Python total includes the three catalogue tests.

| Suite | Passed | Evidence |
| --- | ---: | --- |
| Backend | 191 | [Surefire summaries](test-reports/readiness/surefire.txt) · PostgreSQL Testcontainers |
| Frontend | 26 | [Vitest report](test-reports/readiness/vitest.json) · simulated HTTP |
| Python | 13 | [Offline run](test-reports/readiness/python.txt) · 3 catalogue and 10 verifier tests |

[JaCoCo](test-reports/readiness/jacoco.csv) measured **467/501 lines (93.2%)** and **148/206 branches (71.8%)** in the backend. All three suites reported zero failures and skips. These measurements describe the recorded runs. They do not measure live service availability.

Run each command from the indicated directory. Docker is required for the backend. Python 3.11+ is needed only for the scripts.

| Directory | Command |
| --- | --- |
| `backend` | `.\mvnw.cmd -B -ntp clean verify` |
| `frontend` | `npm.cmd test` followed by `npm.cmd run build` |
| Repository root | `python -B -m unittest discover -s scripts -v` |

**TDD trail** · [Booking RED](https://github.com/ganeshkumarbuilds/eventcraft/commit/6af2a8d0138b3176023f5c04987103936480cd75) → [GREEN](https://github.com/ganeshkumarbuilds/eventcraft/commit/a96a59d9ce4debfeb6a76f8920e7f1294853331f) · [Logout RED](https://github.com/ganeshkumarbuilds/eventcraft/commit/02d25aee6b082e2001bd72c21cae13c0dcc3d9ae) → [GREEN](https://github.com/ganeshkumarbuilds/eventcraft/commit/e60a2307d32b7a7d4e76cca0247b2b92821e0a94). [Later verifier hardening](https://github.com/ganeshkumarbuilds/eventcraft/commit/591a2f3669275986e7d8dba10d58298023ec40f5) separated temporary event lifecycles. The [traceability matrix](docs/requirements-traceability.md) distinguishes test-first changes from later hardening. The history does not establish a separate refactor commit for every cycle.

[Regression evidence](test-reports/README.md) · [Development history](docs/development-history.md)

## Production deployment

Vercel serves the frontend. Render runs the [Java 21 container](backend/Dockerfile) as a non-root user. The production profile connects directly to Neon over TLS. Flyway applies pending migrations before Hibernate validates the schema.

The [recorded customer journey](docs/production-verification.md) found **16 fictional listings**. A synthetic customer registered, signed in automatically, booked two DEMO-HYD tickets for **₹1,500**, refreshed My bookings and cancelled. Availability returned to **120 seats**.

[Deployment guide](docs/deployment.md) · [Operator-only catalogue provisioning](docs/setup.md#fictional-demonstration-catalogue)

## Known limitations

- Render’s free instance can take a minute to wake. Retry a failed read. Check My bookings before resubmitting an uncertain booking or cancellation.
- No payments or seat map. Event discovery and personal history currently return unpaginated lists.
- Tab-scoped session storage survives refresh and is readable by same-origin JavaScript. Token expiry requires another login.
- Live administrator writes, cross-account denial, duplicate cancellation and full filter checks remain [pending](docs/production-verification.md#remaining-credential-gated-verification). The [dependency report](test-reports/readiness/README.md) also lists unresolved Java advisory matches.

## My AI Usage

- **ChatGPT** is credited on development, testing and deployment work. The author should confirm the planning and review contributions against the original conversations.
- **Codex** helped plan the schema, implement the API and React journeys, write regression tests, debug registration and logout, prepare Docker packaging, verify workflows and organize this documentation.
- **GitHub Copilot** is credited on the [live verification record](https://github.com/ganeshkumarbuilds/eventcraft/commit/32751a6982b35c2ceed98b1cef7028e0465f0985) and [verification-script hardening](https://github.com/ganeshkumarbuilds/eventcraft/commit/76af99ebe6f750bc6b2e12cce3a91ec2be1bf2fd). Those shared credits do not identify which lines each tool produced.

[Phase-by-phase assistance](docs/development-history.md#assistance-by-phase) · [Saved requests](prompts/). Complete reviewed conversation histories remain outstanding.

### Personal reflection

*For Ganesh to complete in his own words before submission.*

## Author

[Ganesh Kumar Chavala](https://github.com/ganeshkumarbuilds)
