package com.hrmworkforce.backend.modules.user.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.dto.request.CreateRoleRequest;
import com.hrmworkforce.backend.modules.user.dto.request.UpdateRoleRequest;
import com.hrmworkforce.backend.modules.user.dto.response.PermissionResponse;
import com.hrmworkforce.backend.modules.user.dto.response.RoleResponse;
import com.hrmworkforce.backend.modules.user.entity.Permission;
import com.hrmworkforce.backend.modules.user.entity.Role;
import com.hrmworkforce.backend.modules.user.event.RolePermissionsChangedEvent;
import com.hrmworkforce.backend.modules.user.repository.PermissionRepository;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Quản trị role. Role hệ thống (is_system): không xóa / đổi mã được; riêng ADMIN bị khóa hoàn toàn
 * (luôn giữ đủ mọi permission). HR/MANAGER/EMPLOYEE sửa được tên, mô tả, permission.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RoleAdminService {

    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final UserRepository userRepository;
    private final RolePermissionService rolePermissionService;
    private final ApplicationEventPublisher eventPublisher;
    private final AuditService auditService;

    @Transactional(readOnly = true)
    public List<RoleResponse> listRoles() {
        Map<String, Long> userCounts = countUsersByRole();
        return roleRepository.findAllByOrderByCodeAsc().stream()
                .map(role -> toResponse(role, userCounts.getOrDefault(role.getCode(), 0L)))
                .toList();
    }

    @Transactional(readOnly = true)
    public RoleResponse getRole(String code) {
        Role role = loadRole(code);
        return toResponse(role, userRepository.countByRoles_Code(code));
    }

    @Transactional(readOnly = true)
    public List<PermissionResponse> listPermissions() {
        return permissionRepository.findAllByOrderByCodeAsc().stream()
                .map(p -> new PermissionResponse(p.getCode(), p.getName(), p.getDescription()))
                .toList();
    }

    @Transactional
    public RoleResponse create(CreateRoleRequest request) {
        if (roleRepository.existsByCode(request.code())) {
            throw new BusinessException(ErrorCode.ROLE_CODE_EXISTS);
        }
        Role role = new Role();
        role.setCode(request.code());
        role.setName(request.name().trim());
        role.setDescription(request.description());
        role.setSystem(false);
        role.setPermissions(resolvePermissions(request.permissionCodes()));

        Role saved = roleRepository.save(role);
        log.info("Role {} created with permissions {}", saved.getCode(), new TreeSet<>(request.permissionCodes()));
        // Người thực hiện: AuditService lấy từ người đang đăng nhập
        auditService.record(AuditEvent.of(AuditAction.ROLE_CREATED).targetRole(saved.getCode())
                .meta("permissions", permissionCodes(saved)));
        return toResponse(saved, 0);
    }

    @Transactional
    public RoleResponse update(String code, UpdateRoleRequest request) {
        Role role = loadRole(code);
        if (RoleCodes.ADMIN.equals(role.getCode())) {
            throw new BusinessException(ErrorCode.SYSTEM_ROLE_PROTECTED, "The ADMIN role cannot be modified");
        }
        Set<String> before = permissionCodes(role);
        role.setName(request.name().trim());
        role.setDescription(request.description());
        role.setPermissions(resolvePermissions(request.permissionCodes()));

        Role saved = roleRepository.saveAndFlush(role);
        invalidatePermissionCache(code);
        log.info("Role {} updated, permissions now {}", code, new TreeSet<>(request.permissionCodes()));
        Set<String> after = permissionCodes(saved);
        Set<String> added = new TreeSet<>(after);
        added.removeAll(before);
        Set<String> removed = new TreeSet<>(before);
        removed.removeAll(after);
        auditService.record(AuditEvent.of(AuditAction.ROLE_UPDATED).targetRole(code)
                .meta("added", added).meta("removed", removed));
        return toResponse(saved, userRepository.countByRoles_Code(code));
    }

    @Transactional
    public void delete(String code) {
        Role role = loadRole(code);
        if (role.isSystem()) {
            throw new BusinessException(ErrorCode.SYSTEM_ROLE_PROTECTED, "System roles cannot be deleted");
        }
        long userCount = userRepository.countByRoles_Code(code);
        if (userCount > 0) {
            throw new BusinessException(ErrorCode.ROLE_IN_USE,
                    "Role is still assigned to " + userCount + " user(s)");
        }
        Set<String> permissions = permissionCodes(role);
        roleRepository.delete(role);
        invalidatePermissionCache(code);
        log.info("Role {} deleted", code);
        auditService.record(AuditEvent.of(AuditAction.ROLE_DELETED).targetRole(code).meta("permissions", permissions));
    }

    /**
     * Xóa cache 2 lần: ngay lập tức (để các request sau trong cùng transaction thấy dữ liệu mới)
     * và sau khi commit qua event (tránh request song song nạp lại dữ liệu cũ trước khi commit).
     */
    private void invalidatePermissionCache(String code) {
        rolePermissionService.evict(code);
        eventPublisher.publishEvent(new RolePermissionsChangedEvent(code));
    }

    private Set<Permission> resolvePermissions(Set<String> codes) {
        Set<String> requested = codes.stream().map(String::trim).collect(Collectors.toSet());
        List<Permission> found = permissionRepository.findAllByCodeIn(requested);
        if (found.size() != requested.size()) {
            Set<String> missing = new TreeSet<>(requested);
            found.forEach(p -> missing.remove(p.getCode()));
            throw new BusinessException(ErrorCode.PERMISSION_NOT_FOUND,
                    "Permission does not exist: " + String.join(", ", missing));
        }
        return new HashSet<>(found);
    }

    private Role loadRole(String code) {
        return roleRepository.findWithPermissionsByCode(code)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Role not found"));
    }

    private Map<String, Long> countUsersByRole() {
        Map<String, Long> counts = new HashMap<>();
        for (Object[] row : userRepository.countUsersGroupByRoleCode()) {
            counts.put((String) row[0], (Long) row[1]);
        }
        return counts;
    }

    private RoleResponse toResponse(Role role, long userCount) {
        return new RoleResponse(role.getCode(), role.getName(), role.getDescription(), role.isSystem(),
                permissionCodes(role), userCount);
    }

    private static Set<String> permissionCodes(Role role) {
        return role.getPermissions().stream()
                .map(Permission::getCode)
                .collect(Collectors.toCollection(TreeSet::new));
    }
}
