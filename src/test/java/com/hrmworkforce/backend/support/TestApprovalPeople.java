package com.hrmworkforce.backend.support;

import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.modules.employee.entity.Employee;
import com.hrmworkforce.backend.modules.user.entity.Role;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Tạo người tham gia luồng duyệt: tài khoản ACTIVE gắn hồ sơ nhân viên ở một văn phòng, và đăng nhập giả lập
 * (đặt SecurityContext như JwtToUserAuthenticationConverter) để gọi thẳng ApprovalService. Có thêm hàm dựng phòng /
 * team thật (bảng departments / teams) cho test cần sơ đồ tổ chức (quản lý trực tiếp, trưởng phòng, Ban Giám đốc).
 */
@Component
@RequiredArgsConstructor
public class TestApprovalPeople {

    private final TestUserFactory users;
    private final TestEmployeeFactory employees;
    private final RolePermissionService rolePermissionService;
    private final JdbcTemplate jdbcTemplate;

    /** officeId null → tài khoản không có hồ sơ nhân viên (vd Admin hệ thống). */
    public User person(String email, String roleCode, UUID officeId) {
        User user = users.create(email, UserStatus.ACTIVE, roleCode);
        if (officeId == null) {
            return user;
        }
        Employee employee = employees.create(email, null, officeId);
        return employees.link(user, employee);
    }

    /** Tài khoản ACTIVE có hồ sơ thuộc đúng phòng / team (dùng với {@link #department} / {@link #team}). */
    public User member(String email, String roleCode, UUID departmentId, UUID teamId, UUID officeId) {
        User user = users.create(email, UserStatus.ACTIVE, roleCode);
        return employees.link(user, employees.create(email, departmentId, teamId, officeId));
    }

    /**
     * Phòng ban thật; executive = Ban Giám đốc (trưởng phòng là giám đốc, sếp của mọi trưởng phòng). Upsert: dòng có
     * thể đã được TestEmployeeFactory tạo khi tạo thành viên của phòng.
     */
    public void department(UUID id, String name, User head, boolean executive) {
        jdbcTemplate.update("""
                insert into departments (id, code, name, head_employee_id, is_executive) values (?, ?, ?, ?, ?)
                on conflict (id) do update set name = excluded.name, head_employee_id = excluded.head_employee_id,
                    is_executive = excluded.is_executive
                """, id, code(id), name, head == null ? null : head.getEmployeeId(), executive);
    }

    public void team(UUID id, String name, UUID departmentId, User lead) {
        jdbcTemplate.update("""
                insert into teams (id, code, name, department_id, lead_employee_id) values (?, ?, ?, ?, ?)
                on conflict (id) do update set name = excluded.name, department_id = excluded.department_id,
                    lead_employee_id = excluded.lead_employee_id
                """, id, code(id), name, departmentId, lead == null ? null : lead.getEmployeeId());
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

    private static String code(UUID id) {
        return "TST-" + id.toString().substring(0, 8).toUpperCase();
    }
}
