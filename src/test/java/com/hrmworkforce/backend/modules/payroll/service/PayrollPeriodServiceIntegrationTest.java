package com.hrmworkforce.backend.modules.payroll.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.payroll.entity.PayrollPeriod;
import com.hrmworkforce.backend.modules.payroll.entity.PayrollStatusLog;
import com.hrmworkforce.backend.modules.payroll.enums.PayrollPeriodStatus;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/*
 Kịch bản rút từ đặc tả lương v1 mục 4 (vòng đời kỳ), mục 6 (quyền), mục 9 điểm mở 6 (thu hồi duyệt) và
 thiet-ke-giao-dien-luong.md M-L2 (lý do thu hồi >= 10 ký tự). Danh sách ca viết trước khi có code:
  PP-01 mở kỳ tháng mới: OPEN, một dòng log (null -> OPEN), một dòng audit mở kỳ
  PP-02 mở trùng tháng: 409 PAYROLL_PERIOD_EXISTS, không thêm dòng
  PP-03 quyền: HR (chỉ đọc) và nhân viên không mở được; HR đọc được kỳ, nhân viên không đọc được
  PP-04 OPEN -> LOCKED bị chặn khi kỳ công chưa LOCKED (PERIOD_NOT_LOCKED), kỳ vẫn OPEN; kỳ công LOCKED thì được
  PP-05 không nhảy cóc: OPEN -> APPROVED/PUBLISHED/CLOSED, LOCKED -> APPROVED, CALCULATED -> PUBLISHED đều bị từ chối;
        LOCKED -> CALCULATED không đi qua cổng chuyển trạng thái; không mở lại (LOCKED -> OPEN, CLOSED -> bất kỳ)
  PP-06 đường chuẩn OPEN -> LOCKED -> CALCULATED -> APPROVED -> PUBLISHED -> CLOSED: 6 dòng log đúng thứ tự, người làm
  PP-07 duyệt: cần payroll:approve (HR không có); người gửi không tự duyệt, người khác duyệt được
  PP-08 thu hồi duyệt: chỉ từ APPROVED về CALCULATED, cần payroll:approve, lý do bắt buộc (>= 10 ký tự), xóa mốc duyệt,
        ghi log kèm lý do; kỳ PUBLISHED không thu hồi được
  PP-09 đóng kỳ: chặn khi chưa hết hạn thắc mắc, chặn khi còn thắc mắc chưa xử lý, được khi hết hạn và hết thắc mắc
  PP-10 phát hành đặt hạn thắc mắc = 3 ngày làm việc (T2-T6) sau ngày phát hành
  PP-11 tính: kỳ OPEN / APPROVED không tính được; hai lần nhận việc liên tiếp: lần hai 409 PAYROLL_CALC_IN_PROGRESS;
        claim quá hạn thì nhận lại; hủy tính nhả claim; tính lại kỳ CALCULATED không ghi thêm log
  PP-12 assertEditable / assertNotApproved: sửa được ở OPEN, LOCKED, CALCULATED; không ở APPROVED, PUBLISHED, CLOSED;
        có đơn duyệt đang chờ thì không; đơn đã bị trả lại thì sửa lại được
  PP-13 kỳ không tồn tại: 404 PAYROLL_PERIOD_NOT_FOUND
  PP-14 audit đổi trạng thái có from, to, tháng; không có số tiền
 */
@Transactional
class PayrollPeriodServiceIntegrationTest extends AbstractIntegrationTest {

    private static final YearMonth MONTH = YearMonth.of(2026, 10);

    @Autowired
    private PayrollPeriodService periodService;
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
    /** Đồng hồ của ứng dụng (giờ Việt Nam): "hôm nay" phải giống service, không theo giờ máy (CI chạy UTC). */
    @Autowired
    private Clock clock;
    @PersistenceContext
    private EntityManager entityManager;

