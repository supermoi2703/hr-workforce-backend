package com.hrmworkforce.backend.modules.face.event;

import java.util.UUID;

// Phát khi đăng ký / gỡ khuôn mặt: bộ nhớ đệm so khớp (FaceGallery) nạp lại sau khi transaction commit.
public record FaceProfileChangedEvent(UUID employeeId) {
}
