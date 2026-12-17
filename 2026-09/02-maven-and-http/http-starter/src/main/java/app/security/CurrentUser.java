package app.security;

import app.model.Role;

public record CurrentUser(String id, String username, Role role) {
    public boolean isAdmin() {
        return role == Role.ADMIN;
    }
}
