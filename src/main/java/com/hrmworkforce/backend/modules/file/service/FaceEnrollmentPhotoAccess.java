package com.hrmworkforce.backend.modules.file.service;

import com.hrmworkforce.backend.common.security.AuthenticatedUser;

import java.util.UUID;

// Module khuôn mặt xác định ảnh mẫu thuộc nhân viên nào; quyền file:read-all không đủ để xem ảnh sinh trắc.
public interface FaceEnrollmentPhotoAccess {
    boolean canRead(AuthenticatedUser user, UUID photoId);
}
