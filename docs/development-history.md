# EventCraft development history

[Project overview](../README.md) · [Current results](../README.md#testing-and-quality) · [API contracts](api.md) · [Setup guide](setup.md)

These notes preserve the earlier checkpoints. Counts and open items describe each phase at the time of the work. See the [current AI disclosure and reflection](../README.md#my-ai-usage).

## Earlier clean-clone check

A clean clone of application commit `8fcdd34` passed **191 backend tests** and **20 frontend tests**. The Vite production build succeeded. JaCoCo measured **93.2% backend line coverage**. [Reproduce these results](../test-reports/README.md) without a root environment file, production credentials or a persistent development database. Docker is required for the PostgreSQL tests. The [local browser walkthrough](#phase-7-verification) records a separate integration run.

## Development milestones

Phase 1 established a Spring Boot application, a PostgreSQL integration smoke test and a React shell.

Phase 2 has reached the database schema Green checkpoint. Flyway V1 creates users, events and bookings. All 24 PostgreSQL contract tests and the application smoke test passed in both the focused run and the full Maven verification. See the [core schema](core-schema.md).

Phase 3 has reached persistence Green. The user, event and booking packages contain JPA entities and Spring Data repositories mapped to Flyway V1. They support canonical email and event-code lookups and retrieval of bookings for one user. All eight focused persistence cases passed against disposable PostgreSQL, and the full backend build passed all 33 tests.

Phase 4 has reached authentication Green. Registration creates an ordinary user. Login issues a signed, short-lived JWT. Stateless security protects the approved user and administrator routes. Passwords are BCrypt-hashed, API errors use safe problem responses, CORS is restricted to configured exact origins, and administrator bootstrap is opt-in. The phase adds no event or booking business operations and does not change Flyway V1.

Phase 5 implements authenticated upcoming event discovery and search, plus administrator creation, metadata updates, deletion and seat additions.

Phase 6 implements ticket booking, personal history and owner-only cancellation. Inventory updates and booking changes commit together.

## Technology

The Java 21 backend uses Maven, Spring MVC, Spring Security with OAuth2 resource server and JWT libraries, Spring Data JPA, Hibernate, Jakarta Validation, Flyway, PostgreSQL and springdoc OpenAPI. JUnit Jupiter, Mockito, MockMvc, Testcontainers and JaCoCo support backend testing.

The JavaScript frontend uses React, Vite, Tailwind CSS v4, React Router, Axios and Lucide React. Vitest runs component tests with jsdom and React Testing Library.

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
| [Registration](../screenshots/registration.png) | [Desktop events](../screenshots/events.png) | [Admin dashboard](../screenshots/admin.png) |
| [Login](../screenshots/login.png) | [Mobile events](../screenshots/mobile-events.png) | [Event creation](../screenshots/create-event.png) |
| [Personal history](../screenshots/bookings.png) | [Booking dialog](../screenshots/booking.png) | [Landing page](../screenshots/landing.png) |

## My AI Usage

The project history credits Codex, ChatGPT and GitHub Copilot. The phase notes below describe documented Codex work. ChatGPT and GitHub Copilot are credited in assisted commit trailers where this assistant used them. The author still needs to verify specific contributions against the original conversations. Saved request files in **prompts/** are partial evidence. Complete histories require author review and inclusion before submission.

### Assistance by phase

Codex assisted with workspace inspection, dependency selection, backend and frontend initialization, smoke tests, verification commands and documentation. The original Phase 1 request is preserved in [phase-1-request.txt](../prompts/phase-1-request.txt).

For Phase 2 Red, Codex drafted the schema proposal, wrote and ran the PostgreSQL contract tests, and checked the existing smoke test. The original request is preserved in [phase-2-request.txt](../prompts/phase-2-request.txt).

For schema Green, Codex implemented Flyway V1, ran the existing tests, applied the migration through the local launcher and verified the development schema and volume. The original request is saved in [phase-2-green-request.txt](../prompts/phase-2-green-request.txt).

For Phase 3 Red, Codex wrote the JPA persistence tests and ran the backend suite. The Phase 3 brief is preserved in [phase-3-request.txt](../prompts/phase-3-request.txt).

For Phase 3 Green, Codex implemented the entities, enums and repositories, ran the committed tests, and documented the mapping and audit decisions. The original request is saved in [phase-3-green-request.txt](../prompts/phase-3-green-request.txt).

For the Neon configuration, Codex separated database profiles, added pre-connection checks and offline tests, verified Git secret exclusions, and documented manual connectivity verification and deployment.

For Phase 4 RED, Codex inspected the committed Neon configuration and persistence model, documented the proposed authentication contract, and added PostgreSQL Testcontainers API/security and administrator-bootstrap tests. No authentication implementation was added. The backend baseline command `.\mvnw.cmd test` passed all 42 existing tests. The focused command `.\mvnw.cmd -Dtest=AuthenticationApiRedTest,AdminBootstrapRedTest test` ran 41 tests: 2 passed, 39 failed, 0 errors and 0 skipped. The full `.\mvnw.cmd test` run executed 83 tests: 44 passed, 39 failed, 0 errors and 0 skipped; all original 42 still passed. Failures are early contract REDs: Spring Security's current default rejects public auth requests and every bearer token with 401 (the default response body is empty), and no administrator bootstrap creates an account or rejects incomplete enabled configuration. Thus login, registration validation, JWT claim validation and role-specific 403 behavior were not reached or demonstrated. The supplied Phase 4 request is preserved in [phase-4-red-request.txt](../prompts/phase-4-red-request.txt); this is a request copy, not a complete conversation export. The complete AI conversation history remains outstanding.

For Phase 4 Green, Codex reviewed and completed the existing authentication draft, corrected Unicode password counting, added missing-account BCrypt work, hardened token validation and handled concurrent bootstrap inserts. The draft already supplied numeric subjects for valid tokens and the required bootstrap name. The additional tests cover malformed JSON, unsupported roles, supplementary characters and the administrator password byte limit. The focused suite passed 52 cases. Full Maven verification passed 94 cases with zero failures, errors or skips, including the original 42. The original request is in [phase-4-green-request.txt](../prompts/phase-4-green-request.txt).

For Phase 5 RED, Codex wrote and ran the event API tests using MockMvc, signed JWTs and disposable PostgreSQL. All 94 prior cases and six new authorization cases passed. The remaining 54 event cases failed at missing routes. The supplied brief is preserved in [phase-5-red-request.txt](../prompts/phase-5-red-request.txt).

For Phase 5 GREEN, Codex implemented the six event endpoints, validation, database filters and transactional locking. Codex isolated the authentication probes in their test context and ran both suites. All 60 event cases passed. Maven clean verify passed 154 tests including all 94 previous cases, with zero failures, errors or skips. The original request is in [phase-5-green-request.txt](../prompts/phase-5-green-request.txt).

For Phase 6 RED, Codex inspected the event locking and authentication probes, wrote the booking integration tests, documented the proposed API and ran both Maven suites. Three JWT rejection cases passed and 34 cases failed at absent booking routes. The full run passed all 154 previous tests, with 157 passes and 34 failures overall, zero errors and zero skips. Booking rules, races and rollback remain unverified. The original request is in [phase-6-red-request.txt](../prompts/phase-6-red-request.txt).

For Phase 6 GREEN, Codex implemented the three booking endpoints, event-first locking, ownership checks, price capture and inventory updates. Codex isolated the new controller in the authentication probe context and ran the unchanged booking suite. All 37 focused cases passed. Maven clean verify passed all 191 cases with zero failures, errors or skips. The approval request is in [phase-6-green-request.txt](../prompts/phase-6-green-request.txt).

For Phase 7, Codex inspected the backend contracts, configured local development authentication, wrote the frontend tests and implemented the React UI and API client. The original smoke test passed and 16 new tests failed against the shell. After implementation, a redirect race surfaced in the login test. Fixing it brought the suite to 17 passes. Three additional regression cases cover duplicate submission, registration conflict and large decimal totals. Codex ran the build and backend verification, used temporary Playwright tooling for local Chrome checks, captured screenshots and updated this guide. The original [Phase 7 request](../prompts/phase-7-request.txt) is a partial record.

For Phase 8, Codex reviewed the assessment requirements, checked Git history, inspected security and credential handling, tested a fresh clone, preserved test reports and prepared the requirements matrix. Codex also located local session records and prepared private review copies of visible messages and attachments.

For Phase 10, Codex checked the hosting settings, prepared the backend Docker image definition and Vercel routing, and wrote the deployment guide. Codex ran the regression suites, inspected the build inputs and executable JAR, and verified the image on ports 10000 and 8080 with disposable PostgreSQL. The smoke test used the development profile on an isolated network. Hosted production startup was outside Phase 10. See the [later live checks](production-verification.md).

For the registration and production readiness changes, Codex added automatic login and the ticket favicon, wrote the opt-in Python demo tool and tests, aligned category links, improved connection feedback and fixed a logout race. Codex ran regression suites, scanned dependencies, exercised customer and admin journeys in isolated Chrome sessions and reviewed the public deployment. ChatGPT and Codex are credited in the assisted commits. The author still needs to review the submission records and complete the reflection.
