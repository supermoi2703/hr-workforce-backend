package com.hrmworkforce.backend.modules.attendance.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.modules.attendance.dto.AttendanceDtos.ScanResponse;
import com.hrmworkforce.backend.modules.attendance.dto.AttendanceDtos.ScanStatus;
import com.hrmworkforce.backend.modules.attendance.entity.AttendancePunch;
import com.hrmworkforce.backend.modules.attendance.service.AttendancePunchService.NewPunch;
import com.hrmworkforce.backend.modules.attendance.service.AttendancePunchService.Recorded;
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
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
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
    private final AuthenticatedUser hr = new AuthenticatedUser(UUID.randomUUID(), "hr@test.com", Set.of("HR"),
            Set.of("attendance:kiosk"));
    private final UUID employeeId = UUID.randomUUID();

    private FacePunchService service;

    @BeforeEach
    void setUp() {
        service = new FacePunchService(recognition, punchService, pending, employees);
        when(employees.findById(any())).thenReturn(Optional.empty());
        when(punchService.record(any())).thenReturn(new Recorded(new AttendancePunch(), false));
    }

    @Test
    void mediumMatchAsksFirstAndRecordsOnlyAfterTheUserConfirms() {
        when(recognition.identify(IMAGE)).thenReturn(recognitionOf(MatchLevel.MEDIUM, 0.38));

        ScanResponse scan = service.kioskScan(IMAGE, hr, "127.0.0.1");

        assertThat(scan.status()).isEqualTo(ScanStatus.CONFIRM_REQUIRED);
        assertThat(scan.confirmationId()).isNotNull();
        verify(punchService, never()).record(any());

        ScanResponse confirmed = service.kioskConfirm(scan.confirmationId(), true);

        assertThat(confirmed.status()).isEqualTo(ScanStatus.RECORDED);
        ArgumentCaptor<NewPunch> punch = ArgumentCaptor.forClass(NewPunch.class);
        verify(punchService).record(punch.capture());
        assertThat(punch.getValue().userConfirmed()).isTrue();
        assertThat(punch.getValue().level()).isEqualTo(MatchLevel.MEDIUM);
        assertThat(punch.getValue().photoWebp()).isEqualTo(THUMBNAIL);
        // Mỗi xác nhận chỉ dùng được một lần.
        assertThatThrownBy(() -> service.kioskConfirm(scan.confirmationId(), true))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.PUNCH_CONFIRMATION_NOT_FOUND);
    }

    @Test
    void notMeDiscardsThePendingScan() {
        when(recognition.identify(IMAGE)).thenReturn(recognitionOf(MatchLevel.MEDIUM, 0.38));
        ScanResponse scan = service.kioskScan(IMAGE, hr, "127.0.0.1");

        ScanResponse answer = service.kioskConfirm(scan.confirmationId(), false);

        assertThat(answer.status()).isEqualTo(ScanStatus.NOT_RECOGNIZED);
        verify(punchService, never()).record(any());
    }

    @Test
    void lowMatchDoesNotRevealTheClosestEmployee() {
        when(recognition.identify(IMAGE)).thenReturn(recognitionOf(MatchLevel.LOW, 0.12));

        ScanResponse scan = service.kioskScan(IMAGE, hr, "127.0.0.1");

        assertThat(scan.status()).isEqualTo(ScanStatus.NOT_RECOGNIZED);
        assertThat(scan.employee()).isNull();
        verify(punchService, never()).record(any());
    }

    @Test
    void personalPunchNeedsAHighMatch() {
        AuthenticatedUser employee = new AuthenticatedUser(UUID.randomUUID(), "an@test.com", Set.of("EMPLOYEE"),
                Set.of("attendance:punch"), employeeId);
        when(recognition.verify(employeeId, IMAGE)).thenReturn(recognitionOf(MatchLevel.MEDIUM, 0.40));

        assertThatThrownBy(() -> service.personalPunch(IMAGE, employee, "127.0.0.1"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.FACE_NOT_MATCHED);
        verify(punchService, never()).record(any());
    }

    private Recognition recognitionOf(MatchLevel level, double score) {
        FaceEmbedding face = new FaceEmbedding("buffalo_l", new float[512], 0.9, THUMBNAIL, Map.of("total", 300.0));
        return new Recognition(employeeId, score, -1, level, face);
    }
}
