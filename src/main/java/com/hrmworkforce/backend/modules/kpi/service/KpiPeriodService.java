package com.hrmworkforce.backend.modules.kpi.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.ComputeResponse;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.DepartmentProgress;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.PeriodDetail;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.PeriodResponse;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.Progress;
import com.hrmworkforce.backend.modules.kpi.entity.KpiPeriod;
import com.hrmworkforce.backend.modules.kpi.entity.KpiReview;
import com.hrmworkforce.backend.modules.kpi.entity.KpiReviewTask;
import com.hrmworkforce.backend.modules.kpi.enums.KpiPeriodStatus;
import com.hrmworkforce.backend.modules.kpi.enums.KpiReviewStatus;
import com.hrmworkforce.backend.modules.kpi.repository.KpiPeriodRepository;
import com.hrmworkforce.backend.modules.kpi.repository.KpiReviewRepository;
import com.hrmworkforce.backend.modules.kpi.repository.KpiReviewTaskRepository;
import com.hrmworkforce.backend.modules.kpi.service.KpiComputeService.ComputeResult;
import com.hrmworkforce.backend.modules.notification.enums.NotificationType;
import com.hrmworkforce.backend.modules.notification.service.NotificationParams;
import com.hrmworkforce.backend.modules.notification.service.NotificationService;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.organization.dto.response.OrgUnitRefResponse;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.payroll.service.PayrollStageQueryService;
import com.hrmworkforce.backend.modules.project.service.ProjectQueryService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetQueryService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/*
 Kỳ KPI của cả công ty (ot-kpi.md mục 2.1, 2.4). HR công ty (kpi:manage, phạm vi toàn công ty):
  - tính lại cả tháng (kỳ tự mở OPEN nếu chưa có; tháng chưa bắt đầu thì không);
  - chuyển giai đoạn OPEN -> RATING (báo PM) -> REVIEW (báo sếp trực tiếp) -> LOCKED. Trước mỗi lần chuyển tính lại cả
    tháng. Khóa tháng chỉ khi HR đã chốt kỳ công của tháng; dòng sếp chưa khóa giữ IN_REVIEW (lương dùng số máy và
    cảnh báo), không tính lại nữa;
  - mở lại tháng đã khóa (về REVIEW) chỉ trong giai đoạn hiệu chỉnh: bảng lương tháng đó chưa gửi duyệt, bắt buộc lý do.
 Xem kỳ và tiến độ khóa: kpi:read, đếm trong phạm vi dữ liệu. Audit không ghi hệ số.
 */
@Service
@RequiredArgsConstructor
public class KpiPeriodService {

    static final String READ = PermissionCodes.KPI_READ;
    static final String MANAGE = PermissionCodes.KPI_MANAGE;
    static final int MAX_REASON = 500;
    static final String LINK_RATINGS = "/kpi/ratings?month=";
    static final String LINK_REVIEWS = "/kpi/reviews?month=";
    static final String LINK_MINE = "/kpi/me?month=";

    private static final Map<KpiPeriodStatus, KpiPeriodStatus> NEXT = new EnumMap<>(Map.of(
            KpiPeriodStatus.OPEN, KpiPeriodStatus.RATING,
            KpiPeriodStatus.RATING, KpiPeriodStatus.REVIEW,
            KpiPeriodStatus.REVIEW, KpiPeriodStatus.LOCKED));

    private final KpiPeriodRepository periodRepository;
    private final KpiReviewRepository reviewRepository;
    private final KpiReviewTaskRepository reviewTaskRepository;
    private final KpiComputeService computeService;
    private final KpiParamsProvider paramsProvider;
    private final KpiViews views;
    private final TimesheetQueryService timesheetQueryService;
    private final PayrollStageQueryService payrollStage;
    private final ProjectQueryService projectQueryService;
    private final OrgQueryService orgQueryService;
    private final NotificationService notificationService;
    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUserProvider;
    private final AuditService auditService;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    @PersistenceContext
    private EntityManager entityManager;

