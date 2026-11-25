package com.hrmworkforce.backend.modules.attendance.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
class KioskOfficeScope {

    private final DataScopeService scope;
    private final CurrentUserProvider currentUser;
    private final OrgQueryService organization;

    // Rỗng khi người gọi có quyền quản lý kiosk toàn công ty.
    Optional<UUID> officeRestriction() {
        return switch (scope.scopeOf(PermissionCodes.KIOSK_MANAGE).orElseThrow(KioskOfficeScope::forbidden)) {
            case ALL -> Optional.empty();
            case OFFICE -> Optional.of(currentUser.employeeId().flatMap(organization::officeOf)
                    .orElseThrow(KioskOfficeScope::forbidden));
            default -> throw forbidden();
        };
    }

    void require(UUID officeId) {
        officeRestriction().filter(office -> !office.equals(officeId)).ifPresent(office -> {
            throw forbidden();
        });
    }

    void requireActiveOffice(UUID officeId) {
        require(officeId);
        if (!organization.officeExists(officeId)) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        }
    }

    private static BusinessException forbidden() {
        return new BusinessException(ErrorCode.FORBIDDEN);
    }
}
