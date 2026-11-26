package com.hrmworkforce.backend.modules.attendance.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.modules.attendance.dto.AttendanceDtos.ScanResponse;
import com.hrmworkforce.backend.modules.attendance.dto.AttendanceDtos.ScanStatus;
import com.hrmworkforce.backend.modules.attendance.entity.AttendancePunch;
import com.hrmworkforce.backend.modules.attendance.security.KioskDevicePrincipal;
import com.hrmworkforce.backend.modules.attendance.service.AttendancePunchService.NewPunch;
import com.hrmworkforce.backend.modules.attendance.service.AttendancePunchService.Recorded;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeLevel;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.enums.EmploymentType;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.face.client.FaceEmbedding;
import com.hrmworkforce.backend.modules.face.enums.MatchLevel;
import com.hrmworkforce.backend.modules.face.service.FaceRecognitionService;
import com.hrmworkforce.backend.modules.face.service.FaceRecognitionService.Recognition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/*
 Nhánh khớp vừa của kiosk (hỏi "Đây có phải bạn không?") và nhánh 1:1 của chấm công cá nhân.
 Nhánh khớp cao / khớp thấp có ở FaceAttendanceIntegrationTest.
 */
class FacePunchServiceTest {

    private static final byte[] IMAGE = {1, 2, 3};
    private static final byte[] THUMBNAIL = {9};

    private final FaceRecognitionService recognition = mock(FaceRecognitionService.class);
    private final AttendancePunchService punchService = mock(AttendancePunchService.class);
    private final EmployeeQueryService employees = mock(EmployeeQueryService.class);
    private final PendingConfirmations pending = new PendingConfirmations(
            Clock.fixed(Instant.parse("2026-10-28T01:00:00Z"), ZoneOffset.UTC));
    private final KioskNetworkService network = mock(KioskNetworkService.class);
    private final KioskDevicePrincipal device = new KioskDevicePrincipal(UUID.randomUUID(), UUID.randomUUID(), 1L);
    private final UUID employeeId = UUID.randomUUID();
    private static final String IP = "127.0.0.1";

    private FacePunchService service;

    @BeforeEach
    void setUp() {
        service = new FacePunchService(recognition, punchService, pending, employees, network);
        when(employees.idsInOffice(device.officeId())).thenReturn(Set.of(employeeId));
        when(employees.findById(any())).thenReturn(Optional.empty());
        AttendancePunch punch = new AttendancePunch();
        punch.setPhotoFileId(UUID.randomUUID());
        when(punchService.recordKiosk(any(), eq(device), anyBoolean())).thenReturn(new Recorded(punch, false));
    }

