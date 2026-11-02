package com.hrmworkforce.backend.modules.timesheet;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.service.ApprovalService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.MyWorkScheduleResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.ShiftChangeCreateRequest;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.ShiftChangeResponse;
import com.hrmworkforce.backend.modules.timesheet.enums.ScheduleSource;
import com.hrmworkforce.backend.modules.timesheet.enums.ShiftChangeStatus;
import com.hrmworkforce.backend.modules.timesheet.repository.ShiftChangeRequestRepository;
import com.hrmworkforce.backend.modules.timesheet.service.ShiftChangeService;
import com.hrmworkforce.backend.modules.timesheet.service.WorkScheduleService;
import com.hrmworkforce.backend.modules.timesheet.service.WorkScheduleService.AppliedSchedule;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/*
 Đăng ký giờ làm riêng (docs/policies/flexible-hours.md): nhân viên gửi đơn, không có quản lý nên đơn lên HR văn phòng,
 HR duyệt, giờ mới áp dụng từ ngày hôm sau ngày duyệt. Kiểm tra cả các luật chặn khi gửi.
 */
@Transactional
class WorkScheduleIntegrationTest extends AbstractIntegrationTest {

    private static final LocalTime NINE = LocalTime.of(9, 0);

    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private ShiftChangeService shiftChangeService;
    @Autowired
    private WorkScheduleService workScheduleService;
    @Autowired
    private ApprovalService approvalService;
    @Autowired
    private ShiftChangeRequestRepository requestRepository;
    @Autowired
    private EmployeeQueryService employeeQueryService;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private OrgTestData org;

    private UUID hanoi;
    private User an;
    private User hr;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        hanoi = org.office("WS-HN");
        an = people.person("ws.an@test.com", RoleCodes.EMPLOYEE, hanoi);
        hr = people.person("ws.hr@test.com", RoleCodes.HR, hanoi);
    }

    @AfterEach
    void tearDown() {
        people.logout();
        rolePermissionService.evictAll();
    }

    @Test
    void approvedScheduleAppliesFromTheNextDay() {
        people.login(an);
        ShiftChangeResponse submitted = shiftChangeService.submit(new ShiftChangeCreateRequest(NINE, "Đưa con đi học"));
        assertThat(submitted.status()).isEqualTo(ShiftChangeStatus.PENDING);
        assertThat(submitted.endTime()).isEqualTo(LocalTime.of(18, 0));

        MyWorkScheduleResponse before = shiftChangeService.mySchedule();
        assertThat(before.source()).isEqualTo(ScheduleSource.OFFICE);
        assertThat(before.startTime()).isEqualTo(LocalTime.of(8, 30));
        assertThat(before.pendingRequest()).isNotNull();
        assertThat(before.allowedStartTimes()).containsExactly(LocalTime.of(7, 30), LocalTime.of(8, 0),
                LocalTime.of(8, 30), NINE, LocalTime.of(9, 30));

        people.login(hr);
        var approval = approvalService.findActiveOrLatest(ApprovalType.SHIFT_CHANGE, submitted.id()).orElseThrow();
        assertThat(approvalService.approve(approval.id(), "OK").status()).isEqualTo(ApprovalStatus.APPROVED);

        EmployeeSummary employee = employeeQueryService.findById(an.getEmployeeId()).orElseThrow();
        LocalDate today = workScheduleService.today(employee);
        assertThat(requestRepository.findById(submitted.id()).orElseThrow().getEffectiveFrom()).isEqualTo(today.plusDays(1));

        AppliedSchedule todaySchedule = workScheduleService.scheduleOn(employee, today);
        assertThat(todaySchedule.source()).isEqualTo(ScheduleSource.OFFICE);
        assertThat(todaySchedule.schedule().morningStart()).isEqualTo(LocalTime.of(8, 30));

        AppliedSchedule tomorrow = workScheduleService.scheduleOn(employee, today.plusDays(1));
        assertThat(tomorrow.source()).isEqualTo(ScheduleSource.PERSONAL);
        assertThat(tomorrow.schedule().morningStart()).isEqualTo(NINE);
        assertThat(tomorrow.schedule().afternoonEnd()).isEqualTo(LocalTime.of(18, 0));

        people.login(an);
        assertThat(shiftChangeService.mySchedule().upcoming().startTime()).isEqualTo(NINE);
        // Đã đổi một lần trong tháng của ngày hiệu lực → chặn lần thứ hai.
        assertError(() -> shiftChangeService.submit(new ShiftChangeCreateRequest(LocalTime.of(8, 0), null)),
                ErrorCode.SHIFT_CHANGE_LIMIT_REACHED);
    }

    @Test
    void rejectedRequestChangesNothing() {
        people.login(an);
        ShiftChangeResponse submitted = shiftChangeService.submit(new ShiftChangeCreateRequest(NINE, null));
        people.login(hr);
        var approval = approvalService.findActiveOrLatest(ApprovalType.SHIFT_CHANGE, submitted.id()).orElseThrow();
        approvalService.reject(approval.id(), "Dự án đang cần có mặt 8:30");

        assertThat(requestRepository.findById(submitted.id()).orElseThrow().getStatus())
                .isEqualTo(ShiftChangeStatus.REJECTED);
        EmployeeSummary employee = employeeQueryService.findById(an.getEmployeeId()).orElseThrow();
        LocalDate tomorrow = workScheduleService.today(employee).plusDays(1);
        assertThat(workScheduleService.scheduleOn(employee, tomorrow).source()).isEqualTo(ScheduleSource.OFFICE);
    }

    @Test
    void submitRules() {
        people.login(an);
        assertError(() -> shiftChangeService.submit(new ShiftChangeCreateRequest(LocalTime.of(10, 0), null)),
                ErrorCode.SHIFT_START_OUT_OF_RANGE);
        assertError(() -> shiftChangeService.submit(new ShiftChangeCreateRequest(LocalTime.of(8, 45), null)),
                ErrorCode.SHIFT_START_OUT_OF_RANGE);
        // Đúng giờ văn phòng, hoặc xin quay về giờ văn phòng khi chưa có giờ riêng: không đổi gì.
        assertError(() -> shiftChangeService.submit(new ShiftChangeCreateRequest(LocalTime.of(8, 30), null)),
                ErrorCode.SHIFT_UNCHANGED);
        assertError(() -> shiftChangeService.submit(new ShiftChangeCreateRequest(null, null)),
                ErrorCode.SHIFT_UNCHANGED);

        shiftChangeService.submit(new ShiftChangeCreateRequest(NINE, null));
        assertError(() -> shiftChangeService.submit(new ShiftChangeCreateRequest(LocalTime.of(8, 0), null)),
                ErrorCode.SHIFT_REQUEST_PENDING);
        assertThat(shiftChangeService.mine()).hasSize(1);
    }

    private static void assertError(Runnable call, ErrorCode code) {
        assertThatThrownBy(call::run)
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(code);
    }
}
