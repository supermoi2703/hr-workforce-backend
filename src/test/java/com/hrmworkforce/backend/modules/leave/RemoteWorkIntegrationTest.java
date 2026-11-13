package com.hrmworkforce.backend.modules.leave;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApprovalSummary;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.service.ApprovalService;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveRequestCreate;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.RemoteWorkCreate;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.RemoteWorkDraft;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.RemoteWorkPreview;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.RemoteWorkResponse;
import com.hrmworkforce.backend.modules.leave.enums.LeavePart;
import com.hrmworkforce.backend.modules.leave.enums.LeaveRequestStatus;
import com.hrmworkforce.backend.modules.leave.enums.RemoteWorkReason;
import com.hrmworkforce.backend.modules.leave.service.LeaveRequestService;
import com.hrmworkforce.backend.modules.leave.service.RemoteWorkService;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.EmployeeTimesheet;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.TimesheetDayResponse;
import com.hrmworkforce.backend.modules.timesheet.enums.TimesheetStatus;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/*
 Đơn làm từ xa (docs/policies/remote-work.md): An (văn phòng HN, chưa có quản lý nên bước "quản lý trực tiếp" lên HR văn
 phòng) gửi đơn, HR duyệt. Kiểm tra đối tượng, hạn gửi, giới hạn chủ động, lý do khách quan, trùng đơn hai chiều, hủy,
 và bảng công theo lần chấm. Hạn gửi trong ngày dùng đồng hồ cố định của RemoteWorkService.
 */
