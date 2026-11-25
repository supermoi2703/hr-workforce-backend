package com.hrmworkforce.backend.modules.file.service;

import com.hrmworkforce.backend.common.security.AuthenticatedUser;

import java.util.UUID;

// Module chấm công xác định nhân viên trong ảnh kể cả khi lúc chấm họ chưa có tài khoản.
public interface CheckinPhotoAccess {
    boolean canRead(AuthenticatedUser user, UUID photoId);
}
