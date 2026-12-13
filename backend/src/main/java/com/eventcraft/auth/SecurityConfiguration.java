package com.eventcraft.auth;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import com.eventcraft.user.Role;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.nimbusds.jose.proc.SecurityContext;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
@EnableConfigurationProperties({JwtProperties.class, CorsProperties.class})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class SecurityConfiguration {
    @Bean
    SecretKey jwtSigningKey(JwtProperties properties) {
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(properties.signingKey());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new IllegalStateException("eventcraft.security.jwt.signing-key must be valid Base64.", exception);
        }
        if (keyBytes.length < 32) {
            throw new IllegalStateException(
                    "eventcraft.security.jwt.signing-key must decode to at least 32 bytes.");
        }
        requireText(properties.issuer(), "eventcraft.security.jwt.issuer");
        requireText(properties.audience(), "eventcraft.security.jwt.audience");
        if (properties.accessTokenTtlSeconds() < 1 || properties.accessTokenTtlSeconds() > 86400) {
            throw new IllegalStateException(
                    "eventcraft.security.jwt.access-token-ttl-seconds must be between 1 and 86400.");
        }
        return new SecretKeySpec(keyBytes, "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey jwtSigningKey) {
        return new NimbusJwtEncoder(new ImmutableSecret<SecurityContext>(jwtSigningKey));
    }

    @Bean
    JwtDecoder jwtDecoder(SecretKey jwtSigningKey, JwtProperties properties) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(jwtSigningKey)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        OAuth2TokenValidator<Jwt> issuerAndTimeValidator = new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(Duration.ZERO), new JwtIssuerValidator(properties.issuer()));
        OAuth2TokenValidator<Jwt> contractValidator = jwt -> {
            boolean validAudience = jwt.getAudience() != null && jwt.getAudience().contains(properties.audience());
            boolean validSubject = isNumericUserId(jwt.getSubject());
            Object role = jwt.getClaims().get("role");
            boolean validRole = Role.USER.name().equals(role) || Role.ADMIN.name().equals(role);
            Instant issuedAt = jwt.getIssuedAt();
            boolean validIssueTime = issuedAt != null && !issuedAt.isAfter(Instant.now());
            boolean validExpiry = jwt.getExpiresAt() != null && jwt.getExpiresAt().isAfter(Instant.now());
            if (validAudience && validSubject && validRole && validIssueTime && validExpiry) {
                return OAuth2TokenValidatorResult.success();
            }
            return OAuth2TokenValidatorResult.failure(
                    new OAuth2Error("invalid_token", "The token does not meet the access-token contract.", null));
        };
        decoder.setJwtValidator(
                new DelegatingOAuth2TokenValidator<>(issuerAndTimeValidator, contractValidator));
        return decoder;
    }

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http, ObjectMapper objectMapper, JwtDecoder jwtDecoder) throws Exception {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthorityPrefix("ROLE_");
        authorities.setAuthoritiesClaimName("role");
        JwtAuthenticationConverter authenticationConverter = new JwtAuthenticationConverter();
        authenticationConverter.setJwtGrantedAuthoritiesConverter(authorities);

        http.csrf(csrf -> csrf.disable())
                .cors(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((request, response, error) -> writeProblem(
                                objectMapper,
                                response,
                                HttpStatus.UNAUTHORIZED,
                                "Authentication is required."))
                        .accessDeniedHandler((request, response, error) -> writeProblem(
                                objectMapper,
                                response,
                                HttpStatus.FORBIDDEN,
                                "You do not have permission to access this resource.")))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login")
                        .permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/events", "/api/events/*/add-seats")
                        .hasRole(Role.ADMIN.name())
                        .requestMatchers(HttpMethod.PUT, "/api/events/*")
                        .hasRole(Role.ADMIN.name())
                        .requestMatchers(HttpMethod.DELETE, "/api/events/*")
                        .hasRole(Role.ADMIN.name())
                        .requestMatchers(HttpMethod.GET, "/api/events", "/api/events/search")
                        .hasAnyRole(Role.USER.name(), Role.ADMIN.name())
                        .requestMatchers(HttpMethod.POST, "/api/events/*/book")
                        .hasAnyRole(Role.USER.name(), Role.ADMIN.name())
                        .requestMatchers(HttpMethod.GET, "/api/bookings/me")
                        .hasAnyRole(Role.USER.name(), Role.ADMIN.name())
                        .requestMatchers(HttpMethod.POST, "/api/bookings/*/cancel")
                        .hasAnyRole(Role.USER.name(), Role.ADMIN.name())
                        .anyRequest()
                        .denyAll())
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .jwt(jwt -> jwt.decoder(jwtDecoder).jwtAuthenticationConverter(authenticationConverter))
                        .authenticationEntryPoint((request, response, error) -> writeProblem(
                                objectMapper,
                                response,
                                HttpStatus.UNAUTHORIZED,
                                "Authentication is required.")));
        return http.build();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(CorsProperties properties) {
        List<String> origins = parseOrigins(properties.allowedOrigins());
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(origins);
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept"));
        cors.setAllowCredentials(false);
        cors.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", cors);
        return source;
    }

    private static List<String> parseOrigins(String allowedOrigins) {
        if (allowedOrigins == null || allowedOrigins.isBlank()) {
            throw new IllegalStateException("eventcraft.security.cors.allowed-origins must not be blank.");
        }
        List<String> origins = Arrays.stream(allowedOrigins.split(","))
                .map(String::strip)
                .peek(SecurityConfiguration::validateOrigin)
                .distinct()
                .toList();
        if (origins.isEmpty()) {
            throw new IllegalStateException("eventcraft.security.cors.allowed-origins must not be blank.");
        }
        return origins;
    }

    private static void validateOrigin(String origin) {
        try {
            URI uri = URI.create(origin);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if ("*".equals(origin)
                    || !(("http".equals(scheme) || "https".equals(scheme))
                            && uri.getHost() != null
                            && uri.getUserInfo() == null
                            && (uri.getPath().isEmpty() || "/".equals(uri.getPath()))
                            && uri.getQuery() == null
                            && uri.getFragment() == null)) {
                throw new IllegalStateException(
                        "eventcraft.security.cors.allowed-origins must contain exact HTTP(S) origins.");
            }
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException(
                    "eventcraft.security.cors.allowed-origins must contain valid HTTP(S) origins.", exception);
        }
    }

    private static boolean isNumericUserId(String subject) {
        if (subject == null || !subject.matches("[1-9][0-9]{0,18}")) {
            return false;
        }
        try {
            return Long.parseLong(subject) > 0;
        } catch (NumberFormatException exception) {
            return false;
        }
    }

    private static void requireText(String value, String propertyName) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(propertyName + " must not be blank.");
        }
    }

    private static void writeProblem(
            ObjectMapper objectMapper,
            HttpServletResponse response,
            HttpStatus status,
            String detail) throws java.io.IOException {
        org.springframework.http.ProblemDetail problem = org.springframework.http.ProblemDetail.forStatusAndDetail(
                status, detail);
        response.setStatus(status.value());
        response.setContentType("application/problem+json");
        objectMapper.writeValue(response.getOutputStream(), problem);
    }
}
