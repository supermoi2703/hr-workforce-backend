package com.hrmworkforce.backend.modules.transfer.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApprovalSummary;
import com.hrmworkforce.backend.modules.approval.dto.StepSpec;
import com.hrmworkforce.backend.modules.approval.dto.SubmitApproval;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalMode;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.enums.ApproverRule;
import com.hrmworkforce.backend.modules.approval.service.ApprovalService;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.service.EmployeeEmploymentService;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.organization.dto.response.OrgUnitRefResponse;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.transfer.dto.TransferDtos.CreateTransferRequest;
import com.hrmworkforce.backend.modules.transfer.dto.TransferDtos.CreatedTransfer;
import com.hrmworkforce.backend.modules.transfer.dto.TransferDtos.TransferResponse;
import com.hrmworkforce.backend.modules.transfer.dto.TransferDtos.UnitSet;
import com.hrmworkforce.backend.modules.transfer.entity.EmployeeTransfer;
import com.hrmworkforce.backend.modules.transfer.enums.TransferStatus;
import com.hrmworkforce.backend.modules.transfer.repository.EmployeeTransferRepository;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Điều chuyển nhân sự (06 A7): đề xuất → duyệt → hồ sơ đổi TỪ NGÀY HIỆU LỰC.
 * <ul>
 *     <li>Đổi phòng: bước 1 cần cả quản lý hiện tại và trưởng phòng nơi đến (trống thì giám đốc); đổi team cùng phòng:
 *     trưởng phòng; còn lại: quản lý trực tiếp. Bước 2: HR văn phòng hiện tại xác nhận.</li>
 *     <li>Người tạo nằm trong một bước thì coi như đã đồng ý bước đó (quản lý hoặc HR tạo đề xuất).</li>
 *     <li>Hồ sơ chỉ đổi khi tới ngày hiệu lực, vì đổi sớm thì quản lý trực tiếp sai từ hôm nay.</li>
 * </ul>
 */
@Slf4j
@Service
public class TransferService {

