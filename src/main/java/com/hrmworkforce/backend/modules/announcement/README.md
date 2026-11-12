# Module `announcement`: bảng tin nội bộ

HR đăng thông báo chung (đổi chính sách, khám sức khỏe, du lịch công ty), nhân viên đọc ở một chỗ có lưu lại, thay cho email và nhóm chat. Đề xuất: [docs/de-xuat/announcement.md](../../../../../../../../docs/de-xuat/announcement.md). Tính năng **ngoài `docs/04`** (mức "nên có").

> **Trạng thái: xong phần đăng và đọc.** Migration `V20261112_2__create_announcements.sql`. Giao diện: `/announcements` (đọc), `/announcements/manage` (HR).
> **Chưa làm:** thông báo cho người nhận khi có bài mới, chờ module `notification` (1.7, Quang). Event đã phát sẵn, xem mục 5.

## 1. Luồng

```mermaid
flowchart LR
    A[HR tạo bài nháp] --> B[PUBLISHED: người nhận thấy ngay]
    A -->|gỡ| C[REMOVED]
    B -->|gỡ| C
    B -->|sửa chữ, ghim| B
```

- Mọi người **tạo nháp trước, đăng sau** (hai thao tác). Nháp chỉ người quản lý thấy.
- Bài đã đăng **khóa đối tượng nhận**: người đã thấy bài không bị mất bài vì đổi đối tượng. Sửa được tiêu đề, nội dung, loại, ghim.
- **Gỡ** là đổi `status`, không xóa dòng. Bài đã gỡ không còn ai đọc được (kể cả người biết đường dẫn).

## 2. Ai đăng, ai đọc

| | Quyền | Role | Phạm vi |
|---|---|---|---|
| Đọc | `announcement:read` | Mọi role | Bài **đã đăng** thuộc đối tượng nhận của mình |
| Đăng, sửa, ghim, gỡ | `announcement:manage` | HR, HR_COMPANY, ADMIN | HR: chỉ bài của **văn phòng mình**. HR_COMPANY, ADMIN: mọi bài |

Phạm vi quản lý lấy từ `roles.data_scope` qua `DataScopeService.scopeOf` (HR là `OFFICE`, HR_COMPANY và ADMIN là `ALL`), không viết cứng theo tên role.

**Đối tượng nhận** (`audience_type`):

| Loại | Ai thấy | Ai nhắm được |
|---|---|---|
| `COMPANY` | Mọi người | HR_COMPANY, ADMIN |
| `OFFICE` | Người thuộc văn phòng đó | HR (chỉ văn phòng mình, bỏ trống `officeId` thì lấy văn phòng mình), HR_COMPANY, ADMIN |
| `DEPARTMENT` | Người thuộc phòng ban đó, **ở mọi văn phòng** | HR_COMPANY, ADMIN |

HR không nhắm được phòng ban vì phòng ban không thuộc văn phòng nào: bài sẽ tới cả người ở văn phòng khác, ngoài phạm vi của HR.

## 3. Luật

- Bài ngoài đối tượng nhận, nháp và bài đã gỡ trả **404** `ANNOUNCEMENT_NOT_FOUND` (không lộ là có bài). Bài ngoài phạm vi quản lý cũng trả 404.
- Tài khoản không có hồ sơ nhân viên (vd Admin hệ thống) chỉ **đọc** được bài `COMPANY`. Quản lý thì dùng `/manage`.
- Nhắm sai đối tượng: HR nhắm văn phòng khác, phòng ban hoặc cả công ty → `403 ANNOUNCEMENT_AUDIENCE_FORBIDDEN`. Văn phòng / phòng ban không tồn tại, đã ngừng dùng, hoặc không khớp loại → `400 ANNOUNCEMENT_AUDIENCE_INVALID`. Kiểm lại lúc **đăng** (đơn vị có thể ngừng dùng từ lúc lưu nháp).
- Sửa gửi kèm `version`; lệch → `409 ANNOUNCEMENT_VERSION_CONFLICT`. Đổi đối tượng của bài đã đăng → `409 ANNOUNCEMENT_AUDIENCE_LOCKED`. Sai trạng thái (đăng hai lần, sửa bài đã gỡ) → `409 ANNOUNCEMENT_INVALID_STATE`.
- Sửa mà không có gì đổi thì không ghi gì (không audit).
- **Nội dung là Markdown thô**, backend không lọc. Frontend hiển thị bằng `react-markdown` **không bật HTML thô**, chặn thẻ ảnh và liên kết `javascript:` (ảnh ngoài làm lộ IP người đọc).
- Sắp xếp: đọc = ghim trước, mới đăng trước; quản lý = mới sửa trước. Client không chọn được thứ tự. Mỗi trang tối đa 50 bài.
- `q` tìm theo tiêu đề, không phân biệt hoa thường; `%`, `_` trong từ khóa là chữ thường.

## 4. API

