package com.hrmworkforce.backend.modules.face.service;

import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.face.repository.FaceProfileRepository;
import com.hrmworkforce.backend.modules.file.service.FaceEnrollmentPhotoAccess;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.UUID;

/*
 Ảnh mẫu khuôn mặt: chỉ chính chủ và người có face:manage trong phạm vi dữ liệu của mình (cùng cổng với màn hồ sơ
 khuôn mặt). HR văn phòng HN không xem được ảnh mẫu của người ở ĐN dù biết mã file.
 */
@Service
@RequiredArgsConstructor
public class FacePhotoAccess implements FaceEnrollmentPhotoAccess {

    private final FaceProfileRepository profiles;
    private final DataScopeService scope;

    @Override
    public boolean canRead(AuthenticatedUser user, UUID photoId) {
        return profiles.employeeOfTemplatePhoto(photoId)
                .filter(employeeId -> employeeId.equals(user.employeeId())
                        || scope.canAccessEmployee(PermissionCodes.FACE_MANAGE, employeeId))
                .isPresent();
    }
}
