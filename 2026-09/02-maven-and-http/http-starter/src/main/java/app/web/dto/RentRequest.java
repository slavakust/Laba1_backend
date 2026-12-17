package app.web.dto;

import jakarta.validation.constraints.*;

public record RentRequest(
        @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9_-]+$", message = "must contain only letters, digits, '-' or '_'") String driverId
) {}
