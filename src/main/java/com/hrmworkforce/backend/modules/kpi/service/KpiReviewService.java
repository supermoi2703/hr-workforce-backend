package com.hrmworkforce.backend.modules.kpi.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.AdjustRequest;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.MyKpi;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.ReviewDetail;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.ReviewRow;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.TeamReviews;
import com.hrmworkforce.backend.modules.kpi.entity.KpiPeriod;
import com.hrmworkforce.backend.modules.kpi.entity.KpiReview;
import com.hrmworkforce.backend.modules.kpi.enums.KpiPeriodStatus;
import com.hrmworkforce.backend.modules.kpi.enums.KpiReviewStatus;
import com.hrmworkforce.backend.modules.kpi.repository.KpiPeriodRepository;
import com.hrmworkforce.backend.modules.kpi.repository.KpiProjectRatingRepository;
import com.hrmworkforce.backend.modules.kpi.repository.KpiReviewRepository;
import com.hrmworkforce.backend.modules.kpi.repository.KpiReviewTaskRepository;
import com.hrmworkforce.backend.modules.kpi.service.KpiViews.Flags;
import com.hrmworkforce.backend.modules.notification.enums.NotificationType;
import com.hrmworkforce.backend.modules.notification.service.NotificationParams;
import com.hrmworkforce.backend.modules.notification.service.NotificationService;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/*
 Dòng KPI từng người (ot-kpi.md mục 2.4, 2.7):
  - Sếp trực tiếp (OrgQueryService.managerOf hiện tại) xem cấp dưới trực tiếp, sửa hệ số cuối (bắt buộc lý do, 0..
    payroll.kpi_cap), khóa. Sửa và khóa chỉ khi kỳ ở REVIEW và dòng chưa khóa. Khóa chỉ sau khi HR đã chốt kỳ công
    tháng đó; trước khi khóa tính lại dòng đó lần cuối. Không ai sửa / khóa dòng của chính mình.
  - Nhân viên xem dòng của mình khi dòng đã khóa, kèm task đã tính.
  - HR (kpi:read) xem trong phạm vi dữ liệu. HR công ty mở khóa một dòng có lý do khi bảng lương tháng đó chưa gửi
    duyệt; tháng đang khóa thì về REVIEW.
 Audit không ghi hệ số.
 */
@Service
@RequiredArgsConstructor
public class KpiReviewService {

    private final KpiPeriodRepository periodRepository;
    private final KpiReviewRepository reviewRepository;
    private final KpiReviewTaskRepository reviewTaskRepository;
    private final KpiProjectRatingRepository ratingRepository;
    private final KpiPeriodService periodService;
    private final KpiComputeService computeService;
    private final KpiParamsProvider paramsProvider;
    private final KpiViews views;
    private final OrgQueryService orgQueryService;
    private final NotificationService notificationService;
    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUserProvider;
    private final AuditService auditService;
    private final Clock clock;
    @PersistenceContext
    private EntityManager entityManager;

    // ===== đọc =====

    // Cấp dưới trực tiếp của tôi có dòng KPI trong tháng.
    @Transactional(readOnly = true)
    public TeamReviews team(YearMonth month) {
        UUID me = currentUserProvider.requireEmployeeId();
        boolean timesheetLocked = periodService.timesheetLocked(month);
        BigDecimal cap = cap(month);
        Optional<KpiPeriod> found = periodRepository.findByPeriodMonth(month.atDay(1));
        if (found.isEmpty()) {
            return new TeamReviews(month.toString(), null, timesheetLocked, periodService.lockDeadline(month), cap,
                    List.of());
        }
        KpiPeriod period = found.get();
        Set<UUID> subordinates = orgQueryService.subordinatesOf(me, true);
        List<KpiReview> reviews = subordinates.isEmpty() ? List.of()
                : reviewRepository.findByPeriodIdAndEmployeeIdIn(period.getId(), subordinates);
        Context ctx = new Context(me, period, timesheetLocked, null);
        return new TeamReviews(month.toString(), period.getStatus(), timesheetLocked,
                periodService.lockDeadline(month), cap, views.rows(period, reviews, r -> flags(r, ctx)));
    }

