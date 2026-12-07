# Module `announcement`: bảng tin nội bộ

HR đăng thông báo chung (đổi chính sách, khám sức khỏe, du lịch công ty), nhân viên đọc ở một chỗ có lưu lại, thay cho email và nhóm chat. Đề xuất: [docs/de-xuat/announcement.md](../../../../../../../../docs/de-xuat/announcement.md). Tính năng **ngoài `docs/04`** (mức "nên có").

> **Trạng thái: xong phần đăng, đọc, loại bài tạo được, ảnh bìa và trang chủ bảng tin kiểu thẻ.** Giao diện: `/announcements` (trang chủ), `/announcements/all` (danh sách đầy đủ), `/announcements/[id]` (chi tiết). Migration `V20261115_1__create_announcements.sql`, `V20261115_2__announcement_categories_and_cover.sql`. Giao diện: `/announcements` (đọc), `/announcements/manage` (HR).
> **Thông báo khi đăng bài:** đã nối ở module `notification`, xem mục 5.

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
| GET | `/api/announcements?categoryId=&q=&page=&size=` | `announcement:read` | Bài đã đăng thuộc đối tượng nhận của mình |
| GET | `/api/announcements/board?perCategory=4&quick=8` | `announcement:read` | Trang chủ bảng tin trong một lần gọi (mục 4.3) |
| GET | `/api/announcements/{id}` | `announcement:read` | Chi tiết, có nội dung đầy đủ |
| GET | `/api/announcements/manage?status=&q=` | `announcement:manage` | Mọi trạng thái trong phạm vi quản lý |
| GET | `/api/announcements/manage/{id}` | `announcement:manage` | Cả nháp và bài đã gỡ |
| POST | `/api/announcements` | `announcement:manage` | Tạo **nháp** |
| PUT | `/api/announcements/{id}` | `announcement:manage` | Gửi đủ trường + `version` |
| POST | `/api/announcements/{id}/publish` | `announcement:manage` | Nháp → đã đăng, phát event |
| POST | `/api/announcements/{id}/remove` | `announcement:manage` | Nháp hoặc đã đăng → đã gỡ |

Response danh sách có `excerpt` (đoạn đầu đã bỏ ký hiệu Markdown), `audienceName` (tên văn phòng / phòng ban, null khi `COMPANY`), `publishedByName`, `category` (`{id, name, color}`) và `coverUrl`, để trang đọc không cần gọi thêm API nào.

**Loại bài** (`/api/announcement-categories`):

