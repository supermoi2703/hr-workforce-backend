package com.hrmworkforce.backend.modules.organization.service;

import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Người đang xem cây tổ chức được thấy ai (README mục 11, "phạm vi xem"). Khung (phòng ban, team, trưởng phòng) ai cũng
 * thấy; danh sách người thì theo phạm vi:
 * <ul>
 *     <li>phạm vi {@code employee:read} của mình: ADMIN / HR_COMPANY cả công ty, HR văn phòng mình, MANAGER cấp dưới;</li>
 *     <li>cộng mọi người cùng phòng ban với mình (kể cả nhân viên thử việc);</li>
 *     <li>cộng trưởng phòng còn hợp lệ của mọi phòng (kể cả giám đốc) để biết đơn vị nào ai phụ trách;</li>
 *     <li>cộng trưởng team của mọi team có ít nhất một người mình thấy, để tuyến báo cáo của người đó đúng (không nhảy
 *     thẳng lên trưởng phòng khi trưởng team vẫn có).</li>
 * </ul>
 *
 * @param all              true = thấy tất cả (phạm vi ALL)
 * @param scopeIds         employees.id trong phạm vi {@code employee:read}; rỗng nếu không có quyền
 * @param ownDepartmentId  phòng ban của người xem; null nếu tài khoản chưa gắn hồ sơ đang làm việc
 * @param leadIds          employees.id trưởng team của các team có người mình thấy ({@link #withLeadsOf})
 */
record OrgChartViewer(boolean all, Set<UUID> scopeIds, UUID ownDepartmentId, Set<UUID> leadIds) {

    static final OrgChartViewer EVERYONE = new OrgChartViewer(true, Set.of(), null, Set.of());

    boolean canSee(EmployeeSummary employee, Leadership leadership) {
        return all
                || scopeIds.contains(employee.id())
                || leadIds.contains(employee.id())
                || (ownDepartmentId != null && ownDepartmentId.equals(employee.departmentId()))
                || leadership.isDepartmentHead(employee);
    }

    /**
     * Thêm trưởng team của mọi team có ít nhất một người mình thấy.
     *
     * @param working mọi người đang làm việc của công ty
     */
    OrgChartViewer withLeadsOf(Collection<EmployeeSummary> working, Leadership leadership) {
        if (all) {
            return this;
        }
        Set<UUID> leads = working.stream()
                .filter(employee -> employee.teamId() != null && canSee(employee, leadership))
                .map(EmployeeSummary::teamId)
                .distinct()
                .flatMap(teamId -> leadership.teamLead(teamId).stream())
                .map(EmployeeSummary::id)
                .collect(Collectors.toUnmodifiableSet());
        return new OrgChartViewer(false, scopeIds, ownDepartmentId, leads);
    }

    /** Thấy hết những người này: chỉ khi đó mới được biết số người của đơn vị. */
    boolean canSeeAll(Collection<EmployeeSummary> people, Leadership leadership) {
        return all || people.stream().allMatch(employee -> canSee(employee, leadership));
    }
}
