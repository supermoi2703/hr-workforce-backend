package com.hrmworkforce.backend.modules.payroll.dto;

import com.hrmworkforce.backend.modules.employee.enums.EmployeeLevel;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public final class PerformanceRateDtos {

    private PerformanceRateDtos() {
    }

    public record CreateRequest(
            @NotNull EmployeeLevel level,
            UUID positionId,
            @NotNull @PositiveOrZero @Digits(integer = 15, fraction = 0) BigDecimal amount,
            @NotNull LocalDate effectiveFrom
    ) {
    }

    public record RateView(UUID id, EmployeeLevel level, UUID positionId, BigDecimal amount,
                           LocalDate effectiveFrom, boolean active) {
    }
}