    // ===== đọc =====

    @Transactional(readOnly = true)
    public List<PeriodResponse> list(int year) {
        requireRead();
        if (year < 2000 || year > 2200) {
            throw new BusinessException(ErrorCode.INVALID_PERIOD, "Year is out of range");
        }
        Optional<Set<UUID>> visible = dataScopeService.visibleEmployeeIds(READ);
        return periodRepository.findByPeriodMonthBetweenOrderByPeriodMonth(LocalDate.of(year, 1, 1),
                LocalDate.of(year, 12, 1)).stream().map(p -> response(p, scoped(p, visible))).toList();
    }

    @Transactional(readOnly = true)
    public PeriodDetail detail(YearMonth month) {
        requireRead();
        KpiPeriod period = require(month);
        List<KpiReview> reviews = scoped(period, dataScopeService.visibleEmployeeIds(READ));
        Map<UUID, EmployeeSummary> people = views.employees(reviews.stream().map(KpiReview::getEmployeeId).toList());
        Map<UUID, List<KpiReview>> byDepartment = new HashMap<>();
        for (KpiReview r : reviews) {
            EmployeeSummary e = people.get(r.getEmployeeId());
            byDepartment.computeIfAbsent(e == null ? null : e.departmentId(), k -> new ArrayList<>()).add(r);
        }
        Map<UUID, OrgUnitRefResponse> refs = orgQueryService.departmentRefs(byDepartment.keySet().stream()
                .filter(java.util.Objects::nonNull).toList());
        List<DepartmentProgress> departments = byDepartment.entrySet().stream().map(e -> {
            OrgUnitRefResponse ref = e.getKey() == null ? null : refs.get(e.getKey());
            Progress p = progress(e.getValue());
            return new DepartmentProgress(e.getKey(), ref == null ? null : ref.code(), ref == null ? null : ref.name(),
                    p.total(), p.locked(), p.pmNotRated());
        }).sorted(Comparator.comparing(DepartmentProgress::departmentCode, Comparator.nullsLast(String::compareTo)))
                .toList();
        return new PeriodDetail(response(period, reviews), departments);
    }

    // ===== HR công ty =====

    @Transactional
    public ComputeResponse recompute(YearMonth month) {
        requireCompanyManage();
        requireStarted(month);
        ComputeResult r = computeService.computeAll(month);
        return new ComputeResponse(month.toString(), r.periodLocked(), r.computed(), r.changed(), r.lockedSkipped());
    }

    @Transactional
    public PeriodResponse transition(YearMonth month, KpiPeriodStatus to) {
        requireCompanyManage();
        requireStarted(month);
        KpiPeriod period = lockOrOpen(month);
        KpiPeriodStatus from = period.getStatus();
        if (NEXT.get(from) != to) {
            throw new BusinessException(ErrorCode.KPI_PERIOD_INVALID_TRANSITION,
                    "The KPI month is %s and cannot move to %s".formatted(from, to));
        }
        if (to == KpiPeriodStatus.LOCKED && !lockTimesheetStatus(month)) {
            throw new BusinessException(ErrorCode.KPI_TIMESHEET_NOT_LOCKED);
        }
        computeService.computeAll(month);
        entityManager.flush();
        entityManager.refresh(period);
        UUID actor = currentUserProvider.userId();
        var now = clock.instant();
        switch (to) {
            case RATING -> {
                period.setRatingStartedAt(now);
                period.setRatingStartedBy(actor);
            }
            case REVIEW -> {
                period.setReviewStartedAt(now);
                period.setReviewStartedBy(actor);
            }
            case LOCKED -> {
                period.setLockedAt(now);
                period.setLockedBy(actor);
            }
            default -> throw new IllegalStateException("Unexpected KPI status " + to);
        }
        period.setStatus(to);
        period = periodRepository.saveAndFlush(period);
        auditService.record(AuditEvent.of(AuditAction.KPI_PERIOD_STATUS_CHANGED)
                .target(AuditTargetType.KPI_PERIOD, period.getId().toString(), month.toString())
                .meta("month", month.toString()).meta("from", from.name()).meta("to", to.name()));
        if (to == KpiPeriodStatus.RATING) {
            notifyRatingOpened(period, month);
        } else if (to == KpiPeriodStatus.REVIEW) {
            notifyReviewReady(period, month);
        }
        return response(period, reviewRepository.findByPeriodId(period.getId()));
    }

