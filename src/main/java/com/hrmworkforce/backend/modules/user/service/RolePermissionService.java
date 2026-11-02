package com.hrmworkforce.backend.modules.user.service;

import com.hrmworkforce.backend.common.security.DataScope;
import com.hrmworkforce.backend.modules.user.entity.Permission;
import com.hrmworkforce.backend.modules.user.entity.Role;
import com.hrmworkforce.backend.modules.user.event.RolePermissionsChangedEvent;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Tra permission và phạm vi dữ liệu theo role, có cache trong bộ nhớ (role code → permission codes / DataScope).
 * JWT chỉ chứa roles nên mọi request đã xác thực đều đi qua đây.
 * Cache trong bộ nhớ (một instance). Nếu chạy nhiều instance cần chuyển sang Redis hoặc broadcast evict.
 */
@Service
@RequiredArgsConstructor
public class RolePermissionService {

    private final RoleRepository roleRepository;
    private final Map<String, Set<String>> cache = new ConcurrentHashMap<>();
    private final Map<String, DataScope> scopeCache = new ConcurrentHashMap<>();

    @Transactional(readOnly = true)
    public Set<String> getPermissionCodes(Collection<String> roleCodes) {
        Set<String> result = new HashSet<>();
        for (String roleCode : roleCodes) {
            result.addAll(cache.computeIfAbsent(roleCode, this::loadPermissionCodes));
        }
        return result;
    }

    /** Phạm vi dữ liệu của role (cột roles.data_scope). Role không tồn tại (đã bị xóa) → SELF. */
    @Transactional(readOnly = true)
    public DataScope getDataScope(String roleCode) {
        return scopeCache.computeIfAbsent(roleCode, code -> roleRepository.findByCode(code)
                .map(Role::getDataScope)
                .orElse(DataScope.SELF));
    }

    public void evict(String roleCode) {
        cache.remove(roleCode);
        scopeCache.remove(roleCode);
    }

    public void evictAll() {
        cache.clear();
        scopeCache.clear();
    }

    /** Xóa lại sau khi transaction sửa role commit (request song song có thể đã nạp dữ liệu cũ). */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onRolePermissionsChanged(RolePermissionsChangedEvent event) {
        evict(event.roleCode());
    }

    /** Role không tồn tại (đã bị xóa) → tập rỗng. */
    private Set<String> loadPermissionCodes(String roleCode) {
        return roleRepository.findWithPermissionsByCode(roleCode)
                .map(role -> role.getPermissions().stream()
                        .map(Permission::getCode)
                        .collect(Collectors.toUnmodifiableSet()))
                .orElse(Set.of());
    }
}
