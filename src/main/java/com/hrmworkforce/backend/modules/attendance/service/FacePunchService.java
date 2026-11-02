package com.hrmworkforce.backend.modules.attendance.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.modules.attendance.dto.AttendanceDtos.EmployeeRef;
import com.hrmworkforce.backend.modules.attendance.dto.AttendanceDtos.PunchResponse;
import com.hrmworkforce.backend.modules.attendance.dto.AttendanceDtos.ScanResponse;
import com.hrmworkforce.backend.modules.attendance.dto.AttendanceDtos.ScanStatus;
import com.hrmworkforce.backend.modules.attendance.enums.PunchSource;
import com.hrmworkforce.backend.modules.attendance.service.AttendancePunchService.NewPunch;
import com.hrmworkforce.backend.modules.attendance.service.AttendancePunchService.Recorded;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.face.enums.MatchLevel;
import com.hrmworkforce.backend.modules.face.service.FaceRecognitionService;
import com.hrmworkforce.backend.modules.face.service.FaceRecognitionService.Recognition;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/*
 Chấm công bằng khuôn mặt (docs/06 B1):
  - Kiosk (1:N): khớp cao → chấm luôn; khớp vừa → hỏi "Đây có phải bạn không?"; khớp thấp → không lưu gì.
  - Cá nhân (1:1, đã đăng nhập): chỉ khớp cao mới chấm; không có xác nhận vì người chấm chính là người được so.
 Ảnh chỉ được lưu khi có lần chấm mới (khớp cao, hoặc khớp vừa đã xác nhận).
 */
@Service
@RequiredArgsConstructor
public class FacePunchService {

    private final FaceRecognitionService recognitionService;
    private final AttendancePunchService punchService;
    private final PendingConfirmations pendingConfirmations;
    private final EmployeeQueryService employeeQueryService;

    public ScanResponse kioskScan(byte[] image, AuthenticatedUser operator, String clientIp) {
        long started = System.nanoTime();
        Recognition recognition = recognitionService.identify(image);
        Map<String, Double> timing = timing(recognition, started);
        EmployeeRef employee = recognition.employeeId() == null ? null
                : EmployeeRef.of(employeeQueryService.findById(recognition.employeeId()).orElse(null));

        return switch (recognition.level()) {
            case HIGH -> {
                Recorded recorded = punchService.record(new NewPunch(recognition.employeeId(), PunchSource.KIOSK,
                        recognition.score(), MatchLevel.HIGH, false, recognition.face().thumbnailWebp(), clientIp,
                        operator.userId()));
                yield recordedResponse(recorded, employee, recognition, timing(recognition, started));
            }
            case MEDIUM -> {
                PendingConfirmations.Pending pending = pendingConfirmations.create(recognition.employeeId(),
                        recognition.score(), recognition.face().thumbnailWebp(), operator.userId(), clientIp);
                yield new ScanResponse(ScanStatus.CONFIRM_REQUIRED, employee, round(recognition.score()),
                        MatchLevel.MEDIUM, pending.id(), pending.expiresAt(), null, timing);
            }
            // Khớp thấp: không tiết lộ người gần giống nhất.
            case LOW -> new ScanResponse(ScanStatus.NOT_RECOGNIZED, null, round(recognition.score()), MatchLevel.LOW,
                    null, null, null, timing);
        };
    }

    public ScanResponse kioskConfirm(UUID confirmationId, boolean accepted) {
        PendingConfirmations.Pending pending = pendingConfirmations.take(confirmationId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PUNCH_CONFIRMATION_NOT_FOUND));
        EmployeeRef employee = EmployeeRef.of(employeeQueryService.findById(pending.employeeId()).orElse(null));
        if (!accepted) {
            return new ScanResponse(ScanStatus.NOT_RECOGNIZED, null, round(pending.score()), MatchLevel.MEDIUM,
                    null, null, null, Map.of());
        }
        Recorded recorded = punchService.record(new NewPunch(pending.employeeId(), PunchSource.KIOSK, pending.score(),
                MatchLevel.MEDIUM, true, pending.photoWebp(), pending.clientIp(), pending.recordedBy()));
        return new ScanResponse(recorded.duplicate() ? ScanStatus.DUPLICATE : ScanStatus.RECORDED, employee,
                round(pending.score()), MatchLevel.MEDIUM, null, null, punchService.toResponse(recorded.punch()), Map.of());
    }

    public ScanResponse personalPunch(byte[] image, AuthenticatedUser currentUser, String clientIp) {
        UUID employeeId = currentUser.employee()
                .orElseThrow(() -> new BusinessException(ErrorCode.EMPLOYEE_PROFILE_REQUIRED));
        long started = System.nanoTime();
        Recognition recognition = recognitionService.verify(employeeId, image);
        if (recognition.level() != MatchLevel.HIGH) {
            throw new BusinessException(ErrorCode.FACE_NOT_MATCHED,
                    "score=%.2f: the face does not match the registered face".formatted(recognition.score()));
        }
        EmployeeRef employee = EmployeeRef.of(employeeQueryService.findById(employeeId).orElse(null));
        Recorded recorded = punchService.record(new NewPunch(employeeId, PunchSource.WEB, recognition.score(),
                MatchLevel.HIGH, false, recognition.face().thumbnailWebp(), clientIp, currentUser.userId()));
        return recordedResponse(recorded, employee, recognition, timing(recognition, started));
    }

    private ScanResponse recordedResponse(Recorded recorded, EmployeeRef employee, Recognition recognition,
                                          Map<String, Double> timing) {
        PunchResponse punch = punchService.toResponse(recorded.punch());
        return new ScanResponse(recorded.duplicate() ? ScanStatus.DUPLICATE : ScanStatus.RECORDED, employee,
                round(recognition.score()), recognition.level(), null, null, punch, timing);
    }

    private static Map<String, Double> timing(Recognition recognition, long startedNanos) {
        Map<String, Double> timing = new HashMap<>();
        Double faceServiceTotal = recognition.face().timingMs().get("total");
        if (faceServiceTotal != null) {
            timing.put("faceService", faceServiceTotal);
        }
        timing.put("backendTotal", Math.round((System.nanoTime() - startedNanos) / 100_000.0) / 10.0);
        return timing;
    }

    private static double round(double score) {
        return Math.round(score * 10000) / 10000.0;
    }
}
