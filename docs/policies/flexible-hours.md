# Quy định đăng ký giờ làm riêng

> Chính sách giả định của công ty cho đồ án (docs/04 mục 4.4, phần của Trường).
> Viết cho nhân viên đọc và để trợ lý hỏi đáp chính sách (AI-2) trích dẫn.
> Con số nào là **tham số** thì ghi kèm tên tham số: HR thay đổi được theo ngày hiệu lực, nên con số thực tế có thể khác giá trị mặc định ghi ở đây.
>
> **Trạng thái: bản nháp 30/10/2026.** Các điểm chưa chốt nằm ở [mục 8](#8-điểm-chờ-chốt-xóa-mục-này-khi-chốt-xong).
> Liên quan: `attendance.md` (đi muộn, về sớm), `approval.md` (quy trình duyệt), `office.md` (giờ mặc định của văn phòng).

## 1. Giờ làm riêng là gì

Mỗi văn phòng có giờ làm mặc định (ví dụ 8:30–17:30). Nhân viên có nhu cầu riêng (đưa con đi học, tránh giờ kẹt xe...)
có thể **đăng ký giờ làm riêng**, ví dụ 9:00–18:00. Khi được duyệt, từ **ngày hiệu lực**, giờ đăng ký được dùng để tính
đi muộn, về sớm thay cho giờ của văn phòng.

Giờ làm riêng **không** làm giảm số giờ làm: một ngày vẫn là **8 giờ** làm việc, nghỉ trưa vẫn là **12:00–13:00**.

## 2. Chọn giờ

- Nhân viên chỉ chọn **giờ bắt đầu**. Giờ kết thúc = giờ bắt đầu + 9 tiếng (8 giờ làm + 1 giờ nghỉ trưa).
- Giờ bắt đầu được chọn từ **7:30 đến 9:30**, theo bước **30 phút**: 7:30, 8:00, 8:30, 9:00, 9:30.
  Tham số `schedule.start_earliest`, `schedule.start_latest`, `schedule.start_step_minutes`.
- Giờ đăng ký áp dụng cho **mọi ngày làm việc** trong tuần. Không đăng ký riêng từng thứ.

| Giờ bắt đầu | Buổi sáng | Buổi chiều | Giờ kết thúc |
|---|---|---|---|
| 7:30 | 7:30–12:00 | 13:00–16:30 | 16:30 |
| 8:30 (mặc định công ty) | 8:30–12:00 | 13:00–17:30 | 17:30 |
| 9:30 | 9:30–12:00 | 13:00–18:30 | 18:30 |

## 3. Ngày hiệu lực

- Nhân viên **không chọn** ngày hiệu lực. Giờ mới có hiệu lực từ **ngày hôm sau ngày được duyệt**.
  Ví dụ duyệt thứ Ba thì từ thứ Tư làm theo giờ mới. Tham số `schedule.effective_delay_days` (mặc định 1).
- Trong lúc chờ duyệt và cả ngày được duyệt, nhân viên vẫn làm theo giờ cũ.
- Không đăng ký lùi về quá khứ. Bảng công những ngày trước không bị tính lại theo giờ mới.

## 4. Duyệt

- Đơn đăng ký giờ làm đi qua quy trình phê duyệt ở `approval.md`: **quản lý trực tiếp** duyệt. Không có quản lý thì
  chuyển lên theo `approval.md` mục 4.
- Khi có module dự án: **PM** của các dự án nhân viên đang tham gia là **người theo dõi** (được thông báo, không duyệt).
- Mỗi nhân viên chỉ có **một** đơn đăng ký giờ làm đang chờ duyệt tại một thời điểm.
- Bị từ chối hoặc rút đơn thì giờ đang áp dụng không đổi.

## 5. Đổi lại hoặc quay về giờ văn phòng

- Muốn đổi giờ khác, hoặc quay về giờ mặc định của văn phòng: gửi **đơn đăng ký mới**, được duyệt như trên.
- Mỗi nhân viên được đổi giờ tối đa **1 lần mỗi tháng** (tính theo ngày hiệu lực). Tham số `schedule.max_changes_per_month`.
- Khi văn phòng đổi giờ mặc định, người đã có giờ làm riêng **giữ nguyên** giờ của mình.
- Khi nhân viên **chuyển văn phòng**, giờ làm riêng hết hiệu lực từ ngày chuyển và dùng giờ của văn phòng mới.

## 6. Liên quan tới chấm công và nghỉ phép

- Đi muộn, về sớm tính theo giờ làm áp dụng, đến từng giây (`attendance.md` mục 4). Ví dụ giờ đăng ký 9:00–18:00:
  chấm 9:00:00 là đúng giờ, 9:00:01 là muộn 1 phút.
- Không đến được đúng giờ (cả buổi sáng hoặc chiều) thì phải có **đơn xin nghỉ nửa ngày** được duyệt trước
  (`leave.md`). Buổi sáng là từ giờ bắt đầu đến 12:00, buổi chiều là từ 13:00 đến giờ kết thúc. Nửa ngày luôn tính
  là 0,5 ngày phép, dù số giờ của hai buổi khác nhau.
- Lịch sử các lần đăng ký (giờ, ngày hiệu lực, người duyệt) được lưu lại. Bảng công của tháng cũ luôn tính theo giờ có
  hiệu lực **vào chính ngày đó**.

## 7. Ai được xem

- Nhân viên xem giờ làm đang áp dụng và lịch sử đăng ký của mình.
- Quản lý xem giờ làm của người trong đội. PM xem giờ làm của thành viên dự án mình.
- HR xem theo phạm vi của mình.

---

## 8. Điểm chờ chốt (xóa mục này khi chốt xong)

| # | Điểm | Đề xuất trong bản nháp |
|---|---|---|
| 1 | Khoảng giờ bắt đầu được chọn | 7:30–9:30, bước 30 phút |
| 2 | Ai duyệt | Quản lý trực tiếp. PM thêm vào khi có module dự án (3.1) |
| 3 | Số lần đổi | Tối đa 1 lần mỗi tháng |
| 4 | Đăng ký riêng từng thứ trong tuần | Không (giữ đơn giản) |
| 5 | Thực tập sinh, cộng tác viên có được đăng ký không | Được, như nhân viên chính thức |
| 6 | Văn phòng có làm thứ Bảy không | Không. Thứ Bảy làm bù do HR nhập theo từng ngày |
