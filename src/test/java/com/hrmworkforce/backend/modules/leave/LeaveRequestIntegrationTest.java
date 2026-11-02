package com.hrmworkforce.backend.modules.leave;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApprovalSummary;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.service.ApprovalService;
import com.hrmworkforce.backend.modules.employee.entity.Employee;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveBalanceResponse;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveDraft;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeavePreview;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveRequestCreate;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveRequestResponse;
import com.hrmworkforce.backend.modules.leave.enums.LeavePart;
import com.hrmworkforce.backend.modules.leave.enums.LeaveRequestStatus;
import com.hrmworkforce.backend.modules.leave.service.LeaveRequestService;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.TimesheetDayResponse;
import com.hrmworkforce.backend.modules.timesheet.enums.TimesheetStatus;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import com.hrmworkforce.backend.support.TestUserFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/*
 Đơn nghỉ (docs/policies/leave.md): An (văn phòng HN, chưa có quản lý nên bước "quản lý trực tiếp" lên HR văn phòng)
 gửi đơn, HR duyệt / từ chối. Kiểm tra sổ phép (tạm giữ, trừ, trả, hoàn), các luật chặn khi gửi, đánh dấu gấp,
 nghỉ ốm gửi sau, bước HR cho đơn dài, hủy đơn đã duyệt, và bảng công đổi theo đơn đã duyệt.
 Ngày test tính từ hôm nay (văn phòng thử không có ngày lễ nên chỉ cần bỏ thứ Bảy, Chủ nhật).
 */
