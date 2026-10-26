package com.hrmworkforce.backend.common.security;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Người đang đăng nhập — dùng ở service của mọi module (controller có thể dùng
 * {@code @AuthenticationPrincipal AuthenticatedUser} trực tiếp).
 * <p>
 * Module nghiệp vụ làm việc theo {@code employeeId} (công, phép, lương...), không theo {@code userId}.
 * Tài khoản chưa gắn hồ sơ (vd Admin hệ thống) không có employeeId → {@link #requireEmployeeId()} trả 403.
 * Ngoài request (job, @Async) không có người đăng nhập → {@link #current()} rỗng.
 */
@Component
public class CurrentUserProvider {

    public Optional<AuthenticatedUser> current() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user
                ? Optional.of(user) : Optional.empty();
    }

    /** @throws BusinessException UNAUTHORIZED nếu chưa đăng nhập */
    public AuthenticatedUser require() {
        return current().orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }

    public UUID userId() {
        return require().userId();
    }

    public Optional<UUID> employeeId() {
        return current().flatMap(AuthenticatedUser::employee);
    }

    /** @throws BusinessException EMPLOYEE_PROFILE_REQUIRED (403) nếu tài khoản chưa gắn hồ sơ nhân viên */
    public UUID requireEmployeeId() {
        return require().employee()
                .orElseThrow(() -> new BusinessException(ErrorCode.EMPLOYEE_PROFILE_REQUIRED));
    }

    public boolean hasPermission(String permissionCode) {
        return current().map(user -> user.hasPermission(permissionCode)).orElse(false);
    }

    public boolean hasRole(String roleCode) {
        return current().map(user -> user.hasRole(roleCode)).orElse(false);
    }
}
