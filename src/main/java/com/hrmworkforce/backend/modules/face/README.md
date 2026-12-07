# Module `face`

Hồ sơ khuôn mặt, ảnh mẫu và so khớp cho chấm công. Tài liệu chung với module chấm công:
[../attendance/README.md](../attendance/README.md).

Đăng ký khuôn mặt thành công thì `FaceEnrollmentService` báo nhân viên bằng thông báo `FACE_ENROLLED`;
`GET /api/face-consents/me` trả thêm `faceEnrolledAt`, `facePhotoCount` của hồ sơ đang hoạt động.
