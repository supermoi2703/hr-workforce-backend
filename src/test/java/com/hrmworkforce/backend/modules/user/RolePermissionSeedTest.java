package com.hrmworkforce.backend.modules.user;

import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Kiểm tra dữ liệu seed của migration (V4 và các migration thêm permission sau này).
 * Quy tắc: migration nào thêm permission mới cũng phải gán nó cho ADMIN — quên thì test này đỏ.
 */
class RolePermissionSeedTest extends AbstractIntegrationTest {

    private static final String PERMISSIONS_OF_ROLE = """
            select p.code from permissions p
            join role_permissions rp on rp.permission_id = p.id
            join roles r on r.id = rp.role_id
            where r.code = ? order by p.code
            """;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void adminHasEveryPermission() {
        List<String> all = jdbcTemplate.queryForList("select code from permissions order by code", String.class);

        assertThat(all).isNotEmpty().contains("audit:read");
        // Ngoại lệ theo đặc tả lương mục 6 (PR-40): Admin mặc định không có quyền payroll:*
        assertThat(permissionsOf("ADMIN")).containsExactlyElementsOf(
                all.stream().filter(code -> !code.startsWith("payroll:")).toList());
    }

    @Test
    void hrHasTheSeededAccountManagementPermissions() {
        assertThat(permissionsOf("HR"))
                .containsExactly("ai:policy-qa", "allocation:read", "announcement:manage", "announcement:read",
                        "approval:read-all",
                        "attendance:manage", "attendance:punch",
                        "attendance:read", "calendar:manage", "contract:manage", "contract:read", "employee:manage",
                        "employee:read", "employee:sensitive", "employee:transfer", "face:manage", "file:read-all",
                        "kiosk:manage", "kpi:read", "org:manage", "overtime:read",
                        "payroll:read", "policy:manage", "policy:read", "project:read", "role:read", "skill:manage", "skill:read",
                        "skill:verify", "user:create",
                        "user:lock", "user:read", "user:update");
    }

    @Test
    void employeeProfilePermissionsGoToTheRightRoles() {
        assertThat(jdbcTemplate.queryForList("""
                select r.code || ':' || p.code from role_permissions rp
                join roles r on r.id = rp.role_id join permissions p on p.id = rp.permission_id
                where p.code like 'employee:%' order by 1
                """, String.class)).containsExactly(
                "ADMIN:employee:manage", "ADMIN:employee:read", "ADMIN:employee:sensitive", "ADMIN:employee:transfer",
                "HR:employee:manage", "HR:employee:read", "HR:employee:sensitive", "HR:employee:transfer",
                "HR_COMPANY:employee:manage", "HR_COMPANY:employee:read", "HR_COMPANY:employee:sensitive",
                "HR_COMPANY:employee:transfer",
                // Manager không xem / sửa thông tin nhạy cảm, nhưng đề xuất điều chuyển cho người trong đội (1.9)
                "MANAGER:employee:read", "MANAGER:employee:transfer");
    }

    @Test
    void contractPermissionsAreNotForManagers() {
        assertThat(jdbcTemplate.queryForList("""
                select r.code || ':' || p.code from role_permissions rp
                join roles r on r.id = rp.role_id join permissions p on p.id = rp.permission_id
                where p.code like 'contract:%' order by 1
                """, String.class)).containsExactly(
                "ADMIN:contract:manage", "ADMIN:contract:read", "HR:contract:manage", "HR:contract:read",
                "HR_COMPANY:contract:manage", "HR_COMPANY:contract:read");
    }

    @Test
    void everyoneReadsAnnouncementsButOnlyHrAndAdminManageThem() {
        assertThat(jdbcTemplate.queryForList("""
                select r.code || ':' || p.code from role_permissions rp
                join roles r on r.id = rp.role_id join permissions p on p.id = rp.permission_id
                where p.code like 'announcement:%' order by 1
                """, String.class)).containsExactly(
                "ADMIN:announcement:manage", "ADMIN:announcement:read",
                "EMPLOYEE:announcement:read",
                "HR:announcement:manage", "HR:announcement:read",
                "HR_COMPANY:announcement:manage", "HR_COMPANY:announcement:read",
                "MANAGER:announcement:read");
    }

