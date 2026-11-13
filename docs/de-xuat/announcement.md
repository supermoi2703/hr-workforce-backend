# Đề xuất: bảng tin nội bộ (announcement)

> Người viết: Cường · 12/11/2026 · Liên quan: `04` (phân công), `06` (đặc tả), `07` (bảng dùng chung, mục A9), `08` (quyền),
> mục **1.7 Thông báo** của Quang, [README module](../../src/main/java/com/hrmworkforce/backend/modules/announcement/README.md).
>
> - Đây là tính năng **mới, ngoài kế hoạch ban đầu**. Mức ưu tiên: **nên có**, không thuộc nhóm bắt buộc.
> - Người làm: **Cường** (module `announcement`). Phần **thông báo khi có bài mới** làm sau, khi Quang xong module
>   `notification` (1.7).
> - **Đã làm** phần đăng và đọc (backend + frontend). Nhóm đọc và đồng ý thì ghi vào `04` (bảng phân công) và `08` (quyền).
>   Chưa đồng ý thì sửa file này.

## 0. Tóm tắt

| # | Nội dung | Chủ | Trạng thái |
|---|---|---|---|
| 1 | Module `announcement`: HR đăng bài, mọi nhân viên đọc | Cường | **Đã làm** |
| 2 | Đối tượng nhận: toàn công ty, một văn phòng hoặc một phòng ban | Cường | **Đã làm** |
| 3 | Gửi thông báo khi đăng bài (nối vào `notification`) | Cường + Quang | **Làm sau**, chờ 1.7. Event `AnnouncementPublishedEvent` đã phát sẵn |
| 4 | **Loại bài tạo được**: HR toàn công ty và Admin thêm loại, mỗi loại một tên và một màu nhạt chọn từ danh sách cố định (không icon) | Cường | **Đã làm** |
| 5 | **Ảnh bìa** cho mỗi bài (không bắt buộc), tải lên qua module `file`, ký link xem sau khi kiểm tra đối tượng nhận | Cường | **Đã làm** |
| 6 | Không làm: ảnh trong nội dung, hẹn giờ đăng, theo dõi ai đã đọc, bình luận, thích, email, soạn thảo nhiều người, duyệt bài, liên kết bài chính sách | | Ngoài phạm vi (mục 2) |

## 1. Vì sao cần

**Vấn đề.** Thông báo chung (đổi chính sách, khám sức khỏe, du lịch công ty) hiện chỉ có thể gửi qua email hoặc nhóm chat.
Tin trôi mất, người vào sau không xem lại được.

**Ví dụ.**
- Hà (HR Hà Nội) đăng bài "Khám sức khỏe định kỳ tại Hà Nội" nhắm **văn phòng Hà Nội**. Nhân viên Đà Nẵng không thấy bài này.
- Hà muốn đăng bài "Đổi cách tính phép năm từ 01/01" cho **toàn công ty** thì không đăng được: chỉ HR toàn công ty
  (`HR_COMPANY`) và Admin đăng được. Hà nhờ HR toàn công ty đăng, bài ghim lên đầu, người mới vào sau này vẫn đọc lại được.
- Chi (trưởng phòng PTPM) muốn thông báo họp phòng thì không đăng được, vì chỉ HR và Admin có quyền đăng.

**Vì sao hợp với hệ thống này.** Đã có chính sách (`policy_settings`), nghỉ phép, chấm công, phạm vi theo văn phòng. Một bài
"chính sách vừa đổi" gắn rất tự nhiên với các phần đó.

## 2. Phạm vi

