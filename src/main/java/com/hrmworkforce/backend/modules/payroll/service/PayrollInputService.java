package com.hrmworkforce.backend.modules.payroll.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.payroll.entity.PayrollInput;
import com.hrmworkforce.backend.modules.payroll.entity.PayrollPeriod;
import com.hrmworkforce.backend.modules.payroll.enums.PayrollInputCode;
import com.hrmworkforce.backend.modules.payroll.repository.PayrollInputRepository;
import com.hrmworkforce.backend.modules.payroll.repository.PayrollPeriodRepository;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/*
 Khoản HR nhập trong kỳ lương (đặc tả lương v1 mục 2, 4; thiết kế giao diện M-L3): thưởng (BONUS, KPI_BONUS), ADJUST
 (truy lĩnh dương / truy thu âm, kèm kỳ gốc), giờ OT theo loại ngày, hệ số KPI nhập tay. Số người phụ thuộc không nhập ở
 đây (đọc từ hồ sơ nhạy cảm của nhân viên).
  - Ghi cần payroll:manage và nhân viên nằm trong phạm vi dữ liệu của quyền đó; đọc cần payroll:read cắt theo phạm vi.
  - Chỉ ghi khi kỳ chưa APPROVED và không có đơn duyệt đang chờ (PayrollPeriodService.lockForEdit); kỳ APPROVED,
    PUBLISHED, CLOSED hoặc đang chờ duyệt: 409 PAYROLL_PERIOD_LOCKED_FOR_INPUT.
  - Mỗi dòng có lý do bắt buộc (tối thiểu 10 ký tự sau khi cắt khoảng trắng, như M-L3).
  - Không ghi đè: sửa tạo dòng mới, dòng cũ is_current = false và superseded_by; xóa là xóa mềm kèm lý do.
  - Số tiền là số nguyên VND (không âm với thưởng, khác 0 với ADJUST); giờ OT >= 0; hệ số KPI trong [0, payroll.kpi_cap]
    theo ngày cuối kỳ. Giờ OT và hệ số KPI chỉ một dòng hiện hành mỗi (kỳ, nhân viên, mã); thưởng và ADJUST nhiều dòng.
  - Audit chỉ ghi mã, tháng, nhân viên, lý do xóa; KHÔNG ghi số tiền, giờ hay hệ số.
 Khoản nhập chưa vào phiếu cho tới khi tính lại. Chưa kiểm nhân viên có hợp đồng trong kỳ (cảnh báo ở bước tính).
 */
@Service
@RequiredArgsConstructor
public class PayrollInputService {

    static final String READ_PERMISSION = "payroll:read";
    static final String MANAGE_PERMISSION = "payroll:manage";
    static final String KPI_CAP_KEY = "payroll.kpi_cap";
    static final BigDecimal MAX_MONEY = new BigDecimal("999999999999");
    static final BigDecimal MAX_OT_HOURS = new BigDecimal("744");
    static final int OT_SCALE = 2;
    static final int KPI_SCALE = 4;

    private final PayrollInputRepository inputRepository;
    private final PayrollPeriodRepository periodRepository;
    private final PayrollPeriodService periodService;
    private final EmployeeQueryService employeeQueryService;
    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUserProvider;
    private final AuditService auditService;
    private final PolicySettings policySettings;
    private final Clock clock;

    public record InputRequest(UUID employeeId, PayrollInputCode code, BigDecimal amount, BigDecimal quantity,
                               YearMonth adjustSourceMonth, String reason) {
    }

    // Giá trị mới của một dòng; mã và nhân viên không đổi được (muốn đổi thì xóa và thêm lại).
    public record UpdateRequest(BigDecimal amount, BigDecimal quantity, YearMonth adjustSourceMonth, String reason) {
    }

    // ===== ghi =====

    @Transactional
    public PayrollInput add(YearMonth month, InputRequest request) {
        if (request == null || request.employeeId() == null || request.code() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Employee and input code are required");
        }
        requirePermission(MANAGE_PERMISSION);
        String reason = cleanReason(request.reason());
        UUID employeeId = request.employeeId();
        dataScopeService.requireAccess(MANAGE_PERMISSION, employeeId);
        employeeQueryService.findById(employeeId)
                .orElseThrow(() -> new BusinessException(ErrorCode.EMPLOYEE_NOT_FOUND));
        PayrollPeriod period = periodService.lockForEdit(month);
        UUID sourceId = validateValue(period, request.code(), request.amount(), request.quantity(),
                request.adjustSourceMonth());
        if (!request.code().isRepeatable() && inputRepository
                .existsByPeriodIdAndEmployeeIdAndCodeAndCurrentTrue(period.getId(), employeeId, request.code())) {
            throw new BusinessException(ErrorCode.PAYROLL_INPUT_EXISTS);
        }
        PayrollInput saved = inputRepository.saveAndFlush(build(period, employeeId, request.code(),
                request.amount(), request.quantity(), sourceId, reason));
        auditInput(AuditAction.PAYROLL_INPUT_CREATED, saved, month, null, null);
        return saved;
    }