    // Mở lại tháng đã khóa (về REVIEW). Dòng đã khóa từng người vẫn giữ khóa.
    @Transactional
    public PeriodResponse unlock(YearMonth month, String reason) {
        requireCompanyManage();
        String why = requireUnlockReason(reason);
        KpiPeriod period = periodRepository.lockByPeriodMonth(month.atDay(1))
                .orElseThrow(() -> new BusinessException(ErrorCode.KPI_PERIOD_NOT_FOUND));
        if (period.getStatus() != KpiPeriodStatus.LOCKED) {
            throw new BusinessException(ErrorCode.KPI_PERIOD_INVALID_TRANSITION,
                    "Only a LOCKED KPI month can be unlocked; this one is %s".formatted(period.getStatus()));
        }
        requirePayrollNotSubmitted(month);
        reopen(period, why);
        period = periodRepository.saveAndFlush(period);
        auditService.record(AuditEvent.of(AuditAction.KPI_PERIOD_UNLOCKED)
                .target(AuditTargetType.KPI_PERIOD, period.getId().toString(), month.toString())
                .meta("month", month.toString()).meta("reason", why));
        return response(period, reviewRepository.findByPeriodId(period.getId()));
    }

    // ===== dùng chung trong module =====

    KpiPeriod require(YearMonth month) {
        return periodRepository.findByPeriodMonth(month.atDay(1))
                .orElseThrow(() -> new BusinessException(ErrorCode.KPI_PERIOD_NOT_FOUND));
    }

    /*
     Kỳ của tháng, khóa for update (chờ lần tính máy, chuyển giai đoạn đang chạy). Đọc lại sau khi có khóa: entity có thể
     đã nằm trong persistence context từ trước với trạng thái cũ.
     */
    KpiPeriod lockExisting(YearMonth month) {
        KpiPeriod period = periodRepository.lockByPeriodMonth(month.atDay(1))
                .orElseThrow(() -> new BusinessException(ErrorCode.KPI_PERIOD_NOT_FOUND));
        entityManager.refresh(period);
        return period;
    }

    void reopen(KpiPeriod period, String reason) {
        period.setStatus(KpiPeriodStatus.REVIEW);
        period.setUnlockedAt(clock.instant());
        period.setUnlockedBy(currentUserProvider.userId());
        period.setUnlockReason(reason);
    }

    LocalDate today() {
        return LocalDate.now(clock.withZone(OrgConstants.BUSINESS_ZONE));
    }

    // Ngày xét "PM của dự án trong tháng": cuối tháng, hoặc hôm nay nếu tháng chưa hết.
    LocalDate referenceDay(YearMonth month) {
        LocalDate end = month.atEndOfMonth();
        LocalDate today = today();
        return today.isBefore(end) ? today : end;
    }

    boolean timesheetLocked(YearMonth month) {
        return timesheetQueryService.isPeriodLocked(month.atDay(1));
    }

    boolean lockTimesheetStatus(YearMonth month) {
        return timesheetQueryService.isLocked(month.atDay(1));
    }

    boolean payrollSubmitted(YearMonth month) {
        return payrollStage.submittedForApproval(month);
    }

    LocalDate lockDeadline(YearMonth month) {
        return paramsProvider.lockDeadline(month);
    }

    // HR công ty: kpi:manage với phạm vi toàn công ty.
    boolean isCompanyManager() {
        return currentUserProvider.hasPermission(MANAGE) && dataScopeService.visibleEmployeeIds(MANAGE).isEmpty();
    }