| Làm | Không làm (để sau, hoặc không làm) |
|---|---|
| Bài: tiêu đề, nội dung Markdown, loại (tạo được, một tên và một màu nhạt), **ảnh bìa** (không bắt buộc), ghim | **Ảnh trong nội dung** bài (nội dung chỉ là Markdown) |
| Đối tượng nhận: toàn công ty, văn phòng, phòng ban | Nhắm theo từng người hoặc nhóm tùy ý |
| Trạng thái: nháp → đã đăng → đã gỡ | **Hẹn giờ đăng**, quy trình duyệt bài, nhiều người cùng soạn |
| Nhân viên xem danh sách (lọc loại, tìm theo tiêu đề) và chi tiết bài thuộc đối tượng nhận của mình | **Theo dõi ai đã đọc**, báo cáo, xuất file |
| HR tạo, sửa, ghim, đăng, gỡ trong phạm vi của mình | Bình luận, thích, gửi email |
| Audit cho tạo, sửa, đăng, gỡ | **Liên kết bài chính sách**: module `policy` là kho cấu hình, không có trang văn bản để trỏ tới |

## 3. Cách làm

### 3.1. Dữ liệu

Một bảng `announcements` (ERD ở `07` mục A9): tiêu đề, nội dung, loại, trạng thái, ghim, đối tượng nhận (`audience_type`,
`office_id`, `department_id`), ngày đăng, người đăng. CHECK trong DB giữ đối tượng nhận nhất quán và giới hạn độ dài.
Đối tượng nhận **dùng lại văn phòng và phòng ban đã có**, không tạo bảng nhóm mới.

### 3.2. Quyền

| Quyền | Role | Ý nghĩa |
|---|---|---|
| `announcement:read` | Mọi role | Xem bài đã đăng thuộc đối tượng nhận của mình |
| `announcement:manage` | HR, HR_COMPANY, ADMIN | Tạo, sửa, ghim, đăng, gỡ bài. Phạm vi theo `roles.data_scope`: HR chỉ **văn phòng của mình**, HR_COMPANY và Admin mọi bài |

Theo luật chung của dự án: quyền cho HR thì cũng cho HR_COMPANY, và Admin có tất cả.

**Vì sao HR chỉ nhắm văn phòng của mình:** phòng ban **không thuộc văn phòng nào**, một phòng có thể có người ở nhiều văn
phòng. Nếu HR nhắm phòng ban thì bài tới cả người ở văn phòng khác, ngoài phạm vi của HR. HR muốn báo một phòng thì nhắm cả
văn phòng, hoặc nhờ HR toàn công ty.

### 3.3. Luật chính

- Nhân viên chỉ thấy bài **đã đăng** và thuộc đối tượng nhận của mình (toàn công ty, văn phòng mình, phòng ban mình). Bài ngoài
  đối tượng nhận, nháp và bài đã gỡ trả **404**, kể cả khi biết đường dẫn.
- Tài khoản không có hồ sơ nhân viên (Admin hệ thống) chỉ đọc được bài toàn công ty; quản lý bài qua trang quản lý.
- Bài ghim hiện đầu danh sách; còn lại mới nhất trước.
- Bài đã đăng **khóa đối tượng nhận** (người đã thấy bài không bị mất bài); vẫn sửa được tiêu đề, nội dung, loại, ghim.
- Gỡ bài là đổi trạng thái, không xóa cứng. Sửa kèm `version`: hai HR sửa cùng lúc thì người sau nhận 409.
- Nội dung là Markdown thô. Frontend không render HTML thô, **chặn ảnh** (ảnh ngoài làm lộ địa chỉ IP người đọc) và liên kết
  không phải `http(s)` / `mailto`.

### 3.4. Nối thông báo (làm sau)

Module `announcement` **phát một event khi bài được đăng** (`AnnouncementPublishedEvent`: id bài, tiêu đề, đối tượng nhận,
người đăng), đúng một lần, đồng bộ trong transaction. Khi `notification` của Quang xong, thêm một listener bên phía thông báo
để gửi cho đúng nhóm người nhận, dùng `@TransactionalEventListener(AFTER_COMMIT)` để không gửi cho bài mà transaction bị hủy.
Không phải sửa module `announcement` lúc nối.

### 3.5. Loại bài tạo được

