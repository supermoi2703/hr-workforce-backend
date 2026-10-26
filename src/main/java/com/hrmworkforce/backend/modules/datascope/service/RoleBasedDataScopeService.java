package com.hrmworkforce.backend.modules.datascope.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.datascope.enums.DataScope;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * BẢN GIẢ LẬP (0.4) của {@link DataScopeService} — gần thật, dùng dữ liệu bảng employees:
 * <ul>
 *     <li>Phạm vi theo role: EMPLOYEE → SELF, MANAGER → TEAM, HR → ALL, ADMIN → ALL, role tự tạo → SELF.
 *     Chỉ xét các role CÓ permission đang hỏi; nhiều role thì lấy phạm vi rộng nhất.</li>
 *     <li>TEAM = mọi người cùng team_id với mình (gồm mình); không thuộc team → chỉ mình.</li>
 *     <li>OFFICE = mọi người cùng office_id (chưa role nào dùng, sẵn cho 1.2).</li>
 *     <li>Chưa gắn hồ sơ nhân viên → SELF/TEAM/OFFICE là tập RỖNG (không bao giờ thành "tất cả").</li>
 * </ul>
 * Bản thật (1.2): TEAM theo {@code OrgQueryService.subordinatesOf}, phân biệt HR văn phòng / HR toàn công ty,
 * role tự tạo có cột scope. Interface {@link DataScopeService} không đổi.
 */
@Service
@RequiredArgsConstructor
public class RoleBasedDataScopeService implements DataScopeService {

    private static final Map<String, DataScope> ROLE_SCOPES = Map.of(
            RoleCodes.EMPLOYEE, DataScope.SELF,
            RoleCodes.MANAGER, DataScope.TEAM,
            RoleCodes.HR, DataScope.ALL,
            RoleCodes.ADMIN, DataScope.ALL);

    private final CurrentUserProvider currentUserProvider;
    private final RolePermissionService rolePermissionService;
    private final EmployeeQueryService employeeQueryService;

    @Override
    public Optional<DataScope> scopeOf(String permission) {
        return currentUserProvider.current().flatMap(user -> scopeOf(user, permission));
    }

    @Override
    public Optional<Set<UUID>> visibleEmployeeIds(String permission) {
        Optional<AuthenticatedUser> current = currentUserProvider.current();
        if (current.isEmpty()) {
            return Optional.of(Set.of());
        }
        AuthenticatedUser user = current.get();
        Optional<DataScope> scope = scopeOf(user, permission);
        if (scope.isEmpty()) {
            return Optional.of(Set.of());
        }
        if (scope.get() == DataScope.ALL) {
            return Optional.empty();
        }
        Optional<EmployeeSummary> self = user.employee().flatMap(employeeQueryService::findById);
        if (self.isEmpty()) {
            return Optional.of(Set.of()); // chưa gắn hồ sơ: không có "đội" hay "văn phòng" nào
        }
        return Optional.of(switch (scope.get()) {
            case SELF -> Set.of(self.get().id());
            case TEAM -> withSelf(employeeQueryService.idsInTeam(self.get().teamId()), self.get().id());
            case OFFICE -> withSelf(employeeQueryService.idsInOffice(self.get().officeId()), self.get().id());
            case ALL -> throw new IllegalStateException("handled above");
        });
    }

    @Override
    public boolean canAccessEmployee(String permission, UUID employeeId) {
        if (employeeId == null) {
            return false;
        }
        return visibleEmployeeIds(permission).map(ids -> ids.contains(employeeId)).orElse(true);
    }

    @Override
    public void requireAccess(String permission, UUID employeeId) {
        if (!canAccessEmployee(permission, employeeId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    private Optional<DataScope> scopeOf(AuthenticatedUser user, String permission) {
        if (!user.hasPermission(permission)) {
            return Optional.empty();
        }
        return user.roles().stream()
                .filter(role -> rolePermissionService.getPermissionCodes(Set.of(role)).contains(permission))
                .map(role -> ROLE_SCOPES.getOrDefault(role, DataScope.SELF))
                .reduce(DataScope::widest);
    }

    private static Set<UUID> withSelf(Set<UUID> ids, UUID selfId) {
        Set<UUID> result = new HashSet<>(ids);
        result.add(selfId);
        return Set.copyOf(result);
    }
}
