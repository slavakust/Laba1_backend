package app.web.dto;

import jakarta.validation.constraints.*;

public record UpdateDriverRequest(
        @Size(max = 100) String name,
        @Email @Size(max = 150) String email,
        @Min(18) @Max(120) Integer age,
        @Min(0) @Max(100) Integer experience,
        Boolean hasDeposit
) {}
