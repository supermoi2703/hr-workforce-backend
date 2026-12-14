package com.hrmworkforce.backend.modules.timesheet.event;

import java.time.Instant;
import java.time.YearMonth;
import java.util.UUID;

public sealed interface TimesheetDisputeEvent {

    record Sent(UUID disputeId, UUID employeeId, UUID senderUserId, YearMonth month, Instant sentAt)
            implements TimesheetDisputeEvent {
    }

    record Handled(UUID disputeId, UUID employeeId, YearMonth month, Instant handledAt)
            implements TimesheetDisputeEvent {
    }
}
