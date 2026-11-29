package app.web.dto;

import java.time.Instant;

public record RentalSummary(
        String id,
        String carId,
        String carBrand,
        String carModel,
        boolean active,
        Double totalCost,
        Instant startedAt,
        Instant endedAt
) {}
