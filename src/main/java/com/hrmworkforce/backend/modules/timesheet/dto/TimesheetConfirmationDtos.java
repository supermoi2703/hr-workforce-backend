package com.hrmworkforce.backend.modules.timesheet.dto;

import com.hrmworkforce.backend.modules.timesheet.enums.ConfirmationKind;
import com.hrmworkforce.backend.modules.timesheet.enums.PeriodStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/*
 DTO xác nhận / thắc mắc bảng công tháng. month là chuỗi yyyy-MM.
 */
public final class TimesheetConfirmationDtos {

    // Tối đa bao nhiêu thắc mắc trả trong một lần xem (số đếm vẫn đủ).
    public static final int MAX_DISPUTES = 200;

    private TimesheetConfirmationDtos() {
    }

    public record RespondRequest(@NotNull ConfirmationKind kind, @Size(max = 1000) String note) {
    }

    public record HandleRequest(@Size(max = 1000) String note) {
    }

    // respondedPaidUnits: tổng công lúc trả lời. handledAt null = thắc mắc còn chờ HR.
    public record Confirmation(ConfirmationKind kind, String note, BigDecimal respondedPaidUnits, Instant respondedAt,
                               String handledNote, Instant handledAt) {
    }

    /*
     canRespond: tháng đã hết, kỳ còn mở và người có làm trong tháng chưa được chốt công. changed: tổng công hiện tại khác lúc trả
     lời. confirmation null khi chưa trả lời.
     */
    public record MyConfirmationResponse(String month, PeriodStatus status, boolean canRespond, BigDecimal paidUnits,
                                         boolean changed, Confirmation confirmation) {
    }

    public record Dispute(UUID id, UUID employeeId, String employeeCode, String name, String note,
                          BigDecimal respondedPaidUnits, BigDecimal paidUnits, Instant respondedAt, String handledNote,
                          String handledByName, Instant handledAt, UUID officeId, String officeName) {
    }

    public record OfficeDisputes(UUID officeId, String officeName, long disputed, long openDisputes) {
    }

    // Số người đếm trong phạm vi dữ liệu của HR. changed: đã xác nhận nhưng tổng công đổi sau đó.
    public record ConfirmationSummary(String month, long employees, long confirmed, long changed, long disputed,
                                      long openDisputes, List<Dispute> disputes, List<OfficeDisputes> offices) {
    }
}
