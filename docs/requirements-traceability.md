# EventCraft assessment traceability

Audit date 13 December 2026. Application revision `8fcdd34`. The scope comes from Incubyte’s *TDD Kata: Event Ticket Booking System* and its subsequent submission reminder. The reminder explicitly permits any language or framework, resolving the original backend shortlist. Java and Spring Boot are compatible with that clarification. Deployment is optional.

## Production readiness follow-up

The [verification matrix](production-verification.md) covers all eleven contracts and distinguishes isolated and live browser results. The [new reports](../test-reports/readiness/) record 191 backend, 26 frontend and 13 offline Python tests across separate runs. The [live screenshots](../screenshots/production/) cover public and synthetic customer pages. The Vercel and Render customer journey covered booking and cancellation. Live administrator and cross-account checks remain pending.

| Behavior | RED | GREEN |
| --- | --- | --- |
| Registration session and fallback | becc392 | 431ea3d |
| Explicit demo provisioning | f0aa80c | fba8aeb |
| Category shortcuts and slow requests | f4c6897 | 3656b60 |
| Explicit logout from protected routes | 02d25ae | e60a230 |

## Product evidence

All eleven endpoint contracts are implemented. Paths below are relative to `/api`. The [backend feature packages](../backend/src/main/java/com/eventcraft) contain the controllers, DTOs, use cases and repositories. [Integration tests](../backend/src/test/java/com/eventcraft) exercise the security chain and persistence. [Frontend journeys](../frontend/src/Journeys.test.jsx) check browser-facing behavior with an Axios adapter.

| Requirement | Implementation | Verification |
| --- | --- | --- |
| Register an ordinary user and authenticate | POST `/auth/register`, POST `/auth/login` · AuthenticationController, AuthenticationService, PasswordHasher and Account.jsx | AuthenticationApiRedTest and AdminBootstrapRedTest cover BCrypt, invalid credentials, registration conflicts, roles and signed JWTs. |
| Protect every event and booking route | SecurityConfiguration validates JWTs, assigns authorities and denies unmatched requests. Layout.jsx guards navigation. | Authentication tests verify 401 and 403 responses. Production controllers run separately from authorization probes. |
| Persistent events, identity and unique code | [Flyway V1](../backend/src/main/resources/db/migration/V1__create_core_schema.sql) stores ID, code, name, venue, category, instant, price and seat count. PostgreSQL enforces canonical unique codes. | CoreSchemaTest, JpaPersistenceTest and EventApiRedTest check mapping, duplicate creation and update, including concurrent creation. |
| Administrator creation and editing | POST `/events`, PUT `/events/{id}` · EventService and Admin.jsx. Editing leaves inventory alone. | EventApiRedTest covers validation, inventory preservation, original prices and duplicate codes. |
| Administrator deletion and seat increases | DELETE `/events/{id}`, POST `/events/{id}/add-seats` | EventApiRedTest covers referenced events, successful deletion, overflow, concurrent increases and forbidden writes. |
| Upcoming list and filtering | GET `/events`, GET `/events/search` · EventSearch and Events.jsx | EventApiRedTest checks sorting, sold-out visibility, partial name and venue, category, date and price bounds. Journeys cover inclusive local dates. |
| Positive whole tickets, seat limit and future event | POST `/events/{id}/book` · BookTicketsRequest, BookingService and Events.jsx | BookingApiRedTest covers invalid input, unchanged inventory, exact start time, selling the final seat, simultaneous requests and rollback. The UI disables started and sold-out events. |
| Persist booking and personal history | GET `/bookings/me` · BookingRepository and Bookings.jsx | BookingApiRedTest checks user, event, tickets, captured decimal total, timestamp, status, price changes, order and user isolation. |
| Owner-only cancellation before start | POST `/bookings/{id}/cancel` · BookingService locks the event before loading the booking for update. | BookingApiRedTest checks unauthorized administrators, deadline, duplicate cancellation, seat restoration, overflow, races and rollback. |
| Responsive React SPA | [Client](../frontend/src) uses HTML5, CSS, Tailwind, React Router, Axios and Lucide. | [Chrome evidence](development-history.md#phase-7-verification) covers the customer and administrator journeys, keyboard dialog behavior and three viewport widths. |

## Engineering and submission evidence

The repository has one root, `34e2fee`, dated 12 December 2026 at 20:02 IST, after receipt of the assessment on 10 December. The public [GitHub repository](https://github.com/ganeshkumarbuilds/eventcraft) provides the submission link. Originality cannot be certified solely from Git timestamps.

| Behavior | RED | GREEN |
| --- | --- | --- |
| Schema constraints | `51b7855` | `b852137` |
| Persistence | `64b8fbb` | `3bf4723` |
| Authentication | `cf3ec29` | `5b51058` |
| Event management | `14c46db` | `1519ed0` |
| Booking | `6af2a8d` | `a96a59d` |
| Frontend journeys | `823e0b3` | `0208f59` |

Each RED diff introduced tests before its production change. Authentication GREEN expanded cases, later GREEN commits isolated controller probes, and `7777c9d` added frontend regression tests after implementation. The production profile and its tests landed together in `3ab5640`. Separate refactor commits are not evident for every phase. Commit order supports the TDD record but cannot independently prove every historical execution. The [clean-clone results](../test-reports/README.md) describe the earlier audit revision.

All 16 pre-audit commits contain a Codex trailer. The last 12 also credit ChatGPT. The first four credit Codex alone. Seven bodies from `64b8fbb` through `1519ed0` describe changes without explicitly attributing tasks to AI. Historical trailers use one blank separator. The brief requests two blank lines. History was preserved. The author should confirm whether any additional tools contributed to early commits.

## Quality and security review

- Backend responsibilities are split by feature. Controllers return DTOs, services own transactions, and repositories isolate queries. The event-first lock and PostgreSQL constraints protect inventory. Hibernate validates the schema, Flyway clean is disabled and V1 has one introducing commit.
- The React client centralizes HTTP and session handling, cancels superseded searches, prevents repeated submissions and uses integer paise. Tab-scoped token storage remains readable by same-origin scripts. The API returns full upcoming lists and personal histories. Large datasets would warrant pagination. The npm project has no lint script.
- Reviewed default-deny authorization, JWT claim checks, BCrypt input bounds, ownership, CORS, development loopback binding and credential exclusions for tests. Checked 145 historical file objects and 16 commit messages for common token and key signatures and matches against the local development password and signing key. Checked the four build artifacts and published reports. No matching secrets were found. Only environment examples were tracked. Production credentials were not inspected.
- [Dependency audit](../test-reports/npm-audit.json) covers npm only. No Maven vulnerability scan, penetration test, independent plagiarism assessment or comprehensive accessibility audit was performed. A pattern scan cannot rule out every secret.

## Author checks before submission

- Complete the [personal reflection](../README.md#my-ai-usage) and confirm the assistance provided by each tool. Prepare to discuss decisions and test evidence.
- Review original chat records for every tool. Publish approved complete exports under `prompts/` or use permitted share links. Keep original formats and limit redactions to credentials, personal information and local paths. Existing prompt files alone are incomplete.
- Confirm the final public link and submit it through the assessment form. No deployment or submission is part of this audit.