@Transactional
class RemoteWorkIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private RemoteWorkService remoteWorkService;
    @Autowired
    private LeaveRequestService leaveService;
    @Autowired
    private ApprovalService approvalService;
    @Autowired
    private TimesheetService timesheetService;
    @Autowired
    private PolicySettings policySettings;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private Clock systemClock;
    @Autowired
    private OrgTestData org;

    private UUID hanoi;
    private User an;
    private User hr;
    private LocalDate today;
    // Thứ Hai đầu tiên của tháng sau tháng sau: tuần 1, 2, 3 nằm trọn trong tháng đó.
    private LocalDate week1;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        policySettings.evict();
        hanoi = org.office("RW-HN");
        an = people.person("rw.an@test.com", RoleCodes.EMPLOYEE, hanoi);
        hr = people.person("rw.hr@test.com", RoleCodes.HR, hanoi);
        today = LocalDate.now(ZONE);
        week1 = today.plusMonths(2).withDayOfMonth(1).with(TemporalAdjusters.firstInMonth(DayOfWeek.MONDAY));
    }

    @AfterEach
    void tearDown() {
        ReflectionTestUtils.setField(remoteWorkService, "clock", systemClock);
        people.logout();
        rolePermissionService.evictAll();
        policySettings.evict();
    }

    @Test
    void approvedRequestWithBothPunchesBecomesRemote() {
        LocalDate day = pastMonday();
        people.login(an);
        setNow(day, "08:00");
        RemoteWorkResponse sent = submit(day, LeavePart.FULL_DAY, RemoteWorkReason.HEALTH);
        assertThat(sent.status()).isEqualTo(LeaveRequestStatus.PENDING);
        assertThat(sent.shortNotice()).isTrue();
        punch(day, "08:29:00", "WEB");
        punch(day, "17:31:00", "WEB");

        // Chưa duyệt: chưa là WFH, có cờ chấm ngoài văn phòng.
        TimesheetDayResponse pending = dayOf(day);
        assertThat(pending.status()).isEqualTo(TimesheetStatus.WORK);
        assertThat(pending.remotePart()).isNull();
        assertThat(pending.outsideOffice()).isTrue();

        people.login(hr);
        ApprovalSummary approval = approvalOf(ApprovalType.WFH, sent.id());
        assertThat(approval.title()).startsWith("[Gấp]").contains("Làm từ xa");
        assertThat(approval.summary()).contains("chủ động 1 ngày", "khách quan 0 ngày");
        assertThat(approvalService.approve(approval.id(), null).status()).isEqualTo(ApprovalStatus.APPROVED);

        people.login(an);
        TimesheetDayResponse remote = dayOf(day);
        assertThat(remote.status()).isEqualTo(TimesheetStatus.REMOTE);
        assertThat(remote.remotePart()).isEqualTo(LeavePart.FULL_DAY);
        assertThat(remote.paidUnits()).isEqualByComparingTo("1");
        assertThat(remote.outsideOffice()).isFalse();
        EmployeeTimesheet sheet = timesheetService.of(an.getEmployeeId(), day, day);
        assertThat(sheet.summary().remoteDays()).isEqualByComparingTo("1");
        assertThat(sheet.summary().outsideOfficeCount()).isZero();
    }

    @Test
    void wfhDayKeepsLateMinutesAndNeedsBothPunches() {
        LocalDate day = pastMonday();
        people.login(an);
        setNow(day, "08:00");
        approve(submit(day, LeavePart.FULL_DAY, RemoteWorkReason.HEALTH));

        // Chỉ một lần chấm: thiếu giờ ra như ngày thường, công chờ quyết (null, TS-23).
        punch(day, "08:45:00", "WEB");
        TimesheetDayResponse missing = dayOf(day);
        assertThat(missing.status()).isEqualTo(TimesheetStatus.MISSING_OUT);
        assertThat(missing.paidUnits()).isNull();
        assertThat(missing.remotePart()).isEqualTo(LeavePart.FULL_DAY);

        // Hai lần chấm quá gần nhau vẫn là thiếu giờ ra.
        punch(day, "08:50:00", "WEB");
        assertThat(dayOf(day).status()).isEqualTo(TimesheetStatus.MISSING_OUT);

        // Đủ: REMOTE, vẫn ghi số phút muộn và về sớm.
        punch(day, "17:00:00", "WEB");
        TimesheetDayResponse done = dayOf(day);
        assertThat(done.status()).isEqualTo(TimesheetStatus.REMOTE);
        assertThat(done.lateMinutes()).isEqualTo(15);
        assertThat(done.earlyMinutes()).isEqualTo(30);
        assertThat(done.paidUnits()).isEqualByComparingTo("1");
    }

    @Test
    void personalPunchWithoutRequestIsFlaggedAndKioskIsNot() {
        LocalDate day = pastMonday();
        LocalDate next = day.plusDays(1);
        people.login(an);
        punch(day, "08:20:00", "WEB");
        punch(day, "17:40:00", "WEB");
        punch(next, "08:20:00", "KIOSK");
        punch(next, "17:40:00", "KIOSK");

        EmployeeTimesheet sheet = timesheetService.of(an.getEmployeeId(), day, next);
        assertThat(sheet.days().get(0).status()).isEqualTo(TimesheetStatus.WORK);
        assertThat(sheet.days().get(0).paidUnits()).isEqualByComparingTo("1");
        assertThat(sheet.days().get(0).outsideOffice()).isTrue();
        assertThat(sheet.days().get(1).outsideOffice()).isFalse();
        assertThat(sheet.summary().outsideOfficeCount()).isEqualTo(1);
    }

    @Test
    void onlyFullTimeEmployeesCanRequest() {
        people.login(an);
        for (String type : new String[]{"PROBATION", "INTERN", "CONTRACTOR"}) {
            setEmploymentType(type);
            assertThat(preview(week1, RemoteWorkReason.HEALTH).problem()).isEqualTo("REMOTE_NOT_ELIGIBLE");
            assertThat(preview(week1, RemoteWorkReason.DISASTER).problem()).isEqualTo("REMOTE_NOT_ELIGIBLE");
        }
        assertError(() -> submit(week1, LeavePart.FULL_DAY, RemoteWorkReason.DISASTER), ErrorCode.REMOTE_NOT_ELIGIBLE);

        // Tham số mở cho thực tập sinh, cộng tác viên vẫn không.
        jdbcTemplate.update("""
                insert into policy_values (policy_key, office_id, value, valid_from)
                values ('remote.allow_intern', null, 'true', date '2001-01-01')""");
        policySettings.evict();
        setEmploymentType("INTERN");
        assertThat(preview(week1, RemoteWorkReason.HEALTH).problem()).isNull();
        setEmploymentType("CONTRACTOR");
        assertThat(preview(week1, RemoteWorkReason.HEALTH).problem()).isEqualTo("REMOTE_NOT_ELIGIBLE");
    }

    @Test
    void personalDaysAreLimitedByWeekAndMonth() {
        people.login(an);
        submit(week1, LeavePart.MORNING, RemoteWorkReason.HEALTH);
        submit(week1, LeavePart.AFTERNOON, RemoteWorkReason.FAMILY);
        assertThat(preview(week1.plusDays(1), RemoteWorkReason.HEALTH).problem()).isEqualTo("REMOTE_WEEK_LIMIT");
        assertError(() -> submit(week1.plusDays(1), LeavePart.MORNING, RemoteWorkReason.HEALTH),
                ErrorCode.REMOTE_WEEK_LIMIT);

        submit(week1.plusDays(7), LeavePart.FULL_DAY, RemoteWorkReason.PERSONAL_TRAVEL);
        assertThat(preview(week1.plusDays(14), RemoteWorkReason.HEALTH).problem()).isEqualTo("REMOTE_MONTH_LIMIT");
        assertThat(preview(week1.plusDays(14), RemoteWorkReason.HEALTH).usage().personalMonth())
                .isEqualByComparingTo("2");
    }

    @Test
    void objectiveReasonsHaveNoLimitAndDoNotUseThePersonalLimit() {
        people.login(an);
        submit(week1, LeavePart.FULL_DAY, RemoteWorkReason.HEALTH);
        for (int i = 1; i <= 4; i++) {
            RemoteWorkResponse sent = submit(week1.plusDays(i), LeavePart.FULL_DAY, RemoteWorkReason.DISASTER);
            assertThat(sent.personal()).isFalse();
        }
        submit(week1.plusDays(7), LeavePart.FULL_DAY, RemoteWorkReason.OFFICE_INCIDENT);
        submit(week1.plusDays(8), LeavePart.FULL_DAY, RemoteWorkReason.WORK_REQUIRED);
        assertThat(preview(week1.plusDays(9), RemoteWorkReason.DISASTER).usage().objectiveMonth())
                .isEqualByComparingTo("6");
        // Khách quan không làm hết lượt chủ động.
        assertThat(preview(week1.plusDays(9), RemoteWorkReason.HEALTH).usage().personalMonth())
                .isEqualByComparingTo("1");
        assertThat(preview(week1.plusDays(9), RemoteWorkReason.HEALTH).problem()).isNull();
    }

    @Test
    void sendingOnTheDayHasADeadlineByGroup() {
        LocalDate day = nextMonday();
        people.login(an);
        RemoteWorkDraft personalFull = draft(day, LeavePart.FULL_DAY, RemoteWorkReason.HEALTH);
        RemoteWorkDraft personalAfternoon = draft(day, LeavePart.AFTERNOON, RemoteWorkReason.HEALTH);
        RemoteWorkDraft objective = draft(day, LeavePart.FULL_DAY, RemoteWorkReason.DISASTER);

        setNow(day, "08:29");
        assertThat(remoteWorkService.preview(personalFull).problem()).isNull();
        assertThat(remoteWorkService.preview(personalFull).shortNotice()).isTrue();
        setNow(day, "08:30");
        assertThat(remoteWorkService.preview(personalFull).problem()).isEqualTo("REMOTE_TOO_LATE");
        assertThat(remoteWorkService.preview(personalAfternoon).problem()).isNull();
        setNow(day, "13:00");
        assertThat(remoteWorkService.preview(personalAfternoon).problem()).isEqualTo("REMOTE_TOO_LATE");
        assertThat(remoteWorkService.preview(objective).problem()).isNull();
        setNow(day, "17:30");
        assertThat(remoteWorkService.preview(objective).problem()).isEqualTo("REMOTE_TOO_LATE");
    }

    @Test
    void pastDaysWeekendsAndTheDayBeforeNotice() {
        people.login(an);
        assertThat(preview(today.minusDays(1), RemoteWorkReason.DISASTER).problem()).isEqualTo("REMOTE_IN_PAST");
        assertThat(preview(week1.plusDays(5), RemoteWorkReason.HEALTH).problem()).isEqualTo("REMOTE_NO_WORKING_DAY");
        // Báo trước đúng 1 ngày thì không gấp.
        LocalDate day = nextMonday();
        setNow(day.minusDays(1), "10:00");
        assertThat(remoteWorkService.preview(draft(day, LeavePart.FULL_DAY, RemoteWorkReason.HEALTH)).shortNotice())
                .isFalse();
    }

    @Test
    void leaveAndRemoteCannotCoverTheSameTime() {
        people.login(an);
        leaveService.submit(new LeaveRequestCreate("UNPAID", week1, week1, LeavePart.MORNING, "Lý do thử"));
        assertError(() -> submit(week1, LeavePart.FULL_DAY, RemoteWorkReason.HEALTH), ErrorCode.REMOTE_OVERLAP);
        assertThat(submit(week1, LeavePart.AFTERNOON, RemoteWorkReason.HEALTH).days()).isEqualByComparingTo("0.5");
        assertError(() -> submit(week1, LeavePart.AFTERNOON, RemoteWorkReason.DISASTER), ErrorCode.REMOTE_OVERLAP);

        LocalDate other = week1.plusDays(7);
        submit(other, LeavePart.FULL_DAY, RemoteWorkReason.DISASTER);
        assertError(() -> leaveService.submit(new LeaveRequestCreate("UNPAID", other, other.plusDays(1),
                LeavePart.FULL_DAY, "Lý do thử")), ErrorCode.LEAVE_OVERLAP);
    }

    @Test
    void halfDayWfhWithHalfDayLeaveCountsTheWfhPartOnly() {
        LocalDate day = pastMonday();
        jdbcTemplate.update("""
                insert into leave_requests (employee_id, leave_type_code, start_date, end_date, part, days, reason, status)
                values (?, 'PERSONAL_PAID', ?, ?, 'MORNING', 0.5, 'Lý do thử', 'APPROVED')""",
                an.getEmployeeId(), day, day);
        people.login(an);
        setNow(day, "08:00");
        approve(submit(day, LeavePart.AFTERNOON, RemoteWorkReason.HEALTH));
        punch(day, "12:55:00", "WEB");
        punch(day, "17:30:00", "WEB");

        TimesheetDayResponse d = dayOf(day);
        assertThat(d.status()).isEqualTo(TimesheetStatus.REMOTE);
        assertThat(d.remotePart()).isEqualTo(LeavePart.AFTERNOON);
        assertThat(d.leavePart()).isEqualTo(LeavePart.MORNING);
        assertThat(d.scheduledStart()).isEqualTo(LocalTime.of(13, 0));
        assertThat(d.paidUnits()).isEqualByComparingTo("1");
    }

    @Test
    void withdrawRejectAndCancelGiveTheDayBack() {
        people.login(an);
        RemoteWorkResponse withdrawn = submit(week1, LeavePart.FULL_DAY, RemoteWorkReason.HEALTH);
        assertThat(remoteWorkService.withdraw(withdrawn.id(), "Đổi kế hoạch").status())
                .isEqualTo(LeaveRequestStatus.WITHDRAWN);
        assertError(() -> remoteWorkService.withdraw(withdrawn.id(), null), ErrorCode.APPROVAL_NOT_PENDING);

        RemoteWorkResponse rejected = submit(week1, LeavePart.FULL_DAY, RemoteWorkReason.HEALTH);
        people.login(hr);
        approvalService.reject(approvalOf(ApprovalType.WFH, rejected.id()).id(), "Dự án đang gấp");
        people.login(an);
        assertThat(remoteWorkService.mine().getFirst().status()).isEqualTo(LeaveRequestStatus.REJECTED);

        RemoteWorkResponse approved = submit(week1, LeavePart.FULL_DAY, RemoteWorkReason.HEALTH);
        approve(approved);
        assertThat(preview(week1, RemoteWorkReason.DISASTER).problem()).isEqualTo("REMOTE_OVERLAP");
        RemoteWorkResponse cancelling = remoteWorkService.cancel(approved.id(), "Đến văn phòng được");
        assertThat(cancelling.cancelStatus()).isEqualTo(ApprovalStatus.PENDING);
        assertError(() -> remoteWorkService.cancel(approved.id(), "Lại"), ErrorCode.REMOTE_NOT_CANCELLABLE);

        people.login(hr);
        ApprovalSummary cancel = approvalOf(ApprovalType.WFH_CANCEL, approved.id());
        assertThat(cancel.title()).startsWith("Hủy đơn");
        approvalService.approve(cancel.id(), null);
        people.login(an);
        assertThat(remoteWorkService.detail(approved.id()).request().status()).isEqualTo(LeaveRequestStatus.CANCELLED);
        assertThat(preview(week1, RemoteWorkReason.HEALTH).problem()).isNull();
    }

    @Test
    void approvedRequestCannotBeCancelledOnOrAfterTheDay() {
        LocalDate day = nextMonday();
        people.login(an);
        RemoteWorkResponse sent = submit(day, LeavePart.FULL_DAY, RemoteWorkReason.HEALTH);
        approve(sent);
        setNow(day, "08:00");
        assertError(() -> remoteWorkService.cancel(sent.id(), "Muộn rồi"), ErrorCode.REMOTE_NOT_CANCELLABLE);
    }

    @Test
    void anotherPersonCannotSeeOrWithdrawARequest() {
        User outsider = people.person("rw.out@test.com", RoleCodes.EMPLOYEE, hanoi);
        people.login(an);
        RemoteWorkResponse sent = submit(week1, LeavePart.FULL_DAY, RemoteWorkReason.HEALTH);

        people.login(outsider);
        assertError(() -> remoteWorkService.detail(sent.id()), ErrorCode.RESOURCE_NOT_FOUND);
        assertError(() -> remoteWorkService.withdraw(sent.id(), null), ErrorCode.RESOURCE_NOT_FOUND);
    }

    // ===== Tiện ích =====

    private RemoteWorkResponse submit(LocalDate day, LeavePart part, RemoteWorkReason reason) {
        return remoteWorkService.submit(new RemoteWorkCreate(day, part, reason, "Chi tiết thử"));
    }

    private RemoteWorkPreview preview(LocalDate day, RemoteWorkReason reason) {
        return remoteWorkService.preview(draft(day, LeavePart.FULL_DAY, reason));
    }

    private static RemoteWorkDraft draft(LocalDate day, LeavePart part, RemoteWorkReason reason) {
        return new RemoteWorkDraft(day, part, reason);
    }

    private void approve(RemoteWorkResponse request) {
        people.login(hr);
        approvalService.approve(approvalOf(ApprovalType.WFH, request.id()).id(), null);
        people.login(an);
    }

    private ApprovalSummary approvalOf(ApprovalType type, UUID refId) {
        return approvalService.findActiveOrLatest(type, refId).orElseThrow();
    }

    private TimesheetDayResponse dayOf(LocalDate day) {
        return timesheetService.of(an.getEmployeeId(), day, day).days().getFirst();
    }

    private void punch(LocalDate day, String time, String source) {
        jdbcTemplate.update("""
                        insert into attendance_punches (employee_id, office_id, work_date, punched_at, source)
                        values (?, ?, ?, ?, ?)""",
                an.getEmployeeId(), hanoi, day,
                Timestamp.from(day.atTime(LocalTime.parse(time)).atZone(ZONE).toInstant()), source);
    }

    // Đổi "bây giờ" của RemoteWorkService, để thử hạn gửi trong ngày và gửi đơn cho ngày đã qua của bảng công.
    private void setNow(LocalDate day, String time) {
        Clock fixed = Clock.fixed(day.atTime(LocalTime.parse(time)).atZone(ZONE).toInstant(), ZONE);
        ReflectionTestUtils.setField(remoteWorkService, "clock", fixed);
    }

    private void setEmploymentType(String type) {
        entityManager.flush();
        jdbcTemplate.update("update employees set employment_type = ? where id = ?", type, an.getEmployeeId());
        entityManager.clear();
    }

    private LocalDate pastMonday() {
        return today.minusDays(14).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    private LocalDate nextMonday() {
        return today.with(TemporalAdjusters.next(DayOfWeek.MONDAY));
    }

    private static void assertError(Runnable call, ErrorCode code) {
        assertThatThrownBy(call::run)
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(code);
    }
}
