package com.eventcraft;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.metamodel.EntityType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.ApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.support.Repositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.util.ReflectionTestUtils.getField;
import static org.springframework.test.util.ReflectionTestUtils.setField;

@DataJpaTest(showSql = false)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
class JpaPersistenceTest {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17-alpine").withDatabaseName("eventcraft_mapping_test");

    private static final Instant START = Instant.parse("2030-08-01T13:30:00.123456Z");
    private static final String HASH_FIXTURE = "opaque-test-hash-for-mapping-only";

    @Autowired EntityManager em;
    @Autowired ApplicationContext context;
    @Autowired JdbcTemplate jdbc;

    // Resolve the real application mappings and repositories without importing future Java types.
    private EntityType<?> mapping(String name) {
        return em.getMetamodel().getEntities().stream()
                .filter(type -> type.getJavaType().getSimpleName().equals(name))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing JPA mapping for " + name));
    }

    @SuppressWarnings("unchecked")
    private JpaRepository<Object, Long> repository(String name) {
        Class<?> type = mapping(name).getJavaType();
        Object repository = new Repositories(context).getRepositoryFor(type)
                .orElseThrow(() -> new AssertionError("Missing Spring Data repository for " + name));
        return (JpaRepository<Object, Long>) repository;
    }

    private Object entity(String name) {
        return BeanUtils.instantiateClass(mapping(name).getJavaType());
    }

    private void setEnum(Object entity, String field, String name) {
        Class<?> type = em.getMetamodel().entity(entity.getClass()).getAttribute(field).getJavaType();
        assertThat(type.isEnum()).as("%s should be a Java enum", field).isTrue();
        for (Object value : type.getEnumConstants()) {
            if (((Enum<?>) value).name().equals(name)) {
                setField(entity, field, value);
                return;
            }
        }
        throw new AssertionError("Missing enum value " + name);
    }

    private Object saveUser(String email, String role) {
        Object user = entity("User");
        setField(user, "name", "Test Reader");
        setField(user, "email", email);
        setField(user, "passwordHash", HASH_FIXTURE);
        setEnum(user, "role", role);
        return repository("User").saveAndFlush(user);
    }

    private Object saveEvent() {
        Object event = entity("Event");
        setField(event, "eventCode", "GALLERY");
        setField(event, "name", "Opening night");
        setField(event, "venue", "South Gallery");
        setField(event, "category", "exhibition");
        setField(event, "dateTime", START);
        setField(event, "seatsAvailable", 23);
        setField(event, "ticketPrice", new BigDecimal("123456789012345.67"));
        return repository("Event").saveAndFlush(event);
    }

    private Object saveBooking(Object user, Object event, String status) {
        Object booking = entity("Booking");
        setField(booking, "user", user);
        setField(booking, "event", event);
        setField(booking, "tickets", 2);
        setField(booking, "totalPrice", new BigDecimal("246913578024691.34"));
        setEnum(booking, "status", status);
        return repository("Booking").saveAndFlush(booking);
    }

    private Long id(Object entity) {
        Object id = em.getEntityManagerFactory().getPersistenceUnitUtil().getIdentifier(entity);
        assertThat(id).isInstanceOf(Long.class);
        return (Long) id;
    }

    private Object lookup(String type, String method, String key) {
        Optional<?> result = ReflectionTestUtils.invokeMethod(repository(type), method, key);
        return result.orElseThrow();
    }

    @ParameterizedTest
    @ValueSource(strings = {"USER", "ADMIN"})
    void userRoundTripsByCanonicalEmail(String role) {
        Long key = id(saveUser("reader@example.test", role));
        em.clear();
        Object user = lookup("User", "findByEmail", "reader@example.test");
        assertThat(id(user)).isEqualTo(key);
        assertThat(getField(user, "email")).isEqualTo("reader@example.test");
        assertThat(getField(user, "name")).isEqualTo("Test Reader");
        assertThat(((Enum<?>) getField(user, "role")).name()).isEqualTo(role);
        assertThat(jdbc.queryForObject("select role from users where id = ?", String.class, key)).isEqualTo(role);
        assertThat(HASH_FIXTURE.equals(getField(user, "passwordHash"))).as("stored hash matches").isTrue();
        assertThat(user.toString().contains(HASH_FIXTURE)).as("hash visible in toString").isFalse();
        assertThat(getField(user, "createdAt")).isInstanceOf(Instant.class);
        assertThat(getField(user, "updatedAt")).isInstanceOf(Instant.class);
    }

