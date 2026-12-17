package app.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @Size(max = 64) @Pattern(regexp = "^$|^[A-Za-z0-9_-]+$", message = "must contain only letters, digits, '-' or '_'") String id,
        @NotBlank @Size(min = 3, max = 64) @Pattern(regexp = "^[A-Za-z0-9._-]+$", message = "must contain only letters, digits, '.', '-' or '_'") String username,
        @NotBlank @Size(min = 6, max = 100) String password
) {}
