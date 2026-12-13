package com.eventcraft.booking;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Callable;

import com.eventcraft.auth.JwtProperties;
import com.eventcraft.event.Event;
import com.eventcraft.event.EventRepository;
import com.eventcraft.user.User;
import com.eventcraft.user.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.DeserializationFeature;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.method.HandlerMethod;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
class BookingApiRedTest {
    private static final String BOOK = "/api/events/{id}/book";
    private static final String CANCEL = "/api/bookings/{id}/cancel";
    private static final String HISTORY = "/api/bookings/me";
    private static final Instant NOW = Instant.parse("2035-01-01T00:00:00Z");
    private static final Instant FUTURE = NOW.plusSeconds(3600);

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17-alpine").withDatabaseName("eventcraft_booking_test");

    @TestConfiguration(proxyBeanMethods = false)
    static class BookingTime {
        @Bean
        @Primary
        Clock bookingClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JwtEncoder encoder;
    @Autowired JwtProperties jwt;
    @Autowired EventRepository events;
    @Autowired BookingRepository bookings;
    @Autowired UserRepository users;
    @Autowired JdbcTemplate jdbc;
    private User owner;
    private User other;
    private User administrator;
    private String reader;
    private String secondReader;
    private String admin;

    @BeforeEach
    void fixtures() {
        // Commit fixtures before independent request transactions begin.
        assertThat(jdbc.queryForObject("select current_database()", String.class)).isEqualTo(postgres.getDatabaseName());
        bookings.deleteAllInBatch();
        events.deleteAllInBatch();
        users.deleteAllInBatch();
        owner = account("owner");
        other = account("other");
        administrator = account("admin");
        jdbc.update("update users set role = 'ADMIN' where id = ?", administrator.getId());
        reader = bearer("USER", owner.getId().toString());
        secondReader = bearer("USER", other.getId().toString());
        admin = bearer("ADMIN", administrator.getId().toString());
    }

    private User account(String name) {
        return users.saveAndFlush(new User(name, name + "@example.test", "opaque-test-hash"));
    }

    private String bearer(String role, String subject) {
        Instant issued = Instant.now().minusSeconds(1);
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer(jwt.issuer()).audience(List.of(jwt.audience()))
                .subject(subject).claim("role", role).issuedAt(issued).expiresAt(issued.plusSeconds(600)).build();
        return "Bearer " + encoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    private Event event(int seats, String price, Instant start) {
        return events.saveAndFlush(new Event("STAGE", "Night Show", "Main Hall", "Theatre",
                start, new BigDecimal(price), seats));
    }

    private Event upcoming() {
        return event(5, "19.95", FUTURE);
    }

    private Booking seed(User user, Event event, BookingStatus status) {
        Booking booking = bookings.saveAndFlush(new Booking(user, event, 2,
                event.getTicketPrice().multiply(BigDecimal.valueOf(2)), status));
        return stored(booking.getId());
    }

    private Booking stored(long id) {
        return bookings.findById(id).orElseThrow();
    }

    private MockHttpServletRequestBuilder book(Event event, String token, int tickets) {
        return post(BOOK, event.getId()).header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content(json.createObjectNode().put("tickets", tickets).toString());
    }

    private MockHttpServletRequestBuilder cancel(Booking booking, String token) {
        return post(CANCEL, booking.getId()).header("Authorization", token);
    }

    private JsonNode history(String token) throws Exception {
        JsonNode result = response(get(HISTORY).header("Authorization", token), 200);
        assertThat(result.isArray()).isTrue();
        return result;
    }

    private JsonNode response(MockHttpServletRequestBuilder request, int expected) throws Exception {
        var result = mvc.perform(request).andExpect(status().is(expected)).andReturn();
        return json.reader().with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).readTree(result.getResponse().getContentAsByteArray());
    }

    private void problem(MockHttpServletRequestBuilder request, int expected) throws Exception {
        var result = mvc.perform(request).andExpect(status().is(expected))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(expected)).andExpect(jsonPath("$.detail").isNotEmpty())
                .andReturn();
        if (expected == 404) {
            assertThat(result.getHandler()).isInstanceOf(HandlerMethod.class);
        }
        assertThat(result.getResponse().getContentAsString()).doesNotContainIgnoringCase(
                "postgresql", "constraint", "stacktrace", "org.hibernate", "insert into", "delete from");
    }

    private void assertState(Event event, int seats, long count) {
        assertThat(events.findById(event.getId()).orElseThrow().getSeatsAvailable()).isEqualTo(seats);
        assertThat(bookings.count()).isEqualTo(count);
    }

