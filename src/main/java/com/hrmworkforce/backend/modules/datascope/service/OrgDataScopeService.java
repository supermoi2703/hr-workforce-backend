package com.hrmworkforce.backend.modules.datascope.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.common.security.DataScope;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Bản thật (1.2) của {@link DataScopeService}:
 * <ul>
 *     <li>Phạm vi = cột {@code roles.data_scope} rộng nhất trong các role CÓ permission đang hỏi
 *     (EMPLOYEE SELF, MANAGER TEAM, HR OFFICE, ADMIN / HR_COMPANY ALL, role tự tạo tự chọn).</li>
 *     <li>TEAM = mình + mọi cấp dưới theo sơ đồ tổ chức ({@link OrgQueryService#subordinatesOf}, nhiều tầng): trưởng
 *     team thấy team, trưởng phòng thấy cả phòng, giám đốc thấy cả công ty; không làm trưởng đơn vị nào → chỉ mình.
 *     Người đã nghỉ việc không tính.</li>
 *     <li>OFFICE = mọi người cùng văn phòng (kể cả đã nghỉ việc: HR chốt công / lương cuối) + mình.</li>
 *     <li>Chưa gắn hồ sơ nhân viên → SELF/TEAM/OFFICE là tập RỖNG (không bao giờ thành "tất cả").</li>
 * </ul>
 * Kết quả {@link #visibleEmployeeIds} được nhớ trong request hiện tại (người dùng của một request là cố định), nên gọi
 * nhiều lần trong một request chỉ tính một lần; ngoài request (job) thì tính lại mỗi lần.
 */
@Service
@RequiredArgsConstructor
public class OrgDataScopeService implements DataScopeService {

    private static final String MEMO_PREFIX = OrgDataScopeService.class.getName() + ".visible.";

    private final CurrentUserProvider currentUserProvider;
    private final RolePermissionService rolePermissionService;
    private final EmployeeQueryService employeeQueryService;
    private final OrgQueryService orgQueryService;

    @Override
    public Optional<DataScope> scopeOf(String permission) {
        return currentUserProvider.current().flatMap(user -> scopeOf(user, permission, user.roles()));
    }

    @Override
    public Optional<Set<UUID>> visibleEmployeeIds(String permission) {
        Optional<AuthenticatedUser> current = currentUserProvider.current();
        if (current.isEmpty()) {
            return Optional.of(Set.of());
        }
        AuthenticatedUser user = current.get();
        return memoized(MEMO_PREFIX + user.userId() + "." + permission, () -> compute(user, permission, user.roles()));
    }

    @Override
    public Optional<Set<UUID>> visibleEmployeeIds(String permission, Set<String> eligibleRoles) {
        Optional<AuthenticatedUser> current = currentUserProvider.current();
        return current.isEmpty() ? Optional.of(Set.of()) : compute(current.get(), permission, eligibleRoles);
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

    private Optional<Set<UUID>> compute(AuthenticatedUser user, String permission, Set<String> eligibleRoles) {
        Optional<DataScope> scope = scopeOf(user, permission, eligibleRoles);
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
        UUID selfId = self.get().id();
        return Optional.of(switch (scope.get()) {
            case SELF -> Set.of(selfId);
            case TEAM -> withSelf(orgQueryService.subordinatesOf(selfId, false), selfId);
            case OFFICE -> withSelf(employeeQueryService.idsInOffice(self.get().officeId()), selfId);
            case ALL -> throw new IllegalStateException("handled above");
        });
    }

    private Optional<DataScope> scopeOf(AuthenticatedUser user, String permission, Set<String> eligibleRoles) {
        if (!user.hasPermission(permission)) {
            return Optional.empty();
        }
        return user.roles().stream()
                .filter(eligibleRoles::contains)
                .filter(role -> rolePermissionService.getPermissionCodes(Set.of(role)).contains(permission))
                .map(rolePermissionService::getDataScope)
                .reduce(DataScope::widest);
    }

    @SuppressWarnings("unchecked")
    private static Optional<Set<UUID>> memoized(String key, Supplier<Optional<Set<UUID>>> compute) {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        if (request == null) {
            return compute.get();
        }
        Object cached = request.getAttribute(key, RequestAttributes.SCOPE_REQUEST);
        if (cached != null) {
            return (Optional<Set<UUID>>) cached;
        }
        Optional<Set<UUID>> result = compute.get();
        request.setAttribute(key, result, RequestAttributes.SCOPE_REQUEST);
        return result;
    }

    private static Set<UUID> withSelf(Set<UUID> ids, UUID selfId) {
        Set<UUID> result = new HashSet<>(ids);
        result.add(selfId);
        return Set.copyOf(result);
    }
}
