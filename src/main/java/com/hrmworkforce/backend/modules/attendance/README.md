# Module `attendance` + `face` — Chấm công bằng khuôn mặt (bản demo)

Việc 2.2, AI-1, 2.10.2 (`docs/04`); nghiệp vụ `docs/06` B1. Chủ sở hữu: Trường.

> **Trạng thái 28/10: bản demo để đối chiếu nghiệp vụ.** Chưa có: kiểm tra IP văn phòng, token thiết bị kiosk,
> lọc 1:N theo văn phòng của thiết bị, dọn ảnh định kỳ, luật giờ làm (đi muộn / về sớm).

## 1. Hai module

| Module | Làm gì | Service public |
|---|---|---|
| `face` | Gọi face-service, lưu hồ sơ khuôn mặt + ảnh mẫu, so khớp (cosine) | `FaceRecognitionService` (`identify` 1:N, `verify` 1:1) |
| `attendance` | Ghi / đọc lần chấm công; luồng kiosk và chấm công cá nhân | `AttendancePunchService` |

`face` không ghi chấm công; `attendance` không biết embedding. face-service (Python) chỉ tính embedding — xem
`face-service/README.md`.

```
face/
├── client/FaceServiceClient      gọi POST /v1/embeddings (multipart nhị phân), map lỗi 422 → ErrorCode
├── config/FaceProperties         app.ai.face.* (enabled, url, internal-key, timeout)
├── entity/FaceProfile, FaceTemplate   bảng face_profiles, face_templates (embedding real[512] + ảnh mẫu)
├── service/FaceEnrollmentService HR đăng ký 3–5 ảnh, kiểm tra cùng một người, gỡ
├── service/FaceGallery           bộ nhớ đệm embedding mọi hồ sơ ACTIVE (nạp lại sau commit)
├── service/FaceRecognitionService identify / verify → MatchLevel HIGH / MEDIUM / LOW
├── service/FaceThresholds        ngưỡng đọc từ PolicySettings
└── controller/FaceProfileController  /api/face-profiles (face:manage)
attendance/
├── entity/AttendancePunch        bảng attendance_punches (một lần quét = một dòng)
├── service/AttendancePunchService ghi (chặn trùng, lưu ảnh) / đọc theo phạm vi dữ liệu
├── service/FacePunchService      kiosk (1:N, có hỏi xác nhận) và cá nhân (1:1)
├── service/PendingConfirmations  lần quét khớp vừa chờ "Đúng là tôi" (RAM, hết hạn 60 giây)
└── controller/KioskController, AttendancePunchController
```

## 2. Dữ liệu

ERD: `docs/07` mục A4. Migration `V20261028_1__create_face_and_attendance_tables.sql`.

- **Một lần quét = một dòng**, chỉ ghi thêm. Check-in = lần đầu trong ngày, check-out = lần cuối; không có cột vào/ra.
  Giờ làm thêm tính từ các lần chấm này giao với khung phiếu làm thêm (module `overtime`, `punchesOf(employeeId, day)`).
- Lần chấm sau nửa đêm: nếu rơi trước `end_at + overtime.punch_grace_minutes` của một phiếu làm thêm `ACTIVE` / `SETTLED`
  của hôm trước thì `work_date` = hôm trước (SPI `attendance.spi.OvertimeWindowSource`, module overtime cài). Phiếu được
  duyệt sau khi đã chấm thì `moveToDay` dời các lần chấm đó về ngày của phiếu. Ngoài khoảng đó giữ ngày lịch.
- `work_date` theo giờ văn phòng (`OfficeCalendarService.zoneOf`, không có thì `Asia/Ho_Chi_Minh`), `punched_at` là giờ máy chủ.
- Ảnh: chỉ lưu khi có lần chấm mới (khớp cao, hoặc khớp vừa đã xác nhận). Ảnh vuông WebP khoảng 320px quanh mặt
  (face-service cắt), `FilePurpose.CHECKIN_PHOTO`; chủ file là tài khoản của nhân viên trong ảnh.
