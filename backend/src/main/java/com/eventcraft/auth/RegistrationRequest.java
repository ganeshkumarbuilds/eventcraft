package com.eventcraft.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegistrationRequest(
        @NotBlank @Size(max = 100) String name,
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank String password) {
    public RegistrationRequest {
        if (name != null) {
            name = name.strip();
        }
        if (email != null) {
            email = email.strip();
        }
    }
}
