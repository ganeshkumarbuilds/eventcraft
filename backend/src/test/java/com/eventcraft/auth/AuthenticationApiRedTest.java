package com.eventcraft.auth;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import com.eventcraft.user.Role;
import com.eventcraft.user.User;
import com.eventcraft.user.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.ResponseEntity;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@Import(AuthenticationApiRedTest.ProbeEndpoints.class)
class AuthenticationApiRedTest {
    private static final String TEST_ISSUER = "https://eventcraft.example.test";
    private static final byte[] TEST_KEY_BYTES = Base64.getDecoder().decode(
            "c21va2UtdGVzdC1rZXktZm9yLWV2ZW50Y3JhZnQtMzItYnl0ZXMh");
    private static final SecretKey TEST_KEY = new SecretKeySpec(TEST_KEY_BYTES, "HmacSHA256");
    private static final SecretKey OTHER_TEST_KEY = new SecretKeySpec(
            "different-test-signing-key-not-for-production".getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    private static final String PASSWORD = "A-strong-example-password-123!";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17-alpine").withDatabaseName("eventcraft_auth_red_test");

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper objectMapper;

    @DynamicPropertySource
    static void jwtTestSettings(DynamicPropertyRegistry registry) {
        registry.add("eventcraft.security.jwt.signing-key",
                () -> Base64.getEncoder().encodeToString(TEST_KEY_BYTES));
        registry.add("eventcraft.security.jwt.issuer", () -> TEST_ISSUER);
        registry.add("eventcraft.security.jwt.audience", () -> "eventcraft-api");
    }

    @Test
    void registrationIsPublicNormalizesIdentityHashesPasswordAndReturnsSafeUser() throws Exception {
        String email = uniqueEmail();
        String rawPassword = PASSWORD;

        jsonPost("/api/auth/register", registrationBody(
                        "  Sample Reader  ", "  " + email.toUpperCase() + "  ", rawPassword))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.name").value("Sample Reader"))
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.password_hash").doesNotExist());

        String passwordHash = jdbc.queryForObject(
                "select password_hash from users where email = ?", String.class, email);
        assertThat(passwordHash).startsWith("$2");
        assertThat(new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder()
                .matches(rawPassword, passwordHash)).isTrue();
        assertThat(passwordHash).isNotEqualTo(rawPassword);
        assertThat(users.findByEmail(email)).hasValueSatisfying(
                registered -> assertThat(registered.getRole()).isEqualTo(Role.USER));
    }

    @Test
    void publicRegistrationCannotAssignAdministratorRoleOrPasswordHash() throws Exception {
        String email = uniqueEmail();
        ObjectNode body = objectMapper.createObjectNode()
                .put("name", "Ordinary Reader")
                .put("email", email)
                .put("password", PASSWORD)
                .put("role", "ADMIN")
                .put("passwordHash", "attacker-controlled-hash");

        jsonPost("/api/auth/register", body.toString())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated())
                .andExpect(jsonPath("$.role").value("USER"));

        assertThat(users.findByEmail(email)).hasValueSatisfying(
                registered -> assertThat(registered.getRole()).isEqualTo(Role.USER));
    }

    @Test
    void registrationRejectsExactAndCaseVariantDuplicateEmails() throws Exception {
        String email = uniqueEmail();
        jsonPost("/api/auth/register", registrationBody("Reader", email, PASSWORD))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated());

        jsonPost("/api/auth/register",
                        registrationBody("Another Reader", "  " + email.toUpperCase() + "  ", PASSWORD))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
        assertThat(jdbc.queryForObject("select count(*) from users where email = ?", Long.class, email)).isEqualTo(1);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidRegistrationBodies")
    void registrationRejectsInvalidInputWithoutPersisting(String scenario, String body) throws Exception {
        long before = jdbc.queryForObject("select count(*) from users", Long.class);

        jsonPost("/api/auth/register", body)
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        assertThat(jdbc.queryForObject("select count(*) from users", Long.class)).isEqualTo(before);
    }

