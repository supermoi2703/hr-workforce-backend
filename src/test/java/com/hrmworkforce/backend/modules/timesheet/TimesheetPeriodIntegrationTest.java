package com.hrmworkforce.backend.modules.timesheet;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.approval.dto.StepSpec;
import com.hrmworkforce.backend.modules.approval.dto.SubmitApproval;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.enums.ApproverRule;
import com.hrmworkforce.backend.modules.approval.service.ApprovalService;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.timesheet.dto.MissingOutDecisionDtos.DecisionChoice;
import com.hrmworkforce.backend.modules.timesheet.dto.MissingOutDecisionDtos.DecisionRequest;
import com.hrmworkforce.backend.modules.timesheet.dto.MissingOutDecisionDtos.DecisionResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.LateChangeRequest;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.LockCheckResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.LockResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.PeriodRow;
import com.hrmworkforce.backend.modules.timesheet.dto.AttendanceExplanationDtos.SubmitRequest;
import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetChangeLog.Action;
import com.hrmworkforce.backend.modules.timesheet.enums.PeriodStatus;
import com.hrmworkforce.backend.modules.timesheet.exception.LockBlockedException;
import com.hrmworkforce.backend.modules.timesheet.service.AttendanceExplanationService;
import com.hrmworkforce.backend.modules.timesheet.service.MissingOutDecisionService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetLateChangeService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetPeriodGuard;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetPeriodService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetOfficeClosingService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetQueryService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestTokens;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 Chốt kỳ công trên DB thật (việc 2.6). Viết từ kich-ban-chot-ky.md (mã CK-xx), không từ hành vi của code. Kỳ thử là
 THÁNG TRƯỚC của hôm nay (đã kết thúc, theo múi giờ Asia/Ho_Chi_Minh); các ngày thử nằm ở tuần thứ hai của tháng đó.
 Văn phòng HN: An (có quản lý Bình), Cúc, Chi, Hà (HR), Admin; văn phòng ĐN: Dũng (HR), Em; Lan là HR + HR_COMPANY.
 Giờ làm mặc định 8:30-17:30; ngày MISSING_OUT là một lần chấm 8:40. Cả lớp @Transactional (rollback): TransactionTemplate
 của dịch vụ chốt dùng chung giao dịch của test, nên các ca đồng thời nằm ở TimesheetPeriodConcurrencyIntegrationTest.
 Chưa viết ở lớp này: CK-31 / 34 / 70..82 (API sửa công, sự cố: giai đoạn 3), CK-33, CK-42, CK-52..55 (cần cổng đồng bộ),
 CK-65, CK-90..94 (hiệu năng).
 */
