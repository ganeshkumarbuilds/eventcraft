package com.eventcraft.user;

import java.util.Optional;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class UserCredentialVerifier {
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final String dummyHash;

    public UserCredentialVerifier(UserRepository users, PasswordEncoder passwordEncoder) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.dummyHash = passwordEncoder.encode(java.util.UUID.randomUUID().toString());
    }

    public Optional<User> authenticate(String email, String password) {
        Optional<User> account = users.findByEmail(email);
        if (account.isEmpty()) {
            // Perform the same BCrypt work for unknown accounts.
            passwordEncoder.matches(password, dummyHash);
            return Optional.empty();
        }
        return account.filter(user -> user.matchesPassword(password, passwordEncoder));
    }
}
