package app.web.dto;

import java.time.Instant;

public record RentalResponse(
        String id,
        boolean active,
        Long hours,
        Double distance,
        Double totalCost,
        Instant startedAt,
        Instant endedAt,
        CarSummary car,
        DriverSummary driver
) {}
