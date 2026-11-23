package com.hrmworkforce.backend.modules.overtime.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.hrmworkforce.backend.modules.calendar.enums.DayType;
import com.hrmworkforce.backend.modules.overtime.enums.OvertimeCloseReason;
import com.hrmworkforce.backend.modules.overtime.enums.OvertimeKind;
import com.hrmworkforce.backend.modules.overtime.enums.OvertimeStatus;
import com.hrmworkforce.backend.modules.overtime.enums.PunchIssue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/*
 DTO của API làm thêm giờ (hợp đồng: docs/de-xuat/ot-kpi-api.md). Giờ gửi lên là giờ địa phương của văn phòng người làm
 trong ngày workDate, dạng HH:mm; endTime không sau startTime nghĩa là sang hôm sau. Không có số tiền nào ở đây.
 */
public final class OvertimeDtos {

    private OvertimeDtos() {
    }

    // PM giao làm thêm cho người đang làm task.
    public record AssignRequest(@NotNull UUID employeeId, @NotNull UUID taskId, @NotNull LocalDate workDate,
                                @NotNull @JsonFormat(pattern = "HH:mm") LocalTime startTime,
                                @NotNull @JsonFormat(pattern = "HH:mm") LocalTime endTime,
                                @Size(max = 500) String reason) {
    }

    // Nhân viên khai làm thêm. Bỏ trống cả hai giờ thì hệ thống điền từ lần chấm (như claim-draft).
    public record ClaimRequest(@NotNull UUID taskId, @NotNull LocalDate workDate,
                               @JsonFormat(pattern = "HH:mm") LocalTime startTime,
                               @JsonFormat(pattern = "HH:mm") LocalTime endTime,
                               @Size(max = 500) String reason) {
    }

    public record ReasonRequest(@Size(max = 500) String reason) {
    }

    /*
     Một phiếu. paidMinutes* null khi chưa tính; pendingHrDecision: số lần chấm lẻ, chờ HR. canAccept / canDecline /
     canCancel tính cho người đang gọi. Thêm ngoài hợp đồng: employeeCode, punchIssue, closeReason, responseNote,
     warnings (chỉ có khi vừa tạo, vd OT_MONTH_CAP khi overtime.enforce_caps = false).
     */
    public record OvertimeRequestResponse(UUID id, OvertimeKind kind, OvertimeStatus status, UUID employeeId,
                                          String employeeCode, String employeeName, UUID projectId,
                                          String projectName, UUID taskId, String taskKey, String taskTitle,
                                          LocalDate workDate, Instant startAt, Instant endAt, int plannedMinutes,
                                          String reason, UUID createdById, String createdByName,
                                          Instant respondedAt, UUID approvalRequestId, DayType dayType,
                                          Integer paidMinutesNormal, Integer paidMinutesNight,
                                          boolean pendingHrDecision, Instant settledAt, Instant createdAt,
                                          boolean canAccept, boolean canDecline, boolean canCancel,
                                          PunchIssue punchIssue, OvertimeCloseReason closeReason,
                                          String responseNote, List<String> warnings) {
    }

    /*
     Mức đã dùng của một người: phút làm thêm đang giữ chỗ trong tháng / năm của date (phiếu đã tính lấy giờ thật), trần,
     số phút còn được đăng ký trong ngày date (trần ngày theo loại ngày trừ phút đã giữ chỗ ngày đó), giờ kết thúc riêng
     của ngày đó (null nếu ngày nghỉ).
     */
    public record OvertimeUsage(int usedMonthMinutes, int usedYearMinutes, int monthCapMinutes, int yearCapMinutes,
                                int maxDayMinutes, @JsonFormat(pattern = "HH:mm") LocalTime scheduledEnd,
                                boolean enforceCaps) {
    }

    public record MyOvertime(List<OvertimeRequestResponse> items, OvertimeUsage usage) {
    }

    public record DraftTask(UUID taskId, String taskKey, String taskTitle, UUID projectId, String projectName) {
    }

    /*
     Gợi ý khai báo cho một ngày. suggestedStart / suggestedEnd null khi không có khoảng có mặt nào sau giờ làm (hoặc số
     lần chấm lẻ). deadline: ngày cuối còn khai được; withinWindow: hôm nay còn khai được.
     */
    public record ClaimDraft(LocalDate workDate, @JsonFormat(pattern = "HH:mm") LocalTime suggestedStart,
                             @JsonFormat(pattern = "HH:mm") LocalTime suggestedEnd, boolean withinWindow,
                             LocalDate deadline, List<DraftTask> tasks, DayType dayType,
                             @JsonFormat(pattern = "HH:mm") LocalTime scheduledEnd, List<Instant> punches,
                             int suggestedMinutes) {
    }
}
