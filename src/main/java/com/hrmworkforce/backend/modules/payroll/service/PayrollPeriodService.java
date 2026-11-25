package com.hrmworkforce.backend.modules.payroll.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.payroll.entity.PayrollPeriod;
import com.hrmworkforce.backend.modules.payroll.entity.PayrollStatusLog;
import com.hrmworkforce.backend.modules.payroll.enums.PayrollPeriodStatus;
import com.hrmworkforce.backend.modules.notification.enums.NotificationType;
import com.hrmworkforce.backend.modules.notification.service.NotificationService;
import com.hrmworkforce.backend.modules.payroll.repository.PayrollPeriodRepository;
import com.hrmworkforce.backend.modules.payroll.repository.PayrollStatusLogRepository;
import com.hrmworkforce.backend.modules.payroll.repository.PayslipFeedbackRepository;
import com.hrmworkforce.backend.modules.payroll.repository.PayslipRepository;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import com.hrmworkforce.backend.modules.timesheet.enums.PeriodStatus;
import com.hrmworkforce.backend.modules.timesheet.repository.TimesheetPeriodRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.hrmworkforce.backend.modules.payroll.enums.PayrollPeriodStatus.APPROVED;
import static com.hrmworkforce.backend.modules.payroll.enums.PayrollPeriodStatus.CALCULATED;
import static com.hrmworkforce.backend.modules.payroll.enums.PayrollPeriodStatus.CLOSED;
import static com.hrmworkforce.backend.modules.payroll.enums.PayrollPeriodStatus.LOCKED;
import static com.hrmworkforce.backend.modules.payroll.enums.PayrollPeriodStatus.OPEN;
import static com.hrmworkforce.backend.modules.payroll.enums.PayrollPeriodStatus.PUBLISHED;

/*
 Vòng đời kỳ lương (đặc tả lương v1 mục 4): một kỳ cho cả công ty theo tháng dương lịch, 6 trạng thái.
   OPEN -> LOCKED (kỳ công của tháng đã LOCKED) -> CALCULATED (qua beginCalculation / completeCalculation)
        -> APPROVED (payroll:approve, người duyệt khác người gửi) -> PUBLISHED -> CLOSED
   APPROVED -> CALCULATED chỉ là thu hồi duyệt (payroll:approve, lý do bắt buộc). Không nhảy cóc, không mở lại.
 "Chờ duyệt" không phải trạng thái kỳ: đơn nằm ở ApprovalService (approval_request_id), kỳ vẫn CALCULATED; lúc đó không
 tính lại, không sửa khoản nhập (assertEditable). Mọi chuyển trạng thái chạy trong một giao dịch, khóa dòng kỳ
 for update, ghi payroll_status_log (ai, lúc nào, từ-sang, lý do) và audit (không có số tiền).
 Mở kỳ (open) không cần kỳ công đã khóa: kỳ OPEN chỉ chưa tính được; chuyển sang LOCKED mới đòi kỳ công LOCKED.
 Tính lại cùng trạng thái CALCULATED không phải chuyển trạng thái nên không ghi log; calculated_at/by giữ lần gần nhất.
 Chặn tính đồng thời: calc_run_started_at (claim); claim quá CALC_CLAIM_TIMEOUT coi là chết và cho nhận lại.
 Hạn thắc mắc: payroll.complaint_days ngày làm việc (T2-T6) sau ngày phát hành; chưa trừ ngày lễ của văn phòng.
 */
@Service
@RequiredArgsConstructor
public class PayrollPeriodService {

    static final String READ_PERMISSION = "payroll:read";
    static final String MANAGE_PERMISSION = "payroll:manage";
    static final String APPROVE_PERMISSION = "payroll:approve";
    static final String COMPLAINT_DAYS_KEY = "payroll.complaint_days";
    static final int MIN_REASON_LENGTH = 10;
    static final int MAX_REASON_LENGTH = 1000;
    static final Duration CALC_CLAIM_TIMEOUT = Duration.ofMinutes(10);

    private static final Map<PayrollPeriodStatus, Set<PayrollPeriodStatus>> ALLOWED = new EnumMap<>(
            PayrollPeriodStatus.class);

