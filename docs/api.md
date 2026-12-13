# EventCraft REST contracts

[Endpoint overview](../README.md#rest-api) · [Authentication](#phase-4-authentication-api-green) · [Events](#phase-5-event-api) · [Bookings](#phase-6-booking-api)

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
