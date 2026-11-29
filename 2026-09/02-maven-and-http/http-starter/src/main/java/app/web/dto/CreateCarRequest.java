package app.web.dto;

import app.model.CarType;
import jakarta.validation.constraints.*;

public record CreateCarRequest(
        @Size(max = 64) @Pattern(regexp = "^$|^[A-Za-z0-9_-]+$", message = "must contain only letters, digits, '-' or '_'") String id,
        @NotBlank @Size(max = 100) String brand,
        @NotBlank @Size(max = 100) String model,
        @NotBlank @Size(max = 32) String plateNumber,
        @NotNull @Min(1990) @Max(2100) Integer productionYear,
        @NotNull @DecimalMin("0") @DecimalMax("10000000") Double mileage,
        @NotNull CarType type
) {}