@Transactional
class LeaveRequestIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestUserFactory users;
    @Autowired
    private TestEmployeeFactory employees;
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
    private OrgTestData org;

    private UUID hanoi;
    private User an;
    private User hr;
    private LocalDate today;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        policySettings.evict();
        hanoi = org.office("LV-HN");
        an = people.person("lv.an@test.com", RoleCodes.EMPLOYEE, hanoi);
        hr = people.person("lv.hr@test.com", RoleCodes.HR, hanoi);
        today = LocalDate.now(ZONE);
    }

    @AfterEach
    void tearDown() {
        people.logout();
        rolePermissionService.evictAll();
        policySettings.evict();
    }

    @Test
    void annualLeaveIsHeldWhenSentAndDeductedWhenApproved() {
        people.login(an);
        LocalDate day = workingDayFrom(today.plusDays(7));
        BigDecimal before = leaveService.myBalance(null).available();
        assertThat(before).isPositive();

        LeaveRequestResponse sent = submit("ANNUAL", day, day, LeavePart.FULL_DAY);
        assertThat(sent.status()).isEqualTo(LeaveRequestStatus.PENDING);
        assertThat(sent.days()).isEqualByComparingTo("1");
        assertThat(sent.shortNotice()).isFalse();
        LeaveBalanceResponse held = leaveService.myBalance(null);
        assertThat(held.held()).isEqualByComparingTo("1");
        assertThat(held.available()).isEqualByComparingTo(before.subtract(BigDecimal.ONE));

        people.login(hr);
        ApprovalSummary approval = approvalOf(ApprovalType.LEAVE, sent.id());
        assertThat(approval.title()).contains("Phép năm").doesNotStartWith("[Gấp]");
        assertThat(approvalService.approve(approval.id(), null).status()).isEqualTo(ApprovalStatus.APPROVED);

        people.login(an);
        assertThat(leaveService.mine().getFirst().status()).isEqualTo(LeaveRequestStatus.APPROVED);
        LeaveBalanceResponse after = leaveService.myBalance(null);
        assertThat(after.used()).isEqualByComparingTo("1");
        assertThat(after.held()).isEqualByComparingTo("0");
        assertThat(after.available()).isEqualByComparingTo(before.subtract(BigDecimal.ONE));

        TimesheetDayResponse onLeave = dayOf(an, day);
        assertThat(onLeave.status()).isEqualTo(TimesheetStatus.LEAVE_PAID);
        assertThat(onLeave.leavePart()).isEqualTo(LeavePart.FULL_DAY);
        assertThat(onLeave.paidUnits()).isEqualByComparingTo("1");
    }

    @Test
    void rejectedOrWithdrawnLeaveGivesTheHeldDaysBack() {
        people.login(an);
        LocalDate day = workingDayFrom(today.plusDays(7));
        BigDecimal before = leaveService.myBalance(null).available();

        LeaveRequestResponse first = submit("ANNUAL", day, day, LeavePart.FULL_DAY);
        people.login(hr);
        approvalService.reject(approvalOf(ApprovalType.LEAVE, first.id()).id(), "Dự án đang gấp");
        people.login(an);
        assertThat(leaveService.myBalance(null).available()).isEqualByComparingTo(before);

        // Đơn bị từ chối không còn giữ ngày: gửi lại được, rồi tự rút.
        LeaveRequestResponse second = submit("ANNUAL", day, day, LeavePart.FULL_DAY);
        assertThat(leaveService.withdraw(second.id(), "Đổi kế hoạch").status()).isEqualTo(LeaveRequestStatus.WITHDRAWN);
        assertThat(leaveService.myBalance(null).available()).isEqualByComparingTo(before);
        assertError(() -> leaveService.withdraw(second.id(), null), ErrorCode.APPROVAL_NOT_PENDING);
    }

    @Test
    void morningAndAfternoonOfTheSameDayAreSeparateHalves() {
        people.login(an);
        LocalDate day = workingDayFrom(today.plusDays(7));
        assertThat(submit("ANNUAL", day, day, LeavePart.MORNING).days()).isEqualByComparingTo("0.5");
        assertThat(submit("UNPAID", day, day, LeavePart.AFTERNOON).days()).isEqualByComparingTo("0.5");
        assertError(() -> submit("ANNUAL", day, day, LeavePart.MORNING), ErrorCode.LEAVE_OVERLAP);
        assertError(() -> submit("ANNUAL", day, day.plusDays(1), LeavePart.FULL_DAY), ErrorCode.LEAVE_OVERLAP);
        // Nửa ngày chỉ cho đơn một ngày.
        assertThat(preview("ANNUAL", day.plusDays(7), day.plusDays(8), LeavePart.MORNING).problem())
                .isEqualTo("LEAVE_INVALID_RANGE");
    }

    @Test
    void lateRequestIsSentButMarkedAsShortNotice() {
        people.login(an);
        LeaveDraft tomorrow = new LeaveDraft("ANNUAL", today.plusDays(1), today.plusDays(1), LeavePart.FULL_DAY);
        assertThat(leaveService.preview(tomorrow).shortNotice()).isTrue();
        LocalDate later = workingDayFrom(today.plusDays(7));
        LeavePreview onTime = preview("ANNUAL", later, later, LeavePart.FULL_DAY);
        assertThat(onTime.shortNotice()).isFalse();
        assertThat(onTime.minNoticeDays()).isEqualTo(2);
        assertThat(onTime.onTimeDeadline()).isEqualTo(later.minusDays(2));

        // Văn phòng HN đổi thành báo trước 10 ngày: đơn sau 7 ngày bị đánh dấu gấp nhưng vẫn gửi được.
        jdbcTemplate.update("insert into policy_values (policy_key, office_id, value, valid_from) values (?, ?, ?, ?)",
                "leave.min_notice_days", hanoi, "10", today.minusDays(1));
        policySettings.evict();
        LeaveRequestResponse urgent = submit("ANNUAL", later, later, LeavePart.FULL_DAY);
        assertThat(urgent.shortNotice()).isTrue();
        assertThat(approvalOf(ApprovalType.LEAVE, urgent.id()).title()).startsWith("[Gấp] ");
        // Nghỉ ốm không cần báo trước.
        assertThat(preview("SICK", today.plusDays(1), today.plusDays(1), LeavePart.FULL_DAY).shortNotice()).isFalse();
    }

    @Test
    void onlySickLeaveCanBeSentForPastDays() {
        LocalDate lastMonday = today.minusDays(7).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        people.login(an);
        assertThat(preview("ANNUAL", lastMonday, lastMonday, LeavePart.FULL_DAY).problem()).isEqualTo("LEAVE_IN_PAST");
        assertThat(preview("SICK", today.minusDays(40), today.minusDays(40), LeavePart.FULL_DAY).problem())
                .isEqualTo("LEAVE_IN_PAST");

        LeaveRequestResponse sick = submit("SICK", lastMonday, lastMonday.plusDays(1), LeavePart.FULL_DAY);
        assertThat(sick.days()).isEqualByComparingTo("2");
        assertThat(dayOf(an, lastMonday).status()).isEqualTo(TimesheetStatus.ABSENT);

        people.login(hr);
        approvalService.approve(approvalOf(ApprovalType.LEAVE, sick.id()).id(), "Đã xem giấy khám");
        people.login(an);
        TimesheetDayResponse monday = dayOf(an, lastMonday);
        assertThat(monday.status()).isEqualTo(TimesheetStatus.LEAVE_UNPAID);
        assertThat(monday.paidUnits()).isEqualByComparingTo("0");
        assertThat(monday.leaveTypeCode()).isEqualTo("SICK");
    }

    @Test
    void sendRules() {
        people.login(an);
        LocalDate monday = today.plusDays(14).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate saturday = monday.plusDays(5);
        assertThat(preview("NOPE", monday, monday, LeavePart.FULL_DAY).problem()).isEqualTo("LEAVE_TYPE_NOT_FOUND");
        assertThat(preview("ANNUAL", saturday, saturday.plusDays(1), LeavePart.FULL_DAY).problem())
                .isEqualTo("LEAVE_NO_WORKING_DAY");
        // Thứ Hai tới thứ Hai tuần sau: cuối tuần không tính, còn 6 ngày làm việc.
        assertThat(preview("UNPAID", monday, monday.plusDays(7), LeavePart.FULL_DAY).days()).isEqualByComparingTo("6");
        assertThat(preview("PERSONAL_PAID", monday, monday.plusDays(3), LeavePart.FULL_DAY).problem())
                .isEqualTo("LEAVE_TYPE_MAX_DAYS");
        assertThat(preview("UNPAID", monday, monday.plusDays(30), LeavePart.FULL_DAY).problem())
                .isEqualTo("LEAVE_INVALID_RANGE");
        // Phép năm chỉ cộng tới tháng này (tối đa 12 ngày): 4 tuần làm việc là quá số dư.
        assertError(() -> submit("ANNUAL", monday, monday.plusDays(25), LeavePart.FULL_DAY),
                ErrorCode.LEAVE_INSUFFICIENT_BALANCE);
    }

    @Test
    void longLeaveGetsAnExtraHrStep() {
        people.login(an);
        LocalDate monday = today.plusDays(14).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        assertThat(preview("UNPAID", monday, monday.plusDays(1), LeavePart.FULL_DAY).needsHrStep()).isFalse();
        assertThat(preview("UNPAID", monday, monday.plusDays(2), LeavePart.FULL_DAY).needsHrStep()).isTrue();

        LeaveRequestResponse sent = submit("UNPAID", monday, monday.plusDays(2), LeavePart.FULL_DAY);
        people.login(hr);
        UUID approvalId = approvalOf(ApprovalType.LEAVE, sent.id()).id();
        // Bước 1 (quản lý trực tiếp, chưa có nên lên HR) xong thì đơn vẫn chờ bước HR văn phòng.
        assertThat(approvalService.approve(approvalId, null).status()).isEqualTo(ApprovalStatus.PENDING);
        assertThat(approvalService.approve(approvalId, null).status()).isEqualTo(ApprovalStatus.APPROVED);
    }

    @Test
    void cancellingAnApprovedLeaveRefundsTheDays() {
        people.login(an);
        LocalDate day = workingDayFrom(today.plusDays(7));
        BigDecimal before = leaveService.myBalance(null).available();
        LeaveRequestResponse sent = submit("ANNUAL", day, day, LeavePart.FULL_DAY);
        assertError(() -> leaveService.cancel(sent.id(), "Chưa duyệt thì rút, không hủy"),
                ErrorCode.LEAVE_NOT_CANCELLABLE);
        people.login(hr);
        approvalService.approve(approvalOf(ApprovalType.LEAVE, sent.id()).id(), null);

        people.login(an);
        assertThat(leaveService.cancel(sent.id(), "Không nghỉ nữa").cancelStatus()).isEqualTo(ApprovalStatus.PENDING);
        assertError(() -> leaveService.cancel(sent.id(), "Lần hai"), ErrorCode.LEAVE_NOT_CANCELLABLE);

        people.login(hr);
        ApprovalSummary cancel = approvalOf(ApprovalType.LEAVE_CANCEL, sent.id());
        assertThat(cancel.title()).startsWith("Hủy đơn · ");
        approvalService.approve(cancel.id(), null);

        people.login(an);
        LeaveRequestResponse cancelled = leaveService.mine().getFirst();
        assertThat(cancelled.status()).isEqualTo(LeaveRequestStatus.CANCELLED);
        assertThat(cancelled.cancelStatus()).isEqualTo(ApprovalStatus.APPROVED);
        assertThat(leaveService.myBalance(null).available()).isEqualByComparingTo(before);
        assertThat(dayOf(an, day).status()).isEqualTo(TimesheetStatus.UPCOMING);
    }

    @Test
    void teamLeadApprovesAndOthersCannotSeeTheRequest() {
        UUID department = org.department("LV-DEP", false);
        UUID team = org.team("LV-TEAM", department);
        User lead = linked("lv.lead@test.com", RoleCodes.MANAGER, team);
        User member = linked("lv.member@test.com", RoleCodes.EMPLOYEE, team);
        org.lead(team, lead.getEmployeeId());

        people.login(member);
        LocalDate day = workingDayFrom(today.plusDays(7));
        LeaveRequestResponse sent = submit("ANNUAL", day, day, LeavePart.AFTERNOON);

        // HR không phải người duyệt bước quản lý trực tiếp khi đã có trưởng team.
        people.login(hr);
        UUID approvalId = approvalOf(ApprovalType.LEAVE, sent.id()).id();
        assertError(() -> approvalService.approve(approvalId, null), ErrorCode.NOT_CURRENT_APPROVER);

        people.login(an);
        assertError(() -> leaveService.detail(sent.id()), ErrorCode.RESOURCE_NOT_FOUND);
        assertError(() -> leaveService.withdraw(sent.id(), null), ErrorCode.RESOURCE_NOT_FOUND);

        people.login(lead);
        assertThat(leaveService.detail(sent.id()).request().employeeId()).isEqualTo(member.getEmployeeId());
        assertThat(approvalService.approve(approvalId, "OK").status()).isEqualTo(ApprovalStatus.APPROVED);
    }

    // ===== Tiện ích =====

    private LeaveRequestResponse submit(String type, LocalDate from, LocalDate to, LeavePart part) {
        return leaveService.submit(new LeaveRequestCreate(type, from, to, part, "Lý do thử"));
    }

    private LeavePreview preview(String type, LocalDate from, LocalDate to, LeavePart part) {
        return leaveService.preview(new LeaveDraft(type, from, to, part));
    }

    private ApprovalSummary approvalOf(ApprovalType type, UUID refId) {
        return approvalService.findActiveOrLatest(type, refId).orElseThrow();
    }

    private TimesheetDayResponse dayOf(User user, LocalDate day) {
        return timesheetService.of(user.getEmployeeId(), day, day).days().getFirst();
    }

    private User linked(String email, String role, UUID teamId) {
        Employee employee = employees.create(email, teamId, hanoi);
        return employees.link(users.create(email, UserStatus.ACTIVE, role), employee);
    }

    private static LocalDate workingDayFrom(LocalDate day) {
        LocalDate d = day;
        while (d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY) {
            d = d.plusDays(1);
        }
        return d;
    }

    private static void assertError(Runnable call, ErrorCode code) {
        assertThatThrownBy(call::run)
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(code);
    }
}
