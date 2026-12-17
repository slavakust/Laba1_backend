package app.web.dto;

import jakarta.validation.constraints.*;

public record ReturnRequest(
        @Min(1) @Max(10000) Long hours,
        @DecimalMin("0") @DecimalMax("1000000") Double distance
) {}
