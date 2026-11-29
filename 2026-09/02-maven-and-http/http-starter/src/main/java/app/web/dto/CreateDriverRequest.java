package app.web.dto;

import jakarta.validation.constraints.*;

public record CreateDriverRequest(
        @Size(max = 64) @Pattern(regexp = "^$|^[A-Za-z0-9_-]+$", message = "must contain only letters, digits, '-' or '_'") String id,
        @NotBlank @Size(max = 100) String name,
        @NotBlank @Email @Size(max = 150) String email,
        @NotNull @Min(18) @Max(120) Integer age,
        @NotNull @Min(0) @Max(100) Integer experience,
        @NotNull Boolean hasDeposit
) {}