    private void assertBooking(Booking booking, User user, Event event, int tickets,
                               String total, BookingStatus status) {
        assertThat(booking.getUser().getId()).isEqualTo(user.getId());
        assertThat(booking.getEvent().getId()).isEqualTo(event.getId());
        assertThat(booking.getTickets()).isEqualTo(tickets);
        assertThat(booking.getTotalPrice()).isEqualByComparingTo(total);
        assertThat(booking.getStatus()).isEqualTo(status);
        assertThat(booking.getBookedAt()).isNotNull();
    }

    private void assertDto(JsonNode dto, Booking booking, Event event) {
        assertThat(dto.size()).isEqualTo(11);
        assertThat(dto.required("id").longValue()).isEqualTo(booking.getId());
        assertThat(dto.required("eventId").longValue()).isEqualTo(event.getId());
        assertThat(dto.required("eventCode").asText()).isEqualTo(event.getEventCode());
        assertThat(dto.required("eventName").asText()).isEqualTo(event.getName());
        assertThat(dto.required("venue").asText()).isEqualTo(event.getVenue());
        assertThat(dto.required("category").asText()).isEqualTo(event.getCategory());
        assertThat(Instant.parse(dto.required("eventDateTime").asText())).isEqualTo(event.getDateTime());
        assertThat(dto.required("tickets").intValue()).isEqualTo(booking.getTickets());
        assertThat(dto.required("totalPrice").isNumber()).isTrue();
        assertThat(dto.required("totalPrice").decimalValue()).isEqualByComparingTo(booking.getTotalPrice());
        assertThat(Instant.parse(dto.required("bookedAt").asText())).isEqualTo(booking.getBookedAt());
        assertThat(dto.required("status").asText()).isEqualTo(booking.getStatus().name());
    }

    @Test
    void bookingUsesPrincipalAndPersistedPriceDespiteClientOverrides() throws Exception {
        Event event = event(5, "123456789012345.67", FUTURE);
        var input = json.createObjectNode().put("tickets", 3).put("userId", other.getId())
                .put("ticketPrice", 0).put("totalPrice", 0).put("status", "CANCELLED");
        JsonNode dto = response(book(event, reader, 3).content(input.toString()), 201);
        Booking booking = stored(dto.required("id").longValue());
        assertBooking(booking, owner, event, 3, "370370367037037.01", BookingStatus.CONFIRMED);
        assertDto(dto, booking, event);
        assertState(event, 2, 1);
        event.changeTicketPrice(BigDecimal.ONE);
        events.saveAndFlush(event);
        assertThat(stored(booking.getId()).getTotalPrice()).isEqualByComparingTo("370370367037037.01");
        assertDto(history(reader).required(0), booking, event);
    }

