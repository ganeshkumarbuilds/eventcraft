package com.eventcraft.event;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import com.eventcraft.auth.JwtProperties;
import com.eventcraft.booking.Booking;
import com.eventcraft.booking.BookingRepository;
import com.eventcraft.booking.BookingStatus;
import com.eventcraft.user.User;
import com.eventcraft.user.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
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
class EventApiRedTest {
    private static final String EVENTS = "/api/events";
    private static final String SEARCH = EVENTS + "/search";
    private static final Instant NOW = Instant.parse("2035-01-01T00:00:00Z");
    private static final Instant FIRST = NOW.plusSeconds(3600);
    private static final Instant LAST = NOW.plusSeconds(7200);

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17-alpine").withDatabaseName("eventcraft_events_test");

    @TestConfiguration(proxyBeanMethods = false)
    static class EventTime {
        @Bean
        @Primary
        Clock eventClock() {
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
    private String admin;
    private String reader;

    @BeforeEach
    void resetFixtures() {
        // Requests on worker threads need committed fixtures, so use the dedicated container directly.
        assertThat(jdbc.queryForObject("select current_database()", String.class)).isEqualTo(postgres.getDatabaseName());
        bookings.deleteAllInBatch();
        events.deleteAllInBatch();
        users.deleteAllInBatch();
        admin = bearer("ADMIN", "1");
        reader = bearer("USER", "2");
    }

    private String bearer(String role, String subject) {
        Instant issued = Instant.now().minusSeconds(1);
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer(jwt.issuer()).audience(List.of(jwt.audience()))
                .subject(subject).claim("role", role).issuedAt(issued).expiresAt(issued.plusSeconds(600)).build();
        return "Bearer " + encoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    private ObjectNode metadata() {
        return json.createObjectNode().put("eventCode", "  art-1 ").put("name", " Night Art ")
                .put("venue", " Hall A ").put("category", " Installation ")
                .put("dateTime", "2035-01-01T06:30:00+05:30").put("ticketPrice", new BigDecimal("19.95"));
    }

    private ObjectNode creation() {
        return metadata().put("seatsAvailable", 7);
    }

    private MockHttpServletRequestBuilder body(MockHttpServletRequestBuilder request, JsonNode payload) {
        return request.header("Authorization", admin).contentType(MediaType.APPLICATION_JSON).content(payload.toString());
    }

    private Event seed(String code) {
        return events.saveAndFlush(new Event(code, "Opening", "Gallery", "Art", LAST, BigDecimal.TEN, 5));
    }

    private Booking history(Event event, BookingStatus status) {
        User owner = users.saveAndFlush(new User("Reader", "reader@example.test", "opaque-test-hash"));
        return bookings.saveAndFlush(new Booking(owner, event, 2, new BigDecimal("20.00"), status));
    }

    private JsonNode response(MockHttpServletRequestBuilder request, int expected) throws Exception {
        var result = mvc.perform(request).andExpect(status().is(expected)).andReturn();
        return json.readTree(result.getResponse().getContentAsByteArray());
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

    private void assertDto(JsonNode dto, Event event) {
        assertThat(dto.size()).isEqualTo(8);
        assertThat(dto.required("id").longValue()).isEqualTo(event.getId());
        assertThat(dto.required("eventCode").asText()).isEqualTo(event.getEventCode());
        assertThat(dto.required("name").asText()).isEqualTo(event.getName());
        assertThat(dto.required("venue").asText()).isEqualTo(event.getVenue());
        assertThat(dto.required("category").asText()).isEqualTo(event.getCategory());
        assertThat(Instant.parse(dto.required("dateTime").asText())).isEqualTo(event.getDateTime());
        assertThat(dto.required("ticketPrice").decimalValue()).isEqualByComparingTo(event.getTicketPrice());
        assertThat(dto.required("seatsAvailable").intValue()).isEqualTo(event.getSeatsAvailable());
    }

    private void assertEditedFields(Event stored) {
        assertThat(stored.getEventCode()).isEqualTo("ART-1");
        assertThat(stored.getName()).isEqualTo("Night Art");
        assertThat(stored.getVenue()).isEqualTo("Hall A");
        assertThat(stored.getCategory()).isEqualTo("Installation");
        assertThat(stored.getDateTime()).isEqualTo(FIRST);
        assertThat(stored.getTicketPrice()).isEqualByComparingTo("19.95");
    }

    @Test
    void createsCanonicalEventAndReturnsPersistedFields() throws Exception {
        JsonNode result = response(body(post(EVENTS), creation()), 201);
        Event stored = events.findById(result.required("id").longValue()).orElseThrow();
        assertEditedFields(stored);
        assertThat(stored.getSeatsAvailable()).isEqualTo(7);
        assertDto(result, stored);
    }

    @Test
    void allowsFreeSoldOutHistoricalRecord() throws Exception {
        JsonNode result = response(body(post(EVENTS), creation().put("ticketPrice", 0)
                .put("seatsAvailable", 0).put("dateTime", NOW.minusSeconds(1).toString())), 201);
        Event stored = events.findByEventCode("ART-1").orElseThrow();
        assertThat(stored.getTicketPrice()).isZero();
        assertThat(stored.getSeatsAvailable()).isZero();
        assertThat(stored.getDateTime()).isBefore(NOW);
        assertDto(result, stored);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ART-1", " art-1 "})
    void rejectsDuplicateCode(String code) throws Exception {
        seed("ART-1");
        problem(body(post(EVENTS), creation().put("eventCode", code)), 409);
        assertThat(events.count()).isOne();
    }

    @ParameterizedTest
    @ValueSource(strings = {"name", "venue", "category", "eventCode", "dateTime", "ticketPrice", "seatsAvailable"})
    void requiresAllCreationFields(String field) throws Exception {
        ObjectNode input = creation();
        input.remove(field);
        problem(body(post(EVENTS), input), 400);
        assertThat(events.count()).isZero();
    }

    @ParameterizedTest
    @CsvSource({"name,'  '", "venue,'  '", "category,'  '", "eventCode,'  '",
            "dateTime,2035-01-01T12:00:00", "dateTime,invalid", "ticketPrice,-0.01",
            "ticketPrice,0.001", "ticketPrice,100000000000000000.00",
            "seatsAvailable,-1", "seatsAvailable,1.5", "seatsAvailable,2147483648"})
    void rejectsInvalidCreationFields(String field, String value) throws Exception {
        ObjectNode input = creation();
        if (input.get(field).isNumber()) {
            input.put(field, new BigDecimal(value));
        } else {
            input.put(field, value);
        }
        problem(body(post(EVENTS), input), 400);
        assertThat(events.count()).isZero();
    }

    private void expectEvents(MockHttpServletRequestBuilder request, Event... expected) throws Exception {
        JsonNode rows = response(request.header("Authorization", reader), 200);
        assertThat(rows.isArray()).isTrue();
        assertThat(rows.size()).isEqualTo(expected.length);
        for (int index = 0; index < expected.length; index++) {
            assertDto(rows.get(index), expected[index]);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {EVENTS, SEARCH})
    void onlyFutureEventsIncludingSoldOutAreSortedByTimeThenId(String path) throws Exception {
        Event late = seed("LATE");
        events.saveAndFlush(new Event("PAST", "Past", "A", "Art", NOW.minusSeconds(1), BigDecimal.ONE, 1));
        events.saveAndFlush(new Event("NOW", "Now", "A", "Art", NOW, BigDecimal.ONE, 1));
        Event sold = events.saveAndFlush(new Event("Z", "Sold", "A", "Art", FIRST, BigDecimal.ZERO, 0));
        Event next = events.saveAndFlush(new Event("A", "Next", "B", "Art", FIRST, BigDecimal.ONE, 1));
        expectEvents(get(path), sold, next, late);
    }

    @Test
    void administratorGetsEmptyUpcomingArray() throws Exception {
        JsonNode result = response(get(EVENTS).header("Authorization", admin), 200);
        assertThat(result.isArray()).isTrue();
        assertThat(result.size()).isZero();
    }

    @Test
    void combinesPartialTextExactCategoryAndInclusiveRanges() throws Exception {
        Event first = events.saveAndFlush(new Event("ONE", "Jazz Night", "Blue Hall", "Live", FIRST, BigDecimal.ONE, 3));
        Event last = events.saveAndFlush(new Event("TWO", "Jazz Noon", "Blue Hall", "Live", LAST, BigDecimal.TEN, 4));
        events.saveAndFlush(new Event("THREE", "Jazz", "Blue Hall", "Live music", FIRST, BigDecimal.ONE, 3));
        seed("OTHER");
        expectEvents(get(SEARCH).param("name", "aZZ").param("venue", "UE h").param("category", "lIVE")
                .param("startDate", FIRST.toString()).param("endDate", LAST.toString())
                .param("minPrice", "1").param("maxPrice", "10"), first, last);
        expectEvents(get(SEARCH).param("name", "oo"), last);
        expectEvents(get(SEARCH).param("venue", "LLer"), events.findByEventCode("OTHER").orElseThrow());
        expectEvents(get(SEARCH).param("venue", "all").param("category", "live"), first, last);
        expectEvents(get(SEARCH).param("category", "live").param("startDate", LAST.toString()), last);
        expectEvents(get(SEARCH).param("category", "live").param("endDate", FIRST.toString()), first);
        expectEvents(get(SEARCH).param("category", "live").param("minPrice", "2"), last);
        expectEvents(get(SEARCH).param("category", "live").param("maxPrice", "9"), first);
        expectEvents(get(SEARCH).param("name", "missing"));
    }

    @Test
    void textFiltersIgnoreBlanksAndTreatLikeWildcardsLiterally() throws Exception {
        Event other = seed("OTHER");
        Event literal = events.saveAndFlush(new Event("SPECIAL", "50% off", "A_B", "Promo", FIRST, BigDecimal.ONE, 2));
        expectEvents(get(SEARCH).param("name", " ").param("category", " ").param("venue", " "), literal, other);
        expectEvents(get(SEARCH).param("name", "%"), literal);
        expectEvents(get(SEARCH).param("venue", "_"), literal);
    }

    @ParameterizedTest
    @ValueSource(strings = {"startDate=invalid", "endDate=2035-01-01", "minPrice=-1", "maxPrice=-1",
            "minPrice=abc", "minPrice=10&maxPrice=9", "startDate=2035-01-03T00:00:00Z&endDate=2035-01-02T00:00:00Z"})
    void rejectsInvalidFilters(String query) throws Exception {
        problem(get(SEARCH + "?" + query).header("Authorization", reader), 400);
    }

    @Test
    void updatesMetadataAndPreservesInventoryCreationAndHistory() throws Exception {
        Event original = seed("OLD");
        Booking booking = history(original, BookingStatus.CONFIRMED);
        jdbc.update("update events set updated_at = created_at - interval '1 day' where id = ?", original.getId());
        Event before = events.findById(original.getId()).orElseThrow();
        JsonNode dto = response(body(put(EVENTS + "/" + before.getId()), metadata()), 200);
        Event after = events.findById(before.getId()).orElseThrow();
        assertEditedFields(after);
        assertDto(dto, after);
        assertThat(after.getSeatsAvailable()).isEqualTo(5);
        assertThat(after.getCreatedAt()).isEqualTo(before.getCreatedAt());
        assertThat(after.getUpdatedAt()).isAfter(before.getUpdatedAt());
        assertThat(bookings.findById(booking.getId()).orElseThrow().getTotalPrice()).isEqualByComparingTo("20");
    }

    @Test
    void retainingCodeIgnoresStaleInventoryInMetadata() throws Exception {
        Event event = seed("ART-1");
        JsonNode dto = response(body(put(EVENTS + "/" + event.getId()), creation().put("seatsAvailable", 999)), 200);
        Event updated = events.findById(event.getId()).orElseThrow();
        assertEditedFields(updated);
        assertThat(updated.getSeatsAvailable()).isEqualTo(5);
        assertDto(dto, updated);
    }

    @Test
    void rejectsDuplicateCodeOnUpdate() throws Exception {
        Event event = seed("OTHER");
        seed("ART-1");
        String path = EVENTS + "/" + event.getId();
        problem(body(put(path), metadata()), 409);
        assertThat(events.findById(event.getId()).orElseThrow().getEventCode()).isEqualTo("OTHER");
    }

    @Test
    void invalidMetadataLeavesEventIntact() throws Exception {
        Event event = seed("OLD");
        problem(body(put(EVENTS + "/" + event.getId()), metadata().put("ticketPrice", -1)), 400);
        assertThat(events.findById(event.getId()).orElseThrow()).usingRecursiveComparison().isEqualTo(event);
    }

    @Test
    void deletesUnreferencedEvent() throws Exception {
        Event event = seed("OLD");
        mvc.perform(delete(EVENTS + "/" + event.getId()).header("Authorization", admin))
                .andExpect(status().isNoContent()).andExpect(content().string(""));
        assertThat(events.existsById(event.getId())).isFalse();
    }

    @ParameterizedTest
    @EnumSource(BookingStatus.class)
    void referencedEventAndHistorySurviveDeletion(BookingStatus status) throws Exception {
        Event event = seed("BOOKED");
        Booking booking = history(event, status);
        problem(delete(EVENTS + "/" + event.getId()).header("Authorization", admin), 409);
        assertThat(events.existsById(event.getId())).isTrue();
        assertThat(bookings.findById(booking.getId()).orElseThrow().getStatus()).isEqualTo(status);
    }

    private MockHttpServletRequestBuilder add(long id, String amount) {
        return body(post(EVENTS + "/" + id + "/add-seats"), amount.isEmpty()
                ? json.createObjectNode() : json.createObjectNode().put("seats", new BigDecimal(amount)));
    }

    @Test
    void addingSeatsChangesOnlyInventoryAndAuditTime() throws Exception {
        Event event = seed("ADD");
        JsonNode result = response(add(event.getId(), "3"), 200);
        Event updated = events.findById(event.getId()).orElseThrow();
        assertThat(updated.getSeatsAvailable()).isEqualTo(8);
        assertThat(updated).usingRecursiveComparison().ignoringFields("seatsAvailable", "updatedAt").isEqualTo(event);
        assertDto(result, updated);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "0", "-1", "1.5", "2147483648", "2147483647"})
    void invalidAdditionLeavesSeatsIntact(String amount) throws Exception {
        Event event = seed("ADD");
        problem(add(event.getId(), amount), 400);
        assertThat(events.findById(event.getId()).orElseThrow().getSeatsAvailable()).isEqualTo(5);
    }

    @ParameterizedTest
    @ValueSource(strings = {"update", "delete", "add-seats"})
    void missingEventGivesDomainProblem(String operation) throws Exception {
        var request = switch (operation) {
            case "update" -> body(put(EVENTS + "/999"), metadata());
            case "delete" -> delete(EVENTS + "/999").header("Authorization", admin);
            case "add-seats" -> add(999, "2");
            default -> throw new IllegalArgumentException(operation);
        };
        problem(request, 404);
    }

    private List<Integer> race(Supplier<MockHttpServletRequestBuilder> request) throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var tasks = java.util.stream.IntStream.range(0, 2).mapToObj(index -> executor.submit(() -> {
                var operation = request.get();
                start.await(10, TimeUnit.SECONDS);
                return mvc.perform(operation).andReturn().getResponse().getStatus();
            })).toList();
            return List.of(tasks.get(0).get(30, TimeUnit.SECONDS), tasks.get(1).get(30, TimeUnit.SECONDS));
        }
    }

    @Test
    void concurrentCreationCommitsExactlyOneEvent() throws Exception {
        assertThat(race(() -> body(post(EVENTS), creation()))).containsExactlyInAnyOrder(201, 409);
        assertThat(events.count()).isOne();
    }

    @Test
    void concurrentAdditionsBothCount() throws Exception {
        Event event = seed("RACE");
        assertThat(race(() -> add(event.getId(), "4"))).containsOnly(200);
        assertThat(events.findById(event.getId()).orElseThrow().getSeatsAvailable()).isEqualTo(13);
    }

    @ParameterizedTest
    @CsvSource({"POST,/api/events", "PUT,/api/events/1", "DELETE,/api/events/1", "POST,/api/events/1/add-seats"})
    void onlyAdministratorsMayWrite(String method, String path) throws Exception {
        problem(request(HttpMethod.valueOf(method), path), 401);
        problem(request(HttpMethod.valueOf(method), path).header("Authorization", reader), 403);
    }

    @ParameterizedTest
    @ValueSource(strings = {EVENTS, SEARCH})
    void discoveryRequiresValidAuthentication(String path) throws Exception {
        problem(get(path), 401);
        problem(get(path).header("Authorization", "Bearer invalid"), 401);
    }
}