    // Sửa = dòng mới thay dòng hiện hành; dòng cũ giữ lại làm vết.
    @Transactional
    public PayrollInput update(UUID inputId, UpdateRequest request) {
        if (request == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "The new value is required");
        }
        requirePermission(MANAGE_PERMISSION);
        String reason = cleanReason(request.reason());
        PayrollInput old = currentInput(inputId);
        dataScopeService.requireAccess(MANAGE_PERMISSION, old.getEmployeeId());
        YearMonth month = monthOf(old);
        PayrollPeriod period = periodService.lockForEdit(month);
        UUID sourceId = validateValue(period, old.getCode(), request.amount(), request.quantity(),
                request.adjustSourceMonth());
        // Hạ dòng cũ trước khi thêm dòng mới để không vướng chỉ mục duy nhất của dòng hiện hành.
        old.setCurrent(false);
        inputRepository.saveAndFlush(old);
        PayrollInput created = inputRepository.saveAndFlush(build(period, old.getEmployeeId(), old.getCode(),
                request.amount(), request.quantity(), sourceId, reason));
        old.setSupersededBy(created.getId());
        inputRepository.saveAndFlush(old);
        auditInput(AuditAction.PAYROLL_INPUT_UPDATED, created, month, old.getId(), null);
        return created;
    }

    // Xóa mềm kèm lý do: dòng không còn hiện hành, không bị xóa khỏi bảng.
    @Transactional
    public void delete(UUID inputId, String reason) {
        requirePermission(MANAGE_PERMISSION);
        String clean = cleanReason(reason);
        PayrollInput input = currentInput(inputId);
        dataScopeService.requireAccess(MANAGE_PERMISSION, input.getEmployeeId());
        YearMonth month = monthOf(input);
        periodService.lockForEdit(month);
        input.setCurrent(false);
        input.setDeletedAt(clock.instant());
        input.setDeletedBy(currentUserProvider.userId());
        input.setDeleteReason(clean);
        inputRepository.saveAndFlush(input);
        auditInput(AuditAction.PAYROLL_INPUT_DELETED, input, month, null, clean);
    }

    // ===== đọc =====

    /*
     Khoản hiện hành của kỳ, cắt theo phạm vi dữ liệu của payroll:read. Có employeeId thì chỉ người đó (ngoài phạm vi: 403);
     includeHistory (chỉ khi có employeeId) trả cả dòng đã bị thay thế hoặc xóa mềm, cũ trước mới sau.
     */
    @Transactional(readOnly = true)
    public List<PayrollInput> list(YearMonth month, UUID employeeId, boolean includeHistory) {
        requirePermission(READ_PERMISSION);
        PayrollPeriod period = periodRepository.findByPeriodMonth(month.atDay(1))
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYROLL_PERIOD_NOT_FOUND));
        if (employeeId != null) {
            dataScopeService.requireAccess(READ_PERMISSION, employeeId);
            return includeHistory
                    ? inputRepository.findByPeriodIdAndEmployeeIdOrderByCreatedAtAscIdAsc(period.getId(), employeeId)
                    : inputRepository.findByPeriodIdAndEmployeeIdAndCurrentTrueOrderByCreatedAtAscIdAsc(period.getId(),
                    employeeId);
        }
        if (includeHistory) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "History needs an employee");
        }
        Optional<Set<UUID>> visible = dataScopeService.visibleEmployeeIds(READ_PERMISSION);
        if (visible.isEmpty()) {
            return inputRepository.findByPeriodIdAndCurrentTrueOrderByEmployeeIdAscCreatedAtAscIdAsc(period.getId());
        }
        if (visible.get().isEmpty()) {
            return List.of();
        }
        return inputRepository.findByPeriodIdAndEmployeeIdInAndCurrentTrueOrderByEmployeeIdAscCreatedAtAscIdAsc(
                period.getId(), visible.get());
    }

    // ===== nội bộ =====

    private PayrollInput currentInput(UUID inputId) {
        PayrollInput input = inputRepository.findById(inputId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYROLL_INPUT_NOT_FOUND));
        if (!input.isCurrent()) {
            throw new BusinessException(ErrorCode.PAYROLL_INPUT_NOT_FOUND,
                    "This input was already replaced or deleted");
        }
        return input;
    }

    private YearMonth monthOf(PayrollInput input) {
        PayrollPeriod period = periodRepository.findById(input.getPeriodId())
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYROLL_PERIOD_NOT_FOUND));
        return YearMonth.from(period.getPeriodMonth());
    }

    // Kiểm giá trị theo mã; trả id kỳ gốc của ADJUST (null với mã khác).
    private UUID validateValue(PayrollPeriod period, PayrollInputCode code, BigDecimal amount, BigDecimal quantity,
                               YearMonth sourceMonth) {
        if (code.isMoney()) {
            if (amount == null || quantity != null) {
                throw invalid("%s needs an amount and no quantity".formatted(code));
            }
            if (amount.stripTrailingZeros().scale() > 0) {
                throw invalid("The amount must be a whole number of dong");
            }
            if (amount.abs().compareTo(MAX_MONEY) > 0) {
                throw invalid("The amount is too large");
            }
            if (code == PayrollInputCode.ADJUST ? amount.signum() == 0 : amount.signum() < 0) {
                throw invalid(code == PayrollInputCode.ADJUST ? "An adjustment cannot be zero"
                        : "The amount cannot be negative");
            }
        } else {
            if (quantity == null || amount != null) {
                throw invalid("%s needs a quantity and no amount".formatted(code));
            }
            if (quantity.signum() < 0) {
                throw invalid("The quantity cannot be negative");
            }
            if (code.isOvertime()) {
                if (quantity.stripTrailingZeros().scale() > OT_SCALE || quantity.compareTo(MAX_OT_HOURS) > 0) {
                    throw invalid("Overtime hours must have at most 2 decimals and fit in a month");
                }
            } else {
                BigDecimal cap = policySettings.getDecimal(KPI_CAP_KEY, null, period.getEndDate());
                if (quantity.stripTrailingZeros().scale() > KPI_SCALE || quantity.compareTo(cap) > 0) {
                    throw invalid("The KPI coefficient must be between 0 and the cap %s".formatted(cap.toPlainString()));
                }
            }
        }
        if (code != PayrollInputCode.ADJUST) {
            if (sourceMonth != null) {
                throw invalid("Only an adjustment has a source period");
            }
            return null;
        }
        if (sourceMonth == null) {
            throw invalid("An adjustment needs the source period it corrects");
        }
        if (sourceMonth.atDay(1).equals(period.getPeriodMonth())) {
            throw invalid("The source period of an adjustment must differ from the period it is entered in");
        }
        return periodRepository.findByPeriodMonth(sourceMonth.atDay(1))
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYROLL_PERIOD_NOT_FOUND,
                        "The source period of the adjustment does not exist")).getId();
    }

    private static PayrollInput build(PayrollPeriod period, UUID employeeId, PayrollInputCode code, BigDecimal amount,
                                      BigDecimal quantity, UUID sourceId, String reason) {
        PayrollInput input = new PayrollInput();
        input.setPeriodId(period.getId());
        input.setEmployeeId(employeeId);
        input.setCode(code);
        input.setAmount(amount);
        input.setQuantity(quantity);
        input.setReason(reason);
        input.setAdjustSourcePeriodId(sourceId);
        return input;
    }

    private static String cleanReason(String reason) {
        String clean = reason == null ? "" : reason.strip();
        if (clean.length() < PayrollPeriodService.MIN_REASON_LENGTH) {
            throw new BusinessException(ErrorCode.REASON_REQUIRED,
                    "A reason of at least %d characters is required".formatted(PayrollPeriodService.MIN_REASON_LENGTH));
        }
        if (clean.length() > PayrollPeriodService.MAX_REASON_LENGTH) {
            throw invalid("Reason must be at most %d characters".formatted(PayrollPeriodService.MAX_REASON_LENGTH));
        }
        return clean;
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.VALIDATION_ERROR, message);
    }

    private void requirePermission(String permission) {
        if (!currentUserProvider.hasPermission(permission)) {
            currentUserProvider.require();
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    // Không đưa số tiền, giờ, hệ số vào meta (PR-42).
    private void auditInput(AuditAction action, PayrollInput input, YearMonth month, UUID replaces, String reason) {
        auditService.record(AuditEvent.of(action)
                .target(AuditTargetType.PAYROLL_INPUT, input.getId().toString(), input.getCode().name())
                .subjectEmployee(input.getEmployeeId())
                .meta("month", month.toString()).meta("code", input.getCode().name())
                .meta("employeeId", input.getEmployeeId().toString())
                .meta("replaces", replaces == null ? null : replaces.toString()).meta("reason", reason));
    }
}