    @Transactional(readOnly = true)
    public ReviewDetail detail(UUID id) {
        KpiReview review = find(id);
        KpiPeriod period = periodRepository.findById(review.getPeriodId()).orElseThrow();
        UUID me = currentUserProvider.employeeId().orElse(null);
        boolean self = review.getEmployeeId().equals(me);
        boolean allowed = (self && visibleToEmployee(review)) || canManage(review, me)
                || (currentUserProvider.hasPermission(KpiPeriodService.READ)
                && dataScopeService.canAccessEmployee(KpiPeriodService.READ, review.getEmployeeId()));
        if (!allowed) {
            currentUserProvider.require();
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        YearMonth month = YearMonth.from(period.getPeriodMonth());
        boolean timesheetLocked = periodService.timesheetLocked(month);
        Context ctx = new Context(me, period, timesheetLocked,
                periodService.isCompanyManager() ? periodService.payrollSubmitted(month) : null);
        ReviewRow row = views.row(period, review, flags(review, ctx));
        return new ReviewDetail(row, period.getStatus(), timesheetLocked, cap(month),
                views.tasks(reviewTaskRepository.findByReviewIdOrderByBaselineDueDateAscTaskKeyAsc(review.getId())),
                views.ratings(ratingRepository.findByPeriodIdAndEmployeeId(period.getId(), review.getEmployeeId())));
    }

    // KPI của tôi: số và task chỉ có khi dòng đã khóa.
    @Transactional(readOnly = true)
    public MyKpi mine(YearMonth month) {
        UUID me = currentUserProvider.requireEmployeeId();
        Optional<KpiPeriod> period = periodRepository.findByPeriodMonth(month.atDay(1));
        Optional<KpiReview> review = period.flatMap(p -> reviewRepository.findByPeriodIdAndEmployeeId(p.getId(), me));
        if (review.isEmpty()) {
            return new MyKpi(month.toString(), period.map(KpiPeriod::getStatus).orElse(null), null, false,
                    periodService.lockDeadline(month), null, List.of());
        }
        KpiReview r = review.get();
        if (!visibleToEmployee(r)) {
            return new MyKpi(month.toString(), period.get().getStatus(), r.getStatus(), false,
                    periodService.lockDeadline(month), null, List.of());
        }
        return new MyKpi(month.toString(), period.get().getStatus(), r.getStatus(), true,
                periodService.lockDeadline(month), views.row(period.get(), r, Flags.NONE),
                views.tasks(reviewTaskRepository.findByReviewIdOrderByBaselineDueDateAscTaskKeyAsc(r.getId())));
    }

    // HR: mọi dòng của tháng trong phạm vi dữ liệu, lọc văn phòng / phòng ban / trạng thái, sắp theo tên.
    @Transactional(readOnly = true)
    public PageResponse<ReviewRow> list(YearMonth month, UUID officeId, UUID departmentId, KpiReviewStatus status,
                                        Pageable pageable) {
        periodService.requireRead();
        KpiPeriod period = periodService.require(month);
        Optional<Set<UUID>> visible = dataScopeService.visibleEmployeeIds(KpiPeriodService.READ);
        List<KpiReview> reviews = reviewRepository.findByPeriodId(period.getId()).stream()
                .filter(r -> visible.map(ids -> ids.contains(r.getEmployeeId())).orElse(true))
                .filter(r -> officeId == null || officeId.equals(r.getOfficeId()))
                .filter(r -> status == null || status == r.getStatus())
                .toList();
        if (departmentId != null) {
            Map<UUID, EmployeeSummary> people = views.employees(reviews.stream().map(KpiReview::getEmployeeId)
                    .toList());
            reviews = reviews.stream().filter(r -> people.containsKey(r.getEmployeeId())
                    && departmentId.equals(people.get(r.getEmployeeId()).departmentId())).toList();
        }
        UUID me = currentUserProvider.employeeId().orElse(null);
        Context ctx = new Context(me, period, periodService.timesheetLocked(month), periodService.payrollSubmitted(month));
        List<ReviewRow> rows = views.rows(period, reviews, r -> flags(r, ctx));
        int from = (int) Math.min(pageable.getOffset(), rows.size());
        int to = Math.min(from + pageable.getPageSize(), rows.size());
        return PageResponse.from(new PageImpl<>(rows.subList(from, to), pageable, rows.size()));
    }

    // ===== sếp trực tiếp =====

    @Transactional
    public ReviewRow adjust(UUID id, AdjustRequest request) {
        UUID me = currentUserProvider.requireEmployeeId();
        KpiReview review = find(id);
        KpiPeriod period = editable(review, me);
        YearMonth month = YearMonth.from(period.getPeriodMonth());
        BigDecimal coefficient = request.coefficient();
        String reason = request.reason() == null || request.reason().isBlank() ? null : request.reason().strip();
        if (reason == null) {
            throw new BusinessException(ErrorCode.KPI_ADJUST_REASON_REQUIRED);
        }
        if (reason.length() > KpiPeriodService.MAX_REASON) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "Reason must be at most %d characters".formatted(KpiPeriodService.MAX_REASON));
        }
        if (coefficient != null) {
            BigDecimal cap = cap(month);
            if (coefficient.signum() < 0 || coefficient.compareTo(cap) > 0) {
                throw new BusinessException(ErrorCode.KPI_ADJUST_OUT_OF_RANGE,
                        "The adjusted KPI coefficient must be between 0 and %s".formatted(cap.toPlainString()));
            }
            review.setAdjustedCoefficient(coefficient.setScale(3, RoundingMode.HALF_UP));
            review.setAdjustReason(reason);
            review.setAdjustedByEmployeeId(me);
            review.setAdjustedAt(clock.instant());
        } else {
            review.setAdjustedCoefficient(null);
            review.setAdjustReason(null);
            review.setAdjustedByEmployeeId(null);
            review.setAdjustedAt(null);
        }
        review = reviewRepository.saveAndFlush(review);
        auditService.record(AuditEvent.of(AuditAction.KPI_REVIEW_ADJUSTED)
                .target(AuditTargetType.KPI_REVIEW, review.getId().toString(), month.toString())
                .subjectEmployee(review.getEmployeeId())
                .meta("month", month.toString()).meta("cleared", coefficient == null).meta("reason", reason));
        return views.row(period, review, flags(review, new Context(me, period, periodService.timesheetLocked(month),
                null)));
    }

    @Transactional
    public ReviewRow lock(UUID id) {
        UUID me = currentUserProvider.requireEmployeeId();
        KpiReview review = find(id);
        KpiPeriod period = editable(review, me);
        YearMonth month = YearMonth.from(period.getPeriodMonth());
        if (!periodService.lockTimesheetStatus(month)) {
            throw new BusinessException(ErrorCode.KPI_TIMESHEET_NOT_LOCKED);
        }
        // Lần tính cuối trước khi khóa (bản chụp task và số máy mới nhất).
        computeService.compute(month, List.of(review.getEmployeeId()));
        entityManager.refresh(review);
        review.setStatus(KpiReviewStatus.LOCKED);
        review.setLockedByEmployeeId(me);
        review.setLockedAt(clock.instant());
        review = reviewRepository.saveAndFlush(review);
        auditService.record(AuditEvent.of(AuditAction.KPI_REVIEW_LOCKED)
                .target(AuditTargetType.KPI_REVIEW, review.getId().toString(), month.toString())
                .subjectEmployee(review.getEmployeeId()).meta("month", month.toString()));
        notificationService.notifyEmployees(NotificationType.KPI_LOCKED, List.of(review.getEmployeeId()),
                NotificationParams.of("month", month.toString()), KpiPeriodService.LINK_MINE + month);
        return views.row(period, review, Flags.NONE);
    }

    // ===== HR công ty =====

    @Transactional
    public ReviewRow unlock(UUID id, String reason) {
        periodService.requireCompanyManage();
        String why = KpiPeriodService.requireUnlockReason(reason);
        KpiReview review = find(id);
        KpiPeriod period = periodRepository.findById(review.getPeriodId()).orElseThrow();
        YearMonth month = YearMonth.from(period.getPeriodMonth());
        period = periodService.lockExisting(month);
        entityManager.refresh(review);
        if (review.getStatus() != KpiReviewStatus.LOCKED) {
            throw new BusinessException(ErrorCode.KPI_REVIEW_NOT_LOCKED);
        }
        periodService.requirePayrollNotSubmitted(month);
        if (period.getStatus() == KpiPeriodStatus.LOCKED) {
            periodService.reopen(period, why);
            periodRepository.saveAndFlush(period);
        }
        review.setStatus(KpiReviewStatus.IN_REVIEW);
        review.setLockedByEmployeeId(null);
        review.setLockedAt(null);
        review = reviewRepository.saveAndFlush(review);
        auditService.record(AuditEvent.of(AuditAction.KPI_REVIEW_UNLOCKED)
                .target(AuditTargetType.KPI_REVIEW, review.getId().toString(), month.toString())
                .subjectEmployee(review.getEmployeeId()).meta("month", month.toString()).meta("reason", why));
        computeService.compute(month, List.of(review.getEmployeeId()));
        entityManager.refresh(review);
        UUID me = currentUserProvider.employeeId().orElse(null);
        return views.row(period, review, flags(review, new Context(me, period, periodService.timesheetLocked(month),
                false)));
    }

    // ===== nội bộ =====

    // Thông tin chung để tính cờ nút cho cả danh sách; payrollSubmitted null = không cần (không phải màn HR).
    private record Context(UUID me, KpiPeriod period, boolean timesheetLocked, Boolean payrollSubmitted) {
    }

    private Flags flags(KpiReview r, Context ctx) {
        boolean open = r.getStatus() == KpiReviewStatus.IN_REVIEW && ctx.period().getStatus() == KpiPeriodStatus.REVIEW;
        boolean canAdjust = open && canManage(r, ctx.me());
        boolean canUnlock = r.getStatus() == KpiReviewStatus.LOCKED && Boolean.FALSE.equals(ctx.payrollSubmitted())
                && periodService.isCompanyManager();
        return new Flags(canAdjust, canAdjust && ctx.timesheetLocked(), canUnlock);
    }

    // Sếp trực tiếp hiện tại, khác người được đánh giá.
    private boolean canManage(KpiReview review, UUID me) {
        if (me == null || me.equals(review.getEmployeeId())) {
            return false;
        }
        Optional<UUID> manager = orgQueryService.managerOf(review.getEmployeeId());
        return manager.filter(me::equals).isPresent();
    }

    // Kiểm quyền và trạng thái cho sửa / khóa; trả kỳ đã khóa for update (chờ lần tính máy đang chạy).
    private KpiPeriod editable(KpiReview review, UUID me) {
        if (review.getEmployeeId().equals(me)) {
            throw new BusinessException(ErrorCode.KPI_SELF_REVIEW);
        }
        if (!canManage(review, me)) {
            throw new BusinessException(ErrorCode.KPI_NOT_DIRECT_MANAGER);
        }
        KpiPeriod period = periodRepository.findById(review.getPeriodId()).orElseThrow();
        period = periodService.lockExisting(YearMonth.from(period.getPeriodMonth()));
        entityManager.refresh(review);
        if (review.getStatus() == KpiReviewStatus.LOCKED) {
            throw new BusinessException(ErrorCode.KPI_REVIEW_LOCKED);
        }
        if (period.getStatus() == KpiPeriodStatus.LOCKED) {
            throw new BusinessException(ErrorCode.KPI_PERIOD_LOCKED);
        }
        if (period.getStatus() != KpiPeriodStatus.REVIEW) {
            throw new BusinessException(ErrorCode.KPI_REVIEW_NOT_OPEN);
        }
        return period;
    }

    private static boolean visibleToEmployee(KpiReview review) {
        return review.getStatus() == KpiReviewStatus.LOCKED;
    }

    private KpiReview find(UUID id) {
        return reviewRepository.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.KPI_REVIEW_NOT_FOUND));
    }

    // Trần hệ số sửa tay = payroll.kpi_cap của tháng (khóa toàn công ty).
    private BigDecimal cap(YearMonth month) {
        return paramsProvider.resolve(month, null).overallCap();
    }
}
