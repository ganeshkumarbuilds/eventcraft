package com.eventcraft.auth;

final class InvalidCredentialsException extends RuntimeException {
    InvalidCredentialsException() {
        super("Invalid email or password.");
    }
}