@Transactional
class TimesheetPeriodIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final YearMonth MONTH = YearMonth.now(ZONE).minusMonths(1);
    private static final LocalDate START = MONTH.atDay(1);
    private static final LocalDate END = MONTH.atEndOfMonth();
    private static final String AUDIT_LOCKED = "select count(*) from audit_logs where action = 'TIMESHEET_PERIOD_LOCKED'";

    @Autowired
    private TimesheetPeriodService periodService;
    @Autowired
    private TimesheetLateChangeService lateChangeService;
    @Autowired
    private TimesheetPeriodGuard periodGuard;
    @Autowired
    private MissingOutDecisionService decisionService;
    @Autowired
    private AttendanceExplanationService explanationService;
    @Autowired
    private ApprovalService approvalService;
    @Autowired
    private TimesheetService timesheetService;
    @Autowired
    private TimesheetQueryService queryService;
    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private OrgTestData org;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private TimesheetOfficeClosingService officeClosings;
    @Autowired
    private JdbcTemplate jdbc;
    // Audit và vết ghi bằng JPA (chờ flush): đẩy xuống DB trước khi đếm bằng SQL.
    @PersistenceContext
    private EntityManager entityManager;

    private User an;
    private User cuc;
    private User binh;
    private User chi;
    private User dung;
    private User em;
    private User lan;
    private User admin;
    private LocalDate t1;
    private LocalDate t2;
    private LocalDate t3;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        String tag = UUID.randomUUID().toString().substring(0, 8);
        UUID hn = org.office("H" + tag.toUpperCase());
        UUID dn = org.office("D" + tag.toUpperCase());
        UUID bgd = UUID.randomUUID();
        UUID ptpm = UUID.randomUUID();
        UUID backend = UUID.randomUUID();
        User hung = people.member("pl.hung." + tag + "@test.com", RoleCodes.MANAGER, bgd, null, hn);
        User head = people.member("pl.head." + tag + "@test.com", RoleCodes.MANAGER, ptpm, null, hn);
        binh = people.member("pl.binh." + tag + "@test.com", RoleCodes.MANAGER, ptpm, backend, hn);
        an = people.member("pl.an." + tag + "@test.com", RoleCodes.EMPLOYEE, ptpm, backend, hn);
        cuc = people.person("pl.cuc." + tag + "@test.com", RoleCodes.EMPLOYEE, hn);
        chi = people.person("pl.chi." + tag + "@test.com", RoleCodes.HR, hn);
        dung = people.person("pl.dung." + tag + "@test.com", RoleCodes.HR, dn);
        em = people.person("pl.em." + tag + "@test.com", RoleCodes.EMPLOYEE, dn);
        lan = people.person("pl.lan." + tag + "@test.com", RoleCodes.HR, hn);
        lan.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        lan = userRepository.saveAndFlush(lan);
        admin = people.person("pl.admin." + tag + "@test.com", RoleCodes.ADMIN, hn);
        people.department(bgd, "Ban Giám đốc", hung, true);
        people.department(ptpm, "PTPM", head, false);
        people.team(backend, "Backend", ptpm, binh);
        t1 = START.plusDays(7).with(TemporalAdjusters.nextOrSame(DayOfWeek.TUESDAY));
        t2 = t1.plusDays(1);
        t3 = t1.plusDays(2);
    }

    @AfterEach
    void logout() {
        people.logout();
    }

    // ===== điều kiện chốt (CK-01..CK-15) =====

    @Test
    void ck01_cleanMonthLocksWithSummaryAndOneAuditLine() {
        fullDay(an, t1);
        fullDay(cuc, t1);
        people.login(lan);

        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
        LockResponse r = periodService.lock(MONTH.toString());

        assertThat(r.status()).isEqualTo(PeriodStatus.LOCKED);
        assertThat(r.alreadyLocked()).isFalse();
        assertThat(r.lockedBy()).isEqualTo(lan.getId());
        assertThat(r.lockedAt()).isBetween(Instant.now().minusSeconds(120), Instant.now().plusSeconds(120));
        assertThat(r.summary().employees()).isGreaterThanOrEqualTo(2);
        assertThat(r.summary().days()).isGreaterThanOrEqualTo(2L * MONTH.lengthOfMonth());
        Map<String, Object> period = period();
        assertThat(period.get("status")).isEqualTo("LOCKED");
        assertThat(period.get("locked_by")).isEqualTo(lan.getId());
        assertThat(period.get("closing_started_at")).isNull();
        assertThat(period.get("closing_started_by")).isNull();
        assertThat(auditLocked()).isEqualTo(1);
    }

    @Test
    void ck02_oneUndecidedMissingOutBlocksTheLock() {
        missingOut(an, t1);
        people.login(lan);

        assertThatThrownBy(() -> periodService.lock(MONTH.toString())).isInstanceOf(LockBlockedException.class)
                .satisfies(e -> {
                    LockBlockedException blocked = (LockBlockedException) e;
                    assertThat(blocked.getErrorCode()).isEqualTo(ErrorCode.LOCK_BLOCKED_MISSING_OUT);
                    assertThat(blocked.getTotal()).isEqualTo(1);
                    assertThat(blocked.getBlockers()).hasSize(1);
                    assertThat(blocked.getBlockers().getFirst().employeeId()).isEqualTo(an.getEmployeeId());
                    assertThat(blocked.getBlockers().getFirst().date()).isEqualTo(t1);
                });

        assertThat(period().get("status")).isEqualTo("OPEN");
        assertThat(period().get("closing_started_at")).isNull();
        assertThat(auditLocked()).isZero();
    }

    @Test
    void ck03_threeDaysOfTwoPeopleBlockThenDecidingThemUnblocks() {
        missingOut(an, t1);
        missingOut(an, t2);
        missingOut(cuc, t1);
        people.login(lan);

        assertThatThrownBy(() -> periodService.lock(MONTH.toString())).isInstanceOf(LockBlockedException.class)
                .satisfies(e -> {
                    LockBlockedException blocked = (LockBlockedException) e;
                    assertThat(blocked.getTotal()).isEqualTo(3);
                    assertThat(blocked.getBlockers()).extracting(b -> b.employeeId() + "|" + b.date())
                            .containsExactlyInAnyOrder(an.getEmployeeId() + "|" + t1, an.getEmployeeId() + "|" + t2,
                                    cuc.getEmployeeId() + "|" + t1);
                });

        people.login(chi);
        decide(an, t1, DecisionChoice.FULL);
        decide(an, t2, DecisionChoice.HALF);
        decide(cuc, t1, DecisionChoice.ZERO);
        people.login(lan);
        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
        assertThat(periodService.lock(MONTH.toString()).status()).isEqualTo(PeriodStatus.LOCKED);
    }

    @Test
    void ck04_aDayNeverComputedStillBlocksBecauseTheLockRecomputesTheWholeMonth() {
        punch(cuc, t1, "08:03:00");
        assertThat(jdbc.queryForObject("select count(*) from timesheet_days where employee_id = ?", Integer.class,
                cuc.getEmployeeId())).isZero();
        people.login(lan);

        assertThatThrownBy(() -> periodService.lock(MONTH.toString())).isInstanceOf(LockBlockedException.class)
                .satisfies(e -> assertThat(((LockBlockedException) e).getBlockers())
                        .extracting(b -> b.employeeId() + "|" + b.date())
                        .contains(cuc.getEmployeeId() + "|" + t1));
    }

    @Test
    void ck05_aStaleInProgressRowBecomesMissingOutAndBlocks() {
        punch(an, t1, "08:40:00");
        jdbc.update("""
                insert into timesheet_days (employee_id, work_date, office_id, day_type, status, paid_units, computed_at)
                values (?, ?, (select office_id from employees where id = ?), 'WORKING_DAY', 'IN_PROGRESS', null, now())
                """, an.getEmployeeId(), t1, an.getEmployeeId());
        people.login(lan);

        assertThatThrownBy(() -> periodService.lock(MONTH.toString())).isInstanceOf(LockBlockedException.class);

        assertThat(row(an, t1).get("status")).isEqualTo("MISSING_OUT");
        assertThat(row(an, t1).get("paid_units")).isNull();
    }

    @Test
    void ck06_aDayDecidedZeroIsNotWaitingAndDoesNotBlock() {
        missingOut(an, t1);
        people.login(chi);
        decide(an, t1, DecisionChoice.ZERO);
        people.login(lan);

        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
        assertThat(periodService.lock(MONTH.toString()).status()).isEqualTo(PeriodStatus.LOCKED);
    }

    @Test
    void ck07_absentDayDoesNotBlockAndIsCountedAsAWarning() {
        fullDay(an, t1);
        timesheetService.recompute(an.getEmployeeId(), t2);
        assertThat(row(an, t2).get("status")).isEqualTo("ABSENT");
        people.login(lan);

        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
        LockResponse r = periodService.lock(MONTH.toString());

        assertThat(r.status()).isEqualTo(PeriodStatus.LOCKED);
        assertThat(r.summary().warnings().absentUnexplained()).isGreaterThanOrEqualTo(1);
        assertThat(row(an, t2).get("status")).isEqualTo("ABSENT");
        assertThat((BigDecimal) row(an, t2).get("paid_units")).isEqualByComparingTo("0");
    }

    @Test
    void ck08_aPendingExplanationIsOnlyAWarning() {
        timesheetService.recompute(an.getEmployeeId(), t1);
        UUID id = pendingExplanation(an, t1);
        people.login(lan);

        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
        LockCheckResponse check = periodService.lockCheck(MONTH.toString());
        assertThat(check.canLock()).isTrue();
        assertThat(check.warnings().pendingExplanations()).isGreaterThanOrEqualTo(1);
        LockResponse r = periodService.lock(MONTH.toString());

        assertThat(r.status()).isEqualTo(PeriodStatus.LOCKED);
        assertThat(jdbc.queryForObject("select status from attendance_explanations where id = ?", String.class, id))
                .isEqualTo("PENDING");
    }

    @Test
    void ck09_aPendingLeaveRequestIsOnlyAWarning() {
        jdbc.update("""
                insert into leave_requests (employee_id, leave_type_code, start_date, end_date, part, days, reason, status)
                values (?, 'ANNUAL', ?, ?, 'FULL_DAY', 1, 'nghỉ', 'PENDING')""", cuc.getEmployeeId(), t2, t2);
        people.login(lan);

        assertThat(periodService.lockCheck(MONTH.toString()).warnings().pendingLeaveRequests())
                .isGreaterThanOrEqualTo(1);
        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
        LockResponse r = periodService.lock(MONTH.toString());

        assertThat(r.status()).isEqualTo(PeriodStatus.LOCKED);
        assertThat(r.summary().warnings().pendingLeaveRequests()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void ck10_bothOfficesBlockBecauseThePeriodIsOneForTheWholeCompany() {
        missingOut(an, t1);
        missingOut(em, t1);
        people.login(lan);

        LockCheckResponse check = periodService.lockCheck(MONTH.toString());

        assertThat(check.canLock()).isFalse();
        assertThat(check.blockers()).extracting(b -> b.employeeId()).contains(an.getEmployeeId(), em.getEmployeeId());
        assertThatThrownBy(() -> periodService.lock(MONTH.toString())).isInstanceOf(LockBlockedException.class);
    }

    @Test
    void ck11_aSubmittedExplanationIsNotADecisionSoTheLockStaysBlocked() {
        missingOut(an, t1);
        pendingExplanation(an, t1);
        people.login(lan);

        assertThatThrownBy(() -> periodService.lock(MONTH.toString())).isInstanceOf(LockBlockedException.class);
    }

    @Test
    void ck12_lockCheckIsReadOnly() {
        missingOut(an, t1);
        people.login(lan);
        Map<String, Object> before = counters();

        LockCheckResponse check = periodService.lockCheck(MONTH.toString());

        assertThat(check.canLock()).isFalse();
        assertThat(check.blockers()).extracting(b -> b.employeeId()).contains(an.getEmployeeId());
        assertThat(counters()).isEqualTo(before);
    }

    @Test
    void ck13_aMonthThatHasNotEndedCannotBeLocked() {
        YearMonth current = YearMonth.now(ZONE);
        people.login(lan);
        Map<String, Object> before = counters();
        String claimedBy = claimMarker(current);

        assertThatThrownBy(() -> periodService.lock(current.toString())).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.PERIOD_NOT_ENDED);

        // Không đổi gì, kể cả dòng kỳ (dòng OPEN có thể đã có sẵn do test commit thật khác) và dấu claim.
        assertThat(counters()).isEqualTo(before);
        assertThat(claimMarker(current)).isEqualTo(claimedBy).isIn("no-row", "null");
    }

    // Dấu claim của kỳ: "no-row" khi chưa có dòng kỳ, "null" khi có dòng nhưng chưa ai claim, ngược lại là id người claim.
    private String claimMarker(YearMonth month) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select closing_started_by from timesheet_periods where period_month = ?", month.atDay(1));
        return rows.isEmpty() ? "no-row" : String.valueOf(rows.get(0).get("closing_started_by"));
    }

    @Test
    void ck14_malformedMonthsAreRejectedWithoutCreatingARow() {
        people.login(lan);
        Integer rows = jdbc.queryForObject("select count(*) from timesheet_periods", Integer.class);

        for (String bad : new String[]{"2026-13", "abcd", "2026-00"}) {
            assertThatThrownBy(() -> periodService.lock(bad)).isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.INVALID_PERIOD);
        }

        assertThat(jdbc.queryForObject("select count(*) from timesheet_periods", Integer.class)).isEqualTo(rows);
    }

    @Test
    void ck15_anEarlierOpenPeriodDoesNotStopALaterOneFromLocking() {
        YearMonth earlier = MONTH.minusMonths(1);
        people.login(lan);

        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
        assertThat(periodService.lock(MONTH.toString()).status()).isEqualTo(PeriodStatus.LOCKED);

        assertThat(periodService.status(earlier.toString()).status()).isEqualTo(PeriodStatus.OPEN);
    }

    // ===== tính lại cả tháng (CK-20..CK-28) =====

    @Test
    void ck20_everyDayOfTheMonthGetsARowIncludingWeekends() {
        people.login(lan);

        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
        periodService.lock(MONTH.toString());

        assertThat(jdbc.queryForObject("select count(*) from timesheet_days where employee_id = ? "
                + "and work_date between ? and ?", Integer.class, cuc.getEmployeeId(), START, END))
                .isEqualTo(MONTH.lengthOfMonth());
        assertThat(jdbc.queryForObject("select count(*) from timesheet_days where employee_id = ? "
                + "and work_date between ? and ? and extract(isodow from work_date) in (6, 7) and status = 'OFF'",
                Integer.class, cuc.getEmployeeId(), START, END)).isGreaterThanOrEqualTo(8);
    }

    @Test
    void ck22_decisionsSurviveTheRecomputeOfTheLock() {
        missingOut(an, t1);
        people.login(chi);
        DecisionResponse decision = decide(an, t1, DecisionChoice.HALF);
        people.login(lan);

        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
        periodService.lock(MONTH.toString());

        assertThat((BigDecimal) row(an, t1).get("paid_units")).isEqualByComparingTo("0.5");
        assertThat(row(an, t1).get("decision_id")).isEqualTo(decision.decisionId());
        assertThat(jdbc.queryForObject("select count(*) from timesheet_day_decisions where employee_id = ?",
                Integer.class, an.getEmployeeId())).isEqualTo(1);
    }

    @Test
    void ck23_aThirtyMinuteLateDayPaysNinetyPercentInTheSummary() {
        punch(an, t1, "09:00:00");
        punch(an, t1, "17:30:00");
        people.login(lan);

        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
        periodService.lock(MONTH.toString());

        assertThat((BigDecimal) row(an, t1).get("paid_units")).isEqualByComparingTo("0.9");
        assertThat(row(an, t1).get("late_minutes")).isEqualTo(30);
        assertThat(queryService.summaryOf(List.of(an.getEmployeeId()), START, END).get(an.getEmployeeId())
                .paidUnits()).isEqualByComparingTo("0.9");
    }

    @Test
    void ck24_anEmployeeHiredMidMonthOnlyGetsRowsFromTheHireDate() {
        LocalDate hire = START.plusDays(14);
        jdbc.update("update employees set hire_date = ? where id = ?", hire, em.getEmployeeId());
        people.login(lan);

        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
        periodService.lock(MONTH.toString());

        assertThat(jdbc.queryForObject("select min(work_date) from timesheet_days where employee_id = ?",
                LocalDate.class, em.getEmployeeId())).isEqualTo(hire);
        assertThat(jdbc.queryForObject("select count(*) from timesheet_days where employee_id = ? and work_date < ?",
                Integer.class, em.getEmployeeId(), hire)).isZero();
    }

    @Test
    void ck25_anApprovedPaidLeaveDayBecomesLeavePaidWithOnePaidUnit() {
        jdbc.update("""
                insert into leave_requests (employee_id, leave_type_code, start_date, end_date, part, days, reason, status)
                values (?, 'ANNUAL', ?, ?, 'FULL_DAY', 1, 'nghỉ', 'APPROVED')""", an.getEmployeeId(), t2, t2);
        people.login(lan);

        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
        periodService.lock(MONTH.toString());

        assertThat(row(an, t2).get("status")).isEqualTo("LEAVE_PAID");
        assertThat((BigDecimal) row(an, t2).get("paid_units")).isEqualByComparingTo("1");
    }

    @Test
    void ck28_aSecondLockIsIdempotentAndChangesNothing() {
        fullDay(an, t1);
        people.login(lan);
        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
        LockResponse first = periodService.lock(MONTH.toString());
        Map<String, Object> days = jdbc.queryForMap("select count(*) as n, coalesce(sum(version), 0) as v, "
                + "max(updated_at) as u from timesheet_days where work_date between ? and ?", START, END);
        people.login(admin);

        LockResponse second = periodService.lock(MONTH.toString());

        assertThat(second.alreadyLocked()).isTrue();
        assertThat(second.lockedBy()).isEqualTo(lan.getId());
        assertThat(second.lockedAt()).isEqualTo(first.lockedAt());
        assertThat(jdbc.queryForMap("select count(*) as n, coalesce(sum(version), 0) as v, max(updated_at) as u "
                + "from timesheet_days where work_date between ? and ?", START, END)).isEqualTo(days);
        assertThat(auditLocked()).isEqualTo(1);
    }

    // ===== sau khi LOCKED (CK-30..CK-44) =====

    @Test
    void ck30_changingADecisionInALockedPeriodIsRejectedAndLeavesNoTrace() {
        LocalDate day = recentWorkday();
        missingOut(an, day);
        people.login(chi);
        DecisionResponse first = decide(an, day, DecisionChoice.FULL);
        lockDirectly(day);

        assertThatThrownBy(() -> decisionService.decide(new DecisionRequest(an.getEmployeeId(), day,
                DecisionChoice.HALF, "đổi ý", first.decisionId()))).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.PERIOD_LOCKED);

        assertThat((BigDecimal) row(an, day).get("paid_units")).isEqualByComparingTo("1");
        assertThat(jdbc.queryForObject("select count(*) from timesheet_day_decisions where employee_id = ?",
                Integer.class, an.getEmployeeId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from timesheet_change_log where employee_id = ? "
                + "and action = 'DECISION_CHANGED'", Integer.class, an.getEmployeeId())).isZero();
    }

    @Test
    void ck32_anExplanationForADayOfALockedPeriodIsRejected() {
        LocalDate day = recentWorkday();
        timesheetService.recompute(an.getEmployeeId(), day);
        lockDirectly(day);
        people.login(an);

        assertThatThrownBy(() -> explanationService.submit(new SubmitRequest(day, at(day, "08:30"), at(day, "17:30"),
                "máy lỗi", null))).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.PERIOD_LOCKED);

        assertThat(jdbc.queryForObject("select count(*) from attendance_explanations where employee_id = ?",
                Integer.class, an.getEmployeeId())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from approval_requests where requester_user_id = ?",
                Integer.class, an.getId())).isZero();
    }

    @Test
    void ck35_leaveApprovedAfterTheLockLeavesTheDayAloneAndRecordsOneFlag() {
        fullDay(an, t1);
        people.login(lan);
        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
        periodService.lock(MONTH.toString());
        Map<String, Object> before = row(an, t2);
        jdbc.update("""
                insert into leave_requests (employee_id, leave_type_code, start_date, end_date, part, days, reason, status)
                values (?, 'ANNUAL', ?, ?, 'FULL_DAY', 1, 'nghỉ', 'APPROVED')""", an.getEmployeeId(), t2, t2);

        // Đúng việc TimesheetLeaveListener làm sau khi đơn được duyệt.
        timesheetService.recompute(an.getEmployeeId(), t2, t2);
        lateChangeService.recordLeaveDaysChanged(an.getEmployeeId(), t2, t2);
        lateChangeService.recordLeaveDaysChanged(an.getEmployeeId(), t2, t2);

        assertThat(row(an, t2)).isEqualTo(before);
        assertThat(row(an, t2).get("status")).isEqualTo("ABSENT");
        assertThat(jdbc.queryForList("select source from timesheet_late_changes where employee_id = ? "
                + "and work_date = ?", String.class, an.getEmployeeId(), t2)).containsExactly("LEAVE_APPROVED");
    }

    @Test
    void ck36_anExplanationApprovedAfterTheLockBecomesAnAdjustmentForTheNextPeriod() {
        timesheetService.recompute(an.getEmployeeId(), t1);
        assertThat(row(an, t1).get("status")).isEqualTo("ABSENT");
        people.login(an);
        UUID explanationId = jdbc.queryForObject("""
                insert into attendance_explanations (employee_id, work_date, claimed_in, claimed_out, reason, status)
                values (?, ?, ?, ?, 'máy không nhận mặt', 'PENDING') returning id
                """, UUID.class, an.getEmployeeId(), t1, Timestamp.from(at(t1, "08:30")), Timestamp.from(at(t1, "17:30")));
        UUID requestId = approvalService.submit(new SubmitApproval(ApprovalType.ATTENDANCE_EXPLANATION, explanationId,
                "Giải trình", "máy không nhận mặt",
                List.of(StepSpec.of("Quản lý trực tiếp", ApproverRule.DIRECT_MANAGER)), List.of())).id();
        jdbc.update("update attendance_explanations set approval_request_id = ? where id = ?", requestId,
                explanationId);
        people.login(lan);
        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
        periodService.lock(MONTH.toString());
        Map<String, Object> before = row(an, t1);

        people.login(binh);
        approvalService.approve(requestId, "đúng");

        Map<String, Object> explanation = jdbc.queryForMap(
                "select status, applied_as from attendance_explanations where id = ?", explanationId);
        assertThat(explanation.get("status")).isEqualTo("APPROVED");
        assertThat(explanation.get("applied_as")).isEqualTo("ADJUST_NEXT_PERIOD");
        assertThat(row(an, t1)).isEqualTo(before);
        Map<String, Object> flag = jdbc.queryForMap("select source, proposed_paid_units, ref_id "
                + "from timesheet_late_changes where employee_id = ? and work_date = ?", an.getEmployeeId(), t1);
        assertThat(flag.get("source")).isEqualTo("EXPLANATION_APPROVED");
        assertThat((BigDecimal) flag.get("proposed_paid_units")).isEqualByComparingTo("1");
        assertThat(flag.get("ref_id")).isEqualTo(explanationId);
        entityManager.flush();
        assertThat(jdbc.queryForObject("select count(*) from timesheet_change_log where ref_id = ? "
                + "and action = 'ADJUST_NEXT_PERIOD'", Integer.class, explanationId)).isEqualTo(1);
    }

    @Test
    void ck37and38_readingALockedMonthReturnsStoredDataAndALatePunchChangesNothing() {
        people.login(lan);
        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
        periodService.lock(MONTH.toString());
        Map<String, Object> before = row(an, t1);
        punch(an, t1, "08:40:00");

        timesheetService.recompute(an.getEmployeeId(), t1);
        people.login(an);
        var shown = timesheetService.of(null, t1, t1).days().getFirst();

        assertThat(shown.status().name()).isEqualTo("ABSENT");
        assertThat(row(an, t1)).isEqualTo(before);
        assertThat(jdbc.queryForObject("select count(*) from attendance_punches where employee_id = ? "
                + "and work_date = ?", Integer.class, an.getEmployeeId(), t1)).isEqualTo(1);
    }

    @Test
    void ck39_aRecomputeAcrossTheMonthBoundaryOnlyTouchesTheOpenMonth() {
        people.login(lan);
        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
        periodService.lock(MONTH.toString());
        LocalDate lastDay = END;
        Map<String, Object> before = row(an, lastDay);
        LocalDate nextFirst = END.plusDays(1);
        assumeTrue(!nextFirst.isAfter(LocalDate.now(ZONE)));

        timesheetService.recompute(an.getEmployeeId(), lastDay.minusDays(2), nextFirst.plusDays(1));

        assertThat(row(an, lastDay)).isEqualTo(before);
        assertThat(jdbc.queryForObject("select count(*) from timesheet_days where employee_id = ? and work_date = ?",
                Integer.class, an.getEmployeeId(), nextFirst)).isEqualTo(1);
    }

    @Test
    void ck40_theNextMonthStaysOpenWhenThisOneIsLocked() {
        LocalDate day = recentWorkday();
        assumeTrue(!YearMonth.from(day).equals(MONTH));
        missingOut(an, day);
        people.login(lan);
        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
        periodService.lock(MONTH.toString());
        people.login(chi);

        DecisionResponse r = decide(an, day, DecisionChoice.FULL);

        assertThat(r.paidUnits()).isEqualByComparingTo("1");
    }

    @Test
    void ck41_thereIsNoWayToReopenAPeriod() throws Exception {
        people.login(lan);
        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
        periodService.lock(MONTH.toString());
        String auth = tokens.bearer(lan);
        String path = "/api/timesheet-days/periods/" + MONTH;

        int unlock = mockMvc.perform(post(path + "/unlock").header("Authorization", auth)).andReturn().getResponse()
                .getStatus();
        int putOpen = mockMvc.perform(put(path).header("Authorization", auth)
                .contentType("application/json").content("{\"status\":\"OPEN\"}")).andReturn().getResponse().getStatus();
        int del = mockMvc.perform(delete(path).header("Authorization", auth)).andReturn().getResponse().getStatus();

        assertThat(List.of(unlock, putOpen, del)).allMatch(code -> code == 404 || code == 405);
        assertThat(period().get("status")).isEqualTo("LOCKED");
    }

    @Test
    @DisplayName("CK-43 / P2-7 Tạo và liệt kê thay đổi sau chốt kèm mã, tên, văn phòng nhân viên")
    void ck43_hrRecordsALateChangeAndTheDayIsNotChanged() throws Exception {
        people.login(lan);
        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
        periodService.lock(MONTH.toString());
        Map<String, Object> before = row(an, t1);
        Map<String, Object> identity = jdbc.queryForMap("""
                select e.employee_code, e.full_name, o.name as office_name
                from employees e join offices o on o.id = e.office_id where e.id = ?
                """, an.getEmployeeId());
        String path = "/api/timesheet-days/late-changes";

        mockMvc.perform(post(path).header("Authorization", tokens.bearer(chi)).contentType("application/json")
                        .content("""
                                {"employeeId":"%s","date":"%s","proposedPaidUnits":1,"reason":"giải trình muộn đúng"}
                                """.formatted(an.getEmployeeId(), t1)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.source").value("HR_REQUEST"))
                .andExpect(jsonPath("$.data.employeeCode").value(identity.get("employee_code")))
                .andExpect(jsonPath("$.data.employeeName").value(identity.get("full_name")))
                .andExpect(jsonPath("$.data.officeName").value(identity.get("office_name")));
        assertThat(row(an, t1)).isEqualTo(before);
        entityManager.flush();
        assertThat(jdbc.queryForObject("select count(*) from timesheet_change_log where employee_id = ? "
                + "and work_date = ? and action = ?", Integer.class, an.getEmployeeId(), t1,
                Action.LATE_CHANGE_RECORDED.name())).isEqualTo(1);
        mockMvc.perform(get(path).param("month", MONTH.toString()).header("Authorization", tokens.bearer(an)))
                .andExpect(status().isForbidden());
        // An thuộc Hà Nội: HR Đà Nẵng không thấy, HR Hà Nội thấy.
        mockMvc.perform(get(path).param("month", MONTH.toString()).header("Authorization", tokens.bearer(dung)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
        mockMvc.perform(get(path).param("month", MONTH.toString()).param("consumed", "false")
                        .header("Authorization", tokens.bearer(chi)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].employeeId").value(an.getEmployeeId().toString()))
                .andExpect(jsonPath("$.data[0].employeeCode").value(identity.get("employee_code")))
                .andExpect(jsonPath("$.data[0].employeeName").value(identity.get("full_name")))
                .andExpect(jsonPath("$.data[0].officeName").value(identity.get("office_name")));
    }

    @Test
    void ck43b_lateChangeRulesReasonSelfAndScope() {
        people.login(lan);
        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
        periodService.lock(MONTH.toString());

        people.login(chi);
        for (String reason : new String[]{"", "   ", null}) {
            assertThatThrownBy(() -> lateChangeService.create(new LateChangeRequest(an.getEmployeeId(), t1, null,
                    reason))).isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.REASON_REQUIRED);
        }
        assertThatThrownBy(() -> lateChangeService.create(new LateChangeRequest(chi.getEmployeeId(), t1, null, "x")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.SELF_ADJUST_FORBIDDEN);
        people.login(dung);
        assertThatThrownBy(() -> lateChangeService.create(new LateChangeRequest(an.getEmployeeId(), t1, null, "x")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(jdbc.queryForObject("select count(*) from timesheet_late_changes", Integer.class)).isZero();
    }

    @Test
    void ck44_aLateChangeOnAnOpenPeriodIsRejected() {
        LocalDate day = recentWorkday();
        assumeTrue(!YearMonth.from(day).equals(MONTH));
        people.login(chi);

        assertThatThrownBy(() -> lateChangeService.create(new LateChangeRequest(an.getEmployeeId(), day, null,
                "thử"))).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.PERIOD_NOT_LOCKED);
    }

    // ===== claim (CK-56) =====

    @Test
    void ck56_aDeadClaimIsTakenOverButAFreshOneBlocks() {
        periodRow();
        jdbc.update("update timesheet_periods set closing_started_at = now() - interval '15 minutes', "
                + "closing_started_by = ? where period_month = ?", chi.getId(), START);
        people.login(lan);
        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
        assertThat(periodService.lock(MONTH.toString()).lockedBy()).isEqualTo(lan.getId());

        YearMonth other = MONTH.minusMonths(1);
        jdbc.update("insert into timesheet_periods (period_month, start_date, end_date, closing_started_at, "
                + "closing_started_by) values (?, ?, ?, now() - interval '2 minutes', ?)", other.atDay(1),
                other.atDay(1), other.atEndOfMonth(), chi.getId());
        assertThatThrownBy(() -> periodService.lock(other.toString())).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.PERIOD_LOCK_IN_PROGRESS);
        assertThat(jdbc.queryForObject("select closing_started_by from timesheet_periods where period_month = ?",
                UUID.class, other.atDay(1))).isEqualTo(chi.getId());
    }

    // ===== quyền và phạm vi (CK-60..CK-68) =====

    @Test
    void ck60and61_employeesAndManagersCannotUseThePeriodApis() {
        Map<String, Object> before = period();
        for (User user : new User[]{an, binh}) {
            people.login(user);
            assertThatThrownBy(() -> periodService.list(MONTH.getYear())).isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
            assertThatThrownBy(() -> periodService.lockCheck(MONTH.toString())).isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
            assertThatThrownBy(() -> periodService.lock(MONTH.toString())).isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
        }
        assertPeriodUntouched(before);
    }

    @Test
    void ck60http_employeesGet403OnTheHrEndpoints() throws Exception {
        String auth = tokens.bearer(an);
        mockMvc.perform(get("/api/timesheet-days/periods?year=" + MONTH.getYear()).header("Authorization", auth))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/timesheet-days/periods/" + MONTH + "/lock-check").header("Authorization", auth))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/timesheet-days/periods/" + MONTH + "/lock").header("Authorization", auth))
                .andExpect(status().isForbidden());
    }

    @Test
    void ck62_anOfficeHrCannotLockAndNothingIsClaimed() {
        people.login(chi);
        Map<String, Object> before = period();

        assertThatThrownBy(() -> periodService.lock(MONTH.toString())).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.PERIOD_LOCK_SCOPE);

        assertPeriodUntouched(before);
    }

    @Test
    void ck63_lockCheckIsCutToTheScopeOfTheCaller() {
        missingOut(an, t1);
        missingOut(em, t1);

        people.login(chi);
        LockCheckResponse office = periodService.lockCheck(MONTH.toString());
        people.login(lan);
        LockCheckResponse company = periodService.lockCheck(MONTH.toString());

        assertThat(office.scope()).isEqualTo("OFFICE");
        assertThat(office.blockers()).extracting(b -> b.employeeId()).contains(an.getEmployeeId())
                .doesNotContain(em.getEmployeeId());
        assertThat(office.canLock()).isFalse();
        assertThat(company.scope()).isEqualTo("COMPANY");
        assertThat(company.blockers()).extracting(b -> b.employeeId()).contains(an.getEmployeeId(),
                em.getEmployeeId());
    }

    @Test
    void ck64_adminCanLockACleanPeriod() {
        people.login(admin);

        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
        assertThat(periodService.lock(MONTH.toString()).status()).isEqualTo(PeriodStatus.LOCKED);
    }

    @Test
    void ck66_withoutATokenEveryEndpointIs401() throws Exception {
        mockMvc.perform(get("/api/timesheet-days/periods?year=" + MONTH.getYear())).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/timesheet-days/periods/" + MONTH + "/status")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/timesheet-days/periods/" + MONTH + "/lock")).andExpect(status().isUnauthorized());
    }

    @Test
    void ck67_anyEmployeeSeesTheStatusButNotWhoLockedIt() throws Exception {
        people.login(lan);
        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
        periodService.lock(MONTH.toString());

        mockMvc.perform(get("/api/timesheet-days/periods/" + MONTH + "/status")
                        .header("Authorization", tokens.bearer(an)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("LOCKED"))
                .andExpect(jsonPath("$.data.month").value(MONTH.toString()))
                .andExpect(jsonPath("$.data.lockedAt").exists()).andExpect(jsonPath("$.data.lockedBy").doesNotExist())
                .andExpect(jsonPath("$.data.summary").doesNotExist());
    }

    @Test
    void ck68_onlyASuccessfulLockWritesTheAuditLine() {
        missingOut(an, t1);
        people.login(lan);
        assertThatThrownBy(() -> periodService.lock(MONTH.toString())).isInstanceOf(LockBlockedException.class);
        people.login(chi);
        assertThatThrownBy(() -> periodService.lock(MONTH.toString())).isInstanceOf(BusinessException.class);
        assertThat(auditLocked()).isZero();

        people.login(chi);
        decide(an, t1, DecisionChoice.FULL);
        people.login(lan);
        TimesheetOfficeClosingFixtures.closeAll(officeClosings, MONTH.toString());
        periodService.lock(MONTH.toString());

        assertThat(auditLocked()).isEqualTo(1);
        String meta = jdbc.queryForObject("select metadata::text from audit_logs where action = "
                + "'TIMESHEET_PERIOD_LOCKED'", String.class);
        assertThat(meta).contains("\"month\"").doesNotContainIgnoringCase("salary").doesNotContainIgnoringCase("amount");
    }

    @Test
    void periodsListShowsTwelveMonthsWithBlockerCountAndCanLock() {
        missingOut(an, t1);
        people.login(lan);

        List<PeriodRow> rows = periodService.list(MONTH.getYear());

        assertThat(rows).hasSize(12);
        PeriodRow row = rows.stream().filter(r -> r.month().equals(MONTH.toString())).findFirst().orElseThrow();
        assertThat(row.status()).isEqualTo(PeriodStatus.OPEN);
        assertThat(row.blockerCount()).isGreaterThanOrEqualTo(1);
        assertThat(row.canLock()).isFalse();
    }

    // ---- hàm phụ

    private int auditLocked() {
        entityManager.flush();
        return jdbc.queryForObject(AUDIT_LOCKED, Integer.class);
    }

    private DecisionResponse decide(User employee, LocalDate day, DecisionChoice choice) {
        return decisionService.decide(new DecisionRequest(employee.getEmployeeId(), day, choice, "xem log", null));
    }

    private void fullDay(User employee, LocalDate day) {
        punch(employee, day, "08:30:00");
        punch(employee, day, "17:30:00");
        timesheetService.recompute(employee.getEmployeeId(), day);
        assertThat(row(employee, day).get("status")).isEqualTo("WORK");
    }

    private void missingOut(User employee, LocalDate day) {
        punch(employee, day, "08:40:00");
        timesheetService.recompute(employee.getEmployeeId(), day);
        assertThat(row(employee, day).get("status")).isEqualTo("MISSING_OUT");
        assertThat(row(employee, day).get("paid_units")).isNull();
    }

    private void punch(User employee, LocalDate day, String time) {
        UUID office = jdbc.queryForObject("select office_id from employees where id = ?", UUID.class,
                employee.getEmployeeId());
        jdbc.update("""
                insert into attendance_punches (employee_id, office_id, work_date, punched_at, source)
                values (?, ?, ?, ?, 'KIOSK')""", employee.getEmployeeId(), office, day,
                Timestamp.from(at(day, time)));
    }

    private UUID pendingExplanation(User employee, LocalDate day) {
        return jdbc.queryForObject("""
                insert into attendance_explanations (employee_id, work_date, claimed_in, claimed_out, reason, status)
                values (?, ?, ?, ?, 'quên', 'PENDING') returning id
                """, UUID.class, employee.getEmployeeId(), day, Timestamp.from(at(day, "08:40")),
                Timestamp.from(at(day, "17:30")));
    }

    private static Instant at(LocalDate day, String time) {
        return day.atTime(LocalTime.parse(time)).atZone(ZONE).toInstant();
    }

    private Map<String, Object> row(User employee, LocalDate day) {
        return jdbc.queryForMap("""
                select status, paid_units, paid_units_source, decision_id, late_minutes, version
                from timesheet_days where employee_id = ? and work_date = ?""", employee.getEmployeeId(), day);
    }

    /**
     * Lệnh bị từ chối không được tạo, bắt đầu khoá hay khoá kỳ tháng trước: dòng kỳ y như trước khi gọi. Không đòi "chưa có
     * dòng" vì các lớp test khác dùng chung DB có thể đã tạo kỳ cho tháng trước (vd chạy vào ngày đầu tháng, tháng trước
     * của test trùng tháng các test lương / KPI dùng), làm test hỏng tuỳ ngày và thứ tự chạy.
     */
    private void assertPeriodUntouched(Map<String, Object> before) {
        assertThat(period()).isEqualTo(before);
    }

    private Map<String, Object> period() {
        List<Map<String, Object>> rows = jdbc.queryForList("select * from timesheet_periods where period_month = ?",
                START);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private void periodRow() {
        jdbc.update("insert into timesheet_periods (period_month, start_date, end_date) values (?, ?, ?) "
                + "on conflict (period_month) do nothing", START, START, END);
    }

    private Map<String, Object> counters() {
        return jdbc.queryForMap("""
                select (select count(*) from timesheet_days) as days, (select coalesce(sum(version), 0)
                from timesheet_days) as versions, (select count(*) from timesheet_periods) as periods,
                (select count(*) from timesheet_change_log) as log""");
    }

    // Đặt kỳ chứa ngày day thành LOCKED thẳng bằng SQL (không qua chốt) để thử riêng cổng ghi.
    private void lockDirectly(LocalDate day) {
        LocalDate start = day.withDayOfMonth(1);
        jdbc.update("""
                insert into timesheet_periods (period_month, start_date, end_date, status, locked_at, locked_by)
                values (?, ?, ?, 'LOCKED', now(), ?)
                on conflict (period_month) do update set status = 'LOCKED', locked_at = now(), locked_by = ?
                """, start, start, start.plusMonths(1).minusDays(1), lan.getId(), lan.getId());
        periodGuard.forget(start);
    }

    // Ngày làm việc gần nhất trước hôm nay (đủ gần để còn trong hạn giải trình 7 ngày).
    private static LocalDate recentWorkday() {
        LocalDate d = LocalDate.now(ZONE).minusDays(1);
        while (d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY) {
            d = d.minusDays(1);
        }
        return d;
    }
}
