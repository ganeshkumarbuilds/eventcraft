CREATE TABLE users (
    id bigint GENERATED ALWAYS AS IDENTITY CONSTRAINT pk_users PRIMARY KEY,
    name text NOT NULL,
    email text NOT NULL,
    password_hash text NOT NULL,
    role text NOT NULL DEFAULT 'USER',
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_users_email UNIQUE (email),
    CONSTRAINT ck_users_email_canonical CHECK (email = lower(btrim(email))),
    CONSTRAINT ck_users_role CHECK (role IN ('USER', 'ADMIN'))
);

CREATE TABLE events (
    id bigint GENERATED ALWAYS AS IDENTITY CONSTRAINT pk_events PRIMARY KEY,
    event_code text NOT NULL,
    name text NOT NULL,
    venue text NOT NULL,
    category text NOT NULL,
    date_time timestamptz NOT NULL,
    ticket_price numeric(19,2) NOT NULL,
    seats_available integer NOT NULL,
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_events_event_code UNIQUE (event_code),
    CONSTRAINT ck_events_code_canonical CHECK (event_code = upper(btrim(event_code))),
    CONSTRAINT ck_events_ticket_price CHECK (ticket_price >= 0 AND ticket_price <> 'NaN'::numeric),
    CONSTRAINT ck_events_seats_available CHECK (seats_available >= 0)
);

CREATE TABLE bookings (
    id bigint GENERATED ALWAYS AS IDENTITY CONSTRAINT pk_bookings PRIMARY KEY,
    user_id bigint NOT NULL,
    event_id bigint NOT NULL,
    tickets integer NOT NULL,
    total_price numeric(19,2) NOT NULL,
    booked_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    status text NOT NULL,
    CONSTRAINT fk_bookings_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT fk_bookings_event FOREIGN KEY (event_id) REFERENCES events (id) ON DELETE RESTRICT,
    CONSTRAINT ck_bookings_tickets CHECK (tickets >= 1),
    CONSTRAINT ck_bookings_total_price CHECK (total_price >= 0 AND total_price <> 'NaN'::numeric),
    CONSTRAINT ck_bookings_status CHECK (status IN ('CONFIRMED', 'CANCELLED'))
);

CREATE INDEX ix_events_date_time ON events (date_time);
CREATE INDEX ix_bookings_user_booked_at ON bookings (user_id, booked_at);
CREATE INDEX ix_bookings_event ON bookings (event_id);
