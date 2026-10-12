package com.hrmworkforce.backend.modules.user.service;

import com.hrmworkforce.backend.modules.user.entity.Permission;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Tra permission theo role, có cache trong bộ nhớ (role code → permission codes).
 * JWT chỉ chứa roles nên mọi request đã xác thực đều đi qua đây.
 * TODO(P4): chuyển cache sang Redis; gọi evict khi Admin sửa/tạo/xóa role.
 */
@Service
@RequiredArgsConstructor
public class RolePermissionService {

    private final RoleRepository roleRepository;
    private final Map<String, Set<String>> cache = new ConcurrentHashMap<>();

    @Transactional(readOnly = true)
    public Set<String> getPermissionCodes(Collection<String> roleCodes) {
        Set<String> result = new HashSet<>();
        for (String roleCode : roleCodes) {
            result.addAll(cache.computeIfAbsent(roleCode, this::loadPermissionCodes));
        }
        return result;
    }

    public void evict(String roleCode) {
        cache.remove(roleCode);
    }

    public void evictAll() {
        cache.clear();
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
