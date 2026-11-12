package com.hrmworkforce.backend.modules.employee.enums;

import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import lombok.Getter;

import java.util.Arrays;
import java.util.Optional;
import java.util.Set;

/**
 * Nhóm sự kiện ở tab Lịch sử trong hồ sơ. Mỗi nhóm khai báo action thuộc nhóm, quyền cần có thêm ngoài employee:manage
 * (null = không cần) và các khóa metadata được trả ra. Dùng danh sách cho phép: khóa mới không tự lộ ra tab, vd ghi chú
 * duyệt ({@code comment}) hay ghi chú kỹ năng.
 */
@Getter
public enum EmployeeHistoryGroup {

    PROFILE(null,
            Set.of(AuditAction.EMPLOYEE_CREATED, AuditAction.EMPLOYEE_UPDATED, AuditAction.EMPLOYEE_STATUS_CHANGED),
            Set.of("changes", "personalFields", "self", "from", "to", "terminationDate", "reason")),

    SENSITIVE(PermissionCodes.EMPLOYEE_SENSITIVE,
            Set.of(AuditAction.EMPLOYEE_SENSITIVE_UPDATED),
            Set.of("fields")),

    CONTRACT(PermissionCodes.CONTRACT_READ,
            Set.of(AuditAction.CONTRACT_CREATED, AuditAction.CONTRACT_UPDATED, AuditAction.CONTRACT_ENDED,
                    AuditAction.CONTRACT_DELETED, AuditAction.CONTRACT_SALARY_ADDED,
                    AuditAction.CONTRACT_SALARY_UPDATED, AuditAction.CONTRACT_SALARY_DELETED),
            Set.of("changes", "type", "startDate", "endDate", "effectiveFrom", "reason")),

    ACCOUNT(PermissionCodes.USER_READ,
            Set.of(AuditAction.USER_CREATED, AuditAction.USER_LOCKED, AuditAction.USER_UNLOCKED,
                    AuditAction.USER_DISABLED, AuditAction.USER_ENABLED, AuditAction.USER_ROLES_CHANGED,
                    AuditAction.USER_LINKED_TO_EMPLOYEE),
            Set.of("from", "to", "roles", "reason")),

    APPROVAL(null,
            Set.of(AuditAction.APPROVAL_SUBMITTED, AuditAction.APPROVAL_APPROVED, AuditAction.APPROVAL_REJECTED,
                    AuditAction.APPROVAL_WITHDRAWN),
            Set.of("type")),

    // TRANSFER_APPLIED không nằm ở đây: EMPLOYEE_UPDATED (reason TRANSFER) ở nhóm PROFILE đã có trước / sau
    TRANSFER(null,
            Set.of(AuditAction.TRANSFER_CREATED, AuditAction.TRANSFER_CANCELLED),
            Set.of("effectiveDate", "reason", "note")),

    SKILL(null,
            Set.of(AuditAction.EMPLOYEE_SKILL_DECLARED, AuditAction.EMPLOYEE_SKILL_REMOVED,
                    AuditAction.EMPLOYEE_SKILL_CONFIRMED),
            Set.of("skill", "before", "after"));

    private final String requiredPermission;
    private final Set<AuditAction> actions;
    private final Set<String> metadataKeys;

    EmployeeHistoryGroup(String requiredPermission, Set<AuditAction> actions, Set<String> metadataKeys) {
        this.requiredPermission = requiredPermission;
        this.actions = actions;
        this.metadataKeys = metadataKeys;
    }

    public static Optional<EmployeeHistoryGroup> of(AuditAction action) {
        return Arrays.stream(values()).filter(group -> group.actions.contains(action)).findFirst();
    }
}
