package com.hrmworkforce.backend.modules.attendance.dto;

import com.hrmworkforce.backend.modules.attendance.entity.AttendancePunch;
import com.hrmworkforce.backend.modules.attendance.enums.PunchSource;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.face.enums.MatchLevel;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

public final class AttendanceDtos {

    private AttendanceDtos() {
    }

    public record EmployeeRef(UUID id, String employeeCode, String fullName) {

        public static EmployeeRef of(EmployeeSummary employee) {
            return employee == null ? null : new EmployeeRef(employee.id(), employee.employeeCode(), employee.fullName());
        }
    }

    public record PunchResponse(UUID id, EmployeeRef employee, LocalDate workDate, Instant punchedAt,
                                PunchSource source, BigDecimal matchScore, MatchLevel matchLevel,
                                boolean userConfirmed, UUID photoFileId, UUID kioskDeviceId, boolean outsideNetwork) {

        public static PunchResponse of(AttendancePunch punch, EmployeeSummary employee, boolean showPhoto) {
            EmployeeRef ref = employee != null ? EmployeeRef.of(employee) : new EmployeeRef(punch.getEmployeeId(), null, null);
            return new PunchResponse(punch.getId(), ref, punch.getWorkDate(), punch.getPunchedAt(), punch.getSource(),
                    punch.getMatchScore(), punch.getMatchLevel(), punch.isUserConfirmed(),
                    showPhoto ? punch.getPhotoFileId() : null,
                    punch.getKioskDeviceId(), punch.isOutsideNetwork());
        }

        public static PunchResponse forKiosk(AttendancePunch punch, EmployeeRef employee) {
            return new PunchResponse(punch.getId(), employee, punch.getWorkDate(), punch.getPunchedAt(), punch.getSource(),
                    punch.getMatchScore(), punch.getMatchLevel(), punch.isUserConfirmed(), null,
                    punch.getKioskDeviceId(), punch.isOutsideNetwork());
        }
    }

    public enum ScanStatus {
        // Đã ghi một lần chấm.
        RECORDED,
        // Cùng người vừa chấm trong khoảng chặn trùng: không ghi thêm, trả lần chấm trước.
        DUPLICATE,
        // Khớp vừa: kiosk hỏi "Đây có phải bạn không?" rồi gọi API xác nhận kèm confirmationId.
        CONFIRM_REQUIRED,
        // Không nhận diện được (hoặc người chấm chọn "Không phải tôi").
        NOT_RECOGNIZED
    }

    /*
     Kết quả một lần quét.
     @param score     điểm cosine của người khớp nhất (0..1), để hiện "độ khớp" trên màn hình
     @param punch     lần chấm vừa ghi (RECORDED) hoặc lần chấm trước đó (DUPLICATE)
     @param timingMs  thời gian xử lý ở face-service và tổng thời gian ở backend
     */
    public record ScanResponse(ScanStatus status, EmployeeRef employee, double score, MatchLevel level,
                               UUID confirmationId, Instant confirmationExpiresAt, PunchResponse punch,
                               Map<String, Double> timingMs) {
    }

    public record ConfirmationRequest(boolean accepted) {
    }
}