- Ảnh mẫu lúc đăng ký cũng được lưu (`FilePurpose.FACE_ENROLLMENT`) để người xem và để tính lại embedding khi đổi model.
- Gỡ khuôn mặt: xóa `face_templates` (embedding), giữ `face_profiles` trạng thái `REVOKED`. Ảnh mẫu trên kho chưa xóa
  (làm cùng job dọn dẹp).

## 3. Ngưỡng (PolicySettings, đổi không cần sửa code)

| Khóa | Mặc định | Nghĩa |
|---|---|---|
| `face.match_high` | 0.45 | ≥: khớp cao → chấm luôn |
| `face.match_low` | 0.30 | <: không nhận ra; giữa hai ngưỡng → kiosk hỏi "Đây có phải bạn không?" |
| `face.match_margin` | 0.08 | Kiosk: người đứng đầu phải hơn người thứ hai chừng này, không thì hạ xuống hỏi lại |
| `face.enroll_min_similarity` | 0.40 | Đăng ký: mọi cặp ảnh mẫu phải giống nhau chừng này |
| `attendance.duplicate_punch_window` | PT2M | Cùng người quét lại trong 2 phút → không ghi thêm |

Số liệu đo để chọn ngưỡng: `docs/ai-eval/face/README.md`.

## 4. API

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/api/face-profiles?keyword=` | `face:manage` | Nhân viên + trạng thái khuôn mặt |
| GET | `/api/face-profiles/{employeeId}` | `face:manage` | Hồ sơ + ảnh mẫu |
| POST | `/api/face-profiles/{employeeId}` | `face:manage` | multipart `photos` (3–5), `consent=true`. Ảnh hỏng / lệch: lỗi kèm `photo=<số thứ tự>` trong message |
| DELETE | `/api/face-profiles/{employeeId}` | `face:manage` | Gỡ |
| POST | `/api/kiosk/scans` | `attendance:kiosk` | multipart `image` → `RECORDED` / `DUPLICATE` / `CONFIRM_REQUIRED` / `NOT_RECOGNIZED` |
| POST | `/api/kiosk/scans/{confirmationId}/confirmation` | `attendance:kiosk` | `{accepted}` |
| POST | `/api/attendance-punches/me` | `attendance:punch` | 1:1 với khuôn mặt của chính mình; chỉ khớp cao mới ghi |
| GET | `/api/attendance-punches?from&to&employeeId` | `attendance:read` + phạm vi dữ liệu | Mới nhất trước; tối đa 62 ngày |

Quyền: `attendance:punch`, `attendance:read` cho mọi role; `attendance:kiosk`, `face:manage` cho ADMIN, HR.
Kiosk bản demo chạy bằng tài khoản HR đang đăng nhập; `kiosk_device_id` để sẵn cho token thiết bị.

```mermaid
sequenceDiagram
    autonumber
    participant K as Kiosk (/attendance/kiosk)
    participant BE as FacePunchService
    participant FS as face-service
    participant G as FaceGallery
    participant F as FileService
    participant DB as Postgres
    K->>K: thấy chuyển động rồi đứng yên ~0,7 s → chụp khung vuông
    K->>BE: POST /api/kiosk/scans (ảnh)
    BE->>FS: POST /v1/embeddings
    FS-->>BE: embedding + ảnh vuông WebP
    BE->>G: so cosine với mọi hồ sơ (lấy điểm cao nhất và nhì)
    alt khớp cao
        BE->>DB: khóa theo nhân viên; quét trong 2 phút? → DUPLICATE
        BE->>F: store(CHECKIN_PHOTO)
        BE->>DB: INSERT attendance_punches
        BE-->>K: RECORDED (tên, giờ, độ khớp)
    else khớp vừa
        BE-->>K: CONFIRM_REQUIRED + confirmationId (60 s)
        K->>BE: POST .../confirmation {accepted: true}
        BE->>F: store(CHECKIN_PHOTO)
        BE->>DB: INSERT (user_confirmed = true)
    else khớp thấp
        BE-->>K: NOT_RECOGNIZED (không lưu ảnh, không lộ tên người gần giống)
    end
