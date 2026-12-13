package com.eventcraft.auth;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.util.HashMap;
import java.util.Map;

import com.eventcraft.EventCraftApplication;
import com.eventcraft.user.Role;
import com.eventcraft.user.UserRepository;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(properties = {
        "eventcraft.admin.bootstrap.enabled=true",
        "eventcraft.admin.bootstrap.name=Bootstrap Administrator",
        "eventcraft.admin.bootstrap.email=bootstrap-admin@example.test",
        "eventcraft.admin.bootstrap.password=RedCheckpointOnlyPassword123!"
})
class AdminBootstrapRedTest {
    private static final String BOOTSTRAP_EMAIL = "bootstrap-admin@example.test";
    private static final String BOOTSTRAP_PASSWORD = "RedCheckpointOnlyPassword123!";
    private static final String EXISTING_USER_EMAIL = "existing-user@example.test";
    private static final String EXISTING_USER_PASSWORD = "ExistingUserOnlyPassword123!";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17-alpine").withDatabaseName("eventcraft_admin_red_test");

    @Autowired UserRepository users;
    @Autowired JdbcTemplate jdbc;

    @BeforeAll
    static void prepareExistingOrdinaryAccount() throws Exception {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();

        String passwordHash = new BCryptPasswordEncoder().encode(EXISTING_USER_PASSWORD);
        try (Connection connection = DriverManager.getConnection(
                        postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
                PreparedStatement statement = connection.prepareStatement("""
                        insert into users (name, email, password_hash, role)
                        values (?, ?, ?, 'USER')
                        """)) {
            statement.setString(1, "Existing Ordinary User");
            statement.setString(2, EXISTING_USER_EMAIL);
            statement.setString(3, passwordHash);
            statement.executeUpdate();
        }
    }

    @Test
    void explicitBootstrapCreatesAnAdministratorWithOnlyAHashedPassword(CapturedOutput output) {
        var administrator = users.findByEmail(BOOTSTRAP_EMAIL).orElse(null);
        assertThat(administrator).isNotNull();
        String passwordHash = jdbc.queryForObject(
                "select password_hash from users where email = ?", String.class, BOOTSTRAP_EMAIL);

        assertThat(administrator.getRole()).isEqualTo(Role.ADMIN);
        assertThat(passwordHash).startsWith("$2");
        assertThat(new BCryptPasswordEncoder().matches(BOOTSTRAP_PASSWORD, passwordHash)).isTrue();
        assertThat(passwordHash).isNotEqualTo(BOOTSTRAP_PASSWORD);
        assertThat(output).doesNotContain(BOOTSTRAP_PASSWORD).doesNotContain(passwordHash);
    }

    @Test
    void bootstrapNeverElevatesAnExistingOrdinaryUser() {
        Map<String, Object> properties = bootstrapProperties(EXISTING_USER_EMAIL);
        startProvisioningContext(properties);

        assertThat(users.findByEmail(EXISTING_USER_EMAIL)).hasValueSatisfying(
                user -> assertThat(user.getRole()).isEqualTo(Role.USER));
    }

    @Test
    void enabledBootstrapRejectsOversizedUnicodePassword() {
        Map<String, Object> properties = bootstrapProperties(BOOTSTRAP_EMAIL);
        properties.put("eventcraft.admin.bootstrap.password", "é".repeat(37));
        assertThatThrownBy(() -> startProvisioningContext(properties))
                .hasStackTraceContaining("eventcraft.admin.bootstrap.password");
    }

    @Test
    void explicitlyEnabledBootstrapFailsWhenRequiredCredentialsAreIncomplete() {
        Map<String, Object> properties = bootstrapProperties(BOOTSTRAP_EMAIL);
        properties.remove("eventcraft.admin.bootstrap.password");

        assertThatThrownBy(() -> startProvisioningContext(properties))
                .hasStackTraceContaining("eventcraft.admin.bootstrap.password");
    }

    private static Map<String, Object> bootstrapProperties(String email) {
        Map<String, Object> properties = new HashMap<>();
        properties.put("spring.datasource.url", postgres.getJdbcUrl());
        properties.put("spring.datasource.username", postgres.getUsername());
        properties.put("spring.datasource.password", postgres.getPassword());
        properties.put("eventcraft.admin.bootstrap.enabled", true);
        properties.put("eventcraft.admin.bootstrap.name", "Bootstrap Administrator");
        properties.put("eventcraft.admin.bootstrap.email", email);
        properties.put("eventcraft.admin.bootstrap.password", BOOTSTRAP_PASSWORD);
        properties.put("spring.main.web-application-type", WebApplicationType.NONE.name().toLowerCase());
        properties.put("spring.main.banner-mode", "off");
        return properties;
    }

    private static void startProvisioningContext(Map<String, Object> properties) {
        try (var context = new SpringApplicationBuilder(EventCraftApplication.class)
                .profiles("test")
                .properties(properties)
                .web(WebApplicationType.NONE)
                .run()) {
            assertThat(context.isActive()).isTrue();
        }
    }
}
