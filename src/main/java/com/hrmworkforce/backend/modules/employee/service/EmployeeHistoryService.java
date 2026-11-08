package com.hrmworkforce.backend.modules.employee.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.audit.dto.response.AuditLogResponse;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.response.EmployeeHistoryItem;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeHistoryGroup;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Tab Lịch sử trong hồ sơ (06 A4): HR xem trong phạm vi employee:manage. Nhóm cần quyền riêng (hợp đồng, nhạy cảm, tài
 * khoản) bị loại ngay trong truy vấn nếu người xem không có quyền đó với hồ sơ này, để phân trang vẫn đúng.
 */
@Service
@RequiredArgsConstructor
public class EmployeeHistoryService {

    private final EmployeeProfileSupport support;
    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUser;
    private final AuditService auditService;

    /** @param group null = mọi nhóm được xem */
    @Transactional(readOnly = true)
    public Page<EmployeeHistoryItem> list(UUID employeeId, EmployeeHistoryGroup group, Pageable pageable) {
        support.load(employeeId);
        if (!dataScopeService.canAccessEmployee(PermissionCodes.EMPLOYEE_MANAGE, employeeId)) {
            throw new BusinessException(ErrorCode.EMPLOYEE_NOT_FOUND);
        }
        List<AuditAction> actions = Arrays.stream(EmployeeHistoryGroup.values())
                .filter(candidate -> group == null || candidate == group)
                .filter(candidate -> canSee(candidate, employeeId))
                .flatMap(candidate -> candidate.getActions().stream())
                .toList();
        if (actions.isEmpty()) {
            return Page.empty(pageable);
        }
        return auditService.employeeHistory(employeeId, actions, pageable).map(EmployeeHistoryService::toItem);
    }

    private boolean canSee(EmployeeHistoryGroup group, UUID employeeId) {
        String permission = group.getRequiredPermission();
        return permission == null || (currentUser.hasPermission(permission)
                && dataScopeService.canAccessEmployee(permission, employeeId));
    }

    private static EmployeeHistoryItem toItem(AuditLogResponse entry) {
        EmployeeHistoryGroup group = EmployeeHistoryGroup.of(entry.action()).orElseThrow();
        Map<String, Object> metadata = new LinkedHashMap<>(entry.metadata());
        metadata.keySet().retainAll(group.getMetadataKeys());
        String actorEmail = entry.actor() == null ? null : entry.actor().email();
        String targetLabel = entry.target() == null ? null : entry.target().label();
        return new EmployeeHistoryItem(entry.id(), entry.action(), group, actorEmail, targetLabel, metadata,
                entry.createdAt());
    }
}
