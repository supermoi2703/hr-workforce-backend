package com.hrmworkforce.backend.modules.user.service;

import com.hrmworkforce.backend.modules.user.dto.ActiveAccount;
import com.hrmworkforce.backend.modules.user.dto.UserName;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * API nội bộ để module khác tìm tài khoản đang hoạt động (vd bộ máy duyệt tìm người duyệt) và tra tên hiển thị.
 * Các hàm tìm tài khoản chỉ trả tài khoản ACTIVE: tài khoản bị khóa / vô hiệu hóa không được giao việc.
 * Riêng {@link #displayNames} trả mọi trạng thái (chỉ để hiện tên).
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

    /**
     * Tên hiển thị theo user id, một truy vấn cho cả danh sách. KHÔNG lọc theo trạng thái: tài khoản đã khóa vẫn có tên
     * (vd người duyệt cũ trong dòng thời gian). Id không tồn tại (hoặc null) không có trong kết quả.
     */
    public Map<UUID, String> displayNames(Collection<UUID> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return Map.of();
        }
        Set<UUID> ids = userIds.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return Map.of();
        }
        return userRepository.findNamesByIds(ids).stream()
                .collect(Collectors.toMap(UserName::userId, UserName::displayName));
    }
}
