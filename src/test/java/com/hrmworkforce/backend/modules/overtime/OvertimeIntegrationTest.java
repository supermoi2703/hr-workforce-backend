package com.hrmworkforce.backend.modules.overtime;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.approval.service.ApprovalService;
import com.hrmworkforce.backend.modules.calendar.enums.DayType;
import com.hrmworkforce.backend.modules.notification.enums.NotificationType;
import com.hrmworkforce.backend.modules.overtime.dto.OvertimeDtos.AssignRequest;
import com.hrmworkforce.backend.modules.overtime.dto.OvertimeDtos.ClaimDraft;
import com.hrmworkforce.backend.modules.overtime.dto.OvertimeDtos.ClaimRequest;
import com.hrmworkforce.backend.modules.overtime.dto.OvertimeDtos.DraftTask;
import com.hrmworkforce.backend.modules.overtime.dto.OvertimeDtos.OvertimeRequestResponse;
import com.hrmworkforce.backend.modules.overtime.dto.OvertimeDtos.OvertimeUsage;
import com.hrmworkforce.backend.modules.overtime.enums.OvertimeCloseReason;
import com.hrmworkforce.backend.modules.overtime.enums.OvertimeStatus;
import com.hrmworkforce.backend.modules.overtime.event.OvertimeNoticeEvent;
import com.hrmworkforce.backend.modules.overtime.service.OvertimePunchDaySource;
import com.hrmworkforce.backend.modules.overtime.service.OvertimeQueryService;
import com.hrmworkforce.backend.modules.overtime.service.OvertimeReadService;
import com.hrmworkforce.backend.modules.overtime.service.OvertimeService;
import com.hrmworkforce.backend.modules.overtime.service.OvertimeSettlementService;
import com.hrmworkforce.backend.modules.project.service.TaskQueryService;
import com.hrmworkforce.backend.modules.timesheet.exception.LockBlockedException;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetLateChangeService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetPeriodService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/*
 Làm thêm giờ trong dự án, kịch bản ot-kpi.md mục 6 (T1..T11, T4d) và hợp đồng ot-kpi-api.md, viết từ đặc tả.
 Dự án CRM: Lan là PM, An và Bình là thành viên, Cúc là người quan sát; CRM-7 giao cho An. Dự án HRM: An không là
 thành viên nhưng HRM-31 vẫn giao cho An. Giờ làm mặc định 8:30-17:30. Phiếu giao tương lai dùng một thứ Tư ít nhất
 7 ngày sau hôm nay; phiếu đã diễn ra (tính giờ thật, chốt kỳ) dùng tháng trước. Cả lớp @Transactional (rollback):
 thông báo kiểm bằng sự kiện OvertimeNoticeEvent (listener gửi sau commit nên không chạy ở đây).
 */
