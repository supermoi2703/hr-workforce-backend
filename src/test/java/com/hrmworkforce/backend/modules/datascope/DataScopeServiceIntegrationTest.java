package com.hrmworkforce.backend.modules.datascope;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.modules.datascope.enums.DataScope;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.entity.Employee;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Bản giả lập DataScopeService trên dữ liệu employees thật.
 * Permission tạm "test:read" (tạo trong transaction của test, rollback sau test) gán cho cả 4 role và role tự tạo
 * TEST_CUSTOM. Cache role → permission bị xóa trước và sau mỗi test để không rò sang test khác.
 */
@Transactional
class DataScopeServiceIntegrationTest extends AbstractIntegrationTest {

    private static final String PERMISSION = "test:read";

    @Autowired
    private DataScopeService dataScopeService;
    @Autowired
    private TestEmployeeFactory employees;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private RolePermissionService rolePermissionService;

    private final UUID teamId = UUID.randomUUID();
    private final UUID officeId = UUID.randomUUID();
    private Employee manager;
    private Employee teammate;
    private Employee outsider;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        jdbcTemplate.update("insert into permissions (code, name) values (?, 'Test read')", PERMISSION);
        jdbcTemplate.update("insert into roles (code, name, is_system) values ('TEST_CUSTOM', 'Custom', false)");
        jdbcTemplate.update("""
                insert into role_permissions (role_id, permission_id)
                select r.id, p.id from roles r, permissions p
                where p.code = ? and r.code in ('ADMIN', 'HR', 'MANAGER', 'EMPLOYEE', 'TEST_CUSTOM')
                """, PERMISSION);

        manager = employees.create("scope.manager@test.com", teamId, officeId);
        teammate = employees.create("scope.teammate@test.com", teamId, officeId);
        outsider = employees.create("scope.outsider@test.com");
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        rolePermissionService.evictAll();
    }

    @Test
    void employeeSeesOnlyThemself() {
        login(Set.of("EMPLOYEE"), teammate.getId());

        assertThat(dataScopeService.scopeOf(PERMISSION)).contains(DataScope.SELF);
        assertThat(dataScopeService.visibleEmployeeIds(PERMISSION)).contains(Set.of(teammate.getId()));
        assertThat(dataScopeService.canAccessEmployee(PERMISSION, manager.getId())).isFalse();
    }

    @Test
    void managerSeesTheWholeTeamIncludingThemself() {
        login(Set.of("MANAGER"), manager.getId());

        assertThat(dataScopeService.scopeOf(PERMISSION)).contains(DataScope.TEAM);
        assertThat(dataScopeService.visibleEmployeeIds(PERMISSION))
                .contains(Set.of(manager.getId(), teammate.getId()));
        assertThat(dataScopeService.canAccessEmployee(PERMISSION, outsider.getId())).isFalse();
    }

    @Test
    void managerWithoutTeamSeesOnlyThemself() {
        login(Set.of("MANAGER"), outsider.getId());

        assertThat(dataScopeService.visibleEmployeeIds(PERMISSION)).contains(Set.of(outsider.getId()));
    }

    @Test
    void hrAndAdminSeeEveryone() {
        login(Set.of("HR"), teammate.getId());
        assertThat(dataScopeService.visibleEmployeeIds(PERMISSION)).isEmpty(); // Optional.empty() = tất cả
        assertThat(dataScopeService.canAccessEmployee(PERMISSION, outsider.getId())).isTrue();

        login(Set.of("ADMIN"), null); // Admin không có hồ sơ vẫn ALL
        assertThat(dataScopeService.scopeOf(PERMISSION)).contains(DataScope.ALL);
        assertThat(dataScopeService.visibleEmployeeIds(PERMISSION)).isEmpty();
    }

    @Test
    void accountWithoutProfileSeesNothingInsteadOfEverything() {
        login(Set.of("EMPLOYEE"), null);

        assertThat(dataScopeService.visibleEmployeeIds(PERMISSION)).contains(Set.of());
        assertThat(dataScopeService.canAccessEmployee(PERMISSION, teammate.getId())).isFalse();
    }

    @Test
    void withoutThePermissionNothingIsVisible() {
        login(Set.of("EMPLOYEE"), teammate.getId());

        assertThat(dataScopeService.scopeOf("unknown:read")).isEmpty();
        assertThat(dataScopeService.visibleEmployeeIds("unknown:read")).contains(Set.of());
        assertThat(dataScopeService.canAccessEmployee("unknown:read", teammate.getId())).isFalse();
    }

    @Test
    void widestScopeAmongRolesWins() {
        login(Set.of("EMPLOYEE", "MANAGER"), manager.getId());

        assertThat(dataScopeService.scopeOf(PERMISSION)).contains(DataScope.TEAM);
    }

    @Test
    void customRoleDefaultsToSelf() {
        login(Set.of("TEST_CUSTOM"), teammate.getId());

        assertThat(dataScopeService.scopeOf(PERMISSION)).contains(DataScope.SELF);
        assertThat(dataScopeService.visibleEmployeeIds(PERMISSION)).contains(Set.of(teammate.getId()));
    }

    @Test
    void requireAccessThrowsForbidden() {
        login(Set.of("EMPLOYEE"), teammate.getId());

        assertThatThrownBy(() -> dataScopeService.requireAccess(PERMISSION, outsider.getId()))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
        dataScopeService.requireAccess(PERMISSION, teammate.getId()); // không ném
    }

    @Test
    void noLoggedInUserSeesNothing() {
        assertThat(dataScopeService.scopeOf(PERMISSION)).isEmpty();
        assertThat(dataScopeService.visibleEmployeeIds(PERMISSION)).isEqualTo(Optional.of(Set.of()));
    }

    /** Permission của principal lấy theo role (giống JwtToUserAuthenticationConverter). */
    private void login(Set<String> roles, UUID employeeId) {
        Set<String> permissions = rolePermissionService.getPermissionCodes(roles);
        AuthenticatedUser user = new AuthenticatedUser(UUID.randomUUID(), "scope@test.com", roles, permissions,
                employeeId);
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(user, null));
    }
}
