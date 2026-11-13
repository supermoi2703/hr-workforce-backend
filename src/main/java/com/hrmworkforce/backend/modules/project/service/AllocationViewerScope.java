package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.common.security.DataScope;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Ai xem được lịch phân bổ của ai (README module project mục 8.6). Một chỗ duy nhất cho cả API lịch và ô chọn người, để
 * "thấy trong ô chọn" và "mở được lịch" luôn khớp. Cộng các nguồn lại:
 * <ul>
 *     <li>chính mình;</li>
 *     <li>cấp dưới mọi tầng trên sơ đồ tổ chức ({@code subordinatesOf(me, false)}): trưởng team thấy team mình dù chỉ có
 *     role Employee, vì họ duyệt nghỉ phép, chuyển team của thành viên và theo dõi đơn phân bổ của họ;</li>
 *     <li>{@code allocation:read} theo phạm vi dữ liệu của role: HR văn phòng thấy văn phòng mình, HR toàn công ty và
 *     Admin thấy mọi người;</li>
 *     <li>giám đốc và {@code project:manage}: mọi người.</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
class AllocationViewerScope implements AllocationScopeQuery {

    private final CurrentUserProvider currentUserProvider;
    private final DataScopeService dataScopeService;
    private final OrgQueryService orgQueryService;

    @Override
    public Optional<Set<UUID>> viewableEmployees() {
        if (currentUserProvider.hasPermission(PermissionCodes.PROJECT_MANAGE)) {
            return Optional.empty();
        }
        Optional<UUID> me = currentUserProvider.employeeId();
        if (me.isPresent() && me.equals(orgQueryService.directorId())) {
            return Optional.empty();
        }
        Set<UUID> ids = new HashSet<>();
        if (currentUserProvider.hasPermission(PermissionCodes.ALLOCATION_READ)) {
            Optional<Set<UUID>> visible = dataScopeService.visibleEmployeeIds(PermissionCodes.ALLOCATION_READ);
            if (visible.isEmpty()) {
                return Optional.empty();
            }
            ids.addAll(visible.get());
        }
        me.ifPresent(self -> {
            ids.add(self);
            ids.addAll(orgQueryService.subordinatesOf(self, false));
        });
        return Optional.of(Set.copyOf(ids));
    }

    /** {@code allocation:read} phạm vi cả công ty (HR_COMPANY, Admin): tư cách ALLOCATION_READER trên mọi dự án. */
    boolean readsAllocationsCompanyWide() {
        return dataScopeService.scopeOf(PermissionCodes.ALLOCATION_READ).filter(DataScope.ALL::equals).isPresent();
    }

    @Override
    public boolean canView(UUID employeeId) {
        return viewableEmployees().map(ids -> ids.contains(employeeId)).orElse(true);
    }
}