    @Test
    void attendanceManageGoesToHrHrCompanyAndAdminOnly() {
        assertThat(jdbcTemplate.queryForList("""
                select r.code from role_permissions rp
                join roles r on r.id = rp.role_id join permissions p on p.id = rp.permission_id
                where p.code = 'attendance:manage' order by 1
                """, String.class)).containsExactly("ADMIN", "HR", "HR_COMPANY");
    }

    @Test
    void kioskManagementIsSeededForHrAndAdminAndScanAuthorityIsDeviceOnly() {
        assertThat(jdbcTemplate.queryForList("""
                select r.code from role_permissions rp
                join roles r on r.id = rp.role_id join permissions p on p.id = rp.permission_id
                where p.code = 'kiosk:manage' order by 1
                """, String.class)).containsExactly("ADMIN", "HR", "HR_COMPANY");
        assertThat(jdbcTemplate.queryForList("select code from permissions where code = 'attendance:kiosk'", String.class))
                .isEmpty();
    }

    @Test
    void thePolicyAssistantIsOpenToEveryRoleAfterPassingTheEvaluation() {
        // Lab: ADMIN, HR, HR_COMPANY (V20261121_1). Qua cổng đánh giá 18/11: thêm MANAGER, EMPLOYEE (V20261122_1)
        assertThat(jdbcTemplate.queryForList("""
                select r.code from role_permissions rp
                join roles r on r.id = rp.role_id join permissions p on p.id = rp.permission_id
                where p.code = 'ai:policy-qa' order by 1
                """, String.class)).containsExactly("ADMIN", "EMPLOYEE", "HR", "HR_COMPANY", "MANAGER");
    }

    @Test
    void payrollPermissionsFollowTheSpecMatrix() {
        assertThat(jdbcTemplate.queryForList("""
                select r.code || ':' || p.code from role_permissions rp
                join roles r on r.id = rp.role_id join permissions p on p.id = rp.permission_id
                where p.code like 'payroll:%' order by 1
                """, String.class)).containsExactly(
                "HR:payroll:read",
                "HR_COMPANY:payroll:approve", "HR_COMPANY:payroll:config", "HR_COMPANY:payroll:manage",
                "HR_COMPANY:payroll:read");
    }

    @Test
    void kpiPermissionsGoToHrAndOnlyCompanyHrUnlocks() {
        assertThat(jdbcTemplate.queryForList("""
                select r.code || ':' || p.code from role_permissions rp
                join roles r on r.id = rp.role_id join permissions p on p.id = rp.permission_id
                where p.code like 'kpi:%' order by 1
                """, String.class)).containsExactly(
                "ADMIN:kpi:manage", "ADMIN:kpi:read", "HR:kpi:read", "HR_COMPANY:kpi:manage", "HR_COMPANY:kpi:read");
    }

    @Test
    void systemRolesExist() {
        assertThat(jdbcTemplate.queryForList("select code from roles where is_system order by code", String.class))
                .containsExactly("ADMIN", "EMPLOYEE", "HR", "MANAGER");
    }

    @Test
    void rolesHaveTheirDataScope() {
        assertThat(jdbcTemplate.queryForList("""
                select code || ':' || data_scope from roles
                where code in ('ADMIN', 'EMPLOYEE', 'HR', 'HR_COMPANY', 'MANAGER') order by code
                """, String.class))
                .containsExactly("ADMIN:ALL", "EMPLOYEE:SELF", "HR:OFFICE", "HR_COMPANY:ALL", "MANAGER:TEAM");
        assertThat(jdbcTemplate.queryForObject("select is_system from roles where code = 'HR_COMPANY'",
                Boolean.class)).isFalse();
    }

    /** Quy tắc: permission mới cấp cho HR thì cấp cả cho HR_COMPANY (HR toàn công ty) — quên thì test này đỏ. */
    @Test
    void companyHrHasEveryPermissionOfHr() {
        assertThat(permissionsOf("HR_COMPANY")).containsAll(permissionsOf("HR"));
    }

    private List<String> permissionsOf(String roleCode) {
        return jdbcTemplate.queryForList(PERMISSIONS_OF_ROLE, String.class, roleCode);
    }
}
