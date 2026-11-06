# Quy định làm việc từ xa (WFH)

> Chính sách giả định của công ty cho đồ án (docs/04 mục 4.4, phần của Trường).
> Viết cho nhân viên đọc và để trợ lý hỏi đáp chính sách (AI-2) trích dẫn.
> Con số nào là **tham số** thì ghi kèm tên tham số: HR thay đổi được theo ngày hiệu lực, nên con số thực tế có thể khác giá trị mặc định ghi ở đây.
>
> **Trạng thái: bản nháp 06/11/2026, đang làm theo bản này.** Các điểm còn có thể đổi nằm ở [mục 11](#11-điểm-chờ-chốt-xóa-mục-này-khi-chốt-xong).
> Liên quan: `attendance.md` (chấm công, giải trình), `leave.md` (nghỉ phép, nghỉ ốm), `approval.md` (quy trình duyệt).

## 1. Nguyên tắc

- Làm việc tại văn phòng là mặc định. WFH là **ngoại lệ** khi nhân viên **không thể đến công ty** vào ngày đó, không phải quyền lợi hằng tuần.
- WFH có hai nhóm: **chủ động** (vì việc của nhân viên, có giới hạn) và **khách quan** (ngoài tầm kiểm soát của nhân viên, không giới hạn số ngày nhưng vẫn phải duyệt).
- Không xin WFH theo lịch cố định, ví dụ thứ Sáu hằng tuần. Mỗi lần xin phải có lý do riêng của lần đó.
- Đủ điều kiện chưa có nghĩa là chắc chắn được duyệt. Quản lý quyết định theo tình hình công việc.
- Ngày WFH không làm thay đổi địa điểm làm việc ghi trong hợp đồng.

## 2. Ai được xin

Chỉ **nhân viên chính thức** được xin WFH.

| Loại nhân viên | Được xin WFH | Tham số |
|---|---|---|
| Chính thức | Có | |
| Thử việc | Không | `remote.allow_probation` (mặc định: không) |
| Thực tập sinh | Không | `remote.allow_intern` (mặc định: không) |
| Cộng tác viên | Không | |

## 3. Lý do được xin

Nhân viên **chọn một lý do** trong danh sách và **ghi chi tiết**. Không có lựa chọn "Khác".

| Lý do | Nhóm |
|---|---|
| Sức khỏe nhẹ, vẫn làm việc được | Chủ động |
| Chăm sóc người nhà | Chủ động |
| Sự cố đi lại của cá nhân | Chủ động |
| Thiên tai, mưa ngập, dịch bệnh | Khách quan |
| Sự cố văn phòng (mất điện, mất mạng, không vào được văn phòng) | Khách quan |
| Yêu cầu công việc | Khách quan |

- Không đủ sức khỏe để làm việc thì xin **nghỉ ốm** (`leave.md`), không xin WFH. Quản lý không được yêu cầu nhân viên WFH thay cho nghỉ ốm.

## 4. Giới hạn

**WFH chủ động:**

- Tối đa **1 ngày mỗi tuần**, tuần tính từ thứ Hai đến Chủ nhật. Tham số `remote.max_personal_days_per_week`.
- Tối đa **2 ngày mỗi tháng**, tháng tính theo lịch. Tham số `remote.max_personal_days_per_month`.
- Nửa ngày tính là 0,5 ngày.
- Số ngày đã dùng gồm đơn **đang chờ** và **đã duyệt**. Đơn bị từ chối, đã rút hoặc đã hủy được trả lại.
- Ngày không dùng hết **không cộng dồn** sang tuần, tháng sau.

**WFH khách quan:** không giới hạn số ngày và không tính vào giới hạn trên. Để tránh lợi dụng:

- Vẫn phải ghi chi tiết, vẫn phải được quản lý duyệt, vẫn phải chấm công.
- Khi duyệt, quản lý thấy số ngày WFH của người đó trong tháng, tách theo hai nhóm.
- Chọn sai nhóm lý do thì quản lý từ chối. Nhân viên gửi lại đơn với đúng lý do.

## 5. Gửi đơn

- Mỗi đơn là **một ngày làm việc**: cả ngày, buổi sáng hoặc buổi chiều. WFH hai ngày thì gửi hai đơn.
- Không gửi cho thứ Bảy, Chủ nhật, ngày lễ, hoặc ngày đã qua.
- Một ngày (hoặc một buổi) chỉ thuộc **một đơn**: không gửi được đơn trùng với đơn nghỉ hoặc đơn WFH đang chờ hay đã duyệt. Đơn nghỉ cũng không được trùng đơn WFH.

| Nhóm | Báo trước | Gửi trong ngày |
|---|---|---|
| Chủ động | Ít nhất **1 ngày**. Tham số `remote.min_notice_days` | Được, đơn đánh dấu **"Gấp"**. Phải gửi **trước giờ bắt đầu của phần WFH**: trước giờ làm áp dụng với cả ngày và buổi sáng, trước 13:00 với buổi chiều |
| Khách quan | Không yêu cầu | Được, đơn đánh dấu **"Gấp"**. Gửi chậm nhất trước giờ kết thúc của ngày đó |

## 6. Duyệt, rút và hủy

- **Quản lý trực tiếp** duyệt theo `approval.md`. Không có bước HR.
- Đơn **chưa duyệt** thì chưa được coi là WFH. Nên chờ duyệt trước khi ở nhà, trừ tình huống khách quan.
- Đơn được duyệt sau ngày WFH vẫn có hiệu lực, bảng công ngày đó được tính lại. Đơn bị từ chối thì ngày đó tính như ngày thường.
- Đơn chưa duyệt: người gửi **rút** được.
- Đơn đã duyệt: muốn hủy thì gửi **yêu cầu hủy**, được duyệt như đơn mới (`approval.md` mục 6). Chỉ hủy được **trước ngày WFH**. Đã qua ngày thì không hủy được.

## 7. Trong ngày WFH

- Làm theo **giờ làm áp dụng** và nghỉ trưa như ngày thường. WFH không đổi giờ làm.
- Giữ liên lạc được trong giờ làm và giữ bảo mật dữ liệu công ty.
- Ngày WFH không tự sinh giờ làm thêm. Làm thêm giờ theo quy định chung.

## 8. Chấm công và tính công

Ngày WFH có đơn đã duyệt **bắt buộc chấm công cá nhân bằng khuôn mặt** trên máy cá nhân, bằng tài khoản của mình, **một lần vào và một lần ra trong ngày**, kể cả khi WFH nửa ngày. Không chấm riêng từng buổi. Giờ vào và ra phải **đúng giờ làm áp dụng** như ngày làm ở văn phòng. Tham số `attendance.remote_requires_punch` (mặc định: bắt buộc). Điều kiện là nhân viên đã đăng ký khuôn mặt (`attendance.md` mục 3).

| Tình huống | Bảng công ghi | Công |
|---|---|---|
| Đủ lần vào và ra | Làm từ xa (`REMOTE`) | 1 |
| Có lần vào, thiếu lần ra | Thiếu giờ ra (như ngày thường) | 0 đến khi giải trình xong |
| Không có lần chấm nào | Vắng (như ngày thường) | 0 đến khi giải trình xong |
| Máy không nhận ra mặt hoặc hệ thống lỗi | Thiếu lần chấm hoặc vắng | 0 đến khi giải trình xong |

- **Đủ lần vào và ra** nghĩa là hai lần chấm cách nhau ít nhất **một nửa khung giờ phải làm**. Tham số `attendance.remote_min_span_percent` (mặc định 50). Không đủ thì tính là thiếu giờ ra.
- Đi muộn, về sớm vẫn được ghi lại như ngày thường và **không trừ lương** (`attendance.md` mục 4).
- WFH nửa ngày, nửa còn lại làm ở văn phòng: chấm vào và ra như thường, ở máy nào cũng được. Đủ lần chấm thì ghi `REMOTE`, 1 công.
- WFH nửa ngày, nửa còn lại nghỉ có đơn: khung giờ phải làm là buổi WFH. Công = 0,5 của buổi WFH + phần có lương của buổi nghỉ.
- Giải trình theo `attendance.md` mục 5.
- Khi tắt `attendance.remote_requires_punch`: ngày WFH có đơn đã duyệt tính `REMOTE`, 1 công, không xét lần chấm.

### Chấm cá nhân khi không có đơn

Chấm công cá nhân vào ngày không có đơn WFH đã duyệt **vẫn được ghi và vẫn tính công như thường**, nhưng ngày đó bị gắn cờ **"chấm ngoài văn phòng"** để HR rà soát. Đơn được duyệt sau đó thì cờ tự mất.

## 9. Ai được xem

- Nhân viên xem đơn của mình và số ngày WFH chủ động đã dùng trong tuần, tháng.
- Quản lý xem đơn cần duyệt và thấy ai WFH trên lịch đội.
- HR xem theo phạm vi của mình, gồm các ngày có cờ "chấm ngoài văn phòng".

## 10. Chưa áp dụng

- Đăng ký WFH hàng loạt cho cả văn phòng khi có thiên tai hoặc sự cố.
- Quy tắc ghi nhật ký công việc 2 lần trong ngày WFH (`docs/06` B1): phụ thuộc worklog.
- Định vị GPS, VPN, kiểm tra IP nhà.
- Chấm bất chợt giữa ngày.

---

## 11. Điểm chờ chốt (xóa mục này khi chốt xong)

| # | Điểm | Đề xuất trong bản nháp |
|---|---|---|
| 1 | Giới hạn WFH chủ động mỗi tháng | 2 ngày (Trường cân nhắc 2 hoặc 3). Là tham số nên đổi không cần sửa code |
| 2 | Thiếu lần chấm | Đang làm 06/11: xử lý như ngày thường, 0 công đến khi giải trình xong. Áp dụng cả `MISSING_OUT` ngày thường |
| 3 | Khoảng cách tối thiểu giữa hai lần chấm | 50% khung giờ phải làm, chỉ áp dụng ngày WFH |
| 4 | Đơn gấp bị từ chối sau khi đã qua ngày | Ngày đó tính như ngày thường. `leave.md` chỉ cho nghỉ ốm gửi đơn sau, nên nhân viên phải giải trình hoặc HR sửa công có lý do |
