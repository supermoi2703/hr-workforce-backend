package com.hrmworkforce.backend.modules.datascope;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.common.security.DataScope;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.entity.Employee;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.repository.EmployeeRepository;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Phạm vi dữ liệu thật trên sơ đồ tổ chức thật (bảng departments / teams + OrgQueryServiceImpl).
 * Permission tạm "test:read" gán cho 4 role hệ thống, HR_COMPANY và role tự tạo TEST_TEAM (data_scope = TEAM).
 * Mọi thứ tạo trong transaction của test (rollback sau test); cache role bị xóa trước và sau mỗi test.
 * <pre>
 * Phòng PTPM (trưởng phòng: Chi, HN)
 * ├── Team Backend (trưởng team: Bình, HN): An (HN), Lan (ĐN), Khoa (HN, đã nghỉ việc)
 * └── Minh (HN, không thuộc team)
 * Ngoài phòng: Hà (HR, HN), Nga (ĐN)
 * </pre>
 */
@Transactional
class DataScopeServiceIntegrationTest extends AbstractIntegrationTest {

    private static final String PERMISSION = "test:read";

    @Autowired
    private DataScopeService dataScopeService;
    @Autowired
    private TestEmployeeFactory employees;
    @Autowired
    private EmployeeRepository employeeRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private RolePermissionService rolePermissionService;

    private final UUID hanoi = UUID.randomUUID();
    private final UUID danang = UUID.randomUUID();
    private Employee chi;
    private Employee binh;
    private Employee an;
    private Employee lan;
    private Employee khoa;
    private Employee minh;
    private Employee ha;
    private Employee nga;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        jdbcTemplate.update("insert into permissions (code, name) values (?, 'Test read')", PERMISSION);
        jdbcTemplate.update("""
                insert into roles (code, name, is_system, data_scope) values ('TEST_TEAM', 'Custom team', false, 'TEAM')
                """);
        jdbcTemplate.update("""
                insert into role_permissions (role_id, permission_id)
                select r.id, p.id from roles r, permissions p
                where p.code = ? and r.code in ('ADMIN', 'HR', 'MANAGER', 'EMPLOYEE', 'HR_COMPANY', 'TEST_TEAM')
                """, PERMISSION);

        UUID ptpm = UUID.randomUUID();
        UUID backend = UUID.randomUUID();
        chi = employees.create("scope.chi@test.com", ptpm, null, hanoi);
        binh = employees.create("scope.binh@test.com", ptpm, backend, hanoi);
        an = employees.create("scope.an@test.com", ptpm, backend, hanoi);
        lan = employees.create("scope.lan@test.com", ptpm, backend, danang);
        khoa = employees.create("scope.khoa@test.com", ptpm, backend, hanoi);
        khoa.setStatus(EmployeeStatus.TERMINATED);
        khoa.setTerminationDate(LocalDate.of(2026, 9, 30));
        employeeRepository.saveAndFlush(khoa);
        minh = employees.create("scope.minh@test.com", ptpm, null, hanoi);
        ha = employees.create("scope.ha@test.com", null, hanoi);
        nga = employees.create("scope.nga@test.com", null, danang);