    static {
        ALLOWED.put(OPEN, EnumSet.of(LOCKED));
        ALLOWED.put(LOCKED, EnumSet.of(CALCULATED));
        ALLOWED.put(CALCULATED, EnumSet.of(APPROVED));
        ALLOWED.put(APPROVED, EnumSet.of(PUBLISHED, CALCULATED));
        ALLOWED.put(PUBLISHED, EnumSet.of(CLOSED));
        ALLOWED.put(CLOSED, EnumSet.noneOf(PayrollPeriodStatus.class));
    }

    private final PayrollPeriodRepository periodRepository;
    private final PayrollStatusLogRepository statusLogRepository;
    private final PayslipFeedbackRepository feedbackRepository;
    private final TimesheetPeriodRepository timesheetPeriodRepository;
    private final CurrentUserProvider currentUserProvider;
    private final AuditService auditService;
    private final DataScopeService dataScopeService;
    private final PolicySettings policySettings;
    private final PayslipRepository payslipRepository;
    private final NotificationService notificationService;
    private final Clock clock;

    // ===== đọc =====

    @Transactional(readOnly = true)
    public PayrollPeriod get(YearMonth month) {
        require(READ_PERMISSION);
        return find(month);
    }

    // 12 tháng của một năm: chỉ những tháng đã có kỳ.
    @Transactional(readOnly = true)
    public List<PayrollPeriod> list(int year) {
        require(READ_PERMISSION);
        if (year < 2000 || year > 2200) {
            throw new BusinessException(ErrorCode.INVALID_PERIOD, "Year is out of range");
        }
        return periodRepository.findByPeriodMonthBetweenOrderByPeriodMonth(LocalDate.of(year, 1, 1),
                LocalDate.of(year, 12, 1));
    }

    @Transactional(readOnly = true)
    public List<PayrollStatusLog> statusLog(YearMonth month) {
        require(READ_PERMISSION);
        return statusLogRepository.findByPeriodIdOrderByCreatedAtAscIdAsc(find(month).getId());
    }

    // ===== mở kỳ và chuyển trạng thái =====

    // Mở kỳ của một tháng (duy nhất mỗi tháng).
    @Transactional
    public PayrollPeriod open(YearMonth month) {
        requireCompanyWide(MANAGE_PERMISSION);
        validate(month);
        UUID actor = currentUserProvider.userId();
        if (periodRepository.findByPeriodMonth(month.atDay(1)).isPresent()) {
            throw new BusinessException(ErrorCode.PAYROLL_PERIOD_EXISTS);
        }
        PayrollPeriod period = new PayrollPeriod();
        period.setPeriodMonth(month.atDay(1));
        period.setStartDate(month.atDay(1));
        period.setEndDate(month.atEndOfMonth());
        period.setStatus(OPEN);
        try {
            period = periodRepository.saveAndFlush(period);
        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            // Hai người mở cùng lúc: ràng buộc duy nhất uk_payroll_periods_month.
            throw new BusinessException(ErrorCode.PAYROLL_PERIOD_EXISTS);
        }
        statusLogRepository.save(new PayrollStatusLog(period.getId(), null, OPEN, actor, null, clock.instant()));
        auditService.record(AuditEvent.of(AuditAction.PAYROLL_PERIOD_OPENED)
                .target(AuditTargetType.PAYROLL_PERIOD, month.toString(), month.toString())
                .meta("month", month.toString()));
        return period;
    }

    // OPEN -> LOCKED: chỉ khi kỳ công của tháng đó đã LOCKED.
    @Transactional
    public PayrollPeriod lock(YearMonth month) {
        return transition(month, LOCKED, null);
    }

    // CALCULATED -> APPROVED. Đường chuẩn là bộ xử lý đơn duyệt (bước sau); ở đây kiểm quyền và người gửi khác người duyệt.
    @Transactional
    public PayrollPeriod approve(YearMonth month) {
        return transition(month, APPROVED, null);
    }

    // APPROVED -> PUBLISHED, đặt hạn thắc mắc.
    @Transactional
    public PayrollPeriod publish(YearMonth month) {
        return transition(month, PUBLISHED, null);
    }

