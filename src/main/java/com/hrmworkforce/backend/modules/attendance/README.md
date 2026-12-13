# Module `attendance` + `face` — Chấm công bằng khuôn mặt (bản demo)

Việc 2.2, AI-1, 2.10.2 (`docs/04`); nghiệp vụ `docs/06` B1. Chủ sở hữu: Trường.

> Kiosk đã dùng token thiết bị, giới hạn nhận diện theo văn phòng và kiểm tra IP theo chính sách.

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
├── config/FaceProperties         app.ai.face.* (enabled, url, fallback-url, internal-key, timeout, fallback-timeout)
├── entity/FaceProfile, FaceTemplate   bảng face_profiles, face_templates (embedding real[512] + ảnh mẫu)
├── service/FaceEnrollmentService HR đăng ký 3–5 ảnh, kiểm tra cùng một người, gỡ
├── service/FaceConsentService     nhân viên tự xác nhận bản hiện hành, gửi yêu cầu rút lại
├── service/FaceGallery           bộ nhớ đệm embedding mọi hồ sơ ACTIVE (nạp lại sau commit)
├── service/FaceRecognitionService identify / verify → MatchLevel HIGH / MEDIUM / LOW
├── service/FaceThresholds        ngưỡng đọc từ PolicySettings
└── controller/FaceProfileController  /api/face-profiles (face:manage)
attendance/
├── entity/AttendancePunch        bảng attendance_punches (một lần quét = một dòng)
├── entity/KioskDevice            thiết bị và trạng thái ghép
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
- Lần chấm từ máy đã ghép lưu `kiosk_device_id`. Với `AUDIT`, lần chấm ngoài dải IP lưu `outside_network=true`.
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
| `attendance.ip_check_mode` | AUDIT | OFF bỏ qua IP. AUDIT ghi lần chấm và cờ ngoài dải. ENFORCE chặn ngoài dải và chặn cả văn phòng chưa khai dải |

Số liệu đo để chọn ngưỡng: `docs/ai-eval/face/README.md`.

## 4. API

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/api/face-profiles?keyword=` | `face:manage` | Nhân viên + trạng thái khuôn mặt |
| GET | `/api/face-profiles/{employeeId}` | `face:manage` | Hồ sơ + ảnh mẫu |
| POST | `/api/face-profiles/{employeeId}` | `face:manage` | multipart `photos` (3–5). Thành công 201. Thiếu đồng ý hiện hành trả `409 CONSENT_REQUIRED`. Ảnh hỏng hoặc lệch báo vị trí `photo=<số thứ tự>` |
| DELETE | `/api/face-profiles/{employeeId}` | `face:manage` | Gỡ hồ sơ và hoàn tất yêu cầu rút nếu có |
| GET | `/api/face-consents/me` | Đăng nhập, có hồ sơ nhân viên | Nội dung song ngữ bản hiện hành và trạng thái đồng ý của mình, kèm `faceEnrolledAt`, `facePhotoCount` (null khi chưa đăng ký hoặc đã gỡ khuôn mặt) |
| POST | `/api/face-consents/me` | Đăng nhập, có hồ sơ nhân viên | `{version}` của bản đã đọc. Hệ thống lưu nội dung theo phiên bản từ máy chủ |
| POST | `/api/face-consents/me/withdrawal-request` | Đăng nhập, có hồ sơ nhân viên | Gửi yêu cầu rút đồng ý và xem trạng thái |
| POST | `/api/kiosk/pair` | Công khai | `{code}` → `{token}` |
| POST | `/api/kiosk/scans` | `X-Kiosk-Token` | multipart `image` → `RECORDED` / `DUPLICATE` / `CONFIRM_REQUIRED` / `NOT_RECOGNIZED` |
| POST | `/api/kiosk/scans/{confirmationId}/confirmation` | `X-Kiosk-Token` | `{accepted}`, dùng phiên ghép đã tạo lần quét |
| GET | `/api/kiosk/offices` | `kiosk:manage` | Văn phòng đang hoạt động trong phạm vi |
| GET / POST | `/api/kiosk/devices` | `kiosk:manage` | GET lọc `officeId` nếu có. POST `{name, officeId}` → `{device, pairingCode, expiresAt}` |
| POST | `/api/kiosk/devices/{id}/pairing-code` | `kiosk:manage` | Cấp mã mới và vô hiệu thông tin ghép cũ |
| POST | `/api/kiosk/devices/{id}/revoke` | `kiosk:manage` | Thu hồi mã và token |
| GET / POST | `/api/kiosk/offices/{officeId}/ip-ranges` | `kiosk:manage` | Liệt kê dải. POST `{cidr, note}` |
| DELETE | `/api/kiosk/offices/{officeId}/ip-ranges/{id}` | `kiosk:manage` | Xóa dải |
| GET | `/api/kiosk/current-network` | `kiosk:manage` | `{ip, cidr}`: IP máy chủ thấy ở người gọi và dải gợi ý (IPv4 /32, IPv6 /64) để khai cho văn phòng |
| POST | `/api/attendance-punches/me` | `attendance:punch` | 1:1 với khuôn mặt của chính mình; chỉ khớp cao mới ghi |
| GET | `/api/attendance-punches?from&to&employeeId` | `attendance:read` + phạm vi dữ liệu | Mới nhất trước; tối đa 62 ngày |

ADMIN và HR_COMPANY quản lý thiết bị toàn công ty. HR quản lý thiết bị và dải IP của văn phòng mình.
Mã ghép dùng một lần, hết hạn sau 10 phút. API ghép giới hạn 10 lần thử mỗi phút theo IP hoặc nhóm IPv6 /64.
Kho dữ liệu lưu bản băm của thông tin ghép. Danh sách thiết bị trả ID, tên, văn phòng và trạng thái.

Chỉ kiosk kiểm IP. Profile `dev` chạy ở chế độ OFF. Văn phòng chưa khai báo dải: `AUDIT` bỏ qua, không gắn cờ; `ENFORCE`
chặn bằng `KIOSK_OFFICE_NETWORK_NOT_CONFIGURED`. Khi `ENFORCE` từ chối lần quét hoặc xác nhận vì ngoài dải, API trả
`403 KIOSK_OUTSIDE_OFFICE_NETWORK`. IP lấy qua `ClientIpResolver` (`common/web`): trên cloud, đọc IP do Vercel gửi khi request có khóa chung.
Xem cấu hình proxy trong `docs/05-ha-tang-va-cloud.md`.

Danh sách hồ sơ giới hạn theo phạm vi `face:manage` và trả `faceConsentStatus` cùng `canEnroll`. Thêm
`withdrawalRequested=true` để xem yêu cầu đang chờ HR. Khi phát sinh yêu cầu mới, HR văn phòng và HR toàn công ty
nhận thông báo `FACE_CONSENT_WITHDRAWAL_REQUESTED` kèm đường dẫn đến danh sách. HR có thể hoàn tất yêu cầu trước khi có ảnh.

Sau khi HR đăng ký hoặc đăng ký lại khuôn mặt thành công, nhân viên nhận thông báo `FACE_ENROLLED` (tham số `photoCount`,
link `/attendance/face-consent`). Mỗi lần đăng ký là một thông báo mới; HR thao tác không nhận, nhân viên chưa có tài khoản
thì không báo và đăng ký vẫn thành công.

```mermaid
sequenceDiagram
    autonumber
    participant K as Kiosk (/kiosk)
    participant BE as FacePunchService
    participant FS as face-service
    participant G as FaceGallery
    participant F as FileService
    participant DB as Postgres
    K->>BE: POST /api/kiosk/scans (ảnh, X-Kiosk-Token)
    BE->>FS: POST /v1/embeddings
    FS-->>BE: embedding + ảnh vuông WebP
    BE->>G: so cosine với hồ sơ của nhân viên tại văn phòng thiết bị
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
| `FaceAttendanceIntegrationTest` | Ghép, thu hồi, phạm vi thiết bị và các chế độ kiểm IP trên PostgreSQL và Redis. HR đăng ký, kiosk ghi và chặn trùng, chấm cá nhân 1:1. face-service giả lập |
| `FacePunchServiceTest` | Xác nhận một lần theo phiên thiết bị. Khớp thấp không lộ tên. Chấm cá nhân cần khớp cao |
| `AttendancePhotoIntegrationTest` | Dọn ảnh trên PostgreSQL và MinIO, giữ giờ chấm và ảnh đăng ký, kiểm quyền lịch sử chấm công và API file |
| `FaceConsentIntegrationTest` | Tự xác nhận, đổi phiên bản, điều kiện đăng ký, đồng ý cũ, thông báo và rút lại trên PostgreSQL |
| `FaceThresholdsTest` | Mức khớp 1:1, hạ mức khi sát người thứ hai, cosine |
| `face-service/tests` | API Python, khóa nội bộ, model thật trên LFW |