    @Test
    void mediumMatchAsksFirstAndRecordsOnlyAfterTheUserConfirms() {
        when(recognition.identify(IMAGE, Set.of(employeeId))).thenReturn(recognitionOf(MatchLevel.MEDIUM, 0.38));

        ScanResponse scan = service.kioskScan(IMAGE, device, IP);

        assertThat(scan.status()).isEqualTo(ScanStatus.CONFIRM_REQUIRED);
        assertThat(scan.confirmationId()).isNotNull();
        verify(punchService, never()).recordKiosk(any(), any(), anyBoolean());

        ScanResponse confirmed = service.kioskConfirm(device, scan.confirmationId(), true, IP);

        assertThat(confirmed.status()).isEqualTo(ScanStatus.RECORDED);
        assertThat(confirmed.punch().photoFileId()).isNull();
        verify(punchService, never()).toResponse(any());
        ArgumentCaptor<NewPunch> punch = ArgumentCaptor.forClass(NewPunch.class);
        verify(punchService).recordKiosk(punch.capture(), eq(device), eq(false));
        assertThat(punch.getValue().userConfirmed()).isTrue();
        assertThat(punch.getValue().level()).isEqualTo(MatchLevel.MEDIUM);
        assertThat(punch.getValue().photoWebp()).isEqualTo(THUMBNAIL);
        // Mỗi xác nhận chỉ dùng được một lần.
        assertThatThrownBy(() -> service.kioskConfirm(device, scan.confirmationId(), true, IP))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.PUNCH_CONFIRMATION_NOT_FOUND);
    }

    @Test
    void notMeDiscardsThePendingScan() {
        when(recognition.identify(IMAGE, Set.of(employeeId))).thenReturn(recognitionOf(MatchLevel.MEDIUM, 0.38));
        ScanResponse scan = service.kioskScan(IMAGE, device, IP);

        ScanResponse answer = service.kioskConfirm(device, scan.confirmationId(), false, IP);

        assertThat(answer.status()).isEqualTo(ScanStatus.NOT_RECOGNIZED);
        verify(punchService, never()).recordKiosk(any(), any(), anyBoolean());
    }

    @Test
    void lowMatchDoesNotRevealTheClosestEmployee() {
        when(recognition.identify(IMAGE, Set.of(employeeId))).thenReturn(recognitionOf(MatchLevel.LOW, 0.12));

        ScanResponse scan = service.kioskScan(IMAGE, device, IP);

        assertThat(scan.status()).isEqualTo(ScanStatus.NOT_RECOGNIZED);
        assertThat(scan.employee()).isNull();
        verify(punchService, never()).recordKiosk(any(), any(), anyBoolean());
    }

    @Test
    void anotherDeviceAndReissuedTokenCannotConsumeTheOriginalPendingScan() {
        when(recognition.identify(IMAGE, Set.of(employeeId))).thenReturn(recognitionOf(MatchLevel.MEDIUM, 0.38));
        UUID confirmation = service.kioskScan(IMAGE, device, IP).confirmationId();
        var otherDevice = new KioskDevicePrincipal(UUID.randomUUID(), device.officeId(), device.version());
        var reissued = new KioskDevicePrincipal(device.deviceId(), device.officeId(), device.version() + 1);

        for (KioskDevicePrincipal unexpected : Set.of(otherDevice, reissued)) {
            assertThatThrownBy(() -> service.kioskConfirm(unexpected, confirmation, true, IP))
                    .isInstanceOf(BusinessException.class)
                    .extracting(ex -> ((BusinessException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.PUNCH_CONFIRMATION_NOT_FOUND);
        }
        assertThat(service.kioskConfirm(device, confirmation, true, IP).status()).isEqualTo(ScanStatus.RECORDED);
    }

    @Test
    void personalPunchNeedsAHighMatch() {
        AuthenticatedUser employee = new AuthenticatedUser(UUID.randomUUID(), "an@test.com", Set.of("EMPLOYEE"),
                Set.of("attendance:punch"), employeeId);
        when(recognition.verify(employeeId, IMAGE)).thenReturn(recognitionOf(MatchLevel.MEDIUM, 0.40));

        assertThatThrownBy(() -> service.personalPunch(IMAGE, employee, IP))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.FACE_NOT_MATCHED);
        verify(punchService, never()).record(any());
    }

    // F1-8 (rà soát A1 #8): Chi đã nghỉ việc, mẫu khuôn mặt còn hiệu lực: kiosk không ghi công, không lộ tên.
    @Test
    void terminatedEmployeeIsNotRecognizedEvenOnAHighMatch() {
        when(employees.findById(employeeId)).thenReturn(Optional.of(new EmployeeSummary(employeeId, "NV0099",
                "Chi", "chi@hrm.local", device.officeId(), null, null, null, EmployeeLevel.JUNIOR,
                EmploymentType.FULL_TIME, EmployeeStatus.TERMINATED, LocalDate.of(2024, 1, 2),
                LocalDate.of(2026, 10, 15))));
        when(recognition.identify(IMAGE, Set.of(employeeId))).thenReturn(recognitionOf(MatchLevel.HIGH, 0.82));

        ScanResponse scan = service.kioskScan(IMAGE, device, IP);

        assertThat(scan.status()).isEqualTo(ScanStatus.NOT_RECOGNIZED);
        assertThat(scan.employee()).isNull();
        verify(punchService, never()).recordKiosk(any(), any(), anyBoolean());
    }

    private Recognition recognitionOf(MatchLevel level, double score) {
        FaceEmbedding face = new FaceEmbedding("buffalo_l", new float[512], 0.9, THUMBNAIL, Map.of("total", 300.0));
        return new Recognition(employeeId, score, -1, level, face);
    }
}
