package com.hrmworkforce.backend.support;

import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.modules.employee.entity.Employee;
import com.hrmworkforce.backend.modules.user.entity.Role;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Tạo người tham gia luồng duyệt: tài khoản ACTIVE gắn hồ sơ nhân viên ở một văn phòng, và đăng nhập giả lập
 * (đặt SecurityContext như JwtToUserAuthenticationConverter) để gọi thẳng ApprovalService.
 */
@Component
@RequiredArgsConstructor
public class TestApprovalPeople {

    private final TestUserFactory users;
    private final TestEmployeeFactory employees;
    private final RolePermissionService rolePermissionService;

    /** officeId null → tài khoản không có hồ sơ nhân viên (vd Admin hệ thống). */
    public User person(String email, String roleCode, UUID officeId) {
        User user = users.create(email, UserStatus.ACTIVE, roleCode);
        if (officeId == null) {
            return user;
        }
        Employee employee = employees.create(email, null, officeId);
        return employees.link(user, employee);
    }

    public void login(User user) {
        Set<String> roles = user.getRoles().stream().map(Role::getCode).collect(Collectors.toSet());
        AuthenticatedUser principal = new AuthenticatedUser(user.getId(), user.getEmail(), roles,
                rolePermissionService.getPermissionCodes(roles), user.getEmployeeId());
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(principal, null));
    }

    public void logout() {
        SecurityContextHolder.clearContext();
    }
}
