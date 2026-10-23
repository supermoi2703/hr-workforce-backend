package com.hrmworkforce.backend.modules.user.service;

import com.hrmworkforce.backend.modules.user.dto.ActiveAccount;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * API nội bộ để module khác tìm tài khoản đang hoạt động (vd bộ máy duyệt tìm người duyệt).
 * Chỉ trả tài khoản ACTIVE: tài khoản bị khóa / vô hiệu hóa không được giao việc.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserDirectoryService {

    private final UserRepository userRepository;

    /** Nhân viên chưa có tài khoản hoặc tài khoản không ACTIVE bị bỏ qua. */
    public List<ActiveAccount> activeAccountsOfEmployees(Collection<UUID> employeeIds) {
        if (employeeIds == null || employeeIds.isEmpty()) {
            return List.of();
        }
        return userRepository.findActiveAccountsByEmployeeIds(employeeIds);
    }

    public List<ActiveAccount> activeAccountsWithRole(String roleCode) {
        return userRepository.findActiveAccountsByRole(roleCode);
    }
}
