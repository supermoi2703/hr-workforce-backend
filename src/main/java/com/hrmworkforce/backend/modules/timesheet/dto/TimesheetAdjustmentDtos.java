package com.hrmworkforce.backend.modules.timesheet.dto;

import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetChangeLog.Action;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public final class TimesheetAdjustmentDtos {

    private TimesheetAdjustmentDtos() {
    }

    public record AdjustmentRequest(UUID employeeId, LocalDate date, BigDecimal paidUnits, String checkIn,
                                    String checkOut, Boolean clear, String reason, UUID currentAdjustmentId) {
    }

    public record AdjustmentResponse(UUID adjustmentId, TimesheetDayView day) {
    }

    public record HistorySnapshot(String status, BigDecimal paidUnits, Instant firstIn, Instant lastOut,
                                  Integer lateMinutes) {
    }

    public record HistoryItem(Instant at, Action action, String actorName, String reason,
                              HistorySnapshot before, HistorySnapshot after) {
    }
}
