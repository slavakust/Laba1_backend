package app.web.dto;

import jakarta.validation.constraints.*;

public record UpdateCarRequest(
        @Size(max = 100) String brand,
        @Size(max = 100) String model,
        @Size(max = 32) String plateNumber,
        @Min(1990) @Max(2100) Integer productionYear,
        @DecimalMin("0") @DecimalMax("10000000") Double mileage
) {}
