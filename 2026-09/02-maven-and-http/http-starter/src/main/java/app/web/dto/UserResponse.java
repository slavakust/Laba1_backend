package app.web.dto;

import app.model.Role;

public record UserResponse(
        String id,
        String username,
        Role role
) {}
