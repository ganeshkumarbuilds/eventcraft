package com.eventcraft.config;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Set;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.util.MultiValueMap;
import org.springframework.web.util.UriComponentsBuilder;

@Configuration(proxyBeanMethods = false)
@Profile("prod")
class ProductionDatabaseConfiguration {
    @Bean
    @ConfigurationProperties("spring.datasource.hikari")
    HikariDataSource dataSource(Environment env) {
        String url = required(env, "SPRING_DATASOURCE_URL");
        String username = required(env, "SPRING_DATASOURCE_USERNAME");
        String password = required(env, "SPRING_DATASOURCE_PASSWORD");
        if (!isDirectSecureNeonUrl(url)) {
            throw new IllegalArgumentException("SPRING_DATASOURCE_URL must be a direct Neon JDBC URL with TLS "
                    + "and channelBinding=require. Supply credentials separately.");
        }
        HikariDataSource pool = new HikariDataSource();
        pool.setJdbcUrl(url);
        pool.setUsername(username);
        pool.setPassword(password);
        return pool;
    }

    private static String required(Environment env, String key) {
        String value = env.getProperty(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing required production setting " + key);
        }
        return value;
    }

    private static boolean isDirectSecureNeonUrl(String url) {
        if (!url.startsWith("jdbc:postgresql://")) {
            return false;
        }
        try {
            URI uri = new URI(url.substring("jdbc:".length()));
            String host = uri.getHost();
            if (host == null || !host.endsWith(".neon.tech") || host.split("\\.")[0].endsWith("-pooler")
                    || uri.getUserInfo() != null || uri.getFragment() != null || uri.getPath().length() <= 1) {
                return false;
            }
            MultiValueMap<String, String> options = UriComponentsBuilder.fromUri(uri).build().getQueryParams();
            List<String> tls = options.getOrDefault("sslmode", List.of());
            return tls.size() == 1 && tls.get(0) != null
                    && Set.of("require", "verify-ca", "verify-full").contains(tls.get(0))
                    && List.of("require").equals(options.get("channelBinding"))
                    && !options.containsKey("user") && !options.containsKey("password");
        } catch (URISyntaxException | IllegalArgumentException invalidUrl) {
            return false;
        }
    }
}