    // PUBLISHED -> CLOSED: hết hạn thắc mắc và không còn thắc mắc chưa xử lý.
    @Transactional
    public PayrollPeriod close(YearMonth month) {
        return transition(month, CLOSED, null);
    }

    // Điểm mở 6: APPROVED -> CALCULATED khi chưa phát hành, chỉ payroll:approve, bắt buộc lý do.
    @Transactional
    public PayrollPeriod revokeApproval(YearMonth month, String reason) {
        return transition(month, CALCULATED, reason);
    }

    /*
     Cổng chung của mọi chuyển trạng thái: kiểm quyền theo bước, kiểm bảng chuyển hợp lệ, điều kiện riêng từng bước,
     đặt các mốc, ghi log và audit. LOCKED -> CALCULATED không đi qua đây (phải qua beginCalculation / completeCalculation).
     */
    @Transactional
    public PayrollPeriod transition(YearMonth month, PayrollPeriodStatus to, String reason) {
        if (month == null || to == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Month and target status are required");
        }
        requireCompanyWide(permissionFor(to));
        UUID actor = currentUserProvider.userId();
        PayrollPeriod period = lockRow(month);
        PayrollPeriodStatus from = period.getStatus();
        if (!ALLOWED.get(from).contains(to) || (from == LOCKED && to == CALCULATED)) {
            throw new BusinessException(ErrorCode.PAYROLL_INVALID_TRANSITION,
                    "A payroll period cannot move from %s to %s".formatted(from, to));
        }
        Instant now = clock.instant();
        String cleanReason = null;
        if (from == APPROVED && to == CALCULATED) {
            cleanReason = requireReason(reason);
            period.setApprovedAt(null);
            period.setApprovedBy(null);
        } else if (reason != null && !reason.isBlank()) {
            cleanReason = requireReason(reason);
        }
        switch (to) {
            case LOCKED -> {
                requireTimesheetLocked(month);
                period.setLockedAt(now);
                period.setLockedBy(actor);
            }
            case APPROVED -> {
                if (actor.equals(period.getSubmittedBy())) {
                    throw new BusinessException(ErrorCode.FORBIDDEN, "The approver must differ from the submitter");
                }
                period.setApprovedAt(now);
                period.setApprovedBy(actor);
            }
            case PUBLISHED -> {
                period.setPublishedAt(now);
                period.setPublishedBy(actor);
                period.setComplaintDeadline(
                        addWorkingDays(LocalDate.now(clock), policySettings.getInt(COMPLAINT_DAYS_KEY)));
            }
            case CLOSED -> {
                requireCloseable(period);
                period.setClosedAt(now);
                period.setClosedBy(actor);
            }
            default -> {
                // CALCULATED (thu hồi duyệt): mốc approved_* đã xóa ở trên.
            }
        }
        period.setStatus(to);
        period = periodRepository.saveAndFlush(period);
        recordTransition(period, from, to, actor, cleanReason, now);
        if (to == PUBLISHED) {
            notifyPublished(period);
        }
        return period;
    }

    // ===== tính lương (bước sau gọi) =====

    /*
     Nhận việc tính: kỳ LOCKED hoặc CALCULATED (chưa có đơn chờ duyệt) và không ai đang tính (claim còn mới).
     Giao dịch ngắn, commit ngay để người khác thấy claim.
     */
    @Transactional
    public PayrollPeriod beginCalculation(YearMonth month) {
        require(MANAGE_PERMISSION);
        UUID actor = currentUserProvider.userId();
        PayrollPeriod period = lockRow(month);
        assertCalculable(period);
        Instant now = clock.instant();
        if (period.getCalcRunStartedAt() != null
                && period.getCalcRunStartedAt().isAfter(now.minus(CALC_CLAIM_TIMEOUT))) {
            throw new BusinessException(ErrorCode.PAYROLL_CALC_IN_PROGRESS);
        }
        period.setCalcRunStartedAt(now);
        period.setCalcRunStartedBy(actor);
        return periodRepository.saveAndFlush(period);
    }

