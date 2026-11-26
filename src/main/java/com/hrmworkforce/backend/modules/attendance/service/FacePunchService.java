package com.hrmworkforce.backend.modules.attendance.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.modules.attendance.dto.AttendanceDtos.EmployeeRef;
import com.hrmworkforce.backend.modules.attendance.dto.AttendanceDtos.PunchResponse;
import com.hrmworkforce.backend.modules.attendance.dto.AttendanceDtos.ScanResponse;
import com.hrmworkforce.backend.modules.attendance.dto.AttendanceDtos.ScanStatus;
import com.hrmworkforce.backend.modules.attendance.enums.PunchSource;
import com.hrmworkforce.backend.modules.attendance.security.KioskDevicePrincipal;
import com.hrmworkforce.backend.modules.attendance.service.AttendancePunchService.NewPunch;
import com.hrmworkforce.backend.modules.attendance.service.AttendancePunchService.Recorded;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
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
 Người đã nghỉ việc (TERMINATED) coi như không nhận ra, kể cả khi mẫu khuôn mặt còn hiệu lực (rà soát A1 #8).
 */
@Service
@RequiredArgsConstructor
public class FacePunchService {

    private final FaceRecognitionService recognitionService;
    private final AttendancePunchService punchService;
    private final PendingConfirmations pendingConfirmations;
    private final EmployeeQueryService employeeQueryService;
    private final KioskNetworkService network;

    public ScanResponse kioskScan(byte[] image, KioskDevicePrincipal device, String clientIp) {
        boolean outsideNetwork = network.outsideNetwork(device.officeId(), clientIp);
        long started = System.nanoTime();
        Recognition recognition = recognitionService.identify(image, employeeQueryService.idsInOffice(device.officeId()));
        Map<String, Double> timing = timing(recognition, started);
        EmployeeSummary found = recognition.level() == MatchLevel.LOW ? null
                : employeeQueryService.findById(recognition.employeeId()).orElse(null);
        if (hasLeft(found)) {
            return new ScanResponse(ScanStatus.NOT_RECOGNIZED, null, round(recognition.score()), MatchLevel.LOW,
                    null, null, null, timing);
        }
        EmployeeRef employee = EmployeeRef.of(found);

        return switch (recognition.level()) {
            case HIGH -> {
                Recorded recorded = punchService.recordKiosk(new NewPunch(recognition.employeeId(), PunchSource.KIOSK,
                        recognition.score(), MatchLevel.HIGH, false, recognition.face().thumbnailWebp(), clientIp,
                        null), device, outsideNetwork);
                yield recordedResponse(recorded, employee, recognition.score(), MatchLevel.HIGH,
                        PunchResponse.forKiosk(recorded.punch(), employee), timing(recognition, started));
            }
            case MEDIUM -> {
                PendingConfirmations.Pending pending = pendingConfirmations.create(recognition.employeeId(),
                        recognition.score(), recognition.face().thumbnailWebp(), device, clientIp, outsideNetwork);
                yield new ScanResponse(ScanStatus.CONFIRM_REQUIRED, employee, round(recognition.score()),
                        MatchLevel.MEDIUM, pending.id(), pending.expiresAt(), null, timing);
            }
            // Khớp thấp: không tiết lộ người gần giống nhất.
            case LOW -> new ScanResponse(ScanStatus.NOT_RECOGNIZED, null, round(recognition.score()), MatchLevel.LOW,
                    null, null, null, timing);
        };
    }

    public ScanResponse kioskConfirm(KioskDevicePrincipal device, UUID confirmationId, boolean accepted, String clientIp) {
        boolean outsideNetwork = network.outsideNetwork(device.officeId(), clientIp);
        PendingConfirmations.Pending pending = pendingConfirmations.take(confirmationId, device)
                .orElseThrow(() -> new BusinessException(ErrorCode.PUNCH_CONFIRMATION_NOT_FOUND));
        if (!accepted) {
            return new ScanResponse(ScanStatus.NOT_RECOGNIZED, null, round(pending.score()), MatchLevel.MEDIUM,
                    null, null, null, Map.of());
        }
        EmployeeSummary found = employeeQueryService.findById(pending.employeeId()).orElse(null);
        if (hasLeft(found)) {
            return new ScanResponse(ScanStatus.NOT_RECOGNIZED, null, round(pending.score()), MatchLevel.MEDIUM,
                    null, null, null, Map.of());
        }
        boolean originalOutside = network.outsideNetwork(device.officeId(), pending.clientIp());
        Recorded recorded = punchService.recordKiosk(new NewPunch(pending.employeeId(), PunchSource.KIOSK,
                pending.score(), MatchLevel.MEDIUM, true, pending.photoWebp(), pending.clientIp(), null), device,
                outsideNetwork || originalOutside || pending.outsideNetwork());
        EmployeeRef employee = EmployeeRef.of(found);
        return recordedResponse(recorded, employee, pending.score(), MatchLevel.MEDIUM,
                PunchResponse.forKiosk(recorded.punch(), employee), Map.of());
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
        return recordedResponse(recorded, employee, recognition.score(), recognition.level(),
                punchService.toResponse(recorded.punch()), timing(recognition, started));
    }

    private ScanResponse recordedResponse(Recorded recorded, EmployeeRef employee, double score, MatchLevel level,
                                          PunchResponse punch, Map<String, Double> timing) {
        return new ScanResponse(recorded.duplicate() ? ScanStatus.DUPLICATE : ScanStatus.RECORDED, employee,
                round(score), level, null, null, punch, timing);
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

    private static boolean hasLeft(EmployeeSummary employee) {
        return employee != null && employee.status() == EmployeeStatus.TERMINATED;
    }

    private static double round(double score) {
        return Math.round(score * 10000) / 10000.0;
    }
}