```

Bảng công đọc `DailyPunches.personalCount` (số lần chấm nguồn `WEB`) để gắn cờ "chấm ngoài văn phòng"
(`docs/policies/attendance.md` mục 7, `modules/timesheet/README.md` mục 2).

## 5. Test

| Test | Nội dung |
|---|---|
| `FaceAttendanceIntegrationTest` | HR đăng ký → kiosk ghi 1 lần chấm → chặn trùng → người lạ không ghi gì → thiếu đồng ý / ảnh lệch → chấm cá nhân 1:1 → phân quyền; cột `real[]` qua Hibernate. face-service giả lập |
| `AttendancePhotoIntegrationTest` | Dọn ảnh trên PostgreSQL và MinIO, giữ giờ chấm và ảnh đăng ký, kiểm quyền lịch sử chấm công và API file |
| `FacePunchServiceTest` | Khớp vừa: hỏi trước, xác nhận mới ghi (một lần); "Không phải tôi"; khớp thấp không lộ tên; cá nhân cần khớp cao |
| `FaceThresholdsTest` | Mức khớp 1:1, hạ mức khi sát người thứ hai, cosine |
| `face-service/tests` | API Python, khóa nội bộ, model thật trên LFW |

## 6. Thử bằng tay

1. `docker compose up -d`, chạy face-service (README của nó), backend có `app.ai.face.enabled=true`, frontend `npm run dev`.
2. Đăng nhập `hr@demo.local` → menu **Đăng ký khuôn mặt** → chọn nhân viên → chụp 3 ảnh → tick đồng ý → Lưu.
3. Menu **Máy chấm công** → Bật → bước vào khung, đứng yên → thấy tên, giờ, độ khớp; quét lại ngay → "Bạn vừa chấm lúc...".
4. Đăng nhập nhân viên đó → **Chấm công** → thấy dòng hôm nay kèm ảnh; nút **Chấm công bằng khuôn mặt** (1:1).
5. Ảnh trên kho: `docker compose exec minio mc ls --recursive local/hrm-files`.

Camera chỉ chạy trên HTTPS hoặc `localhost`. Điện thoại vào qua `http://192.168...` sẽ không mở được camera: dùng
`next dev --experimental-https` hoặc tunnel HTTPS.

## 7. Việc còn lại

Job dọn ảnh chạy lúc 03:15 mỗi đêm theo giờ Việt Nam. Job giữ ảnh lần chấm đầu và cuối của ngày công đã qua, tính
ngày hiện tại theo múi giờ văn phòng. Khóa `attendance.photo_retention_days` áp dụng toàn công ty, mặc định 90 ngày
và nhận giá trị từ 1 đến 365. Khi ảnh quá hạn, job xóa object, đánh dấu file đã xóa và bỏ tham chiếu ảnh trên lần chấm.

Chính nhân viên trong ảnh và HR trong phạm vi dữ liệu được xem ảnh. Quy tắc áp dụng cho cả trường `photoFileId` trong lịch sử chấm công và API file.

- Kiểm tra IP văn phòng (chế độ OFF / AUDIT / ENFORCE), token thiết bị kiosk, lọc 1:N theo văn phòng của thiết bị.
- Phát hiện mặt + chớp mắt trên trình duyệt (MediaPipe) thay cho so sánh khung hình; tối ưu cho mượt.
- `PendingConfirmations`, `FaceGallery` đang ở RAM của một instance: chạy nhiều instance thì chuyển Redis / phát sự kiện.
- Luật giờ làm (đi muộn, về sớm, giờ chuyển check-in/out) khi làm bảng công 2.3.