    /*
     Kết thúc tính: LOCKED hoặc CALCULATED -> CALCULATED, đặt calculated_at/by và summary, xóa claim. Gọi trong CÙNG
     giao dịch với việc ghi phiếu để lỗi giữa chừng giữ nguyên kết quả cũ. Chỉ ghi log khi từ LOCKED sang.
     */
    @Transactional
    public PayrollPeriod completeCalculation(YearMonth month, String summaryJson) {
        require(MANAGE_PERMISSION);
        UUID actor = currentUserProvider.userId();
        PayrollPeriod period = lockRow(month);
        assertCalculable(period);
        if (period.getCalcRunStartedAt() == null) {
            throw new BusinessException(ErrorCode.PAYROLL_INVALID_TRANSITION,
                    "The calculation was not started for this period");
        }
        PayrollPeriodStatus from = period.getStatus();
        Instant now = clock.instant();
        period.setStatus(CALCULATED);
        period.setCalculatedAt(now);
        period.setCalculatedBy(actor);
        period.setSummary(summaryJson);
        period.setCalcRunStartedAt(null);
        period.setCalcRunStartedBy(null);
        period = periodRepository.saveAndFlush(period);
        if (from != CALCULATED) {
            recordTransition(period, from, CALCULATED, actor, null, now);
        }
        return period;
    }

    // Tính lỗi hoặc hủy: nhả claim, trạng thái giữ nguyên.
    @Transactional
    public void abortCalculation(YearMonth month) {
        require(MANAGE_PERMISSION);
        PayrollPeriod period = lockRow(month);
        period.setCalcRunStartedAt(null);
        period.setCalcRunStartedBy(null);
        periodRepository.saveAndFlush(period);
    }

    // ===== cổng cho các bước sau =====