    void requireCompanyManage() {
        if (!isCompanyManager()) {
            currentUserProvider.require();
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    void requireRead() {
        if (!currentUserProvider.hasPermission(READ)) {
            currentUserProvider.require();
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    void requirePayrollNotSubmitted(YearMonth month) {
        if (payrollStage.submittedForApprovalWithLock(month)) {
            throw new BusinessException(ErrorCode.KPI_PAYROLL_SUBMITTED);
        }
    }

    static String requireUnlockReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessException(ErrorCode.KPI_UNLOCK_REASON_REQUIRED);
        }
        String why = reason.strip();
        if (why.length() > MAX_REASON) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "Reason must be at most %d characters".formatted(MAX_REASON));
        }
        return why;
    }

    PeriodResponse response(KpiPeriod p, Collection<KpiReview> reviews) {
        YearMonth month = YearMonth.from(p.getPeriodMonth());
        return new PeriodResponse(month.toString(), p.getStatus(), p.getOpenedAt(), p.getRatingStartedAt(),
                p.getReviewStartedAt(), p.getLockedAt(), p.getUnlockedAt(), p.getUnlockReason(), p.getComputedAt(),
                lockDeadline(month), timesheetLocked(month), payrollSubmitted(month), progress(reviews));
    }

    // ===== nội bộ =====

    private void requireStarted(YearMonth month) {
        if (month.isAfter(YearMonth.from(today()))) {
            throw new BusinessException(ErrorCode.KPI_FUTURE_MONTH);
        }
    }

    private KpiPeriod lockOrOpen(YearMonth month) {
        jdbc.update("insert into kpi_periods (period_month) values (?) on conflict (period_month) do nothing",
                month.atDay(1));
        return lockExisting(month);
    }

    private List<KpiReview> scoped(KpiPeriod period, Optional<Set<UUID>> visible) {
        List<KpiReview> all = reviewRepository.findByPeriodId(period.getId());
        return visible.map(ids -> all.stream().filter(r -> ids.contains(r.getEmployeeId())).toList()).orElse(all);
    }

    private static Progress progress(Collection<KpiReview> reviews) {
        int locked = 0;
        int adjusted = 0;
        int notRated = 0;
        for (KpiReview r : reviews) {
            locked += r.getStatus() == KpiReviewStatus.LOCKED ? 1 : 0;
            adjusted += r.getAdjustedCoefficient() != null ? 1 : 0;
            notRated += r.getRatedProjects() < r.getRatingProjects() ? 1 : 0;
        }
        return new Progress(reviews.size(), locked, adjusted, notRated);
    }

    // PM của các dự án có người cần chấm (PM tại ngày xét của tháng).
    private void notifyRatingOpened(KpiPeriod period, YearMonth month) {
        LocalDate day = referenceDay(month);
        Set<UUID> projects = new LinkedHashSet<>();
        reviewTaskRepository.findByPeriodId(period.getId()).stream().map(KpiReviewTask::getProjectId)
                .forEach(projects::add);
        Set<UUID> managers = new LinkedHashSet<>();
        projects.forEach(p -> projectQueryService.projectManagerOn(p, day).ifPresent(managers::add));
        if (!managers.isEmpty()) {
            notificationService.notifyEmployees(NotificationType.KPI_RATING_OPENED, managers,
                    NotificationParams.of("month", month.toString()), LINK_RATINGS + month);
        }
    }

    // Sếp trực tiếp của những người còn dòng chưa khóa.
    private void notifyReviewReady(KpiPeriod period, YearMonth month) {
        Set<UUID> managers = new LinkedHashSet<>();
        reviewRepository.findByPeriodId(period.getId()).stream()
                .filter(r -> r.getStatus() != KpiReviewStatus.LOCKED)
                .forEach(r -> orgQueryService.managerOf(r.getEmployeeId()).ifPresent(managers::add));
        if (!managers.isEmpty()) {
            notificationService.notifyEmployees(NotificationType.KPI_REVIEW_READY, managers,
                    NotificationParams.of("month", month.toString()), LINK_REVIEWS + month);
        }
    }
}