    @Test
    void adminCanBookAllRemainingFreeSeats() throws Exception {
        Event event = event(2, "0", FUTURE);
        JsonNode dto = response(book(event, admin, 2), 201);
        Booking booking = stored(dto.required("id").longValue());
        assertBooking(booking, administrator, event, 2, "0", BookingStatus.CONFIRMED);
        assertDto(dto, booking, event);
        assertState(event, 0, 1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{", "{\"tickets\":0}", "{\"tickets\":-1}", "{\"tickets\":1.5}",
            "{\"tickets\":2147483648}"})
    void malformedOrInvalidQuantityCannotChangeInventory(String input) throws Exception {
        Event event = upcoming();
        problem(book(event, reader, 1).content(input), 400);
        assertState(event, 5, 0);
    }

    @ParameterizedTest
    @CsvSource({"0,1,19.95,1", "5,1,19.95,6", "5,-1,19.95,1", "5,0,19.95,1",
            "5,1,99999999999999999.99,2"})
    void rejectsSoldOutInsufficientStartedOrOverflowingBookings(int seats, long seconds, String price,
                                                               int tickets) throws Exception {
        Event event = event(seats, price, NOW.plusSeconds(seconds));
        problem(book(event, reader, tickets), 409);
        assertState(event, seats, 0);
    }

    @Test
    void nonexistentEventReturnsProblem() throws Exception {
        Event event = upcoming();
        problem(post(BOOK, Long.MAX_VALUE).header("Authorization", reader)
                .contentType(MediaType.APPLICATION_JSON).content("{\"tickets\":1}"), 404);
        assertState(event, 5, 0);
    }

    @Test
    void emptyHistoryExcludesOtherUsersRecords() throws Exception {
        seed(other, upcoming(), BookingStatus.CONFIRMED);
        assertThat(history(reader).size()).isZero();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void historyIsPersonalIncludesPastEventsAndSortsByTimestampThenId(boolean asAdmin) throws Exception {
        User user = asAdmin ? administrator : owner;
        Event past = event(5, "19.95", NOW.minusSeconds(1));
        Booking first = seed(user, past, BookingStatus.CONFIRMED);
        Booking second = seed(user, past, BookingStatus.CANCELLED);
        Booking older = seed(user, past, BookingStatus.CONFIRMED);
        seed(other, past, BookingStatus.CONFIRMED);
        jdbc.update("update bookings set booked_at = ? where user_id = ?", java.sql.Timestamp.from(NOW.minusSeconds(5)), user.getId());
        jdbc.update("update bookings set booked_at = ? where id = ?", java.sql.Timestamp.from(NOW.minusSeconds(10)), older.getId());
        past.changeTicketPrice(BigDecimal.ONE);
        events.saveAndFlush(past);
        JsonNode rows = history(asAdmin ? admin : reader);
        assertThat(rows.size()).isEqualTo(3);
        assertDto(rows.required(0), stored(second.getId()), past);
        assertDto(rows.required(1), stored(first.getId()), past);
        assertDto(rows.required(2), stored(older.getId()), past);
        assertThat(rows.required(0).required("totalPrice").decimalValue()).isEqualByComparingTo("39.90");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void ownerCancelsOnceAndRetainsHistory(boolean asAdmin) throws Exception {
        User user = asAdmin ? administrator : owner;
        String token = asAdmin ? admin : reader;
        Event event = upcoming();
        Booking original = seed(user, event, BookingStatus.CONFIRMED);
        event.changeTicketPrice(BigDecimal.ONE);
        events.saveAndFlush(event);
        JsonNode result = response(cancel(original, token), 200);
        Booking updated = stored(original.getId());
        assertBooking(updated, user, event, 2, "39.90", BookingStatus.CANCELLED);
        assertThat(updated.getBookedAt()).isEqualTo(original.getBookedAt());
        assertDto(result, updated, event);
        assertDto(history(token).required(0), updated, event);
        assertState(event, 7, 1);
        problem(cancel(original, token), 409);
        assertState(event, 7, 1);
    }

    private void assertUnchanged(Booking original, Event event) {
        Booking current = stored(original.getId());
        assertBooking(current, owner, event, 2, "39.90", original.getStatus());
        assertThat(current.getBookedAt()).isEqualTo(original.getBookedAt());
        assertState(event, event.getSeatsAvailable(), 1);
    }

    @Test
    void nonexistentBookingReturnsProblem() throws Exception {
        Event event = upcoming();
        Booking original = seed(owner, event, BookingStatus.CONFIRMED);
        problem(post(CANCEL, Long.MAX_VALUE).header("Authorization", reader), 404);
        assertUnchanged(original, event);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void nonOwnerCannotCancelEvenAsAdministrator(boolean asAdmin) throws Exception {
        Event event = upcoming();
        Booking original = seed(owner, event, BookingStatus.CONFIRMED);
        problem(cancel(original, asAdmin ? admin : secondReader), 403);
        assertUnchanged(original, event);
    }

    @ParameterizedTest
    @CsvSource({"5,-1,CONFIRMED", "5,0,CONFIRMED", "5,1,CANCELLED", "2147483647,1,CONFIRMED"})
    void rejectsStartedCancelledOrOverflowingRestorations(int seats, long seconds, BookingStatus status) throws Exception {
        Event event = event(seats, "19.95", NOW.plusSeconds(seconds));
        Booking original = seed(owner, event, status);
        problem(cancel(original, reader), 409);
        assertUnchanged(original, event);
    }

    @ParameterizedTest
    @CsvSource({"POST,/api/events/1/book", "GET,/api/bookings/me", "POST,/api/bookings/1/cancel"})
    void personalRoutesRequireValidBearerToken(String method, String path) throws Exception {
        problem(request(HttpMethod.valueOf(method), path), 401);
        problem(request(HttpMethod.valueOf(method), path).header("Authorization", "Bearer invalid"), 401);
    }

    private Callable<Integer> synchronizedRequest(CyclicBarrier start, MockHttpServletRequestBuilder request) {
        return () -> {
            start.await(10, TimeUnit.SECONDS);
            return mvc.perform(request).andReturn().getResponse().getStatus();
        };
    }

    private List<Integer> race(MockHttpServletRequestBuilder first, MockHttpServletRequestBuilder second)
            throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        var start = new CyclicBarrier(2);
        try {
            var left = pool.submit(synchronizedRequest(start, first));
            var right = pool.submit(synchronizedRequest(start, second));
            return List.of(left.get(30, TimeUnit.SECONDS), right.get(30, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void onlyOneBuyerCanClaimFourOfFiveSeats() throws Exception {
        Event event = upcoming();
        var statuses = race(book(event, reader, 4), book(event, secondReader, 4));
        assertThat(statuses).containsExactlyInAnyOrder(201, 409);
        assertState(event, 1, 1);
        assertBooking(bookings.findAll().getFirst(), statuses.getFirst() == 201 ? owner : other,
                event, 4, "79.80", BookingStatus.CONFIRMED);
    }

    @Test
    void bothBuyersSucceedWhenSeatsSuffice() throws Exception {
        Event event = upcoming();
        assertThat(race(book(event, reader, 2), book(event, secondReader, 3))).containsExactly(201, 201);
        assertState(event, 0, 2);
        assertBooking(bookings.findAllByUser_Id(owner.getId()).getFirst(), owner, event, 2, "39.90", BookingStatus.CONFIRMED);
        assertBooking(bookings.findAllByUser_Id(other.getId()).getFirst(), other, event, 3, "59.85", BookingStatus.CONFIRMED);
    }

    @Test
    void competingCancellationsRestoreOnlyOnce() throws Exception {
        Event event = upcoming();
        Booking original = seed(owner, event, BookingStatus.CONFIRMED);
        assertThat(race(cancel(original, reader), cancel(original, reader))).containsExactlyInAnyOrder(200, 409);
        assertState(event, 7, 1);
        assertBooking(stored(original.getId()), owner, event, 2, "39.90", BookingStatus.CANCELLED);
    }

    @Test
    void concurrentCancellationAndSalePreserveBothAdjustments() throws Exception {
        Event event = upcoming();
        Booking original = seed(owner, event, BookingStatus.CONFIRMED);
        assertThat(race(cancel(original, reader), book(event, secondReader, 3))).containsExactly(200, 201);
        assertState(event, 4, 2);
        assertBooking(stored(original.getId()), owner, event, 2, "39.90", BookingStatus.CANCELLED);
        assertBooking(bookings.findAllByUser_Id(other.getId()).getFirst(), other, event, 3, "59.85", BookingStatus.CONFIRMED);
    }

    @Test
    void simultaneousSeatAdditionAndSalePreserveInventory() throws Exception {
        Event event = upcoming();
        var addition = post("/api/events/{id}/add-seats", event.getId()).header("Authorization", admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"seats\":4}");
        assertThat(race(book(event, reader, 3), addition)).containsExactly(201, 200);
        assertState(event, 6, 1);
        assertBooking(bookings.findAll().getFirst(), owner, event, 3, "59.85", BookingStatus.CONFIRMED);
    }

    @Test
    void simultaneousPriceChangePreservesCapturedPriceAndInventory() throws Exception {
        Event event = upcoming();
        Booking original = seed(other, event, BookingStatus.CONFIRMED);
        var update = put("/api/events/{id}", event.getId()).header("Authorization", admin)
                .contentType(MediaType.APPLICATION_JSON).content("""
                    {"eventCode":"STAGE","name":"Night Show","venue":"Main Hall","category":"Theatre",
                     "dateTime":"2035-01-01T01:00:00Z","ticketPrice":10}
                    """);
        assertThat(race(book(event, reader, 3), update)).containsExactly(201, 200);
        assertState(event, 2, 2);
        assertThat(events.findById(event.getId()).orElseThrow().getTicketPrice()).isEqualByComparingTo("10");
        assertBooking(stored(original.getId()), other, event, 2, "39.90", BookingStatus.CONFIRMED);
        Booking sale = bookings.findAllByUser_Id(owner.getId()).getFirst();
        assertThat(sale.getTotalPrice()).isIn(new BigDecimal("30.00"), new BigDecimal("59.85"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void failedBookingWriteAtCommitRollsBackInventory(boolean cancelling) throws Exception {
        Event event = upcoming();
        Booking original = cancelling ? seed(owner, event, BookingStatus.CONFIRMED) : null;
        var request = cancelling ? cancel(original, reader) : book(event, reader, 2);
        // Only this disposable database rejects the target status, after Hibernate flushes both writes.
        jdbc.execute("create table allowed_test_status (status text primary key)");
        try {
            if (cancelling) {
                jdbc.update("insert into allowed_test_status values ('CONFIRMED')");
            }
            jdbc.execute("""
                    alter table bookings add constraint test_status_fk foreign key (status)
                    references allowed_test_status(status) deferrable initially deferred
                    """);
            Exception failure;
            try {
                var result = mvc.perform(request).andReturn();
                failure = result.getResolvedException();
            } catch (jakarta.servlet.ServletException ex) {
                failure = ex;
            }
            assertThat(failure).as("expected deferred booking constraint failure")
                    .isNotNull().hasStackTraceContaining("test_status_fk");
            if (cancelling) {
                assertUnchanged(original, event);
            } else {
                assertState(event, 5, 0);
            }
        } finally {
            jdbc.execute("alter table bookings drop constraint if exists test_status_fk");
            jdbc.execute("drop table allowed_test_status");
        }
    }
}