    @Test
    void eventRoundTripsByCanonicalCode() {
        Long key = id(saveEvent());
        em.clear();
        Object event = lookup("Event", "findByEventCode", "GALLERY");
        assertThat(id(event)).isEqualTo(key);
        assertThat(getField(event, "eventCode")).isEqualTo("GALLERY");
        assertThat(getField(event, "name")).isEqualTo("Opening night");
        assertThat(getField(event, "venue")).isEqualTo("South Gallery");
        assertThat(getField(event, "category")).isEqualTo("exhibition");
        assertThat(getField(event, "dateTime")).isEqualTo(START);
        assertThat(getField(event, "seatsAvailable")).isEqualTo(23);
        assertThat((BigDecimal) getField(event, "ticketPrice")).isEqualByComparingTo("123456789012345.67");
        assertThat(getField(event, "createdAt")).isInstanceOf(Instant.class);
        assertThat(getField(event, "updatedAt")).isInstanceOf(Instant.class);
    }

    @Test
    void editingEventPreservesCreationTimeAndAdvancesUpdateTime() {
        Long key = id(saveEvent());
        Instant original = Instant.parse("2000-01-01T00:00:00Z");
        jdbc.update("update events set created_at = ?, updated_at = ? where id = ?",
                java.sql.Timestamp.from(original), java.sql.Timestamp.from(original), key);
        em.clear();
        JpaRepository<Object, Long> events = repository("Event");
        Object event = events.findById(key).orElseThrow();
        setField(event, "venue", "North Gallery");
        events.flush();
        em.clear();
        Object updated = events.findById(key).orElseThrow();
        assertThat(getField(updated, "createdAt")).isEqualTo(original);
        assertThat((Instant) getField(updated, "updatedAt")).isAfter(original);
        assertThat(getField(updated, "venue")).isEqualTo("North Gallery");
    }

    @ParameterizedTest
    @ValueSource(strings = {"CONFIRMED", "CANCELLED"})
    void bookingRetainsOwnerEventAndHistoricalTotal(String status) {
        JpaRepository<Object, Long> bookings = repository("Booking");
        Object user = saveUser("owner@example.test", "USER");
        Object event = saveEvent();
        Long key = id(saveBooking(user, event, status));
        setField(event, "ticketPrice", BigDecimal.ONE);
        em.flush();
        em.clear();
        Object booking = bookings.findById(key).orElseThrow();
        assertThat(id(getField(booking, "user"))).isEqualTo(id(user));
        assertThat(id(getField(booking, "event"))).isEqualTo(id(event));
        assertThat(getField(booking, "tickets")).isEqualTo(2);
        assertThat(getField(booking, "bookedAt")).isInstanceOf(Instant.class);
        assertThat(((Enum<?>) getField(booking, "status")).name()).isEqualTo(status);
        assertThat(jdbc.queryForObject("select status from bookings where id = ?", String.class, key)).isEqualTo(status);
        assertThat((BigDecimal) getField(booking, "totalPrice")).isEqualByComparingTo("246913578024691.34");
        assertThat(jdbc.queryForObject("select ticket_price from events where id = ?", BigDecimal.class, id(event)))
                .isEqualByComparingTo("1.00");
    }

    @Test
    void userBookingLookupReturnsOnlyThatUsersBookings() {
        JpaRepository<Object, Long> bookings = repository("Booking");
        Object owner = saveUser("owner@example.test", "USER");
        Object other = saveUser("other@example.test", "USER");
        Object event = saveEvent();
        Long first = id(saveBooking(owner, event, "CONFIRMED"));
        Long second = id(saveBooking(owner, event, "CANCELLED"));
        saveBooking(other, event, "CONFIRMED");
        em.clear();
        List<?> result = ReflectionTestUtils.invokeMethod(bookings, "findAllByUser_Id", id(owner));
        assertThat(result).extracting(this::id).containsExactlyInAnyOrder(first, second);
    }

    @Test
    void deletingBookedEventThroughRepositoryIsRejected() {
        JpaRepository<Object, Long> events = repository("Event");
        Object event = saveEvent();
        saveBooking(saveUser("owner@example.test", "USER"), event, "CANCELLED");
        Long key = id(event);
        em.clear();
        assertThatThrownBy(() -> {
            events.deleteById(key);
            events.flush();
        }).isInstanceOf(DataIntegrityViolationException.class)
                .rootCause().isInstanceOfSatisfying(SQLException.class,
                        error -> assertThat(error.getSQLState()).isEqualTo("23503"));
    }
}
