package app.web.dto;

import jakarta.validation.constraints.NotNull;

public record UpdateDepositRequest(
        @NotNull Boolean hasDeposit
) {}
