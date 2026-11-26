package com.hrmworkforce.backend.modules.payroll.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApprovalSummary;
import com.hrmworkforce.backend.modules.approval.dto.StepSpec;
import com.hrmworkforce.backend.modules.approval.dto.SubmitApproval;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalMode;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.service.ApprovalService;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.payroll.entity.PayrollPeriod;
import com.hrmworkforce.backend.modules.payroll.enums.PayrollPeriodStatus;
import com.hrmworkforce.backend.modules.payroll.repository.PayrollPeriodRepository;
import com.hrmworkforce.backend.modules.user.dto.ActiveAccount;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.modules.user.service.UserDirectoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/*
 Gửi bảng lương đi duyệt (D3). Cần payroll:manage và phạm vi toàn công ty. Khóa dòng kỳ for update; kỳ phải CALCULATED và
 không có đơn đang chờ (như assertCalculable). Tạo đơn PAYROLL_APPROVAL một bước qua ApprovalService (ref_id = id kỳ),
 ghi submitted_at/by và approval_request_id; kỳ KHÔNG đổi trạng thái (chờ duyệt nằm ở ApprovalService).
 Người duyệt: ApproverRule không có luật theo quyền, nên dùng SPECIFIC với các tài khoản đang hoạt động của vai trò
 HR_COMPANY (vai trò có payroll:approve trong seed), bỏ người gửi. Không còn ai thì 409 PAYROLL_NO_APPROVER.
 Audit chỉ có tháng và id đơn, không có số tiền.
 */
@Service
@RequiredArgsConstructor
public class PayrollSubmissionService {

    static final String APPROVER_ROLE = "HR_COMPANY";
    static final String MANAGE_PERMISSION = "payroll:manage";
    static final String APPROVE_PERMISSION = "payroll:approve";
    static final int MAX_NOTE_LENGTH = 1000;

    private final PayrollPeriodRepository periodRepository;
    private final PayrollPeriodService periodService;
    private final ApprovalService approvalService;
    private final UserDirectoryService userDirectory;
    private final RolePermissionService rolePermissionService;
    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUserProvider;
    private final AuditService auditService;
    private final PayrollResultGuard resultGuard;
    private final Clock clock;

    @Transactional
    public PayrollPeriod submit(YearMonth month, String note) {
        if (!currentUserProvider.hasPermission(MANAGE_PERMISSION)) {
            currentUserProvider.require();
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        if (dataScopeService.visibleEmployeeIds(MANAGE_PERMISSION).isPresent()) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        if (note != null && note.strip().length() > MAX_NOTE_LENGTH) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "Note must be at most %d characters".formatted(MAX_NOTE_LENGTH));
        }
        PayrollPeriod period = periodRepository.lockByPeriodMonth(month.atDay(1))
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYROLL_PERIOD_NOT_FOUND));
        if (period.getStatus() != PayrollPeriodStatus.CALCULATED) {
            throw new BusinessException(ErrorCode.PAYROLL_INVALID_TRANSITION,
                    "Only a CALCULATED period can be submitted; this one is %s".formatted(period.getStatus()));
        }
        periodService.assertCalculable(period);
        resultGuard.assertSubmittable(period);

        AuthenticatedUser me = currentUserProvider.require();
        List<UUID> approvers = approverEmployees(me.userId());
        ApprovalSummary request = approvalService.submit(new SubmitApproval(ApprovalType.PAYROLL_APPROVAL,
                period.getId(), "Payroll " + month, note == null || note.isBlank() ? null : note.strip(),
                List.of(StepSpec.specific("Payroll approval", ApprovalMode.ANY, approvers)), List.of()));

        period.setSubmittedAt(clock.instant());
        period.setSubmittedBy(me.userId());
        period.setApprovalRequestId(request.id());
        period = periodRepository.saveAndFlush(period);
        auditService.record(AuditEvent.of(AuditAction.PAYROLL_SUBMITTED)
                .target(AuditTargetType.PAYROLL_PERIOD, month.toString(), month.toString())
                .meta("month", month.toString()).meta("approvalRequestId", request.id().toString()));
        return period;
    }

    // Số người có thể duyệt ngoài người gửi (0 nếu vai trò không còn payroll:approve); chỉ để hộp kiểm tra, không ném lỗi.
    int otherApproverCount(UUID submitterUserId) {
        return candidateApprovers(submitterUserId).size();
    }

    private List<UUID> candidateApprovers(UUID submitterUserId) {
        if (!rolePermissionService.getPermissionCodes(Set.of(APPROVER_ROLE)).contains(APPROVE_PERMISSION)) {
            return List.of();
        }
        return userDirectory.activeAccountsWithRole(APPROVER_ROLE).stream()
                .filter(a -> a.employeeId() != null && !a.userId().equals(submitterUserId))
                .map(ActiveAccount::employeeId).distinct().toList();
    }

    // Hồ sơ nhân viên của các tài khoản HR_COMPANY đang hoạt động, có payroll:approve, trừ người gửi.
    private List<UUID> approverEmployees(UUID submitterUserId) {
        List<UUID> ids = candidateApprovers(submitterUserId);
        if (ids.isEmpty()) {
            throw new BusinessException(ErrorCode.PAYROLL_NO_APPROVER);
        }
        return ids;
    }
}