    static final String WARNING_UNIT_HEAD = "EMPLOYEE_IS_UNIT_HEAD";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final EmployeeTransferRepository repository;
    private final TransferApplier applier;
    private final EmployeeQueryService employeeQueryService;
    private final EmployeeEmploymentService employmentService;
    private final OrgQueryService orgQueryService;
    private final ApprovalService approvalService;
    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUser;
    private final AuditService auditService;
    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public TransferService(EmployeeTransferRepository repository, TransferApplier applier,
                           EmployeeQueryService employeeQueryService, EmployeeEmploymentService employmentService,
                           OrgQueryService orgQueryService, ApprovalService approvalService,
                           DataScopeService dataScopeService, CurrentUserProvider currentUser,
                           AuditService auditService, JdbcTemplate jdbcTemplate, Clock clock,
                           PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.applier = applier;
        this.employeeQueryService = employeeQueryService;
        this.employmentService = employmentService;
        this.orgQueryService = orgQueryService;
        this.approvalService = approvalService;
        this.dataScopeService = dataScopeService;
        this.currentUser = currentUser;
        this.auditService = auditService;
        this.jdbcTemplate = jdbcTemplate;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    // ===== Đọc =====

    /** Lịch sử công tác của một nhân viên, mới nhất trước. Ngoài phạm vi employee:read → 404. */
    @Transactional(readOnly = true)
    public List<TransferResponse> listOf(UUID employeeId) {
        if (!dataScopeService.canAccessEmployee(PermissionCodes.EMPLOYEE_READ, employeeId)) {
            throw new BusinessException(ErrorCode.EMPLOYEE_NOT_FOUND);
        }
        return repository.findByEmployeeIdOrderByCreatedAtDesc(employeeId).stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public TransferResponse get(UUID id) {
        return toResponse(loadInScope(id, PermissionCodes.EMPLOYEE_READ));
    }

    // ===== Đề xuất =====

    @Transactional
    public CreatedTransfer create(CreateTransferRequest request) {
        EmployeeSummary employee = employeeQueryService.findById(request.employeeId())
                .filter(e -> dataScopeService.canAccessEmployee(PermissionCodes.EMPLOYEE_TRANSFER, e.id()))
                .orElseThrow(() -> new BusinessException(ErrorCode.EMPLOYEE_NOT_FOUND));
        if (currentUser.employeeId().filter(employee.id()::equals).isPresent()) {
            throw new BusinessException(ErrorCode.TRANSFER_SELF);
        }
        if (employee.status() == EmployeeStatus.TERMINATED) {
            throw new BusinessException(ErrorCode.EMPLOYEE_TERMINATED);
        }
        if (employee.status() == EmployeeStatus.ONBOARDING) {
            throw new BusinessException(ErrorCode.TRANSFER_EMPLOYEE_ONBOARDING);
        }
        lock(employee.id());
        if (repository.existsByEmployeeIdAndStatusIn(employee.id(), TransferStatus.OPEN)) {
            throw new BusinessException(ErrorCode.TRANSFER_ALREADY_OPEN);
        }
        employmentService.requireValidUnits(request.officeId(), request.departmentId(), request.teamId(),
                request.positionId());
        if (!changes(employee, request)) {
            throw new BusinessException(ErrorCode.TRANSFER_NO_CHANGE);
        }
        if (request.effectiveDate().isBefore(today())) {
            throw new BusinessException(ErrorCode.TRANSFER_INVALID_DATE);
        }

        EmployeeTransfer transfer = new EmployeeTransfer();
        transfer.setEmployeeId(employee.id());
        transfer.setFromOfficeId(employee.officeId());
        transfer.setFromDepartmentId(employee.departmentId());
        transfer.setFromTeamId(employee.teamId());
        transfer.setFromPositionId(employee.positionId());
        transfer.setToOfficeId(request.officeId());
        transfer.setToDepartmentId(request.departmentId());
        transfer.setToTeamId(request.teamId());
        transfer.setToPositionId(request.positionId());
        transfer.setEffectiveDate(request.effectiveDate());
        transfer.setReason(request.reason().trim());
        transfer.setStatus(TransferStatus.PENDING);
        repository.saveAndFlush(transfer);

        // Người được chuyển là subject: người duyệt và chuỗi đẩy lên tính theo họ, họ không tự duyệt đơn về mình
        approvalService.submit(new SubmitApproval(ApprovalType.TRANSFER, transfer.getId(),
                "Điều chuyển · " + employee.employeeCode() + " " + employee.fullName(), summary(transfer),
                steps(employee, transfer), List.of(), employee.id()));

        log.info("User {} proposed transfer {} of employee {}", currentUser.userId(), transfer.getId(), employee.id());
        auditService.record(applier.audit(AuditAction.TRANSFER_CREATED, transfer)
                .meta("effectiveDate", transfer.getEffectiveDate().toString())
                .meta("reason", transfer.getReason()));
        return new CreatedTransfer(toResponse(transfer), warnings(employee, transfer));
    }

    /** HR hủy đề xuất đã duyệt mà chưa tới ngày hiệu lực. Đề xuất đang chờ duyệt thì rút ở /api/approvals. */
    @Transactional
    public TransferResponse cancel(UUID id, String reason) {
        EmployeeTransfer transfer = loadInScope(id, PermissionCodes.EMPLOYEE_MANAGE);
        lock(transfer.getEmployeeId());
        if (transfer.getStatus() != TransferStatus.APPROVED) {
            throw new BusinessException(ErrorCode.TRANSFER_NOT_CANCELLABLE);
        }
        applier.cancel(transfer, TransferApplier.MANUAL, reason.trim());
        return toResponse(transfer);
    }

    // ===== Theo hồ sơ và theo ngày (listener, job): không có kiểm tra phạm vi =====

    /** Nhân viên nghỉ việc: đề xuất đang chờ thì rút, đã duyệt chưa tới ngày thì hủy. */
    @Transactional
    public void closeForTermination(UUID employeeId) {
        lock(employeeId);
        repository.findFirstByEmployeeIdAndStatusIn(employeeId, TransferStatus.OPEN).ifPresent(transfer -> {
            if (transfer.getStatus() == TransferStatus.PENDING) {
                // Handler đổi sang WITHDRAWN; yêu cầu duyệt không còn chờ ai
                approvalService.withdrawByModule(ApprovalType.TRANSFER, transfer.getId(),
                        TransferApplier.EMPLOYEE_TERMINATED);
            } else {
                applier.cancel(transfer, TransferApplier.EMPLOYEE_TERMINATED, null);
            }
        });
    }

    /** Hôm nay theo giờ Việt Nam. */
    public int applyDueTransfers() {
        return applyDueTransfers(today());
    }

    /**
     * Đổi hồ sơ cho các điều chuyển đã duyệt và tới ngày hiệu lực tính tới {@code asOf}. Mỗi đề xuất một transaction: lỗi
     * ở một đề xuất không chặn các đề xuất khác. Lỡ một lần chạy thì lần sau vẫn bắt được. Chạy lại an toàn.
     *
     * @return số đề xuất đã xử lý (đổi hồ sơ hoặc hủy)
     */
    public int applyDueTransfers(LocalDate asOf) {
        List<UUID> due = repository
                .findByStatusAndEffectiveDateLessThanEqualOrderByEffectiveDateAscCreatedAtAsc(TransferStatus.APPROVED,
                        asOf).stream().map(EmployeeTransfer::getId).toList();
        int processed = 0;
        for (UUID id : due) {
            try {
                Boolean done = transaction.execute(status -> repository.findById(id)
                        .filter(t -> t.getStatus() == TransferStatus.APPROVED)
                        .map(t -> {
                            lock(t.getEmployeeId());
                            applier.applyDue(t, asOf);
                            return true;
                        }).orElse(false));
                if (Boolean.TRUE.equals(done)) {
                    processed++;
                }
            } catch (RuntimeException ex) {
                log.error("Cannot apply transfer {}: {}", id, ex.getMessage(), ex);
            }
        }
        return processed;
    }

    // ===== Tiện ích =====

    /** Các bước duyệt theo loại thay đổi. Người tạo nằm trong bước thì coi như đã đồng ý. */
    private List<StepSpec> steps(EmployeeSummary employee, EmployeeTransfer transfer) {
        boolean departmentChanged = !Objects.equals(transfer.getFromDepartmentId(), transfer.getToDepartmentId());
        boolean teamChanged = !Objects.equals(transfer.getFromTeamId(), transfer.getToTeamId());
        StepSpec first;
        if (departmentChanged) {
            // Cần cả bên đang giữ người và bên nhận (C12). Phòng nơi đến chưa có trưởng thì giám đốc.
            Set<UUID> seats = new LinkedHashSet<>();
            orgQueryService.managerOf(employee.id()).ifPresent(seats::add);
            orgQueryService.headOfDepartment(transfer.getToDepartmentId()).or(orgQueryService::directorId)
                    .ifPresent(seats::add);
            first = seats.isEmpty()
                    ? StepSpec.of("Quản lý trực tiếp", ApproverRule.DIRECT_MANAGER).withRequesterApproval()
                    : new StepSpec("Quản lý hiện tại và trưởng phòng nơi đến", ApproverRule.SPECIFIC, ApprovalMode.ALL,
                    List.copyOf(seats), true);
        } else if (teamChanged) {
            first = StepSpec.of("Trưởng phòng", ApproverRule.DEPARTMENT_HEAD).withRequesterApproval();
        } else {
            first = StepSpec.of("Quản lý trực tiếp", ApproverRule.DIRECT_MANAGER).withRequesterApproval();
        }
        return List.of(first, StepSpec.of("HR xác nhận", ApproverRule.OFFICE_HR).withRequesterApproval());
    }

    /** Chỉ các trường đổi, kèm tên đơn vị, để người duyệt đọc ngay ở hộp việc cần duyệt. */
    private String summary(EmployeeTransfer t) {
        Map<UUID, OrgUnitRefResponse> offices = orgQueryService.officeRefs(
                List.of(t.getFromOfficeId(), t.getToOfficeId()));
        Map<UUID, OrgUnitRefResponse> departments = orgQueryService.departmentRefs(
                List.of(t.getFromDepartmentId(), t.getToDepartmentId()));
        List<String> lines = new ArrayList<>();
        if (!Objects.equals(t.getFromOfficeId(), t.getToOfficeId())) {
            lines.add("Văn phòng: " + name(offices.get(t.getFromOfficeId())) + " → "
                    + name(offices.get(t.getToOfficeId())));
        }
        if (!Objects.equals(t.getFromDepartmentId(), t.getToDepartmentId())) {
            lines.add("Phòng ban: " + name(departments.get(t.getFromDepartmentId())) + " → "
                    + name(departments.get(t.getToDepartmentId())));
        }
        if (!Objects.equals(t.getFromTeamId(), t.getToTeamId())) {
            lines.add("Team: " + orElseDash(employmentService.teamName(t.getFromTeamId())) + " → "
                    + orElseDash(employmentService.teamName(t.getToTeamId())));
        }
        if (!Objects.equals(t.getFromPositionId(), t.getToPositionId())) {
            lines.add("Chức vụ: " + orElseDash(employmentService.positionName(t.getFromPositionId())) + " → "
                    + orElseDash(employmentService.positionName(t.getToPositionId())));
        }
        lines.add("Hiệu lực: " + DAY.format(t.getEffectiveDate()));
        lines.add("Lý do: " + t.getReason());
        return String.join("\n", lines);
    }

    /** Người đang là trưởng phòng / trưởng team mà rời phòng / team: HR nên gán trưởng mới. */
    private List<String> warnings(EmployeeSummary employee, EmployeeTransfer t) {
        boolean leavesUnit = !Objects.equals(t.getFromDepartmentId(), t.getToDepartmentId())
                || !Objects.equals(t.getFromTeamId(), t.getToTeamId());
        return leavesUnit && employmentService.isUnitHead(employee.id()) ? List.of(WARNING_UNIT_HEAD) : List.of();
    }

    private static boolean changes(EmployeeSummary e, CreateTransferRequest r) {
        return !Objects.equals(e.officeId(), r.officeId())
                || !Objects.equals(e.departmentId(), r.departmentId())
                || !Objects.equals(e.teamId(), r.teamId())
                || !Objects.equals(e.positionId(), r.positionId());
    }

    /** Ngoài phạm vi của permission → 404, không lộ là đề xuất có tồn tại. */
    private EmployeeTransfer loadInScope(UUID id, String permission) {
        return repository.findById(id)
                .filter(t -> dataScopeService.canAccessEmployee(permission, t.getEmployeeId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.TRANSFER_NOT_FOUND));
    }

    private TransferResponse toResponse(EmployeeTransfer t) {
        EmployeeSummary employee = employeeQueryService.findById(t.getEmployeeId()).orElse(null);
        UUID approvalId = approvalService.findActiveOrLatest(ApprovalType.TRANSFER, t.getId())
                .map(ApprovalSummary::id).orElse(null);
        return new TransferResponse(t.getId(), t.getEmployeeId(),
                employee == null ? null : employee.employeeCode(), employee == null ? null : employee.fullName(),
                new UnitSet(t.getFromOfficeId(), t.getFromDepartmentId(), t.getFromTeamId(), t.getFromPositionId()),
                new UnitSet(t.getToOfficeId(), t.getToDepartmentId(), t.getToTeamId(), t.getToPositionId()),
                t.getEffectiveDate(), t.getReason(), t.getStatus(), t.getAppliedOn(), t.getCancelReason(), approvalId,
                t.getCreatedAt());
    }

    /** Hai thao tác cùng lúc trên một nhân viên chạy lần lượt, nên "một đề xuất đang chạy" không bị lọt. */
    private void lock(UUID employeeId) {
        jdbcTemplate.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> null,
                "transfer:" + employeeId);
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    private static String name(OrgUnitRefResponse ref) {
        return ref == null ? "—" : ref.name();
    }

    private static String orElseDash(String value) {
        return value == null ? "—" : value;
    }
}