    static Stream<Arguments> invalidRegistrationBodies() {
        String validEmail = "invalid-" + UUID.randomUUID() + "@example.test";
        return Stream.of(
                Arguments.of("missing body", ""),
                Arguments.of("invalid email", registrationBody("Reader", "not-an-email", PASSWORD)),
                Arguments.of("blank name", registrationBody("   ", validEmail, PASSWORD)),
                Arguments.of("missing name", "{\"email\":\"" + validEmail + "\",\"password\":\"" + PASSWORD + "\"}"),
                Arguments.of("missing password", "{\"name\":\"Reader\",\"email\":\"" + validEmail + "\"}"),
                Arguments.of("blank password", registrationBody("Reader", validEmail, "   ")),
                Arguments.of("six supplementary characters", registrationBody("Reader", validEmail, "😀".repeat(6))),
                Arguments.of("malformed JSON", "{"),
                Arguments.of("password below minimum length", registrationBody("Reader", validEmail, "Short1!")),
                Arguments.of("password above maximum length",
                        registrationBody("Reader", validEmail, "P".repeat(129))));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("passwordsAtBcryptByteLimit")
    void registrationAcceptsPasswordsAt72Utf8Bytes(String scenario, String password) throws Exception {
        String email = uniqueEmail();

        jsonPost("/api/auth/register", registrationBody("Boundary Reader", email, password))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated());

        String passwordHash = jdbc.queryForObject(
                "select password_hash from users where email = ?", String.class, email);
        assertThat(new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder()
                .matches(password, passwordHash)).isTrue();
    }

