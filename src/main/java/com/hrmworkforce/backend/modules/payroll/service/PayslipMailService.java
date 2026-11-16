package com.hrmworkforce.backend.modules.payroll.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.common.util.EmailUtils;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollMailDtos.MailPreview;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollMailDtos.MailQueued;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollMailDtos.MailRequest;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollMailDtos.MailScope;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollMailDtos.MailStatusResponse;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollMailDtos.MailStatusRow;
import com.hrmworkforce.backend.modules.payroll.entity.PayrollPeriod;
import com.hrmworkforce.backend.modules.payroll.entity.Payslip;
import com.hrmworkforce.backend.modules.payroll.entity.PayslipMailLog;
import com.hrmworkforce.backend.modules.payroll.enums.PayrollPeriodStatus;
import com.hrmworkforce.backend.modules.payroll.enums.PayslipMailStatus;
import com.hrmworkforce.backend.modules.payroll.repository.PayrollPeriodRepository;
import com.hrmworkforce.backend.modules.payroll.repository.PayslipMailLogRepository;
import com.hrmworkforce.backend.modules.payroll.repository.PayslipRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.MAX_PAGE_SIZE;

/*
 Gửi mail thông báo phiếu lương (M-L8, chỉ chế độ thông báo kèm link, không có số tiền).
  - Lời nhắn đầu mail (intro, tối đa 300 ký tự) chỉ đi theo sự kiện, không lưu, không vào audit; retry không có intro.
  - Xếp hàng: payroll:manage và phạm vi toàn công ty; kỳ phải PUBLISHED, CLOSED cũng 409 PERIOD_NOT_PUBLISHED. Tạo hoặc
    cập nhật dòng PENDING cho người có phiếu trong kỳ rồi phát sự kiện; việc gửi thật chạy sau commit (PayslipMailListener).
  - ALL bỏ qua người đã SENT và người PENDING mới xếp hàng (dưới PENDING_STALE: tránh bấm đôi). PENDING cũ hơn mức đó
    (hàng đợi mail đầy có thể làm rơi tác vụ) được xếp lại. IDS cho phép gửi lại cả người SENT vì người dùng chọn rõ.
  - Gửi lại (retry): chỉ dòng FAILED, nếu có danh sách thì chỉ những người trong danh sách.
  - Trạng thái: payroll:read hoặc payroll:manage, cắt theo phạm vi dữ liệu. Email trả về luôn là bản đã che.
  - Audit chỉ có tháng, kiểu và số người; không có số tiền, không có địa chỉ email.
 */
@Service
@RequiredArgsConstructor
public class PayslipMailService {

    static final String READ_PERMISSION = "payroll:read";
    static final String MANAGE_PERMISSION = "payroll:manage";
    static final int MAX_INTRO = 300;
    static final Duration PENDING_STALE = Duration.ofMinutes(10);