@Transactional
@RecordApplicationEvents
class OvertimeIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final YearMonth LAST_MONTH = YearMonth.now(ZONE).minusMonths(1);

    @Autowired
    private OvertimeService overtimeService;
    @Autowired
    private OvertimeReadService readService;
    @Autowired
    private OvertimeSettlementService settlementService;
    @Autowired
    private OvertimeQueryService queryService;
    @Autowired
    private OvertimePunchDaySource punchDaySource;
    @Autowired
    private TaskQueryService taskQueryService;
    @Autowired
    private ApprovalService approvalService;
    @Autowired
    private TimesheetPeriodService periodService;
    @Autowired
    private TimesheetLateChangeService lateChangeService;
    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ApplicationEvents events;
    @PersistenceContext
    private EntityManager entityManager;

    private User lan;
    private User an;
    private User binh;
    private User cuc;
    private User hoa;
    private UUID office;
    private UUID crm;
    private UUID hrm;
    private UUID crm7;
    private UUID crmDone;
    private UUID crmParent;
    private UUID crmLan;
    private UUID hrm31;
    private LocalDate today;
    private LocalDate day;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        String tag = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        office = UUID.randomUUID();
        UUID dept = UUID.randomUUID();
        User head = people.member("ot.head." + tag + "@test.com", RoleCodes.MANAGER, dept, null, office);
        lan = people.member("ot.lan." + tag + "@test.com", RoleCodes.MANAGER, dept, null, office);
        an = people.member("ot.an." + tag + "@test.com", RoleCodes.EMPLOYEE, dept, null, office);
        binh = people.member("ot.binh." + tag + "@test.com", RoleCodes.EMPLOYEE, dept, null, office);
        cuc = people.member("ot.cuc." + tag + "@test.com", RoleCodes.EMPLOYEE, dept, null, office);
        hoa = people.person("ot.hoa." + tag + "@test.com", RoleCodes.HR, office);
        hoa.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        hoa = userRepository.saveAndFlush(hoa);
        people.department(dept, "PTPM", head, false);

        today = LocalDate.now(ZONE);
        day = today.plusDays(7).with(TemporalAdjusters.nextOrSame(DayOfWeek.WEDNESDAY));
        LocalDate from = LAST_MONTH.atDay(1).minusDays(7);
        crm = project("C" + tag, from);
        hrm = project("H" + tag, from);
        member(crm, lan, "PM", from);
        member(crm, an, "MEMBER", from);
        member(crm, binh, "MEMBER", from);
        jdbc.update("""
                insert into project_members (project_id, employee_id, role, allocation_percent, from_date)
                values (?, ?, 'OBSERVER', null, ?)""", crm, cuc.getEmployeeId(), from);
        member(hrm, binh, "PM", from);
        crm7 = task(crm, 7, "C" + tag + "-7", an, "IN_PROGRESS", null);
        crmDone = task(crm, 8, "C" + tag + "-8", an, "DONE", null);
        crmParent = task(crm, 9, "C" + tag + "-9", an, "TODO", null);
        task(crm, 10, "C" + tag + "-10", binh, "TODO", crmParent);
        crmLan = task(crm, 11, "C" + tag + "-11", lan, "TODO", null);
        task(crm, 12, "C" + tag + "-12", cuc, "TODO", null);
        hrm31 = task(hrm, 31, "H" + tag + "-31", an, "TODO", null);
    }

    @AfterEach
    void logout() {
        people.logout();
    }

    // ===== A. kiểm việc (TaskQueryService.requireOvertimeTask) =====

    @Test
    void taskCheckReturnsTheProjectAndItsManager() {
        var ref = taskQueryService.requireOvertimeTask(crm7, an.getEmployeeId(), day);
        assertThat(ref.projectId()).isEqualTo(crm);
        assertThat(ref.managerEmployeeIds()).containsExactly(lan.getEmployeeId());
    }

    @Test
    void taskCheckRejectsEachBrokenRule() {
        assertCode(() -> taskQueryService.requireOvertimeTask(crm7, binh.getEmployeeId(), day),
                ErrorCode.OVERTIME_TASK_NOT_ASSIGNED);
        assertCode(() -> taskQueryService.requireOvertimeTask(crmDone, an.getEmployeeId(), day),
                ErrorCode.OVERTIME_TASK_CLOSED);
        assertCode(() -> taskQueryService.requireOvertimeTask(crmParent, an.getEmployeeId(), day),
                ErrorCode.OVERTIME_TASK_NOT_LEAF);
        assertCode(() -> taskQueryService.requireOvertimeTask(hrm31, an.getEmployeeId(), day),
                ErrorCode.OVERTIME_NOT_PROJECT_MEMBER);
        UUID observerTask = jdbc.queryForObject("select id from work_items where project_id = ? and number = 12",
                UUID.class, crm);
        assertCode(() -> taskQueryService.requireOvertimeTask(observerTask, cuc.getEmployeeId(), day),
                ErrorCode.OVERTIME_NOT_PROJECT_MEMBER);
        jdbc.update("update projects set status = 'CLOSED', closed_on = ? where id = ?", today, crm);
        entityManager.clear();
        assertCode(() -> taskQueryService.requireOvertimeTask(crm7, an.getEmployeeId(), day),
                ErrorCode.OVERTIME_PROJECT_INACTIVE);
    }

    // ===== ASSIGNED =====

    @Test
    void t1_pmAssignsAndOnlyTheEmployeeIsNotified() {
        people.login(lan);
        OvertimeRequestResponse r = assign(an, crm7, "18:00", "21:00");

        assertThat(r.status()).isEqualTo(OvertimeStatus.WAIT_EMPLOYEE);
        assertThat(r.plannedMinutes()).isEqualTo(180);
        assertThat(r.createdById()).isEqualTo(lan.getEmployeeId());
        assertThat(r.canCancel()).isTrue();
        assertThat(r.canAccept()).isFalse();
        assertThat(r.paidMinutesNormal()).isNull();
        assertThat(r.dayType()).isEqualTo(DayType.WORKING_DAY);
        List<OvertimeNoticeEvent> notices = events.stream(OvertimeNoticeEvent.class).toList();
        assertThat(notices).hasSize(1);
        assertThat(notices.getFirst().type()).isEqualTo(NotificationType.OVERTIME_ASSIGNED);
        assertThat(notices.getFirst().employeeIds()).containsExactly(an.getEmployeeId());
        assertThat(notices.getFirst().params()).containsEntry("startTime", "18:00").containsEntry("endTime", "21:00");

        people.login(an);
        OvertimeRequestResponse seen = readService.detail(r.id());
        assertThat(seen.canAccept()).isTrue();
        assertThat(seen.canDecline()).isTrue();
        assertThat(seen.canCancel()).isFalse();
    }

    @Test
    void t2_taskNotAssignedToThatPersonIsRejected() {
        people.login(lan);
        assertCode(() -> assign(binh, crm7, "18:00", "21:00"), ErrorCode.OVERTIME_TASK_NOT_ASSIGNED);
    }

    @Test
    void onlyTheProjectManagerAssignsAndNotToThemself() {
        people.login(binh);
        assertCode(() -> assign(an, crm7, "18:00", "21:00"), ErrorCode.OVERTIME_NOT_PROJECT_MANAGER);
        people.login(lan);
        assertCode(() -> assign(lan, crmLan, "18:00", "21:00"), ErrorCode.OVERTIME_SELF_ASSIGN);
    }

    @Test
    void t4c_windowRules() {
        people.login(lan);
        assertCode(() -> assign(an, crm7, "17:30", "22:30"), ErrorCode.OVERTIME_DAILY_LIMIT);
        assertCode(() -> assign(an, crm7, "17:00", "19:00"), ErrorCode.OVERTIME_BEFORE_SCHEDULE_END);
        assertCode(() -> assign(an, crm7, "23:00", "07:00"), ErrorCode.OVERTIME_END_TOO_LATE);
        assign(an, crm7, "18:00", "20:00");
        assertCode(() -> assign(an, crm7, "19:00", "20:30"), ErrorCode.OVERTIME_OVERLAP);
    }

    @Test
    void acceptThenPmCancelsBeforeStart() {
        people.login(lan);
        UUID id = assign(an, crm7, "18:00", "21:00").id();
        people.login(an);
        assertThat(overtimeService.accept(id).status()).isEqualTo(OvertimeStatus.ACTIVE);
        assertCode(() -> overtimeService.accept(id), ErrorCode.OVERTIME_INVALID_STATE);
        assertCode(() -> overtimeService.cancel(id, null), ErrorCode.OVERTIME_INVALID_STATE);

        people.login(lan);
        OvertimeRequestResponse cancelled = overtimeService.cancel(id, "Đổi kế hoạch");
        assertThat(cancelled.status()).isEqualTo(OvertimeStatus.CANCELLED);
        assertThat(cancelled.closeReason()).isEqualTo(OvertimeCloseReason.PM_CANCELLED);
        assertThat(notices(NotificationType.OVERTIME_CANCELLED)).singleElement()
                .satisfies(n -> assertThat(n.params()).containsEntry("cause", "PM"));
        assertThat(notices(NotificationType.OVERTIME_RESPONDED)).singleElement().satisfies(n -> {
            assertThat(n.employeeIds()).containsExactly(lan.getEmployeeId());
            assertThat(n.link()).startsWith("/projects/C").endsWith("?tab=overtime");
        });
    }

    @Test
    void declineClosesTheAssignment() {
        people.login(lan);
        UUID id = assign(an, crm7, "18:00", "21:00").id();
        people.login(an);
        OvertimeRequestResponse r = overtimeService.decline(id, "Bận việc nhà");
        assertThat(r.status()).isEqualTo(OvertimeStatus.REJECTED);
        assertThat(r.responseNote()).isEqualTo("Bận việc nhà");
    }

    @Test
    void t5_unansweredAssignmentExpiresAtItsStart() {
        UUID id = row(an, crm, crm7, LAST_MONTH.atDay(10), "18:00", "21:00", "ASSIGNED", "WAIT_EMPLOYEE", lan);
        people.login(an);
        // chưa chạy job: đọc ra đã là EXPIRED
        assertThat(readService.detail(id).status()).isEqualTo(OvertimeStatus.EXPIRED);
        assertThat(readService.detail(id).canAccept()).isFalse();

        assertThat(overtimeService.expire(id)).isTrue();
        entityManager.flush();
        assertThat(status(id)).isEqualTo("EXPIRED");
        assertThat(readService.detail(id).paidMinutesNormal()).isNull();
        assertThat(notices(NotificationType.OVERTIME_CANCELLED)).singleElement()
                .satisfies(n -> assertThat(n.params()).containsEntry("cause", "EXPIRED"));
    }

    @Test
    void t8_monthCapBlocksANewAssignment() {
        LocalDate other = day.getDayOfMonth() == 1 ? day.plusDays(1) : day.withDayOfMonth(1);
        UUID done = row(an, crm, crm7, other, "18:00", "20:00", "CLAIMED", "SETTLED", an);
        jdbc.update("update overtime_requests set paid_minutes_normal = 2280, day_type = 'WORKING_DAY' where id = ?",
                done);
        people.login(lan);
        assertCode(() -> assign(an, crm7, "18:00", "21:00"), ErrorCode.OVERTIME_MONTH_CAP);
    }

    @Test
    void t9_approvedFullDayLeaveCancelsTheOvertimeAndNotifies() {
        people.login(lan);
        UUID id = assign(an, crm7, "18:00", "21:00").id();
        people.login(an);
        overtimeService.accept(id);
        jdbc.update("""
                insert into leave_requests (employee_id, leave_type_code, start_date, end_date, part, days, reason, status)
                values (?, 'ANNUAL', ?, ?, 'FULL_DAY', 1, 'nghỉ', 'APPROVED')""", an.getEmployeeId(), day, day);

        assertThat(overtimeService.cancelForLeave(an.getEmployeeId(), day, day)).isEqualTo(1);
        entityManager.flush();
        assertThat(status(id)).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("select close_reason from overtime_requests where id = ?", String.class, id))
                .isEqualTo("LEAVE_APPROVED");
        assertThat(notices(NotificationType.OVERTIME_CANCELLED)).singleElement()
                .satisfies(n -> assertThat(n.params()).containsEntry("cause", "LEAVE"));

        people.login(lan);
        assertCode(() -> assign(an, crm7, "18:00", "21:00"), ErrorCode.OVERTIME_ON_LEAVE);
    }

    @Test
    void usageShowsTheMinutesStillFreeThatDay() {
        people.login(lan);
        assign(an, crm7, "18:00", "21:00");
        OvertimeUsage usage = readService.usage(an.getEmployeeId(), day);
        assertThat(usage.usedMonthMinutes()).isEqualTo(180);
        assertThat(usage.maxDayMinutes()).isEqualTo(60);
        assertThat(usage.scheduledEnd()).isEqualTo(LocalTime.of(17, 30));
        assertThat(usage.enforceCaps()).isTrue();

        people.login(cuc);
        assertCode(() -> readService.usage(an.getEmployeeId(), day), ErrorCode.FORBIDDEN);
    }

    @Test
    void projectListIsForThePmAndHr() {
        people.login(lan);
        assign(an, crm7, "18:00", "21:00");
        YearMonth month = YearMonth.from(day);
        assertThat(readService.ofProject(crm, month)).hasSize(1);
        people.login(hoa);
        assertThat(readService.ofProject(crm, month)).hasSize(1);
        people.login(binh);
        assertCode(() -> readService.ofProject(crm, month), ErrorCode.FORBIDDEN);
    }

    // ===== CLAIMED =====

    @Test
    void t3_claimOnAProjectIAmNotInIsRejected() {
        people.login(an);
        assertCode(() -> claim(hrm31, today, "18:00", "20:00"), ErrorCode.OVERTIME_NOT_PROJECT_MEMBER);
    }

    @Test
    void claimGoesToThePmAndApprovalActivatesIt() {
        people.login(an);
        OvertimeRequestResponse r = claim(crm7, today, "18:00", "20:00");
        assertThat(r.status()).isEqualTo(OvertimeStatus.WAIT_APPROVAL);
        assertThat(r.approvalRequestId()).isNotNull();
        assertThat(r.canCancel()).isTrue();
        assertThat(stepRule(r.approvalRequestId())).isEqualTo("SPECIFIC");

        people.login(lan);
        approvalService.approve(r.approvalRequestId(), "Ok");
        entityManager.flush();
        assertThat(status(r.id())).isIn("ACTIVE", "SETTLED");
    }

    @Test
    void rejectedClaimKeepsTheApproverComment() {
        people.login(an);
        OvertimeRequestResponse r = claim(crm7, today, "18:00", "20:00");
        people.login(lan);
        approvalService.reject(r.approvalRequestId(), "Không cần làm thêm");
        people.login(an);
        OvertimeRequestResponse after = readService.detail(r.id());
        assertThat(after.status()).isEqualTo(OvertimeStatus.REJECTED);
        assertThat(after.responseNote()).isEqualTo("Không cần làm thêm");
    }

    @Test
    void claimantWithdrawsAPendingClaim() {
        people.login(an);
        OvertimeRequestResponse r = claim(crm7, today, "18:00", "20:00");
        OvertimeRequestResponse after = overtimeService.cancel(r.id(), null);
        assertThat(after.status()).isEqualTo(OvertimeStatus.CANCELLED);
        assertThat(after.closeReason()).isEqualTo(OvertimeCloseReason.WITHDRAWN);
    }

    @Test
    void pmClaimingGoesToTheDepartmentHead() {
        people.login(lan);
        OvertimeRequestResponse r = claim(crmLan, today, "18:00", "20:00");
        assertThat(stepRule(r.approvalRequestId())).isEqualTo("DEPARTMENT_HEAD");
    }

    @Test
    void claimAfterTheWindowIsRejected() {
        people.login(an);
        assertCode(() -> claim(crm7, today.minusDays(20), "18:00", "20:00"), ErrorCode.OVERTIME_CLAIM_WINDOW_CLOSED);
    }

    @Test
    void claimDraftListsMyOpenLeafTasksInMyProjects() {
        people.login(an);
        ClaimDraft draft = readService.claimDraft(today);
        assertThat(draft.withinWindow()).isTrue();
        assertThat(draft.deadline()).isAfterOrEqualTo(today);
        assertThat(draft.tasks()).extracting(DraftTask::taskId).containsExactly(crm7);
    }

    // ===== tính giờ thật từ lần chấm =====

    @Test
    void t4_settlesFromPunchesAfterTheEnd() {
        LocalDate past = pastWorkingDay();
        UUID id = row(an, crm, crm7, past, "18:00", "21:00", "ASSIGNED", "ACTIVE", lan);
        punch(an, past, past, "08:58");
        punch(an, past, past, "20:45");

        assertThat(settlementService.recompute(id)).isTrue();
        entityManager.flush();
        Map<String, Object> row = jdbc.queryForMap("select * from overtime_requests where id = ?", id);
        assertThat(row.get("status")).isEqualTo("SETTLED");
        assertThat(row.get("paid_minutes_normal")).isEqualTo(165);
        assertThat(row.get("paid_minutes_night")).isEqualTo(0);
        assertThat(row.get("day_type")).isEqualTo("WORKING_DAY");
        assertThat(queryService.minutesOf(List.of(an.getEmployeeId()), YearMonth.from(past))
                .get(an.getEmployeeId()).normal()).isEqualTo(165);
        people.login(an);
        assertThat(readService.detail(id).paidMinutesNormal()).isEqualTo(165);
        assertThat(readService.detail(id).dayType()).isEqualTo(DayType.WORKING_DAY);
    }

    @Test
    void t7_oddPunchesWaitForHr() {
        LocalDate past = pastWorkingDay();
        UUID id = row(an, crm, crm7, past, "21:00", "23:00", "ASSIGNED", "ACTIVE", lan);
        punch(an, past, past, "08:58");
        punch(an, past, past, "18:01");
        punch(an, past, past, "20:55");

        settlementService.recompute(id);
        entityManager.flush();
        assertThat(status(id)).isEqualTo("ACTIVE");
        people.login(an);
        OvertimeRequestResponse r = readService.detail(id);
        assertThat(r.pendingHrDecision()).isTrue();
        assertThat(r.paidMinutesNormal()).isNull();
        assertThat(queryService.minutesOf(List.of(an.getEmployeeId()), YearMonth.from(past))).isEmpty();
    }

    @Test
    void t4d_punchAfterMidnightBelongsToTheOvertimeDay() {
        LocalDate saturday = LAST_MONTH.atDay(8).with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY));
        LocalDate sunday = saturday.plusDays(1);
        UUID id = row(an, crm, crm7, saturday, "21:00", "01:30", "ASSIGNED", "ACTIVE", lan);
        punch(an, saturday, saturday, "20:58");
        UUID late = punch(an, sunday, sunday, "01:32");

        Instant lateAt = sunday.atTime(1, 32).atZone(ZONE).toInstant();
        assertThat(punchDaySource.carryOverDay(an.getEmployeeId(), lateAt, sunday)).contains(saturday);
        assertThat(punchDaySource.carryOverDay(an.getEmployeeId(), sunday.atTime(9, 0).atZone(ZONE).toInstant(),
                sunday)).isEqualTo(Optional.empty());

        settlementService.activate(id);
        entityManager.flush();
        assertThat(jdbc.queryForObject("select work_date from attendance_punches where id = ?", LocalDate.class, late))
                .isEqualTo(saturday);
        Map<String, Object> row = jdbc.queryForMap("select * from overtime_requests where id = ?", id);
        assertThat(row.get("status")).isEqualTo("SETTLED");
        assertThat(row.get("paid_minutes_normal")).isEqualTo(60);
        assertThat(row.get("paid_minutes_night")).isEqualTo(210);
        assertThat(row.get("day_type")).isEqualTo("WEEKLY_OFF");
    }

    // ===== chốt kỳ công =====

    @Test
    void t10_pendingOvertimeBlocksTheTimesheetLock() {
        row(an, crm, crm7, pastWorkingDay(), "18:00", "20:00", "CLAIMED", "WAIT_APPROVAL", an);
        people.login(hoa);
        assertThatThrownBy(() -> periodService.lock(LAST_MONTH.toString())).isInstanceOf(LockBlockedException.class)
                .satisfies(e -> {
                    LockBlockedException blocked = (LockBlockedException) e;
                    assertThat(blocked.getErrorCode()).isIn(ErrorCode.LOCK_BLOCKED_PENDING_OVERTIME,
                            ErrorCode.LOCK_BLOCKED_MISSING_OUT);
                    assertThat(blocked.getBlockers()).anyMatch(b -> b.employeeId().equals(an.getEmployeeId())
                            && "PENDING_OVERTIME".equals(b.reason()));
                });
    }

    @Test
    void t11_overtimeApprovedAfterTheLockIsALateChange() {
        UUID id = row(an, crm, crm7, LAST_MONTH.atEndOfMonth(), "18:00", "20:00", "CLAIMED", "ACTIVE", an);
        jdbc.update("""
                insert into timesheet_periods (period_month, start_date, end_date, status, locked_at, locked_by)
                values (?, ?, ?, 'LOCKED', now(), ?)
                on conflict (period_month) do update set status = 'LOCKED', locked_at = now(), locked_by = ?
                """, LAST_MONTH.atDay(1), LAST_MONTH.atDay(1), LAST_MONTH.atEndOfMonth(), hoa.getId(), hoa.getId());

        assertThat(lateChangeService.recordOvertimeApproved(an.getEmployeeId(), LAST_MONTH.atEndOfMonth(), id))
                .isNotNull();
        assertThat(lateChangeService.recordOvertimeApproved(an.getEmployeeId(), LAST_MONTH.atEndOfMonth(), id))
                .isNull();
        assertThat(jdbc.queryForObject("""
                select count(*) from timesheet_late_changes where source = 'OVERTIME_APPROVED' and ref_id = ?
                """, Integer.class, id)).isEqualTo(1);
    }

    // ===== hỗ trợ =====

    private OvertimeRequestResponse assign(User employee, UUID task, String from, String to) {
        return overtimeService.assign(new AssignRequest(employee.getEmployeeId(), task, day, LocalTime.parse(from),
                LocalTime.parse(to), null));
    }

    private OvertimeRequestResponse claim(UUID task, LocalDate date, String from, String to) {
        return overtimeService.claim(new ClaimRequest(task, date, LocalTime.parse(from), LocalTime.parse(to), null));
    }

    private UUID project(String code, LocalDate start) {
        UUID dept = jdbc.queryForObject("select department_id from employees where id = ?", UUID.class,
                lan.getEmployeeId());
        return jdbc.queryForObject("""
                insert into projects (code, name, type, owner_department_id, office_id, start_date)
                values (?, ?, 'INTERNAL', ?, ?, ?) returning id""", UUID.class, code, "Dự án " + code, dept, office,
                start);
    }

    private void member(UUID project, User user, String role, LocalDate from) {
        jdbc.update("""
                insert into project_members (project_id, employee_id, role, allocation_percent, from_date)
                values (?, ?, ?, 50, ?)""", project, user.getEmployeeId(), role, from);
    }

    private UUID task(UUID project, int number, String key, User assignee, String status, UUID parent) {
        return jdbc.queryForObject("""
                insert into work_items (project_id, number, task_key, title, estimate_minutes, remaining_minutes,
                    assignee_employee_id, status, parent_id)
                values (?, ?, ?, ?, 600, 600, ?, ?, ?) returning id""", UUID.class, project, number, key,
                "Việc " + key, assignee.getEmployeeId(), status, parent);
    }

    private UUID row(User employee, UUID project, UUID task, LocalDate date, String from, String to, String kind,
                     String status, User requestedBy) {
        LocalTime start = LocalTime.parse(from);
        LocalTime end = LocalTime.parse(to);
        Instant startAt = date.atTime(start).atZone(ZONE).toInstant();
        Instant endAt = (end.isAfter(start) ? date : date.plusDays(1)).atTime(end).atZone(ZONE).toInstant();
        return jdbc.queryForObject("""
                insert into overtime_requests (employee_id, project_id, task_id, task_key, work_date, start_at, end_at,
                    kind, status, requested_by_employee_id)
                values (?, ?, ?, 'K-1', ?, ?, ?, ?, ?, ?) returning id""", UUID.class, employee.getEmployeeId(),
                project, task, date, Timestamp.from(startAt), Timestamp.from(endAt), kind, status,
                requestedBy.getEmployeeId());
    }

    private UUID punch(User employee, LocalDate workDate, LocalDate calendarDay, String time) {
        return jdbc.queryForObject("""
                insert into attendance_punches (employee_id, office_id, work_date, punched_at, source)
                values (?, ?, ?, ?, 'KIOSK') returning id""", UUID.class, employee.getEmployeeId(), office, workDate,
                Timestamp.from(calendarDay.atTime(LocalTime.parse(time)).atZone(ZONE).toInstant()));
    }

    private LocalDate pastWorkingDay() {
        return LAST_MONTH.atDay(8).with(TemporalAdjusters.nextOrSame(DayOfWeek.TUESDAY));
    }

    private String status(UUID id) {
        return jdbc.queryForObject("select status from overtime_requests where id = ?", String.class, id);
    }

    private String stepRule(UUID approvalRequestId) {
        return jdbc.queryForObject("select rule from approval_steps where request_id = ? and step_no = 1",
                String.class, approvalRequestId);
    }

    private List<OvertimeNoticeEvent> notices(NotificationType type) {
        return events.stream(OvertimeNoticeEvent.class).filter(n -> n.type() == type).toList();
    }

    private static void assertCode(Executable call, ErrorCode code) {
        assertThatThrownBy(call::execute).isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode()).isEqualTo(code));
    }
}
