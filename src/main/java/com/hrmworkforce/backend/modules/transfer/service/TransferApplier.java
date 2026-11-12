package com.hrmworkforce.backend.modules.transfer.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.service.EmployeeEmploymentService;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.transfer.entity.EmployeeTransfer;
import com.hrmworkforce.backend.modules.transfer.enums.TransferStatus;
import com.hrmworkforce.backend.modules.transfer.repository.EmployeeTransferRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.Optional;

/**
 * Đổi hồ sơ khi điều chuyển có hiệu lực, hoặc hủy. Tách khỏi TransferService để TransferApprovalHandler dùng được mà
 * không kéo theo ApprovalService (ApprovalService → ApprovalHandlerRegistry → handler sẽ thành vòng phụ thuộc).
 * Không kiểm tra quyền: gọi từ handler (người duyệt) và job (không có người đăng nhập).
 */
@Slf4j
@Component
@RequiredArgsConstructor
class TransferApplier {

    /** Mã lý do hủy do hệ thống đặt (audit meta "reason" và cột cancel_reason). */
    static final String EMPLOYEE_TERMINATED = "EMPLOYEE_TERMINATED";
    static final String ORG_UNIT_UNAVAILABLE = "ORG_UNIT_UNAVAILABLE";
    static final String MANUAL = "MANUAL";

    private final EmployeeTransferRepository repository;
    private final EmployeeQueryService employeeQueryService;
    private final EmployeeEmploymentService employmentService;
    private final AuditService auditService;

    /** Duyệt xong: đã tới ngày thì đổi hồ sơ ngay, chưa thì chờ job hằng ngày. */
    void approved(EmployeeTransfer transfer, LocalDate today) {
        transfer.setStatus(TransferStatus.APPROVED);
        repository.saveAndFlush(transfer);
        if (!transfer.getEffectiveDate().isAfter(today)) {
            applyDue(transfer, today);
        }
    }

    /**
     * Tới ngày hiệu lực. Hồ sơ đã nghỉ việc hoặc đơn vị đích không còn dùng thì hủy kèm lý do thay vì ném lỗi: ném lỗi ở
     * đây sẽ làm quay lại cả lần duyệt (handler) hoặc làm job kẹt mãi ở đề xuất này.
     */
    void applyDue(EmployeeTransfer transfer, LocalDate today) {
        Optional<String> obstacle = obstacle(transfer);
        if (obstacle.isPresent()) {
            cancel(transfer, obstacle.get(), null);
            log.warn("Transfer {} cancelled at its effective date: {}", transfer.getId(), obstacle.get());
            return;
        }
        employmentService.applyTransfer(transfer.getEmployeeId(), transfer.getToOfficeId(),
                transfer.getToDepartmentId(), transfer.getToTeamId(), transfer.getToPositionId());
        transfer.setStatus(TransferStatus.APPLIED);
        transfer.setAppliedOn(today);
        repository.saveAndFlush(transfer);
        auditService.record(audit(AuditAction.TRANSFER_APPLIED, transfer)
                .meta("effectiveDate", transfer.getEffectiveDate().toString()));
    }

    /** @param note chữ HR nhập khi hủy tay; null với lý do do hệ thống đặt */
    void cancel(EmployeeTransfer transfer, String reason, String note) {
        transfer.setStatus(TransferStatus.CANCELLED);
        transfer.setCancelReason(note != null ? note : reason);
        repository.saveAndFlush(transfer);
        auditService.record(audit(AuditAction.TRANSFER_CANCELLED, transfer)
                .meta("effectiveDate", transfer.getEffectiveDate().toString())
                .meta("reason", reason).meta("note", note));
    }

    AuditEvent audit(AuditAction action, EmployeeTransfer transfer) {
        String label = employeeQueryService.findById(transfer.getEmployeeId())
                .map(e -> e.employeeCode() + " " + e.fullName()).orElse(null);
        return AuditEvent.of(action)
                .target(AuditTargetType.TRANSFER, transfer.getId().toString(), label)
                .subjectEmployee(transfer.getEmployeeId());
    }

    private Optional<String> obstacle(EmployeeTransfer transfer) {
        Optional<EmployeeSummary> employee = employeeQueryService.findById(transfer.getEmployeeId());
        if (employee.isEmpty() || employee.get().status() == EmployeeStatus.TERMINATED) {
            return Optional.of(EMPLOYEE_TERMINATED);
        }
        try {
            employmentService.requireValidUnits(transfer.getToOfficeId(), transfer.getToDepartmentId(),
                    transfer.getToTeamId(), transfer.getToPositionId());
        } catch (BusinessException ex) {
            if (ex.getErrorCode() == ErrorCode.EMPLOYEE_ORG_UNIT_INVALID) {
                return Optional.of(ORG_UNIT_UNAVAILABLE);
            }
            throw ex;
        }
        return Optional.empty();
    }
}
