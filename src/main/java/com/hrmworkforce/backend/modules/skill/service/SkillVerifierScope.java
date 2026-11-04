package com.hrmworkforce.backend.modules.skill.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.common.security.DataScope;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.skill.dto.response.SkillVerifierStatusResponse.VerifierReach;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Ai được xác nhận / sửa kỹ năng của ai. Hai nguồn, cộng lại (quy tắc chung: README module mục 3.2):
 * <ol>
 *   <li><b>Sơ đồ tổ chức, không cần role:</b> người có cấp dưới (trưởng team, trưởng phòng, giám đốc) xác nhận được
 *       cho cấp dưới mọi tầng ({@code OrgQueryService.subordinatesOf(me, false)}). Trưởng team có role Employee vẫn
 *       xác nhận được cho team mình, giống bộ máy duyệt đơn tìm người duyệt theo sơ đồ.</li>
 *   <li><b>Permission {@code skill:verify}</b> cho phạm vi rộng hơn, độ rộng lấy từ {@link DataScopeService#scopeOf}:
 *       ALL (Admin, HR toàn công ty) = mọi nhân viên; OFFICE (HR văn phòng) = cùng văn phòng; TEAM = cấp dưới như
 *       mục 1; SELF = không thêm ai.</li>
 * </ol>
 * Không bao giờ gồm chính người đang đăng nhập.
 */
@Component
@RequiredArgsConstructor
class SkillVerifierScope {

    private final CurrentUserProvider currentUserProvider;
    private final DataScopeService dataScopeService;
    private final OrgQueryService orgQueryService;

    /**
     * @throws BusinessException SKILL_VERIFY_SELF nếu là chính mình; SKILL_VERIFY_OUT_OF_SCOPE nếu ngoài phạm vi
     */
    void requireCanVerify(UUID employeeId) {
        if (isSelf(employeeId)) {
            throw new BusinessException(ErrorCode.SKILL_VERIFY_SELF);
        }
        if (!canVerify(employeeId)) {
            throw new BusinessException(ErrorCode.SKILL_VERIFY_OUT_OF_SCOPE);
        }
    }

    boolean canVerify(UUID employeeId) {
        if (isSelf(employeeId)) {
            return false;
        }
        return verifiableEmployees().map(ids -> ids.contains(employeeId)).orElse(true);
    }

    /** {@code Optional.empty()} = mọi nhân viên (trừ chính mình); ngược lại = tập được xác nhận (không gồm mình). */
    Optional<Set<UUID>> verifiableEmployees() {
        Optional<DataScope> scope = dataScopeService.scopeOf(PermissionCodes.SKILL_VERIFY);
        if (scope.filter(DataScope.ALL::equals).isPresent()) {
            return Optional.empty();
        }
        Optional<UUID> self = currentUserProvider.employeeId();
        if (self.isEmpty()) {
            return Optional.of(Set.of()); // chưa gắn hồ sơ: không có cấp dưới, không có văn phòng
        }
        Set<UUID> ids = new HashSet<>(orgQueryService.subordinatesOf(self.get(), false));
        if (scope.filter(DataScope.OFFICE::equals).isPresent()) {
            // Văn phòng: DataScopeService đã tính đúng (cùng office_id)
            dataScopeService.visibleEmployeeIds(PermissionCodes.SKILL_VERIFY).ifPresent(ids::addAll);
        }
        // TEAM = cấp dưới (đã có ở trên); SELF / không có permission = không thêm ai
        ids.remove(self.get());
        return Optional.of(Set.copyOf(ids));
    }

    /** Phạm vi xác nhận rộng nhất của người đang đăng nhập (để frontend quyết định có hiện hàng chờ hay không). */
    VerifierReach reach() {
        Optional<DataScope> scope = dataScopeService.scopeOf(PermissionCodes.SKILL_VERIFY);
        if (scope.filter(DataScope.ALL::equals).isPresent()) {
            return VerifierReach.ALL;
        }
        Set<UUID> ids = verifiableEmployees().orElseThrow();
        if (ids.isEmpty()) {
            return VerifierReach.NONE;
        }
        return scope.filter(DataScope.OFFICE::equals).isPresent() ? VerifierReach.OFFICE : VerifierReach.SUBORDINATES;
    }

    private boolean isSelf(UUID employeeId) {
        return currentUserProvider.employeeId().filter(employeeId::equals).isPresent();
    }
}