        jdbcTemplate.update("insert into departments (id, code, name, head_employee_id) values (?, ?, 'PTPM', ?)",
                ptpm, "TST-" + ptpm.toString().substring(0, 8).toUpperCase(), chi.getId());
        jdbcTemplate.update("""
                insert into teams (id, code, name, department_id, lead_employee_id) values (?, ?, 'Backend', ?, ?)
                """, backend, "TST-" + backend.toString().substring(0, 8).toUpperCase(), ptpm, binh.getId());
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        rolePermissionService.evictAll();
    }

    @Test
    void employeeSeesOnlyThemself() {
        login(Set.of("EMPLOYEE"), an.getId());

        assertThat(dataScopeService.scopeOf(PERMISSION)).contains(DataScope.SELF);
        assertThat(visible()).containsExactly(an.getId());
        assertThat(dataScopeService.canAccessEmployee(PERMISSION, binh.getId())).isFalse();
    }

    @Test
    void teamLeadSeesTheTeamButNotFormerMembers() {
        login(Set.of("MANAGER"), binh.getId());

        assertThat(dataScopeService.scopeOf(PERMISSION)).contains(DataScope.TEAM);
        assertThat(visible()).containsExactlyInAnyOrder(binh.getId(), an.getId(), lan.getId()); // không có Khoa
    }

    @Test
    void departmentHeadSeesTheWholeDepartmentAcrossTeams() {
        login(Set.of("MANAGER"), chi.getId());

        assertThat(visible()).containsExactlyInAnyOrder(chi.getId(), binh.getId(), an.getId(), lan.getId(),
                minh.getId());
        assertThat(dataScopeService.canAccessEmployee(PERMISSION, ha.getId())).isFalse();
    }

    @Test
    void managerWhoLeadsNothingSeesOnlyThemself() {
        login(Set.of("MANAGER"), minh.getId());

        assertThat(visible()).containsExactly(minh.getId());
    }

    @Test
    void officeHrSeesTheirOfficeIncludingFormerEmployees() {
        login(Set.of("HR"), ha.getId());

        assertThat(dataScopeService.scopeOf(PERMISSION)).contains(DataScope.OFFICE);
        assertThat(visible())
                .contains(ha.getId(), chi.getId(), binh.getId(), an.getId(), minh.getId(), khoa.getId())
                .doesNotContain(lan.getId(), nga.getId());
    }

    @Test
    void companyHrAndAdminSeeEveryone() {
        login(Set.of("HR", "HR_COMPANY"), ha.getId());
        assertThat(dataScopeService.scopeOf(PERMISSION)).contains(DataScope.ALL);
        assertThat(dataScopeService.visibleEmployeeIds(PERMISSION)).isEmpty(); // Optional.empty() = tất cả
        assertThat(dataScopeService.canAccessEmployee(PERMISSION, nga.getId())).isTrue();

        login(Set.of("ADMIN"), null); // Admin không có hồ sơ vẫn ALL
        assertThat(dataScopeService.visibleEmployeeIds(PERMISSION)).isEmpty();
    }

    @Test
    void customRoleUsesItsOwnDataScope() {
        login(Set.of("TEST_TEAM"), binh.getId());

        assertThat(dataScopeService.scopeOf(PERMISSION)).contains(DataScope.TEAM);
        assertThat(visible()).containsExactlyInAnyOrder(binh.getId(), an.getId(), lan.getId());
    }

    @Test
    void widestScopeAmongRolesWins() {
        login(Set.of("EMPLOYEE", "MANAGER"), binh.getId());

        assertThat(dataScopeService.scopeOf(PERMISSION)).contains(DataScope.TEAM);
    }

    @Test
    void accountWithoutProfileSeesNothingInsteadOfEverything() {
        login(Set.of("HR"), null);

        assertThat(dataScopeService.visibleEmployeeIds(PERMISSION)).contains(Set.of());
        assertThat(dataScopeService.canAccessEmployee(PERMISSION, an.getId())).isFalse();
    }

    @Test
    void withoutThePermissionNothingIsVisible() {
        login(Set.of("MANAGER"), binh.getId());

        assertThat(dataScopeService.scopeOf("unknown:read")).isEmpty();
        assertThat(dataScopeService.visibleEmployeeIds("unknown:read")).contains(Set.of());
    }

    @Test
    void requireAccessThrowsForbidden() {
        login(Set.of("MANAGER"), binh.getId());

        assertThatThrownBy(() -> dataScopeService.requireAccess(PERMISSION, nga.getId()))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
        dataScopeService.requireAccess(PERMISSION, an.getId()); // không ném
    }

    @Test
    void noLoggedInUserSeesNothing() {
        assertThat(dataScopeService.scopeOf(PERMISSION)).isEmpty();
        assertThat(dataScopeService.visibleEmployeeIds(PERMISSION)).isEqualTo(Optional.of(Set.of()));
    }

    @Test
    void resultIsRememberedWithinOneRequestOnly() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        login(Set.of("MANAGER"), binh.getId());
        assertThat(visible()).hasSize(3);

        Employee newcomer = employees.create("scope.newcomer@test.com", binh.getDepartmentId(), binh.getTeamId(),
                hanoi);
        assertThat(visible()).hasSize(3); // cùng request: dùng kết quả đã nhớ

        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        assertThat(visible()).contains(newcomer.getId()).hasSize(4); // request mới: tính lại
    }

    private Set<UUID> visible() {
        return dataScopeService.visibleEmployeeIds(PERMISSION).orElseThrow();
    }

    /** Permission của principal lấy theo role (giống JwtToUserAuthenticationConverter). Mỗi lần là một user mới. */
    private void login(Set<String> roles, UUID employeeId) {
        Set<String> permissions = rolePermissionService.getPermissionCodes(roles);
        AuthenticatedUser user = new AuthenticatedUser(UUID.randomUUID(), "scope@test.com", roles, permissions,
                employeeId);
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(user, null));
    }
}