| Method | Đường dẫn | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/api/announcement-categories` | `announcement:read` | Loại đang dùng, theo thứ tự hiển thị (bộ lọc, form) |
| GET | `/api/announcement-categories/all` | `announcement:manage` | Cả loại ngừng dùng |
| POST | `/api/announcement-categories` | `announcement:manage`, phạm vi `ALL` | Tạo: tên, màu, thứ tự |
| PUT | `/api/announcement-categories/{id}` | như trên | Sửa kèm `version` |
| POST | `/api/announcement-categories/{id}/deactivate` · `/activate` | như trên | Ngừng dùng / dùng lại |

| Mã lỗi | HTTP | Khi nào |
|---|---|---|
| `ANNOUNCEMENT_NOT_FOUND` | 404 | Không tồn tại, ngoài đối tượng nhận / phạm vi quản lý, nháp hoặc đã gỡ (khi đọc) |
| `ANNOUNCEMENT_AUDIENCE_INVALID` | 400 | Đơn vị không tồn tại, ngừng dùng, hoặc không khớp loại |
| `ANNOUNCEMENT_AUDIENCE_FORBIDDEN` | 403 | HR nhắm ngoài văn phòng mình |
| `ANNOUNCEMENT_AUDIENCE_LOCKED` | 409 | Đổi đối tượng của bài đã đăng |
| `ANNOUNCEMENT_INVALID_STATE` | 409 | Sai trạng thái |
| `ANNOUNCEMENT_VERSION_CONFLICT` | 409 | Người khác vừa sửa (bài hoặc loại) |
| `ANNOUNCEMENT_CATEGORY_INVALID` | 400 | Loại không tồn tại hoặc đã ngừng dùng (khi tạo bài, hoặc đổi sang loại đó) |
| `ANNOUNCEMENT_COVER_INVALID` | 400 | Ảnh bìa không phải file `ANNOUNCEMENT_COVER` đã tải xong của chính người đang lưu |
| `ANNOUNCEMENT_CATEGORY_FORBIDDEN` | 403 | HR văn phòng, nhân viên tạo / sửa / ngừng loại |
| `ANNOUNCEMENT_CATEGORY_NAME_EXISTS` | 409 | Trùng tên tiếng Việt (không phân biệt hoa thường) |
| `ANNOUNCEMENT_CATEGORY_NAME_EN_EXISTS` | 409 | Trùng tên tiếng Anh (không phân biệt hoa thường) |
| `ANNOUNCEMENT_CATEGORY_NOT_FOUND` | 404 | Không có loại này |

### 4.1. Loại bài

Loại là bảng `announcement_categories` (không còn cố định trong code) để HR tự thêm "Đào tạo", "Chúc mừng"... mà không phải sửa code. Mỗi loại có **một tên** và **một màu nhạt** chọn từ danh sách cố định `CategoryColor` (`SLATE`, `BLUE`, `GREEN`, `AMBER`, `ROSE`, `VIOLET`): không cho nhập mã màu tự do để giao diện luôn đồng bộ và không lỗi ở chế độ tối. Không có icon; thêm cột mới về sau được mà không phá cấu trúc.

- **Ai quản lý:** HR toàn công ty (`HR_COMPANY`) và Admin (phạm vi `ALL` của `announcement:manage`), vì loại dùng chung cả công ty. HR văn phòng chỉ **chọn** loại khi đăng bài.
- **Không xóa loại, chỉ ngừng dùng.** Loại ngừng dùng không chọn được cho bài mới và không đổi sang được; bài đang mang loại đó vẫn hiện đúng và vẫn sửa được (miễn không đổi loại).
- **Tên theo ngôn ngữ giao diện:** tên tiếng Việt (`name`) bắt buộc và duy nhất; **tên tiếng Anh** (`nameEn`) không bắt buộc, duy nhất khi có (không phân biệt hoa thường, mã lỗi riêng `ANNOUNCEMENT_CATEGORY_NAME_EN_EXISTS`). Rỗng hoặc toàn khoảng trắng coi như không có. API loại và API bài (kể cả `board`) đều trả cả hai tên; frontend chọn theo ngôn ngữ đang dùng (tiếng Anh dùng `nameEn`, chưa có thì lùi về `name`). Không dịch tự động vì tên do HR nhập.
- Bốn loại có sẵn từ migration (id cố định `…c001` đến `…c004`): Chính sách (xanh dương), Sự kiện (xanh lá), Sức khỏe (vàng cam), Khác (xám).

### 4.2. Ảnh bìa

Ảnh bìa không bắt buộc; đổi hoặc bỏ được cả khi bài đã đăng (không phải đối tượng nhận nên không khóa).

- **Tải lên:** trình duyệt dùng luồng presigned URL có sẵn của module `file` với mục đích `ANNOUNCEMENT_COVER` (jpeg / png / webp, tối đa 5 MB), rồi gửi `coverFileId` khi lưu bài. Frontend nén ảnh trước khi tải (WebP, cạnh dài ≤ 1600px).
- **Kiểm tra khi lưu** (`AnnouncementService.requireOwnCover`): file phải đã tải xong, đúng mục đích **và do chính người đang lưu tải lên**. Gửi lại đúng ảnh cũ của bài thì không kiểm tra lại, nên HR khác sửa bài không làm mất ảnh. Chặn việc gắn file riêng tư của người khác (giấy khám bệnh...) vào bài để lấy link xem.
- **Xem ảnh:** kho là bucket riêng tư và `/api/files/{id}/download-url` chỉ cho chủ file hoặc `file:read-all`, nên nhân viên thường không tải được ảnh do HR upload. Vì vậy backend ký sẵn link 10 phút (`coverUrl`) **sau khi** đã kiểm tra người xem được xem bài (`FileService.downloadUrls`, ký một lần cho cả trang). Bài ngoài đối tượng nhận trả 404 nên không bao giờ ký link ảnh của nó.
- **Kho lỗi hoặc chưa cấu hình:** `coverUrl` là `null`, bài vẫn đọc được (chỉ thiếu ảnh). Frontend làm mới dữ liệu sau 8 phút để link không hết hạn.
- Trong **nội dung** bài vẫn không có ảnh: Markdown chặn thẻ ảnh (ảnh ngoài làm lộ IP người đọc).

### 4.3. Trang chủ bảng tin (`/board`)

Một API cho trang chủ kiểu thẻ, để frontend không phải gọi từng loại: `{ quickNews: [...], sections: [{ category, total, items }] }`.
- **`quickNews`**: bài đã đăng người xem được xem, ghim trước rồi mới nhất, **mọi loại** (kể cả loại đã ngừng dùng). Tối đa `quick` bài.
- **`sections`**: mỗi loại **đang dùng** có bài người xem được xem một khối, theo thứ tự hiển thị của loại; loại không có bài thì bỏ. `items` tối đa `perCategory` bài (ghim trước, mới nhất trước), `total` là tổng số bài của loại để hiện "Xem tất cả (N)". Bài của loại đã ngừng dùng chỉ nằm ở `quickNews` và danh sách đầy đủ.
- `perCategory` tối đa **8**, `quick` tối đa **20**; nhỏ hơn 1 thì lấy 1. Vượt giới hạn thì cắt, **không báo lỗi**.
- Cùng luật đối tượng nhận như danh sách: người ngoài đối tượng nhận, nháp và bài đã gỡ không xuất hiện, kể cả trong `total`.
- Số truy vấn bài = 1 + số loại đang dùng (nhỏ). Tra tên văn phòng, phòng ban, người đăng và ký link ảnh bìa **gom một lần** cho mọi bài của phản hồi.
- Trang chi tiết dùng lại chính phản hồi này cho cột "Tin mới nhất" và "Cùng loại" nên không có API riêng cho hai khối đó.
- Frontend gọi với `perCategory=5`: mỗi khối loại ở trang chủ tự trượt qua tối đa 5 bài, **sau mỗi 10 giây**. Người dùng đổi tin bằng cách **kéo chuột / vuốt**, bấm chấm tròn hoặc phím ← →. Tự chuyển tạm dừng khi rê chuột, đang kéo, có focus bằng bàn phím, thẻ trình duyệt bị ẩn; sau khi người dùng tự điều khiển thì **đếm lại 10 giây**; không chạy khi bật "giảm chuyển động". Mặc định của API vẫn là 4.

## 5. Event và nối thông báo

`AnnouncementPublishedEvent(announcementId, title, audienceType, officeId, departmentId, publishedBy)` được phát **đúng một lần** khi bài chuyển `DRAFT → PUBLISHED`, đồng bộ trong transaction đăng.

**Đã nối** ở module `notification` (`AnnouncementNotificationListener`, AFTER_COMMIT), module này không đổi: người xem được bài (toàn công ty / cùng văn phòng / cùng phòng ban) nhận `ANNOUNCEMENT_PUBLISHED`, trừ người đăng. Chi tiết: README `notification` mục 2.

**Trợ lý hỏi đáp** (module `ai`) đọc nội dung bài qua `AnnouncementService.searchableForCurrentUser(since, limit)`: chỉ bài người đang đăng nhập được xem, cùng luật với danh sách bài. Đổi luật quyền xem thì sửa ở `visibleTo()`, trợ lý tự theo. Chi tiết: README `ai` mục 2.1.

## 6. Dữ liệu

Bảng `announcements` và `announcement_categories` (ERD ở `docs/07` mục A9). CHECK trong DB: màu của loại, trạng thái, đối tượng nhận nhất quán (`COMPANY` không có đơn vị, `OFFICE` chỉ `office_id`, `DEPARTMENT` chỉ `department_id`), độ dài tiêu đề (200) và nội dung (20000).

Audit (target `ANNOUNCEMENT`): `ANNOUNCEMENT_CREATED`, `ANNOUNCEMENT_UPDATED` (meta `changes` là tên các trường đổi, **không ghi nội dung bài**), `ANNOUNCEMENT_PUBLISHED`, `ANNOUNCEMENT_REMOVED`; loại bài (target `ANNOUNCEMENT_CATEGORY`): `ANNOUNCEMENT_CATEGORY_CREATED`, `ANNOUNCEMENT_CATEGORY_UPDATED` (meta `changes`, gồm cả `active`). Không gắn nhân viên nên không có trong tab Lịch sử của hồ sơ.

## 7. Giới hạn đã biết

- **Ảnh bỏ dở:** ảnh tải lên rồi không lưu bài, hoặc bị thay bằng ảnh khác, vẫn nằm trên kho. Cùng việc "job dọn file mồ côi" còn treo ở module `file` (README `file` mục 6).
- **Không cắt / xoay ảnh**, không có thư viện chọn lại ảnh cũ, không có ảnh trong nội dung bài.
- **Không hẹn giờ đăng**, không theo dõi ai đã đọc, không bình luận, không gửi email.
- Không giới hạn số bài ghim.
- Không có liên kết tới chính sách: module `policy` là kho cấu hình, không có trang văn bản để trỏ tới.
- Phòng ban không thuộc văn phòng nên không có đối tượng "phòng ban tại văn phòng"; HR văn phòng muốn báo một phòng thì nhắm cả văn phòng.

## 8. Test

`AnnouncementBoardIntegrationTest` (khối theo thứ tự loại, loại trống bị bỏ, cắt `perCategory` và `total` đủ, ghim lên đầu, chỉ thấy bài thuộc đối tượng nhận, loại ngừng dùng chỉ ở tin nhanh, giới hạn bị cắt), `AnnouncementCategoryIntegrationTest` (bốn loại có sẵn, ai quản lý, tên duy nhất, màu, `version`, ngừng / dùng lại, audit), `AnnouncementCoverUrlTest` (kho giả lập: chỉ ký link ảnh của bài người xem được xem), `FileServiceTest` (`findActive`, `downloadUrls`).

`AnnouncementIntegrationTest`: loại ngừng dùng, ảnh bìa của chính mình / của người khác, giữ ảnh khi người khác sửa, kho tắt vẫn đọc được bài; quyền đăng theo phạm vi, kiểm tra đối tượng nhận và độ dài, vòng đời (đăng, gỡ, sửa, khóa đối tượng, xung đột version, event đúng một lần, audit), phạm vi quản lý của HR, ai thấy bài nào, tài khoản không hồ sơ, sắp xếp, tìm kiếm, cỡ trang. Quyền được seed kiểm ở `RolePermissionSeedTest`.
