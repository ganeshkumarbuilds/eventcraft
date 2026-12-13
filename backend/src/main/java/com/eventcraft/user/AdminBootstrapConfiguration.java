package com.eventcraft.user;

import java.util.Locale;
import java.util.stream.Collectors;

import com.eventcraft.auth.PasswordHasher;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataIntegrityViolationException;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AdminBootstrapProperties.class)
public class AdminBootstrapConfiguration {
    @Bean
    @ConditionalOnProperty(prefix = "eventcraft.admin.bootstrap", name = "enabled", havingValue = "true")
    ApplicationRunner provisionAdministrator(
            AdminBootstrapProperties properties,
            UserRepository users,
            PasswordHasher passwordHasher,
            Validator validator) {
        return new AdministratorProvisioner(properties, users, passwordHasher, validator);
    }

    private static final class AdministratorProvisioner implements ApplicationRunner {
        private final AdminBootstrapProperties properties;
        private final UserRepository users;
        private final PasswordHasher passwordHasher;
        private final Validator validator;

        private AdministratorProvisioner(
                AdminBootstrapProperties properties,
                UserRepository users,
                PasswordHasher passwordHasher,
                Validator validator) {
            this.properties = properties;
            this.users = users;
            this.passwordHasher = passwordHasher;
            this.validator = validator;
        }

        @Override
        public void run(ApplicationArguments arguments) {
            BootstrapCredentials credentials = new BootstrapCredentials(
                    properties.getName(), properties.getEmail() == null ? null : properties.getEmail().strip(),
                    properties.getPassword());
            var violations = validator.validate(credentials);
            if (!violations.isEmpty()) {
                String missingSettings = violations.stream()
                        .map(violation -> "eventcraft.admin.bootstrap." + violation.getPropertyPath())
                        .distinct()
                        .sorted()
                        .collect(Collectors.joining(", "));
                throw new IllegalStateException(
                        "Enabled administrator bootstrap has invalid configuration: " + missingSettings);
            }
            if (!PasswordHasher.isValid(credentials.password())) {
                throw new IllegalStateException(
                        "Invalid eventcraft.admin.bootstrap.password.");
            }

            String email = credentials.email().strip().toLowerCase(Locale.ROOT);
            if (users.findByEmail(email).isEmpty()) {
                User administrator = new User(
                        credentials.name().strip(),
                        email,
                        passwordHasher.encode(credentials.password()),
                        Role.ADMIN);
                try {
                    users.saveAndFlush(administrator);
                } catch (DataIntegrityViolationException conflict) {
                    // Another instance may have inserted the same address since the lookup.
                    if (!(conflict.getCause() instanceof org.hibernate.exception.ConstraintViolationException violation)
                            || !"uq_users_email".equals(violation.getConstraintName())) {
                        throw conflict;
                    }
                }
            }
        }
    }

    private record BootstrapCredentials(
            @NotBlank @Size(max = 100) String name,
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank String password) {}
}