Loại là bảng riêng (không cố định trong code) để HR tự thêm "Đào tạo", "Chúc mừng"... Mỗi loại có **một tên** và **một màu nhạt**
chọn từ danh sách cố định (6 màu), không icon, không nhập mã màu tự do (giao diện luôn đồng bộ, đẹp ở chế độ tối).
- Chỉ **HR toàn công ty và Admin** quản lý loại (loại dùng chung cả công ty); HR văn phòng chỉ chọn loại khi đăng bài.
- **Không xóa loại, chỉ ngừng dùng**: bài cũ vẫn giữ loại, nhưng bài mới không chọn được.
- Tên loại tiếng Việt bắt buộc và duy nhất (không phân biệt hoa thường). Mỗi loại có thêm **tên tiếng Anh tùy chọn**: giao diện
  tiếng Anh dùng tên đó, chưa có thì dùng tên tiếng Việt. Không dịch tự động (tên do HR nhập; dịch tự động cần dịch vụ ngoài,
  tốn phí và có thể sai). Tiêu đề và nội dung bài vẫn một ngôn ngữ cho mỗi bài.

### 3.6. Ảnh bìa

Mỗi bài có thể có một ảnh bìa (không bắt buộc, đổi / bỏ được cả khi bài đã đăng). Phần này **sửa module `file` (Cường giữ)**:
thêm mục đích `ANNOUNCEMENT_COVER` và hai hàm `findActive`, `downloadUrls` cho module khác gọi. Chi tiết trong README `announcement` mục 4.2:
1. Trình duyệt nén ảnh (WebP, cạnh dài ≤ 1600px) rồi tải thẳng lên kho qua presigned URL.
2. Backend chỉ nhận ảnh do **chính người đang lưu** tải lên (chặn gắn file riêng tư của người khác vào bài).
3. Kho riêng tư nên backend ký link xem 10 phút **sau khi** kiểm tra người xem thuộc đối tượng nhận; bài ngoài đối tượng nhận trả 404 nên không lộ link ảnh.
4. Kho lỗi thì bài vẫn đọc được, chỉ thiếu ảnh.

## 4. Các câu hỏi đã chốt

| # | Câu hỏi | Quyết định |
|---|---|---|
| 1 | Nội dung chữ thuần hay có định dạng? | **Markdown đơn giản**, hiển thị bằng `react-markdown` (thêm dependency), không HTML thô, chặn ảnh |
| 2 | Ảnh bìa lưu ở đâu? | Kho file riêng tư của module `file`, mục đích `ANNOUNCEMENT_COVER` (mục 3.6) |
| 3 | HR văn phòng có đăng được cho toàn công ty không? | **Không.** Chỉ HR_COMPANY và Admin. HR chỉ nhắm văn phòng mình |
| 4 | Hẹn ngày đăng có cần ngay không? | **Không.** Đăng là hiện ngay; muốn đăng sau thì để nháp |
| 5 | Nhân viên ngoài đối tượng nhận xem được qua đường dẫn trực tiếp không? | **Không**, trả 404 |

## 5. Ảnh hưởng tới người khác

- **Quang (`notification`, 1.7):** về sau cần một nguồn thông báo mới từ bài đăng. Chỉ cần nghe event, không phải đổi
  bảng `notifications`. Menu "Bảng tin" thêm vào nhóm "Tổng quan" (nhóm của Quang) với `owner: "cuongvv"` như mục "Việc cần duyệt".
- **Trường:** không ảnh hưởng.
- **Cả nhóm:** thêm dòng vào `04` (phân công), `06` (nếu coi là tính năng chính thức), `08` (quyền `announcement:read`,
  `announcement:manage`).

## 6. Thứ tự làm

1. Backend `announcement`: migration, entity, API, quyền, audit, test, README module, `docs/07`. **Xong.**
2. Frontend: danh sách bài, chi tiết, trang quản lý cho HR. **Xong.**
3. Sau khi Quang xong 1.7: nối event vào thông báo.
4. Sau khi làm xong phần này thì chuyển sang AI-2.
