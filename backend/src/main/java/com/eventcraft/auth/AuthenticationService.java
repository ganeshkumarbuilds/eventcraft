package com.eventcraft.auth;

import java.time.Instant;
import java.util.List;
import java.util.Locale;

import com.eventcraft.user.User;
import com.eventcraft.user.UserCredentialVerifier;
import com.eventcraft.user.UserRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class AuthenticationService {
    private final UserRepository users;
    private final UserCredentialVerifier credentialVerifier;
    private final PasswordHasher passwordHasher;
    private final JwtEncoder jwtEncoder;
    private final JwtProperties jwtProperties;

    public AuthenticationService(
            UserRepository users,
            UserCredentialVerifier credentialVerifier,
            PasswordHasher passwordHasher,
            JwtEncoder jwtEncoder,
            JwtProperties jwtProperties) {
        this.users = users;
        this.credentialVerifier = credentialVerifier;
        this.passwordHasher = passwordHasher;
        this.jwtEncoder = jwtEncoder;
        this.jwtProperties = jwtProperties;
    }

    public UserResponse register(RegistrationRequest request) {
        validatePassword(request.password());
        String email = normalizeEmail(request.email());
        if (users.findByEmail(email).isPresent()) {
            throw new RegistrationConflictException();
        }

        User user = new User(request.name(), email, passwordHasher.encode(request.password()));
        try {
            return UserResponse.from(users.saveAndFlush(user));
        } catch (DataIntegrityViolationException exception) {
            if (isEmailUniqueViolation(exception)) {
                throw new RegistrationConflictException();
            }
            throw exception;
        }
    }

    public LoginResponse login(LoginRequest request) {
        validatePassword(request.password());
        User user = credentialVerifier.authenticate(normalizeEmail(request.email()), request.password())
                .orElseThrow(InvalidCredentialsException::new);

        Instant issuedAt = Instant.now();
        Instant expiresAt = issuedAt.plusSeconds(jwtProperties.accessTokenTtlSeconds());
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(jwtProperties.issuer())
                .subject(user.getId().toString())
                .audience(List.of(jwtProperties.audience()))
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .claim("role", user.getRole().name())
                .build();
        String token = jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();

        return new LoginResponse(token, "Bearer", jwtProperties.accessTokenTtlSeconds(), UserResponse.from(user));
    }

    private static String normalizeEmail(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    private static void validatePassword(String password) {
        if (!PasswordHasher.isValid(password)) {
            throw new InvalidRequestException("Password must contain at least 12 characters and at most 72 UTF-8 bytes.");
        }
    }

    private static boolean isEmailUniqueViolation(Throwable exception) {
        Throwable cause = exception;
        while (cause != null) {
            if (cause instanceof org.hibernate.exception.ConstraintViolationException violation) {
                return "uq_users_email".equals(violation.getConstraintName());
            }
            cause = cause.getCause();
        }
        return false;
    }

    public record LoginResponse(String accessToken, String tokenType, long expiresIn, UserResponse user) {}
}
