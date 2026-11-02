package com.hrmworkforce.backend.modules.skill.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.datascope.enums.DataScope;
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
 * Ai được xác nhận / sửa kỹ năng của ai (permission {@code skill:verify}). Độ rộng lấy từ
 * {@link DataScopeService#scopeOf}, nhưng TEAM được hiểu theo <b>sơ đồ tổ chức</b>
 * ({@code OrgQueryService.subordinatesOf(me, false)}: mọi tầng cấp dưới), không theo {@code team_id} như bản giả lập
 * của DataScopeService, để trưởng phòng xác nhận được cho người trong các team của phòng.
 * <ul>
 *   <li>ALL (Admin, HR toàn công ty; role HR khi DataScopeService còn là bản giả lập): mọi nhân viên.</li>
 *   <li>OFFICE (HR văn phòng, phân quyền 1.2): nhân viên cùng văn phòng.</li>
 *   <li>TEAM (Manager): cấp dưới mọi tầng.</li>
 *   <li>SELF: không ai (không tự xác nhận).</li>
 * </ul>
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
        if (currentUserProvider.employeeId().filter(employeeId::equals).isPresent()) {
            throw new BusinessException(ErrorCode.SKILL_VERIFY_SELF);
        }
        if (!canVerify(employeeId)) {
            throw new BusinessException(ErrorCode.SKILL_VERIFY_OUT_OF_SCOPE);
        }
    }

    boolean canVerify(UUID employeeId) {
        if (currentUserProvider.employeeId().filter(employeeId::equals).isPresent()) {
            return false;
        }
        return verifiableEmployees().map(ids -> ids.contains(employeeId)).orElse(true);
    }

    /** {@code Optional.empty()} = mọi nhân viên (trừ chính mình); ngược lại = tập được xác nhận (không gồm mình). */
    Optional<Set<UUID>> verifiableEmployees() {
        Optional<DataScope> scope = dataScopeService.scopeOf(PermissionCodes.SKILL_VERIFY);
        Optional<UUID> self = currentUserProvider.employeeId();
        if (scope.isEmpty()) {
            return Optional.of(Set.of());
        }
        if (scope.get() == DataScope.ALL) {
            return Optional.empty();
        }
        if (self.isEmpty()) {
            return Optional.of(Set.of()); // chưa gắn hồ sơ: không có đội, không có văn phòng
        }
        Set<UUID> ids = switch (scope.get()) {
            case TEAM -> orgQueryService.subordinatesOf(self.get(), false);
            // Văn phòng: DataScopeService đã tính đúng (cùng office_id)
            case OFFICE -> dataScopeService.visibleEmployeeIds(PermissionCodes.SKILL_VERIFY).orElse(Set.of());
            case SELF -> Set.of();
            case ALL -> throw new IllegalStateException("handled above");
        };
        Set<UUID> withoutSelf = new HashSet<>(ids);
        withoutSelf.remove(self.get());
        return Optional.of(Set.copyOf(withoutSelf));
    }
}