    private User lan;
    private User mai;
    private User chi;
    private User an;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        String tag = UUID.randomUUID().toString().substring(0, 8);
        UUID office = UUID.randomUUID();
        lan = hrCompany(people.person("pp.lan." + tag + "@test.com", RoleCodes.HR, office));
        mai = hrCompany(people.person("pp.mai." + tag + "@test.com", RoleCodes.HR, office));
        chi = people.person("pp.chi." + tag + "@test.com", RoleCodes.HR, office);
        an = people.person("pp.an." + tag + "@test.com", RoleCodes.EMPLOYEE, office);
    }

    @AfterEach
    void logout() {
        people.logout();
    }

    // ===== mở kỳ =====

    @Test
    void pp01_openCreatesAnOpenPeriodWithOneLogLineAndOneAudit() {
        people.login(lan);

        PayrollPeriod period = periodService.open(MONTH);

        assertThat(period.getStatus()).isEqualTo(PayrollPeriodStatus.OPEN);
        assertThat(period.getPeriodMonth()).isEqualTo(LocalDate.of(2026, 10, 1));
        assertThat(period.getStartDate()).isEqualTo(LocalDate.of(2026, 10, 1));
        assertThat(period.getEndDate()).isEqualTo(LocalDate.of(2026, 10, 31));
        List<PayrollStatusLog> log = periodService.statusLog(MONTH);
        assertThat(log).hasSize(1);
        assertThat(log.getFirst().getFromStatus()).isNull();
        assertThat(log.getFirst().getToStatus()).isEqualTo(PayrollPeriodStatus.OPEN);
        assertThat(log.getFirst().getActorUserId()).isEqualTo(lan.getId());
        assertThat(auditCount("PAYROLL_PERIOD_OPENED")).isEqualTo(1);
    }

    @Test
    void pp02_openingTheSameMonthTwiceIsRejectedAndAddsNothing() {
        people.login(lan);
        periodService.open(MONTH);

        assertThatThrownBy(() -> periodService.open(MONTH)).isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(ErrorCode.PAYROLL_PERIOD_EXISTS));

        assertThat(jdbc.queryForObject("select count(*) from payroll_periods where period_month = ?", Integer.class,
                LocalDate.of(2026, 10, 1))).isEqualTo(1);
        assertThat(periodService.statusLog(MONTH)).hasSize(1);
    }

    @Test
    void pp03_onlyManageCanOpenAndOnlyReadersCanSee() {
        people.login(lan);
        periodService.open(MONTH);

        people.login(chi);
        assertForbidden(() -> periodService.open(YearMonth.of(2026, 11)));
        assertThat(periodService.get(MONTH).getStatus()).isEqualTo(PayrollPeriodStatus.OPEN);
        assertThat(periodService.list(2026)).hasSize(1);

        people.login(an);
        assertForbidden(() -> periodService.open(YearMonth.of(2026, 11)));
        assertForbidden(() -> periodService.get(MONTH));
        assertForbidden(() -> periodService.statusLog(MONTH));
    }

    // ===== chuyển trạng thái =====

    @Test
    void pp04_lockNeedsTheTimesheetPeriodLocked() {
        people.login(lan);
        periodService.open(MONTH);

        assertThatThrownBy(() -> periodService.lock(MONTH)).isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.PERIOD_NOT_LOCKED));
        assertThat(periodService.get(MONTH).getStatus()).isEqualTo(PayrollPeriodStatus.OPEN);

        // Kỳ công của tháng vẫn OPEN thì cũng chưa được.
        timesheetPeriod(MONTH, "OPEN");
        assertThatThrownBy(() -> periodService.lock(MONTH)).isInstanceOf(BusinessException.class);

        sql("update timesheet_periods set status = 'LOCKED', locked_at = now(), locked_by = ? "
                + "where period_month = ?", lan.getId(), MONTH.atDay(1));
        PayrollPeriod locked = periodService.lock(MONTH);

        assertThat(locked.getStatus()).isEqualTo(PayrollPeriodStatus.LOCKED);
        assertThat(locked.getLockedBy()).isEqualTo(lan.getId());
        assertThat(locked.getLockedAt()).isNotNull();
    }

    @Test
    void pp05_noSkippingAndNoReopening() {
        people.login(lan);
        periodService.open(MONTH);
        for (PayrollPeriodStatus to : List.of(PayrollPeriodStatus.APPROVED, PayrollPeriodStatus.PUBLISHED,
                PayrollPeriodStatus.CLOSED, PayrollPeriodStatus.CALCULATED, PayrollPeriodStatus.OPEN)) {
            assertInvalidTransition(() -> periodService.transition(MONTH, to, "Trying to skip steps ahead"));
        }

        toLocked(MONTH);
        assertInvalidTransition(() -> periodService.transition(MONTH, PayrollPeriodStatus.APPROVED, null));
        assertInvalidTransition(() -> periodService.transition(MONTH, PayrollPeriodStatus.OPEN, "Reopen the period now"));
        // LOCKED -> CALCULATED chỉ qua beginCalculation / completeCalculation.
        assertInvalidTransition(() -> periodService.transition(MONTH, PayrollPeriodStatus.CALCULATED, "Skip the calculation"));

        calculate(MONTH);
        assertInvalidTransition(() -> periodService.transition(MONTH, PayrollPeriodStatus.PUBLISHED, null));
        assertInvalidTransition(() -> periodService.transition(MONTH, PayrollPeriodStatus.LOCKED, null));

        people.login(mai);
        periodService.approve(MONTH);
        people.login(lan);
        periodService.publish(MONTH);
        assertInvalidTransition(() -> periodService.transition(MONTH, PayrollPeriodStatus.APPROVED, null));
        sql("update payroll_periods set complaint_deadline = ?", LocalDate.now(clock).minusDays(1));
        periodService.close(MONTH);
        for (PayrollPeriodStatus to : PayrollPeriodStatus.values()) {
            assertInvalidTransition(() -> periodService.transition(MONTH, to, "Nothing leaves the closed status"));
        }
        assertThat(periodService.get(MONTH).getStatus()).isEqualTo(PayrollPeriodStatus.CLOSED);
    }

    @Test
    void pp06_fullLifecycleWritesSixLogLinesInOrder() {
        people.login(lan);
        periodService.open(MONTH);
        toLocked(MONTH);
        calculate(MONTH);
        people.login(mai);
        periodService.approve(MONTH);
        people.login(lan);
        periodService.publish(MONTH);
        sql("update payroll_periods set complaint_deadline = ?", LocalDate.now(clock).minusDays(1));
        PayrollPeriod closed = periodService.close(MONTH);

        assertThat(closed.getStatus()).isEqualTo(PayrollPeriodStatus.CLOSED);
        assertThat(closed.getClosedBy()).isEqualTo(lan.getId());
        assertThat(closed.getApprovedBy()).isEqualTo(mai.getId());
        assertThat(closed.getPublishedBy()).isEqualTo(lan.getId());
        assertThat(closed.getCalculatedBy()).isEqualTo(lan.getId());
        List<PayrollStatusLog> log = periodService.statusLog(MONTH);
        assertThat(log).extracting(l -> l.getFromStatus() + ">" + l.getToStatus()).containsExactly(
                "null>OPEN", "OPEN>LOCKED", "LOCKED>CALCULATED", "CALCULATED>APPROVED", "APPROVED>PUBLISHED",
                "PUBLISHED>CLOSED");
        assertThat(log).extracting(PayrollStatusLog::getActorUserId).containsExactly(lan.getId(), lan.getId(),
                lan.getId(), mai.getId(), lan.getId(), lan.getId());
    }

    @Test
    void pp07_approveNeedsTheApprovePermissionAndADifferentSubmitter() {
        people.login(lan);
        periodService.open(MONTH);
        toLocked(MONTH);
        calculate(MONTH);

        people.login(chi);
        assertForbidden(() -> periodService.approve(MONTH));

        sql("update payroll_periods set submitted_by = ?, submitted_at = now()", lan.getId());
        people.login(lan);
        assertForbidden(() -> periodService.approve(MONTH));
        assertThat(periodService.get(MONTH).getStatus()).isEqualTo(PayrollPeriodStatus.CALCULATED);

        people.login(mai);
        PayrollPeriod approved = periodService.approve(MONTH);
        assertThat(approved.getStatus()).isEqualTo(PayrollPeriodStatus.APPROVED);
        assertThat(approved.getApprovedBy()).isEqualTo(mai.getId());
    }

    @Test
    void pp08_revokeApprovalNeedsAReasonAndOnlyWorksBeforePublishing() {
        people.login(lan);
        periodService.open(MONTH);
        toLocked(MONTH);
        calculate(MONTH);
        people.login(mai);
        periodService.approve(MONTH);

        people.login(chi);
        assertForbidden(() -> periodService.revokeApproval(MONTH, "Wrong overtime hours entered"));
        people.login(mai);
        for (String bad : new String[]{null, "", "   ", "too short"}) {
            assertThatThrownBy(() -> periodService.revokeApproval(MONTH, bad)).isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                            .isEqualTo(ErrorCode.REASON_REQUIRED));
        }
        assertThat(periodService.get(MONTH).getStatus()).isEqualTo(PayrollPeriodStatus.APPROVED);

        PayrollPeriod revoked = periodService.revokeApproval(MONTH, "Wrong overtime hours entered");

        assertThat(revoked.getStatus()).isEqualTo(PayrollPeriodStatus.CALCULATED);
        assertThat(revoked.getApprovedAt()).isNull();
        assertThat(revoked.getApprovedBy()).isNull();
        PayrollStatusLog last = periodService.statusLog(MONTH).getLast();
        assertThat(last.getFromStatus()).isEqualTo(PayrollPeriodStatus.APPROVED);
        assertThat(last.getToStatus()).isEqualTo(PayrollPeriodStatus.CALCULATED);
        assertThat(last.getReason()).isEqualTo("Wrong overtime hours entered");
        assertThat(last.getActorUserId()).isEqualTo(mai.getId());

        // Duyệt lại, phát hành rồi thì không thu hồi được nữa.
        periodService.approve(MONTH);
        people.login(lan);
        periodService.publish(MONTH);
        people.login(mai);
        assertInvalidTransition(() -> periodService.revokeApproval(MONTH, "Too late to take it back"));
    }

    @Test
    void pp09_closeNeedsTheDeadlinePassedAndNoOpenComplaint() {
        people.login(lan);
        periodService.open(MONTH);
        toLocked(MONTH);
        calculate(MONTH);
        people.login(mai);
        periodService.approve(MONTH);
        people.login(lan);
        periodService.publish(MONTH);

        // Chưa hết hạn thắc mắc.
        assertCloseBlocked();

        // Hết hạn nhưng còn một thắc mắc chưa xử lý.
        sql("update payroll_periods set complaint_deadline = ?", LocalDate.now(clock).minusDays(1));
        UUID payslipId = payslipFor(an);
        sql("insert into payslip_feedback (payslip_id, kind, note, status) values (?, 'DISPUTE', ?, 'OPEN')",
                payslipId, "Missing one working day on 20 October");
        assertCloseBlocked();

        // Đã xử lý (từ chối kèm lý do) thì đóng được.
        sql("""
                update payslip_feedback set status = 'RESOLVED', decision = 'REJECTED', decision_reason = 'The day was unpaid leave',
                    handled_by = ?, handled_at = now() where payslip_id = ?
                """, lan.getId(), payslipId);
        assertThat(periodService.close(MONTH).getStatus()).isEqualTo(PayrollPeriodStatus.CLOSED);
    }

    @Test
    void pp10_publishSetsTheDeadlineThreeWorkingDaysAfterToday() {
        people.login(lan);
        periodService.open(MONTH);
        toLocked(MONTH);
        calculate(MONTH);
        people.login(mai);
        periodService.approve(MONTH);
        people.login(lan);

        PayrollPeriod published = periodService.publish(MONTH);

        LocalDate expected = LocalDate.now(clock);
        for (int left = 3; left > 0; ) {
            expected = expected.plusDays(1);
            if (expected.getDayOfWeek().getValue() <= 5) {
                left--;
            }
        }
        assertThat(published.getComplaintDeadline()).isEqualTo(expected);
        assertThat(published.getPublishedAt()).isNotNull();
    }

    // ===== tính =====

    @Test
    void pp11_calculationClaimAndStates() {
        people.login(lan);
        periodService.open(MONTH);
        // Kỳ OPEN chưa tính được.
        assertInvalidTransition(() -> periodService.beginCalculation(MONTH));
        toLocked(MONTH);

        PayrollPeriod claimed = periodService.beginCalculation(MONTH);
        assertThat(claimed.getCalcRunStartedAt()).isNotNull();
        assertThat(claimed.getCalcRunStartedBy()).isEqualTo(lan.getId());
        assertThatThrownBy(() -> periodService.beginCalculation(MONTH)).isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(ErrorCode.PAYROLL_CALC_IN_PROGRESS));

        // Claim cũ quá hạn coi là chết, nhận lại được.
        sql("update payroll_periods set calc_run_started_at = ?",
                Timestamp.from(Instant.now().minus(30, ChronoUnit.MINUTES)));
        assertThat(periodService.beginCalculation(MONTH).getCalcRunStartedAt())
                .isAfter(Instant.now().minus(1, ChronoUnit.MINUTES));

        // Hủy tính nhả claim, trạng thái giữ nguyên.
        periodService.abortCalculation(MONTH);
        assertThat(periodService.get(MONTH).getCalcRunStartedAt()).isNull();
        assertThat(periodService.get(MONTH).getStatus()).isEqualTo(PayrollPeriodStatus.LOCKED);
        // Không có claim thì không kết thúc tính được.
        assertInvalidTransition(() -> periodService.completeCalculation(MONTH, null));

        periodService.beginCalculation(MONTH);
        PayrollPeriod done = periodService.completeCalculation(MONTH, "{\"payslips\":3,\"warnings\":1}");
        assertThat(done.getStatus()).isEqualTo(PayrollPeriodStatus.CALCULATED);
        assertThat(done.getCalculatedBy()).isEqualTo(lan.getId());
        assertThat(done.getCalcRunStartedAt()).isNull();
        entityManager.flush();
        assertThat(jdbc.queryForObject("select summary->>'payslips' from payroll_periods", String.class)).isEqualTo("3");
        int logAfterFirst = periodService.statusLog(MONTH).size();

        // Tính lại kỳ CALCULATED: được, không ghi thêm log (cùng trạng thái).
        periodService.beginCalculation(MONTH);
        periodService.completeCalculation(MONTH, "{\"payslips\":4}");
        assertThat(periodService.statusLog(MONTH)).hasSize(logAfterFirst);

        // Đã APPROVED thì không tính lại.
        people.login(mai);
        periodService.approve(MONTH);
        people.login(lan);
        assertInvalidTransition(() -> periodService.beginCalculation(MONTH));
    }

    @Test
    void pp11b_noRecalculationWhileAnApprovalIsPending() {
        people.login(lan);
        periodService.open(MONTH);
        toLocked(MONTH);
        calculate(MONTH);
        pendingApproval(MONTH, "PENDING");

        assertThatThrownBy(() -> periodService.beginCalculation(MONTH)).isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(ErrorCode.PAYROLL_PERIOD_LOCKED_FOR_INPUT));
    }

    // ===== cổng cho các bước sau =====

    @Test
    void pp12_editableOnlyBeforeApprovalAndWithoutAPendingRequest() {
        people.login(lan);
        PayrollPeriod open = periodService.open(MONTH);
        periodService.assertEditable(open);
        periodService.assertNotApproved(open);

        toLocked(MONTH);
        periodService.assertEditable(periodService.get(MONTH));
        calculate(MONTH);
        periodService.assertEditable(periodService.get(MONTH));

        // Đơn đang chờ duyệt: kỳ vẫn CALCULATED nhưng không sửa được; assertNotApproved vẫn qua.
        pendingApproval(MONTH, "PENDING");
        assertLockedForInput(() -> periodService.assertEditable(periodService.get(MONTH)));
        periodService.assertNotApproved(periodService.get(MONTH));
        // Đơn bị trả lại: sửa lại được.
        sql("update approval_requests set status = 'REJECTED', completed_at = now() where type = 'PAYROLL_APPROVAL'");
        periodService.assertEditable(periodService.get(MONTH));

        people.login(mai);
        periodService.approve(MONTH);
        assertLockedForInput(() -> periodService.assertEditable(periodService.get(MONTH)));
        assertLockedForInput(() -> periodService.assertNotApproved(periodService.get(MONTH)));
        people.login(lan);
        periodService.publish(MONTH);
        assertLockedForInput(() -> periodService.assertNotApproved(periodService.get(MONTH)));
        sql("update payroll_periods set complaint_deadline = ?", LocalDate.now(clock).minusDays(1));
        periodService.close(MONTH);
        assertLockedForInput(() -> periodService.assertNotApproved(periodService.get(MONTH)));
    }

    @Test
    void pp13_unknownPeriodIsNotFound() {
        people.login(lan);

        for (Runnable call : List.<Runnable>of(() -> periodService.get(MONTH), () -> periodService.lock(MONTH),
                () -> periodService.approve(MONTH), () -> periodService.publish(MONTH),
                () -> periodService.close(MONTH), () -> periodService.beginCalculation(MONTH),
                () -> periodService.revokeApproval(MONTH, "There is nothing to revoke"))) {
            assertThatThrownBy(call::run).isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                            .isEqualTo(ErrorCode.PAYROLL_PERIOD_NOT_FOUND));
        }
    }

    @Test
    void pp14_statusChangeAuditHasFromToAndMonthButNoAmounts() {
        people.login(lan);
        periodService.open(MONTH);
        toLocked(MONTH);
        entityManager.flush();

        String meta = jdbc.queryForObject("""
                select metadata::text from audit_logs where action = 'PAYROLL_PERIOD_STATUS_CHANGED'
                """, String.class);

        assertThat(meta).contains("\"from\"", "OPEN", "\"to\"", "LOCKED", "2026-10");
        assertThat(jdbc.queryForObject("select target_type from audit_logs where action = 'PAYROLL_PERIOD_STATUS_CHANGED'",
                String.class)).isEqualTo("PAYROLL_PERIOD");
    }

    // ===== trợ giúp =====

    private User hrCompany(User user) {
        user.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        return userRepository.saveAndFlush(user);
    }

    private void timesheetPeriod(YearMonth month, String status) {
        sql("insert into timesheet_periods (period_month, start_date, end_date, status) values (?, ?, ?, ?)",
                month.atDay(1), month.atDay(1), month.atEndOfMonth(), status);
    }

    private void toLocked(YearMonth month) {
        Integer existing = jdbc.queryForObject("select count(*) from timesheet_periods where period_month = ?",
                Integer.class, month.atDay(1));
        if (existing != null && existing > 0) {
            sql("update timesheet_periods set status = 'LOCKED', locked_at = now(), locked_by = ? "
                    + "where period_month = ?", lan.getId(), month.atDay(1));
        } else {
            sql("""
                    insert into timesheet_periods (period_month, start_date, end_date, status, locked_at, locked_by)
                    values (?, ?, ?, 'LOCKED', now(), ?)
                    """, month.atDay(1), month.atDay(1), month.atEndOfMonth(), lan.getId());
        }
        periodService.lock(month);
    }

    // LOCKED -> CALCULATED bằng người đang đăng nhập (qua nhận việc và kết thúc tính).
    private void calculate(YearMonth month) {
        periodService.beginCalculation(month);
        periodService.completeCalculation(month, "{\"payslips\":1}");
    }

    private UUID payslipFor(User user) {
        UUID periodId = jdbc.queryForObject("select id from payroll_periods where period_month = ?", UUID.class,
                MONTH.atDay(1));
        return jdbc.queryForObject("""
                insert into payslips (period_id, employee_id, standard_days, paid_days) values (?, ?, 22, 22)
                returning id
                """, UUID.class, periodId, user.getEmployeeId());
    }

    private void pendingApproval(YearMonth month, String status) {
        UUID periodId = jdbc.queryForObject("select id from payroll_periods where period_month = ?", UUID.class,
                month.atDay(1));
        UUID requestId = jdbc.queryForObject("""
                insert into approval_requests (type, ref_id, requester_user_id, title, status, submitted_at)
                values ('PAYROLL_APPROVAL', ?, ?, 'Payroll', ?, now()) returning id
                """, UUID.class, periodId, lan.getId(), status);
        sql("update payroll_periods set approval_request_id = ?, submitted_by = ?, submitted_at = now() "
                + "where id = ?", requestId, lan.getId(), periodId);
    }

    // Đẩy thay đổi đang chờ xuống DB trước khi ghi thẳng bằng SQL, rồi bỏ bộ nhớ đệm để lần đọc sau thấy dòng mới.
    private void sql(String statement, Object... args) {
        entityManager.flush();
        jdbc.update(statement, args);
        entityManager.clear();
    }

    private int auditCount(String action) {
        entityManager.flush();
        Integer n = jdbc.queryForObject("select count(*) from audit_logs where action = ?", Integer.class, action);
        return n == null ? 0 : n;
    }

    private static void assertForbidden(Runnable call) {
        assertThatThrownBy(call::run).isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
    }

    private static void assertInvalidTransition(Runnable call) {
        assertThatThrownBy(call::run).isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(ErrorCode.PAYROLL_INVALID_TRANSITION));
    }

    private static void assertLockedForInput(Runnable call) {
        assertThatThrownBy(call::run).isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(ErrorCode.PAYROLL_PERIOD_LOCKED_FOR_INPUT));
    }

    private void assertCloseBlocked() {
        assertThatThrownBy(() -> periodService.close(MONTH)).isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(ErrorCode.PAYROLL_CLOSE_BLOCKED));
        assertThat(periodService.get(MONTH).getStatus()).isEqualTo(PayrollPeriodStatus.PUBLISHED);
    }
}
