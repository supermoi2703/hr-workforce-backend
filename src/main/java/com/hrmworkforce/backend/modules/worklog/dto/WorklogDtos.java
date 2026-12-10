package com.hrmworkforce.backend.modules.worklog.dto;

import com.hrmworkforce.backend.modules.worklog.enums.WorklogOtState;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public final class WorklogDtos {

    private WorklogDtos() {
    }

    public record WorklogRequest(
            @NotNull LocalDate workDate,
            @NotNull @Min(15) @Max(960) Integer minutes,
            @Size(max = 500) String note,
            @Min(0) @Max(100000) Integer remainingMinutes) {
    }

    public record WorklogResponse(UUID id, UUID employeeId, String employeeName, LocalDate workDate, int minutes, String note,
                                  boolean mine, boolean canDelete, Instant createdAt, WorklogOtState otState, int overCapMinutes) {
    }
}
