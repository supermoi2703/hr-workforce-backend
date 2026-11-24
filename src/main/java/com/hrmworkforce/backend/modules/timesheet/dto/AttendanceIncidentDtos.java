package com.hrmworkforce.backend.modules.timesheet.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public final class AttendanceIncidentDtos {

    private AttendanceIncidentDtos() {
    }

    public enum Status { ACTIVE, CANCELLED }

    public record CreateRequest(UUID officeId, OffsetDateTime startAt, OffsetDateTime endAt, String reason) {
    }

    public record CancelRequest(String reason) {
    }

    public record CreateResponse(UUID id, int affectedEmployees, int affectedDays) {
    }

    public record CancelResponse(UUID id, Status status, int affectedDays) {
    }

    public record IncidentView(UUID id, UUID officeId, String officeName, OffsetDateTime startAt, OffsetDateTime endAt,
                               String reason, Status status, String createdByName, OffsetDateTime createdAt,
                               String cancelReason) {
    }
}
