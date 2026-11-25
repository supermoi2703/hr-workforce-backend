package com.hrmworkforce.backend.modules.attendance.service;

import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.modules.attendance.repository.AttendancePunchRepository;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.file.service.CheckinPhotoAccess;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

@Service
@RequiredArgsConstructor
public class AttendancePhotoAccess implements CheckinPhotoAccess {

    private static final Set<String> HR_ROLES = Set.of(RoleCodes.HR, "HR_COMPANY");
    private final AttendancePunchRepository punches;
    private final DataScopeService scope;

    @Override
    public boolean canRead(AuthenticatedUser user, UUID photoId) {
        return punches.employeeOfPhoto(photoId).filter(visibleTo(user)).isPresent();
    }

    Predicate<UUID> visibleTo(AuthenticatedUser user) {
        if (user.roles().stream().noneMatch(HR_ROLES::contains)) {
            return employeeId -> employeeId.equals(user.employeeId());
        }
        Optional<Set<UUID>> visible = scope.visibleEmployeeIds(PermissionCodes.FILE_READ_ALL, HR_ROLES);
        return employeeId -> employeeId.equals(user.employeeId()) || visible.isEmpty() || visible.get().contains(employeeId);
    }
}