    private final PayrollPeriodRepository periodRepository;
    private final PayslipRepository payslipRepository;
    private final PayslipMailLogRepository logRepository;
    private final EmployeeQueryService employeeQueryService;
    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUserProvider;
    private final AuditService auditService;
    private final PayslipMailSender sender;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    @Transactional
    public MailQueued queue(YearMonth month, MailRequest request) {
        if (request == null || request.scope() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "The scope (ALL or IDS) is required");
        }
        boolean ids = request.scope() == MailScope.IDS;
        if (ids && (request.employeeIds() == null || request.employeeIds().isEmpty())) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "employeeIds is required when the scope is IDS");
        }
        requireCompanyWideManage();
        String intro = cleanIntro(request.intro());
        PayrollPeriod period = publishedPeriod(month);

        Set<UUID> withSlip = payslipRepository.findByPeriodId(period.getId()).stream().map(Payslip::getEmployeeId)
                .collect(Collectors.toSet());
        Set<UUID> targets = new HashSet<>(withSlip);
        if (ids) {
            targets.retainAll(request.employeeIds());
        }
        Map<UUID, PayslipMailLog> existing = logRepository.findByPeriodId(period.getId()).stream()
                .collect(Collectors.toMap(PayslipMailLog::getEmployeeId, Function.identity()));
        Map<UUID, EmployeeSummary> employees = employeesById(targets);
        Instant staleBefore = clock.instant().minus(PENDING_STALE);

        int queued = 0;
        for (UUID employeeId : targets) {
            PayslipMailLog entry = existing.get(employeeId);
            if (entry == null) {
                entry = new PayslipMailLog();
                entry.setPeriodId(period.getId());
                entry.setEmployeeId(employeeId);
            } else if (!ids && entry.getStatus() == PayslipMailStatus.SENT) {
                continue;
            } else if (entry.getStatus() == PayslipMailStatus.PENDING && entry.getUpdatedAt() != null
                    && entry.getUpdatedAt().isAfter(staleBefore)) {
                continue;
            }
            requeue(entry, employees.get(employeeId));
            queued++;
        }
        finish(period, month, ids ? "IDS" : "ALL", queued, intro);
        return new MailQueued(queued);
    }

    @Transactional
    public MailQueued retry(YearMonth month, Collection<UUID> employeeIds) {
        requireCompanyWideManage();
        PayrollPeriod period = publishedPeriod(month);
        List<PayslipMailLog> failed = logRepository.findByPeriodIdAndStatus(period.getId(), PayslipMailStatus.FAILED)
                .stream().filter(l -> employeeIds == null || employeeIds.isEmpty()
                        || employeeIds.contains(l.getEmployeeId())).toList();
        Map<UUID, EmployeeSummary> employees = employeesById(
                failed.stream().map(PayslipMailLog::getEmployeeId).toList());
        for (PayslipMailLog entry : failed) {
            requeue(entry, employees.get(entry.getEmployeeId()));
        }
        finish(period, month, "RETRY", failed.size(), null);
        return new MailQueued(failed.size());
    }

    // Xem trước mail mẫu (tên giả), không gửi, không ghi log, không audit.
    @Transactional(readOnly = true)
    public MailPreview preview(YearMonth month, String intro) {
        requireCompanyWideManage();
        String clean = cleanIntro(intro);
        PayrollPeriod period = publishedPeriod(month);
        PayslipMailSender.Content content = sender.compose(month, period.getComplaintDeadline(), "Nguyễn Văn A", clean);
        return new MailPreview(content.subject(), content.plainText());
    }

    @Transactional(readOnly = true)
    public MailStatusResponse status(YearMonth month, int page, int size) {
        String permission = currentUserProvider.hasPermission(READ_PERMISSION) ? READ_PERMISSION : MANAGE_PERMISSION;
        if (!currentUserProvider.hasPermission(permission)) {
            currentUserProvider.require();
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        PayrollPeriod period = findPeriod(month);
        Optional<Set<UUID>> visible = dataScopeService.visibleEmployeeIds(permission);
        Map<PayslipMailStatus, Long> counts = new EnumMap<>(PayslipMailStatus.class);
        for (PayslipMailStatus s : PayslipMailStatus.values()) {
            counts.put(s, 0L);
        }
        int cleanSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        int cleanPage = Math.max(page, 0);
        if (visible.isPresent() && visible.get().isEmpty()) {
            return new MailStatusResponse(new PageResponse<>(List.of(), cleanPage, cleanSize, 0, 0), counts);
        }
        boolean all = visible.isEmpty();
        Collection<UUID> scope = all ? Set.of(new UUID(0, 0)) : visible.get();
        for (Object[] row : logRepository.countByStatus(period.getId(), all, scope)) {
            counts.put((PayslipMailStatus) row[0], (Long) row[1]);
        }
        Page<PayslipMailLog> rows = logRepository.page(period.getId(), all, scope, PageRequest.of(cleanPage, cleanSize));
        Map<UUID, EmployeeSummary> employees = employeesById(
                rows.getContent().stream().map(PayslipMailLog::getEmployeeId).toList());
        return new MailStatusResponse(PageResponse.from(rows, l -> {
            EmployeeSummary e = employees.get(l.getEmployeeId());
            return new MailStatusRow(l.getEmployeeId(), e == null ? null : e.employeeCode(),
                    e == null ? null : e.fullName(), l.getMaskedEmail(), l.getStatus(), l.getLastError(),
                    l.getAttempts(), l.getSentAt());
        }), counts);
    }

    // ===== nội bộ =====

    // Cắt khoảng trắng, rỗng thì bỏ; quá MAX_INTRO ký tự thì 400.
    private static String cleanIntro(String intro) {
        String clean = intro == null ? "" : intro.strip();
        if (clean.length() > MAX_INTRO) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "The intro must be at most %d characters".formatted(MAX_INTRO));
        }
        return clean.isEmpty() ? null : clean;
    }

    private void requeue(PayslipMailLog entry, EmployeeSummary employee) {
        entry.setMaskedEmail(EmailUtils.mask(employee == null ? null : employee.workEmail()));
        entry.setStatus(PayslipMailStatus.PENDING);
        entry.setLastError(null);
        logRepository.save(entry);
    }

    private void finish(PayrollPeriod period, YearMonth month, String kind, int queued, String intro) {
        auditService.record(AuditEvent.of(AuditAction.PAYROLL_MAIL_QUEUED)
                .target(AuditTargetType.PAYROLL_PERIOD, month.toString(), month.toString())
                .meta("month", month.toString()).meta("scope", kind).meta("queued", queued));
        if (queued > 0) {
            logRepository.flush();
            events.publishEvent(new PayslipMailQueuedEvent(period.getId(), intro));
        }
    }

    private Map<UUID, EmployeeSummary> employeesById(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return new HashMap<>();
        }
        return employeeQueryService.findByIds(ids).stream()
                .collect(Collectors.toMap(EmployeeSummary::id, Function.identity(), (a, b) -> a));
    }

    private PayrollPeriod findPeriod(YearMonth month) {
        return periodRepository.findByPeriodMonth(month.atDay(1))
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYROLL_PERIOD_NOT_FOUND));
    }

    private PayrollPeriod publishedPeriod(YearMonth month) {
        PayrollPeriod period = findPeriod(month);
        if (period.getStatus() != PayrollPeriodStatus.PUBLISHED) {
            throw new BusinessException(ErrorCode.PERIOD_NOT_PUBLISHED);
        }
        return period;
    }

    private void requireCompanyWideManage() {
        if (!currentUserProvider.hasPermission(MANAGE_PERMISSION)) {
            currentUserProvider.require();
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        if (dataScopeService.visibleEmployeeIds(MANAGE_PERMISSION).isPresent()) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }
}