    /*
     Khóa dòng kỳ for share rồi kiểm sửa được (ghi khoản nhập): chuyển trạng thái giữ for update nên hai bên chờ nhau,
     không có khoản nào lọt vào kỳ vừa APPROVED. Phải gọi trong giao dịch ghi.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public PayrollPeriod lockForEdit(YearMonth month) {
        PayrollPeriod period = periodRepository.shareLockByPeriodMonth(month.atDay(1))
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYROLL_PERIOD_NOT_FOUND));
        assertEditable(period);
        return period;
    }

    // Kỳ chưa APPROVED (OPEN, LOCKED, CALCULATED), nếu không thì 409 PAYROLL_PERIOD_LOCKED_FOR_INPUT.
    public void assertNotApproved(PayrollPeriod period) {
        PayrollPeriodStatus status = period.getStatus();
        if (status == APPROVED || status == PUBLISHED || status == CLOSED) {
            throw new BusinessException(ErrorCode.PAYROLL_PERIOD_LOCKED_FOR_INPUT,
                    "The payroll period is %s; inputs can no longer be changed".formatted(status));
        }
    }

    // Sửa được khoản nhập: kỳ chưa APPROVED và không có đơn duyệt đang chờ (đặc tả mục 4, dòng CALCULATED).
    public void assertEditable(PayrollPeriod period) {
        assertNotApproved(period);
        if (periodRepository.hasPendingApproval(period.getId())) {
            throw new BusinessException(ErrorCode.PAYROLL_PERIOD_LOCKED_FOR_INPUT,
                    "The payroll period is waiting for approval; inputs cannot be changed");
        }
    }

    // Tính (lại) được: kỳ LOCKED hoặc CALCULATED chưa gửi duyệt (PR-54).
    public void assertCalculable(PayrollPeriod period) {
        if (period.getStatus() != LOCKED && period.getStatus() != CALCULATED) {
            throw new BusinessException(ErrorCode.PAYROLL_INVALID_TRANSITION,
                    "Only a LOCKED or CALCULATED period can be calculated; this one is %s".formatted(period.getStatus()));
        }
        if (periodRepository.hasPendingApproval(period.getId())) {
            throw new BusinessException(ErrorCode.PAYROLL_PERIOD_LOCKED_FOR_INPUT,
                    "The payroll period is waiting for approval; it cannot be recalculated");
        }
    }

    // ===== nội bộ =====

    private PayrollPeriod find(YearMonth month) {
        validate(month);
        return periodRepository.findByPeriodMonth(month.atDay(1))
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYROLL_PERIOD_NOT_FOUND));
    }

    private PayrollPeriod lockRow(YearMonth month) {
        validate(month);
        return periodRepository.lockByPeriodMonth(month.atDay(1))
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYROLL_PERIOD_NOT_FOUND));
    }

    private static void validate(YearMonth month) {
        if (month == null || month.getYear() < 2000 || month.getYear() > 2200) {
            throw new BusinessException(ErrorCode.INVALID_PERIOD);
        }
    }

    private static String permissionFor(PayrollPeriodStatus to) {
        return to == APPROVED || to == CALCULATED ? APPROVE_PERMISSION : MANAGE_PERMISSION;
    }

    private void require(String permission) {
        if (!currentUserProvider.hasPermission(permission)) {
            currentUserProvider.require();
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    void requireCompanyWide(String permission) {
        require(permission);
        if (dataScopeService.visibleEmployeeIds(permission).isPresent()) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    private static String requireReason(String reason) {
        String clean = reason == null ? "" : reason.strip();
        if (clean.length() < MIN_REASON_LENGTH) {
            throw new BusinessException(ErrorCode.REASON_REQUIRED,
                    "A reason of at least %d characters is required".formatted(MIN_REASON_LENGTH));
        }
        if (clean.length() > MAX_REASON_LENGTH) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "Reason must be at most %d characters".formatted(MAX_REASON_LENGTH));
        }
        return clean;
    }

    // Kỳ công của tháng đã LOCKED chưa (không kiểm quyền; dùng cho hộp kiểm tra và cổng chốt).
    boolean isTimesheetLocked(YearMonth month) {
        return timesheetPeriodRepository.findByPeriodMonth(month.atDay(1))
                .map(p -> p.getStatus() == PeriodStatus.LOCKED).orElse(false);
    }

    private void requireTimesheetLocked(YearMonth month) {
        if (!isTimesheetLocked(month)) {
            throw new BusinessException(ErrorCode.PERIOD_NOT_LOCKED,
                    "The timesheet period of %s must be locked before the payroll period".formatted(month));
        }
    }

    private void requireCloseable(PayrollPeriod period) {
        LocalDate deadline = period.getComplaintDeadline();
        if (deadline != null && !LocalDate.now(clock).isAfter(deadline)) {
            throw new BusinessException(ErrorCode.PAYROLL_CLOSE_BLOCKED,
                    "The complaint period runs until %s".formatted(deadline));
        }
        if (feedbackRepository.countOpenByPeriodId(period.getId()) > 0) {
            throw new BusinessException(ErrorCode.PAYROLL_CLOSE_BLOCKED, "Some complaints are still unresolved");
        }
    }

    private static LocalDate addWorkingDays(LocalDate from, int days) {
        LocalDate day = from;
        int left = Math.max(days, 0);
        while (left > 0) {
            day = day.plusDays(1);
            if (day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY) {
                left--;
            }
        }
        return day;
    }

    // Thông báo trong app cho người có phiếu, cùng giao dịch với việc phát hành. Params không có số tiền.
    private void notifyPublished(PayrollPeriod period) {
        List<UUID> employeeIds = payslipRepository.employeeIdsByPeriodId(period.getId());
        notificationService.notifyEmployees(NotificationType.PAYSLIP_PUBLISHED, employeeIds,
                Map.of("period", YearMonth.from(period.getPeriodMonth()).toString(),
                        "complaintDeadline", String.valueOf(period.getComplaintDeadline())),
                "/payslips", "PAYSLIP_PUBLISHED:" + period.getPeriodMonth());
    }

    private void recordTransition(PayrollPeriod period, PayrollPeriodStatus from, PayrollPeriodStatus to, UUID actor,
                                  String reason, Instant now) {
        statusLogRepository.save(new PayrollStatusLog(period.getId(), from, to, actor, reason, now));
        String month = YearMonth.from(period.getPeriodMonth()).toString();
        auditService.record(AuditEvent.of(AuditAction.PAYROLL_PERIOD_STATUS_CHANGED)
                .target(AuditTargetType.PAYROLL_PERIOD, month, month)
                .meta("month", month).meta("from", from.name()).meta("to", to.name()));
    }
}
