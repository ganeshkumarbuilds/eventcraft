package com.eventcraft.config;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductionDatabaseConfigurationTest {
    private static final String URL = "jdbc:postgresql://ep-example.region.aws.neon.tech/example"
            + "?sslmode=verify-full&channelBinding=require&connectTimeout=15";
    private final MockEnvironment env = new MockEnvironment()
            .withProperty("spring.datasource.url", "jdbc:postgresql://127.0.0.1:5433/dev")
            .withProperty("SPRING_DATASOURCE_URL", URL)
            .withProperty("SPRING_DATASOURCE_USERNAME", "placeholder-role")
            .withProperty("SPRING_DATASOURCE_PASSWORD", "placeholder-value");
    private final ProductionDatabaseConfiguration config = new ProductionDatabaseConfiguration();

    @ParameterizedTest
    @ValueSource(strings = {"SPRING_DATASOURCE_URL", "SPRING_DATASOURCE_USERNAME", "SPRING_DATASOURCE_PASSWORD"})
    void requiresEachProductionSettingBeforeOpeningAnyConnection(String key) {
        MapPropertySource settings = (MapPropertySource) env.getPropertySources().get("mockProperties");
        settings.getSource().remove(key);
        assertThatThrownBy(() -> config.dataSource(env)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(key);
        env.setProperty(key, " ");
        assertThatThrownBy(() -> config.dataSource(env)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(key);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "jdbc:postgresql://127.0.0.1:5433/dev?sslmode=require&channelBinding=require",
            "jdbc:postgresql://ep-example-pooler.aws.neon.tech/db?sslmode=require&channelBinding=require",
            "jdbc:postgresql://ep-example.aws.neon.tech/db?sslmode=disable&channelBinding=require",
            "jdbc:postgresql://ep-example.aws.neon.tech/db?sslmode=require&channel_binding=require",
            "jdbc:postgresql://ep-example.aws.neon.tech/db?sslmode=require&channelBinding=require&password=example"
    })
    void rejectsUnsafeTargetsBeforePoolStartup(String jdbcUrl) {
        env.setProperty("SPRING_DATASOURCE_URL", jdbcUrl);
        assertThatThrownBy(() -> config.dataSource(env)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageNotContaining(jdbcUrl);
    }

    @Test
    void retainsTheEntireDirectJdbcUrlWithoutStartingThePool() {
        try (HikariDataSource pool = config.dataSource(env)) {
            assertThat(pool.getJdbcUrl()).isEqualTo(URL);
            assertThat(pool.getHikariPoolMXBean()).isNull();
        }
    }
}
