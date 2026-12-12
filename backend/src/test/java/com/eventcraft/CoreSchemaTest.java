package com.eventcraft;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@JdbcTest
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class CoreSchemaTest {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17-alpine").withDatabaseName("eventcraft_schema_test");

    @Autowired
    JdbcTemplate jdbc;

    static Stream<Arguments> requiredColumns() {
        return Stream.of(
                Arguments.of("users", List.of("id", "name", "email", "password_hash", "role", "created_at", "updated_at")),
                Arguments.of("events", List.of("id", "event_code", "name", "venue", "category", "date_time",
                        "ticket_price", "seats_available", "created_at", "updated_at")),
                Arguments.of("bookings", List.of("id", "user_id", "event_id", "tickets", "total_price",
                        "booked_at", "status")));
    }

    @ParameterizedTest
    @MethodSource("requiredColumns")
    void requiredColumnsDisallowNulls(String table, List<String> required) {
        assertThat(jdbc.queryForList("""
                select column_name from information_schema.columns
                where table_schema = 'public' and table_name = ? and is_nullable = 'NO'
                """, String.class, table)).as("non-null columns of %s", table).containsAll(required);
    }

    private long user(String email) {
        return jdbc.queryForObject("""
                insert into users (name, email, password_hash)
                values ('Test Reader', ?, 'opaque-test-hash') returning id
                """, Long.class, email);
    }

    private long event(String code) {
        return jdbc.queryForObject("""
                insert into events (event_code, name, venue, category, date_time, ticket_price, seats_available)
                values (?, 'Evening Show', 'Main Hall', 'exhibition', timestamptz '2030-08-01 19:00:00+05:30', 12.34, 8)
                returning id
                """, Long.class, code);
    }

    private long booking(long userId, long eventId, int tickets, String total, String status) {
        return jdbc.queryForObject("""
                insert into bookings (user_id, event_id, tickets, total_price, status)
                values (?, ?, ?, ?, ?) returning id
                """, Long.class, userId, eventId, tickets, new BigDecimal(total), status);
    }

    // End each negative test at the rejected statement. @JdbcTest rolls the transaction back.
    private void rejected(String sqlState, Runnable statement) {
        assertThatThrownBy(statement::run)
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause().isInstanceOfSatisfying(SQLException.class,
                        error -> assertThat(error.getSQLState()).isEqualTo(sqlState));
    }

    @Test
    void ordinaryUserHasDefaultRoleAndAuditDates() {
        long id = user("reader@example.test");
        assertThat(jdbc.queryForObject("""
                select role from users where id = ? and created_at is not null and updated_at is not null
                """, String.class, id)).isEqualTo("USER");
    }

    @Test
    void emailIsUnique() {
        user("reader@example.test");
        rejected("23505", () -> user("reader@example.test"));
    }

    @Test
    void emailMustAlreadyBeCanonical() {
        rejected("23514", () -> user(" Reader@Example.Test "));
    }

    @Test
    void unknownRoleIsRejected() {
        long id = user("reader@example.test");
        rejected("23514", () -> jdbc.update("update users set role = 'OWNER' where id = ?", id));
    }

    @Test
    void eventPersistsExactPriceTimeAndAuditDates() {
        long id = event("SHOW");
        assertThat(jdbc.queryForObject("""
                select ticket_price from events where id = ? and seats_available = 8
                    and date_time = timestamptz '2030-08-01 13:30:00Z'
                    and pg_typeof(date_time) = 'timestamptz'::regtype
                    and pg_typeof(ticket_price) = 'numeric'::regtype
                    and created_at is not null and updated_at is not null
                """, BigDecimal.class, id)).isEqualByComparingTo("12.34");
    }

    @Test
    void eventCodeIsUniqueOnInsert() {
        event("SHOW");
        rejected("23505", () -> event("SHOW"));
    }

    @Test
    void eventCodeIsUniqueOnUpdate() {
        event("SHOW");
        long id = event("MATINEE");
        rejected("23505", () -> jdbc.update("update events set event_code = 'SHOW' where id = ?", id));
    }

    @Test
    void eventCodeMustAlreadyBeCanonical() {
        rejected("23514", () -> event(" show "));
    }

    @Test
    void ticketPriceCannotBeNegative() {
        long id = event("SHOW");
        rejected("23514", () -> jdbc.update("update events set ticket_price = -0.01 where id = ?", id));
    }

    @Test
    void remainingSeatsCannotBeNegative() {
        long id = event("SHOW");
        rejected("23514", () -> jdbc.update("update events set seats_available = -1 where id = ?", id));
    }

    @ParameterizedTest
    @ValueSource(strings = {"CONFIRMED", "CANCELLED"})
    void persistsBookingWithValidStatus(String status) {
        long userId = user("reader@example.test");
        long eventId = event("SHOW");
        long id = booking(userId, eventId, 2, "24.68", status);
        assertThat(jdbc.queryForObject("""
                select total_price from bookings where id = ? and user_id = ? and event_id = ?
                    and tickets = 2 and status = ? and booked_at is not null
                    and pg_typeof(total_price) = 'numeric'::regtype
                    and pg_typeof(tickets) = 'integer'::regtype
                """, BigDecimal.class, id, userId, eventId, status)).isEqualByComparingTo("24.68");
    }

    @Test
    void bookingRequiresExistingUser() {
        long eventId = event("SHOW");
        rejected("23503", () -> booking(-1, eventId, 1, "12.34", "CONFIRMED"));
    }

    @Test
    void bookingRequiresExistingEvent() {
        long userId = user("reader@example.test");
        rejected("23503", () -> booking(userId, -1, 1, "12.34", "CONFIRMED"));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void bookingRequiresPositiveTicketCount(int tickets) {
        long userId = user("reader@example.test");
        long eventId = event("SHOW");
        rejected("23514", () -> booking(userId, eventId, tickets, "0", "CONFIRMED"));
    }

    @Test
    void bookingTotalCannotBeNegative() {
        long userId = user("reader@example.test");
        long eventId = event("SHOW");
        rejected("23514", () -> booking(userId, eventId, 1, "-0.01", "CONFIRMED"));
    }

    @Test
    void unknownBookingStatusIsRejected() {
        long userId = user("reader@example.test");
        long eventId = event("SHOW");
        rejected("23514", () -> booking(userId, eventId, 1, "12.34", "PENDING"));
    }

    @Test
    void changingEventPricePreservesBookedTotal() {
        long eventId = event("SHOW");
        long id = booking(user("reader@example.test"), eventId, 2, "24.68", "CONFIRMED");
        jdbc.update("update events set ticket_price = 20 where id = ?", eventId);
        assertThat(jdbc.queryForObject("select total_price from bookings where id = ?", BigDecimal.class, id))
                .isEqualByComparingTo("24.68");
    }

    @ParameterizedTest
    @ValueSource(strings = {"CONFIRMED", "CANCELLED"})
    void bookedEventCannotBeDeleted(String status) {
        long eventId = event("SHOW");
        booking(user("reader@example.test"), eventId, 1, "12.34", status);
        rejected("23503", () -> jdbc.update("delete from events where id = ?", eventId));
    }
}
