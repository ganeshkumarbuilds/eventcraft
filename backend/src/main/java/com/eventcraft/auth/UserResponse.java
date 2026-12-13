package com.eventcraft.auth;

import com.eventcraft.user.Role;
import com.eventcraft.user.User;

public record UserResponse(Long id, String name, String email, Role role) {
    static UserResponse from(User user) {
        return new UserResponse(user.getId(), user.getName(), user.getEmail(), user.getRole());
    }
}