## 6. Thử bằng tay

1. `docker compose up -d`, chạy face-service (README của nó), backend có `app.ai.face.enabled=true`, frontend `npm run dev`.
2. Nhân viên đăng nhập, đọc và tự xác nhận ở trang **Đồng ý dữ liệu khuôn mặt**. HR mở **Đăng ký khuôn mặt**,
   chọn nhân viên đã đồng ý và chụp 3 ảnh.
3. Menu **Máy chấm công** → tạo thiết bị ở văn phòng của nhân viên. Mở `/kiosk` ở tab riêng, nhập mã ghép và chớp mắt để quét.
4. Đăng nhập nhân viên đó → **Chấm công** → thấy dòng hôm nay kèm ảnh; nút **Chấm công bằng khuôn mặt** (1:1).
5. Ảnh trên kho: `docker compose exec minio mc ls --recursive local/hrm-files`.

Camera chỉ chạy trên HTTPS hoặc `localhost`. Điện thoại vào qua `http://192.168...` sẽ không mở được camera: dùng
`next dev --experimental-https` hoặc tunnel HTTPS.

## 7. Việc còn lại

Job dọn ảnh chạy lúc 03:15 mỗi đêm theo giờ Việt Nam. Job giữ ảnh lần chấm đầu và cuối của ngày công đã qua, tính
ngày hiện tại theo múi giờ văn phòng. Khóa `attendance.photo_retention_days` áp dụng toàn công ty, mặc định 90 ngày
và nhận giá trị từ 1 đến 365. Khi ảnh quá hạn, job xóa object, đánh dấu file đã xóa và bỏ tham chiếu ảnh trên lần chấm.

Chính nhân viên trong ảnh và HR trong phạm vi dữ liệu được xem ảnh. Quy tắc áp dụng cho cả trường `photoFileId` trong lịch sử chấm công và API file.

- Duyệt nội dung song ngữ bản 1. Sau khi triển khai, nội dung thay đổi được phát hành bằng cách thêm phiên bản mới;
  hồ sơ hiện có tiếp tục chấm công. Lần đăng ký mới hoặc chụp lại ảnh mẫu cần bản hiện hành đã được xác nhận.
- Thử luồng chớp mắt MediaPipe trên thiết bị thật.
- `PendingConfirmations`, `FaceGallery` đang ở RAM của một instance: chạy nhiều instance thì chuyển Redis / phát sự kiện.
- Luật giờ làm (đi muộn, về sớm, giờ chuyển check-in/out) khi làm bảng công 2.3.
