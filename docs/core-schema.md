# Core database schema

Flyway V1 creates the three core tables in PostgreSQL 17. Hibernate validates the Java mappings against this schema at startup. Transactional booking operations belong to a later checkpoint.

| Table | Required columns and PostgreSQL types |
| --- | --- |
| users | id bigint identity primary key, name text, email text unique, password_hash text, role text, created_at and updated_at timestamptz |
| events | id bigint identity primary key, event_code text unique, name, venue and category text, date_time timestamptz, ticket_price numeric(19,2), seats_available integer, created_at and updated_at timestamptz |
| bookings | id bigint identity primary key, user_id and event_id bigint foreign keys, tickets integer, total_price numeric(19,2), booked_at timestamptz, status text |

All listed columns are required. Database-generated identity keys give each row a stable Java Long identifier even when an email or public event code changes. Map timestamps to Instant, amounts to BigDecimal and ticket and seat counts to Integer. The database defaults audit and booking timestamps to the transaction timestamp on insertion. Future writers must set updated_at when modifying rows. New bookings capture their total at the agreed ticket price. Later changes to the event price leave that amount intact.

Use application-side trimming of surrounding spaces and locale-independent lowercasing for email, and trimming and uppercasing for event codes. Store canonical values and use database checks to reject noncanonical writes. Unique constraints then protect both inserts and updates. Preserve email dots and plus tags. Treat the entire email address as case-insensitive for account identity. Store a password hash supplied by the future credential service and omit it from response DTOs.

Map Role and BookingStatus as strings with database checks. Allow USER (default) and ADMIN, and CONFIRMED and CANCELLED respectively. Keep category open text. Require nonnegative prices and seat counts and at least one ticket. The two-decimal currency scale requires service input validation before persistence.

Use two required, lazy many-to-one references on Booking. Each user and event may have many bookings. Parent collections can be omitted until a use case requires them. Restrict deletion of referenced users and events, including those with cancelled bookings. The future event API should return HTTP 409 when bookings prevent deletion. Additional B-tree indexes cover event date for upcoming events, (user_id, booked_at) for history and event_id for booking references. Primary and unique constraints already index their keys.

## Java persistence

Each feature package under `com.eventcraft` contains its entity and Spring Data JPA repository. The entities use field access, protected no-argument constructors and database-generated identity keys.

| Package | Types | Repository lookup |
| --- | --- | --- |
| `user` | User, Role, UserRepository | `Optional<User> findByEmail(String email)` |
| `event` | Event, EventRepository | `Optional<Event> findByEventCode(String eventCode)` |
| `booking` | Booking, BookingStatus, BookingRepository | `List<Booking> findAllByUser_Id(Long userId)` |

User and Event constructors strip surrounding whitespace and normalize case with Locale.ROOT. Repository callers supply canonical lookup keys. The public User constructor assigns USER. The overload accepting an explicit role is package-private. The password hash has no public accessor and entities use the inherited toString.

User and Event initialize missing audit fields at insertion. By default both fields share one Instant truncated to microseconds. A JPA pre-update callback refreshes updatedAt. Creation time, booking time and the captured total are excluded from ORM updates. Booking initializes bookedAt on insertion. Direct SQL inserts can still use the V1 timestamp defaults. Direct SQL updates must maintain updated_at themselves.

Booking holds required lazy references to its user and event without cascades. Its stored total is independent of the current event price. Entity equality uses Java object identity. The repositories are internal persistence interfaces.

## Transaction boundaries for the later service phase

Take an event row lock with SELECT FOR UPDATE before checking the event start, current price and remaining seats. Obtain current time after acquiring the lock. Insert the booking with its captured total and decrement seats within the same transaction. For cancellation, identify the event, lock the event first and then the booking, recheck ownership, start time and confirmed status, mark it cancelled and restore seats in the same transaction. Check affected rows where appropriate and roll back the whole operation on failure. Use this lock order for operations touching both records.

This serializes operations on a single event while allowing independent events to proceed. Optimistic versioning would require retries under contention. A conditional UPDATE can efficiently reserve seats, but cancellation and price capture still need coordinated writes. Row locking keeps all these checks together. Dedicated concurrent service tests will be needed to demonstrate this behavior. [PostgreSQL row-level locks](https://www.postgresql.org/docs/17/explicit-locking.html#LOCKING-ROWS)