    static Stream<Arguments> passwordsAtBcryptByteLimit() {
        return Stream.of(
                Arguments.of("72 ASCII bytes", "a".repeat(72)),
                Arguments.of("36 two-byte UTF-8 characters", "é".repeat(36)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("passwordsOverBcryptByteLimit")
    void registrationRejectsPasswordsOver72Utf8Bytes(String scenario, String password) throws Exception {
        long before = jdbc.queryForObject("select count(*) from users", Long.class);

        jsonPost("/api/auth/register", registrationBody("Boundary Reader", uniqueEmail(), password))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        assertThat(jdbc.queryForObject("select count(*) from users", Long.class)).isEqualTo(before);
    }

    static Stream<Arguments> passwordsOverBcryptByteLimit() {
        return Stream.of(
                Arguments.of("73 ASCII bytes", "a".repeat(73)),
                Arguments.of("37 two-byte UTF-8 characters", "é".repeat(37)));
    }

    @Test
    void oversizedLoginPasswordReturnsBadRequestInsteadOfServerError() throws Exception {
        User user = createUser(uniqueEmail());

        MvcResult result = jsonPost("/api/auth/login", loginBody(user.getEmail(), "é".repeat(37))).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(result.getResponse().getContentAsString()).isNotBlank();
        assertThat(objectMapper.readTree(result.getResponse().getContentAsString()).path("status").asInt())
                .isEqualTo(400);
    }

    @Test
    void concurrentDuplicateRegistrationsCreateOnlyOneAccount() throws Exception {
        String email = uniqueEmail();
        String body = registrationBody("Concurrent Reader", email, PASSWORD);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> first = executor.submit(() -> registrationStatus(ready, start, body));
            Future<Integer> second = executor.submit(() -> registrationStatus(ready, start, body));
            assertThat(ready.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat(List.of(first.get(), second.get())).containsExactlyInAnyOrder(201, 409);
            assertThat(jdbc.queryForObject("select count(*) from users where email = ?", Long.class, email)).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void successfulLoginIssuesSignedExpiringJwtAndSafeUserRepresentation() throws Exception {
        User user = createUser(uniqueEmail());

        MvcResult result = jsonPost("/api/auth/login",
                loginBody("  " + user.getEmail().toUpperCase() + "  ", PASSWORD)).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);

        JsonNode response = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(response.path("tokenType").asText()).isEqualTo("Bearer");
        assertThat(response.path("expiresIn").asLong()).isBetween(1L, 3600L);
        assertThat(response.path("user").path("id").asLong()).isEqualTo(user.getId());
        assertThat(response.path("user").path("email").asText()).isEqualTo(user.getEmail());
        assertThat(response.path("user").path("role").asText()).isEqualTo("USER");
        assertThat(response.has("password")).isFalse();
        assertThat(response.has("passwordHash")).isFalse();

        Jwt decoded = testDecoder().decode(response.path("accessToken").asText());
        assertThat(decoded.getSubject()).isEqualTo(user.getId().toString());
        assertThat(decoded.getIssuer().toString()).isEqualTo(TEST_ISSUER);
        assertThat(decoded.getExpiresAt()).isAfter(Instant.now());
        assertThat(decoded.getClaimAsString("role")).isEqualTo("USER");
        assertThat(decoded.getAudience()).containsExactly("eventcraft-api");
    }

    @Test
    void unknownEmailAndWrongPasswordHaveTheSameGenericUnauthorizedResponse() throws Exception {
        User user = createUser(uniqueEmail());
        MvcResult wrongPassword = jsonPost("/api/auth/login",
                loginBody(user.getEmail(), "incorrect-password")).andReturn();
        MvcResult unknownEmail = jsonPost("/api/auth/login",
                loginBody(uniqueEmail(), PASSWORD)).andReturn();

        assertThat(wrongPassword.getResponse().getStatus()).isEqualTo(401);
        assertThat(unknownEmail.getResponse().getStatus()).isEqualTo(401);
        assertThat(wrongPassword.getResponse().getContentAsString()).isNotBlank();
        assertThat(unknownEmail.getResponse().getContentAsString()).isNotBlank();
        JsonNode wrongPasswordError = objectMapper.readTree(wrongPassword.getResponse().getContentAsString());
        JsonNode unknownEmailError = objectMapper.readTree(unknownEmail.getResponse().getContentAsString());
        assertThat(wrongPasswordError).isEqualTo(unknownEmailError);
        assertThat(wrongPasswordError.path("detail").asText()).isEqualTo("Invalid email or password.");
    }

    @Test
    void validJwtAuthenticatesUserOperationWithoutCreatingHttpSession() throws Exception {
        String token = signedToken("123", "USER", TEST_ISSUER, Instant.now().plusSeconds(600), TEST_KEY);

        MvcResult result = mvc.perform(get("/api/bookings/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$.subject").value("123"))
                .andReturn();

        assertThat(result.getRequest().getSession(false)).isNull();
    }

    @Test
    void missingTokenCannotAccessAuthenticatedUserOperation() throws Exception {
        MvcResult result = mvc.perform(get("/api/bookings/me").accept(MediaType.APPLICATION_JSON))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(401);
        assertThat(result.getResponse().getContentAsString()).isNotBlank();
        assertThat(objectMapper.readTree(result.getResponse().getContentAsString()).path("status").asInt())
                .isEqualTo(401);
    }

    @Test
    void corsPreflightAllowsOnlyConfiguredFrontendOrigins() throws Exception {
        mvc.perform(options("/api/events")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173"));

        mvc.perform(options("/api/events")
                        .header(HttpHeaders.ORIGIN, "https://untrusted.example.test")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
    }

    @ParameterizedTest(name = "rejects {0} bearer token")
    @MethodSource("invalidBearerTokens")
    void invalidJwtCannotAccessAuthenticatedUserOperation(String scenario, String token) throws Exception {
        MvcResult result = mvc.perform(get("/api/bookings/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .accept(MediaType.APPLICATION_JSON))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(401);
        assertThat(result.getResponse().getContentAsString()).isNotBlank();
        assertThat(objectMapper.readTree(result.getResponse().getContentAsString()).path("status").asInt())
                .isEqualTo(401);
    }

    static Stream<Arguments> invalidBearerTokens() throws Exception {
        Instant now = Instant.now();
        String validUserToken = signedToken("123", "USER", TEST_ISSUER, now.plusSeconds(600), TEST_KEY);
        return Stream.of(
                Arguments.of("malformed", "not-a-jwt"),
                Arguments.of("unsupported role", signedToken("123", "OWNER", TEST_ISSUER, now.plusSeconds(600), TEST_KEY)),
                Arguments.of("expired", signedToken("123", "USER", TEST_ISSUER, now.minusSeconds(1), TEST_KEY)),
                Arguments.of("tampered role claim", tamperRole(validUserToken, "ADMIN")),
                Arguments.of("incorrect signing key",
                        signedToken("123", "USER", TEST_ISSUER, now.plusSeconds(600), OTHER_TEST_KEY)),
                Arguments.of("unsigned", unsignedToken("123", "USER", TEST_ISSUER, now.plusSeconds(600))),
                Arguments.of("incorrect issuer",
                        signedToken("123", "USER", "https://wrong.example.test", now.plusSeconds(600), TEST_KEY)),
                Arguments.of("incorrect audience", signedToken(
                        "123", "USER", TEST_ISSUER, now.plusSeconds(600), TEST_KEY, "different-api")),
                Arguments.of("non-numeric subject",
                        signedToken("user-123", "USER", TEST_ISSUER, now.plusSeconds(600), TEST_KEY)));
    }

    @ParameterizedTest(name = "USER is denied {0} {1}")
    @MethodSource("administratorOperations")
    void ordinaryUserCannotAccessAdministratorOperation(String method, String path) throws Exception {
        String token = signedToken("123", "USER", TEST_ISSUER, Instant.now().plusSeconds(600), TEST_KEY);

        performOperation(method, path, token)
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @ParameterizedTest(name = "ADMIN can access {0} {1}")
    @MethodSource("administratorOperations")
    void administratorCanAccessAdministratorOperation(String method, String path) throws Exception {
        String token = signedToken("456", "ADMIN", TEST_ISSUER, Instant.now().plusSeconds(600), TEST_KEY);

        performOperation(method, path, token)
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNoContent());
    }

    static Stream<Arguments> administratorOperations() {
        return Stream.of(
                Arguments.of("POST", "/api/events"),
                Arguments.of("PUT", "/api/events/1"),
                Arguments.of("DELETE", "/api/events/1"),
                Arguments.of("POST", "/api/events/1/add-seats"));
    }

    @ParameterizedTest(name = "USER can access {0} {1}")
    @MethodSource("authenticatedUserOperations")
    void validUserCanAccessAuthenticatedOperations(String method, String path, int expectedStatus) throws Exception {
        String token = signedToken("123", "USER", TEST_ISSUER, Instant.now().plusSeconds(600), TEST_KEY);

        performOperation(method, path, token)
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                        .is(expectedStatus));
    }

    static Stream<Arguments> authenticatedUserOperations() {
        return Stream.of(
                Arguments.of("GET", "/api/events", 204),
                Arguments.of("GET", "/api/events/search", 204),
                Arguments.of("POST", "/api/events/1/book", 204),
                Arguments.of("GET", "/api/bookings/me", 200),
                Arguments.of("POST", "/api/bookings/1/cancel", 204));
    }

    @Test
    void unauthenticatedCallerCannotAccessAdministratorOperation() throws Exception {
        MvcResult result = mvc.perform(post("/api/events")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(401);
        assertThat(result.getResponse().getContentAsString()).isNotBlank();
        assertThat(objectMapper.readTree(result.getResponse().getContentAsString()).path("status").asInt())
                .isEqualTo(401);
    }

    @Test
    void defaultConfigurationDoesNotProvisionAnAdministrator() {
        assertThat(users.findByEmail("bootstrap-admin@example.test")).isEmpty();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ProbeEndpoints implements org.springframework.web.servlet.config.annotation.WebMvcConfigurer {
        @Override
        public void configurePathMatch(org.springframework.web.servlet.config.annotation.PathMatchConfigurer configurer) {
            // Keep the original authorization probes on their paths in this context only.
            configurer.addPathPrefix("/isolated", com.eventcraft.event.EventController.class::equals);
            configurer.addPathPrefix("/isolated-booking", com.eventcraft.booking.BookingController.class::equals);
        }

        @Bean
        SecurityProbeController securityProbeController() {
            return new SecurityProbeController();
        }
    }

    @RestController
    static class SecurityProbeController {
        @GetMapping("/api/bookings/me")
        Object currentUser(org.springframework.security.core.Authentication authentication) {
            return java.util.Map.of("subject", authentication.getName());
        }

        @GetMapping({"/api/events", "/api/events/search"})
        ResponseEntity<Void> listEvents() {
            return ResponseEntity.noContent().build();
        }

        @PostMapping("/api/events")
        ResponseEntity<Void> createEvent() {
            return ResponseEntity.noContent().build();
        }

        @PutMapping("/api/events/{id}")
        ResponseEntity<Void> updateEvent() {
            return ResponseEntity.noContent().build();
        }

        @DeleteMapping("/api/events/{id}")
        ResponseEntity<Void> deleteEvent() {
            return ResponseEntity.noContent().build();
        }

        @PostMapping("/api/events/{id}/add-seats")
        ResponseEntity<Void> addSeats() {
            return ResponseEntity.noContent().build();
        }

        @PostMapping("/api/events/{id}/book")
        ResponseEntity<Void> bookEvent() {
            return ResponseEntity.noContent().build();
        }

        @PostMapping("/api/bookings/{id}/cancel")
        ResponseEntity<Void> cancelBooking() {
            return ResponseEntity.noContent().build();
        }
    }

    private ResultActions jsonPost(String path, String body) throws Exception {
        return mvc.perform(post(path)
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions performOperation(String method, String path, String token) throws Exception {
        MockHttpServletRequestBuilder request = request(HttpMethod.valueOf(method), path)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .accept(MediaType.APPLICATION_JSON);
        if (!"GET".equals(method)) {
            request.with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}");
        }
        return mvc.perform(request);
    }

    private User createUser(String email) {
        String passwordHash = new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder()
                .encode(PASSWORD);
        return users.saveAndFlush(new User("Login Reader", email, passwordHash));
    }

    private static String uniqueEmail() {
        return "auth-red-" + UUID.randomUUID() + "@example.test";
    }

    private static String registrationBody(String name, String email, String password) {
        return new ObjectMapper().createObjectNode()
                .put("name", name)
                .put("email", email)
                .put("password", password)
                .toString();
    }

    private static String loginBody(String email, String password) {
        return new ObjectMapper().createObjectNode()
                .put("email", email)
                .put("password", password)
                .toString();
    }

    private int registrationStatus(CountDownLatch ready, CountDownLatch start, String body) throws Exception {
        ready.countDown();
        if (!start.await(5, java.util.concurrent.TimeUnit.SECONDS)) {
            throw new IllegalStateException("Concurrent registration test did not start.");
        }
        return mvc.perform(post("/api/auth/register")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn()
                .getResponse()
                .getStatus();
    }

    private static JwtDecoder testDecoder() {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(TEST_KEY)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(TEST_ISSUER));
        return decoder;
    }

    private static String signedToken(String subject, String role, String issuer, Instant expiresAt, SecretKey key) {
        return signedToken(subject, role, issuer, expiresAt, key, "eventcraft-api");
    }

    private static String signedToken(
            String subject, String role, String issuer, Instant expiresAt, SecretKey key, String audience) {
        Instant issuedAt = Instant.now().minusSeconds(1);
        if (!expiresAt.isAfter(issuedAt)) {
            issuedAt = expiresAt.minusSeconds(60);
        }
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject(subject)
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .audience(List.of(audience))
                .claim("role", role)
                .build();
        JwtEncoder encoder = new NimbusJwtEncoder(new ImmutableSecret<SecurityContext>(key));
        return encoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    private static String unsignedToken(String subject, String role, String issuer, Instant expiresAt) {
        ObjectMapper mapper = new ObjectMapper();
        try {
            String header = mapper.createObjectNode().put("alg", "none").put("typ", "JWT").toString();
            String payload = mapper.createObjectNode()
                    .put("iss", issuer)
                    .put("sub", subject)
                    .put("iat", Instant.now().getEpochSecond())
                    .put("exp", expiresAt.getEpochSecond())
                    .put("aud", "eventcraft-api")
                    .put("role", role)
                    .toString();
            Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
            return encoder.encodeToString(header.getBytes(StandardCharsets.UTF_8)) + "."
                    + encoder.encodeToString(payload.getBytes(StandardCharsets.UTF_8)) + ".";
        } catch (RuntimeException error) {
            throw error;
        }
    }

    private static String tamperRole(String token, String role) throws Exception {
        String[] parts = token.split("\\.");
        ObjectMapper mapper = new ObjectMapper();
        ObjectNode claims = (ObjectNode) mapper.readTree(Base64.getUrlDecoder().decode(parts[1]));
        claims.put("role", role);
        String payload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(mapper.writeValueAsBytes(claims));
        return parts[0] + "." + payload + "." + parts[2];
    }
}