| Method | Đường dẫn | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/api/announcements?category=&q=&page=&size=` | `announcement:read` | Bài đã đăng thuộc đối tượng nhận của mình |
| GET | `/api/announcements/{id}` | `announcement:read` | Chi tiết, có nội dung đầy đủ |
| GET | `/api/announcements/manage?status=&q=` | `announcement:manage` | Mọi trạng thái trong phạm vi quản lý |
| GET | `/api/announcements/manage/{id}` | `announcement:manage` | Cả nháp và bài đã gỡ |
| POST | `/api/announcements` | `announcement:manage` | Tạo **nháp** |
| PUT | `/api/announcements/{id}` | `announcement:manage` | Gửi đủ trường + `version` |
| POST | `/api/announcements/{id}/publish` | `announcement:manage` | Nháp → đã đăng, phát event |
| POST | `/api/announcements/{id}/remove` | `announcement:manage` | Nháp hoặc đã đăng → đã gỡ |

Response danh sách có `excerpt` (đoạn đầu đã bỏ ký hiệu Markdown), `audienceName` (tên văn phòng / phòng ban, null khi `COMPANY`) và `publishedByName`, để trang đọc không cần gọi API tổ chức.

| Mã lỗi | HTTP | Khi nào |
|---|---|---|
| `ANNOUNCEMENT_NOT_FOUND` | 404 | Không tồn tại, ngoài đối tượng nhận / phạm vi quản lý, nháp hoặc đã gỡ (khi đọc) |
| `ANNOUNCEMENT_AUDIENCE_INVALID` | 400 | Đơn vị không tồn tại, ngừng dùng, hoặc không khớp loại |
| `ANNOUNCEMENT_AUDIENCE_FORBIDDEN` | 403 | HR nhắm ngoài văn phòng mình |
| `ANNOUNCEMENT_AUDIENCE_LOCKED` | 409 | Đổi đối tượng của bài đã đăng |
| `ANNOUNCEMENT_INVALID_STATE` | 409 | Sai trạng thái |
| `ANNOUNCEMENT_VERSION_CONFLICT` | 409 | Người khác vừa sửa |

## 5. Event và nối thông báo (chưa làm)

`AnnouncementPublishedEvent(announcementId, title, audienceType, officeId, departmentId, publishedBy)` được phát **đúng một lần** khi bài chuyển `DRAFT → PUBLISHED`, đồng bộ trong transaction đăng.

Khi module `notification` (1.7) xong, thêm một listener ở **phía thông báo**, không sửa module này:
- Dùng `@TransactionalEventListener(AFTER_COMMIT)` để không gửi cho một bài mà transaction bị hủy.
- Event đã đủ dữ liệu để chọn người nhận (toàn công ty, một văn phòng, một phòng ban) mà không phải đọc lại bài. Không báo cho chính `publishedBy`.

## 6. Dữ liệu

Bảng `announcements` (ERD ở `docs/07` mục A9). CHECK trong DB: loại bài, trạng thái, đối tượng nhận nhất quán (`COMPANY` không có đơn vị, `OFFICE` chỉ `office_id`, `DEPARTMENT` chỉ `department_id`), độ dài tiêu đề (200) và nội dung (20000).

Audit (target `ANNOUNCEMENT`): `ANNOUNCEMENT_CREATED`, `ANNOUNCEMENT_UPDATED` (meta `changes` là tên các trường đổi, **không ghi nội dung bài**), `ANNOUNCEMENT_PUBLISHED`, `ANNOUNCEMENT_REMOVED`. Không gắn nhân viên nên không có trong tab Lịch sử của hồ sơ.

## 7. Giới hạn đã biết

- **Chưa có thông báo** khi đăng bài (mục 5).
- **Không có ảnh bìa.** Thêm sau được: cột `cover_file_id`, loại file `ANNOUNCEMENT_COVER`, và một endpoint riêng cấp link tải ảnh sau khi kiểm tra người xem thuộc đối tượng nhận (`/api/files/{id}/download-url` chỉ cho chủ file hoặc `file:read-all`).
- **Không hẹn giờ đăng**, không theo dõi ai đã đọc, không bình luận, không gửi email.
- Không giới hạn số bài ghim.
- Không có liên kết tới chính sách: module `policy` là kho cấu hình, không có trang văn bản để trỏ tới.
- Phòng ban không thuộc văn phòng nên không có đối tượng "phòng ban tại văn phòng"; HR văn phòng muốn báo một phòng thì nhắm cả văn phòng.

## 8. Test

`AnnouncementIntegrationTest`: quyền đăng theo phạm vi, kiểm tra đối tượng nhận và độ dài, vòng đời (đăng, gỡ, sửa, khóa đối tượng, xung đột version, event đúng một lần, audit), phạm vi quản lý của HR, ai thấy bài nào, tài khoản không hồ sơ, sắp xếp, tìm kiếm, cỡ trang. Quyền được seed kiểm ở `RolePermissionSeedTest`.
