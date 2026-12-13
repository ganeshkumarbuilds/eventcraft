package com.eventcraft.auth;

final class RegistrationConflictException extends RuntimeException {
    RegistrationConflictException() {
        super("An account with this email already exists.");
    }
}
