package com.hrmworkforce.backend.modules.user.service;

import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.Role;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@Transactional
class RolePermissionServiceTest extends AbstractIntegrationTest {

    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private RoleRepository roleRepository;

    /** Cache là singleton dùng chung giữa các test: luôn dọn sau mỗi test. */
    @AfterEach
    void clearCache() {
        rolePermissionService.evictAll();
    }

    @Test
    void returnsUnionOfPermissionsForMultipleRoles() {
        assertThat(rolePermissionService.getPermissionCodes(List.of(RoleCodes.HR, RoleCodes.EMPLOYEE)))
                .containsExactlyInAnyOrder(
                        PermissionCodes.USER_READ, PermissionCodes.USER_CREATE, PermissionCodes.USER_UPDATE,
                        PermissionCodes.USER_LOCK, PermissionCodes.ROLE_READ,
                        PermissionCodes.POLICY_READ, PermissionCodes.POLICY_MANAGE,
                        PermissionCodes.APPROVAL_READ_ALL, PermissionCodes.FILE_READ_ALL, PermissionCodes.ORG_MANAGE,
                        PermissionCodes.ATTENDANCE_PUNCH, PermissionCodes.ATTENDANCE_READ,
                        PermissionCodes.ATTENDANCE_KIOSK, "attendance:manage", PermissionCodes.FACE_MANAGE,
                        PermissionCodes.CALENDAR_MANAGE,
                        PermissionCodes.ANNOUNCEMENT_READ, PermissionCodes.ANNOUNCEMENT_MANAGE,
                        PermissionCodes.SKILL_MANAGE, PermissionCodes.SKILL_VERIFY, PermissionCodes.SKILL_READ,
                        PermissionCodes.EMPLOYEE_READ, PermissionCodes.EMPLOYEE_MANAGE,
                        PermissionCodes.EMPLOYEE_SENSITIVE, PermissionCodes.EMPLOYEE_TRANSFER,
                        PermissionCodes.CONTRACT_READ, PermissionCodes.CONTRACT_MANAGE,
                        PermissionCodes.PROJECT_READ, PermissionCodes.ALLOCATION_READ,
                        PermissionCodes.AI_POLICY_QA, "payroll:read", PermissionCodes.OVERTIME_READ, "kpi:read");
    }

    @Test
    void unknownRoleHasNoPermissions() {
        assertThat(rolePermissionService.getPermissionCodes(List.of("NOT_A_ROLE"))).isEmpty();
    }

    @Test
    void cachedValueIsUsedUntilEvicted() {
        rolePermissionService.evictAll();
        assertThat(rolePermissionService.getPermissionCodes(List.of(RoleCodes.HR)))
                .contains(PermissionCodes.USER_LOCK);

        // Đổi quyền trong DB (rollback sau test): cache vẫn trả giá trị cũ
        Role hr = roleRepository.findWithPermissionsByCode(RoleCodes.HR).orElseThrow();
        hr.getPermissions().removeIf(p -> p.getCode().equals(PermissionCodes.USER_LOCK));
        roleRepository.saveAndFlush(hr);

        assertThat(rolePermissionService.getPermissionCodes(List.of(RoleCodes.HR)))
                .contains(PermissionCodes.USER_LOCK);

        // Sau khi evict thì load lại từ DB
        rolePermissionService.evict(RoleCodes.HR);
        assertThat(rolePermissionService.getPermissionCodes(List.of(RoleCodes.HR)))
                .doesNotContain(PermissionCodes.USER_LOCK)
                .contains(PermissionCodes.USER_READ);
    }
}
