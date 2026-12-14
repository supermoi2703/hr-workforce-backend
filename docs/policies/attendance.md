# Quy định chấm công

> Chính sách giả định của công ty cho đồ án (docs/04 mục 4.4, phần của Trường).
> Viết cho nhân viên đọc và để trợ lý hỏi đáp chính sách (AI-2) trích dẫn.
> Hệ thống thực hiện các quy định này ở module `attendance` và `face` (xem `src/main/java/.../modules/attendance/README.md`).
> Con số nào là **tham số** thì ghi kèm tên tham số: HR thay đổi được theo ngày hiệu lực, nên con số thực tế có thể khác giá trị mặc định ghi ở đây.
>
> **Trạng thái: bản nháp 29/10/2026.** Các điểm chưa chốt nằm ở [mục 11](#11-điểm-chờ-chốt-xóa-mục-này-khi-chốt-xong).

## 1. Giờ làm việc

- Mỗi văn phòng có **giờ làm mặc định**. Mặc định công ty: thứ Hai đến thứ Sáu, 8:30–17:30. Tham số `calendar.work_start` (giờ bắt đầu).
- **Nghỉ trưa cố định 12:00–13:00** cho mọi người, mọi văn phòng. Một ngày làm việc là **8 giờ** (chưa tính nghỉ trưa).
- Nhân viên có thể **đăng ký giờ làm riêng** (ví dụ 9:00–18:00), có duyệt. Từ ngày hiệu lực, giờ đã đăng ký thay giờ mặc định của văn phòng. Xem `flexible-hours.md`.
- **Giờ làm áp dụng** cho một ngày = giờ đã đăng ký đang có hiệu lực, nếu không có thì giờ mặc định của văn phòng.
- Ngày lễ, ngày nghỉ bù, ngày làm bù do HR nhập theo thông báo của Nhà nước. Ngày lễ không cần chấm công và vẫn được hưởng lương.
- Công ty **không** có ca đêm và **không** chia nhiều ca trong một ngày.

## 2. Cách chấm công

Công ty chấm công **bằng khuôn mặt**. Có hai cách:

| Cách | Ở đâu | Dùng khi nào |
|---|---|---|
| **Máy chấm công văn phòng** | Thiết bị đặt cố định ở văn phòng | Ngày làm việc tại văn phòng. Đứng trước máy, máy tự nhận ra, không cần đăng nhập |
| **Chấm công cá nhân** | Điện thoại hoặc máy tính của nhân viên, đã đăng nhập | Ngày làm việc ngoài văn phòng có đơn đã duyệt (làm từ xa, đi công tác, làm tại khách hàng). Hệ thống so khuôn mặt với khuôn mặt đã đăng ký **của chính tài khoản đó** |

- Giờ chấm công là **giờ của máy chủ**, không phải giờ trên điện thoại hay máy tính của nhân viên.
- **Lần chấm đầu tiên** trong ngày là giờ vào, **lần chấm cuối cùng** là giờ ra. Chấm thêm ở giữa ngày (ví dụ đi ăn trưa) không ảnh hưởng gì.
- Chấm lại trong vòng **2 phút** sau lần trước thì không ghi thêm. Tham số `attendance.duplicate_punch_window`.
- Máy chấm công mỗi lần chỉ nhận **một người**. Có từ hai khuôn mặt trở lên trong khung hình thì máy không chấm.
- Máy chấm công được ghép với một văn phòng và nhận diện nhân viên thuộc văn phòng đó. HR quản lý việc ghép và thu hồi.
- Tham số `attendance.ip_check_mode` điều khiển kiểm IP của máy chấm công. `AUDIT` là mặc định và đánh dấu lần chấm ngoài
  dải để HR rà soát. `ENFORCE` từ chối lần chấm ngoài dải. `OFF` bỏ qua việc so dải. Văn phòng chưa khai báo dải:
  `AUDIT` chấm bình thường, `ENFORCE` từ chối cho tới khi HR khai dải. Chấm công cá nhân không kiểm IP.

### 2.1. Khi máy nhận diện không chắc chắn

| Kết quả | Máy làm gì |
|---|---|
| Nhận ra chắc chắn | Ghi chấm công, hiện tên và giờ |
| Gần giống, chưa chắc chắn | Hỏi "Đây có phải bạn không? *Tên*". Bấm "Đúng" thì ghi chấm công và đánh dấu **"người dùng xác nhận"**. Bấm "Không phải tôi" thì không ghi |
| Không nhận ra | Báo "Không nhận diện được". Không ghi gì, không lưu ảnh |

- Các lần chấm có dấu "người dùng xác nhận" được HR **rà soát hằng tuần**. Bấm "Đúng" cho người khác là hành vi gian lận chấm công.
- Chấm công cá nhân **chỉ ghi khi nhận ra chắc chắn**, không có bước hỏi lại.

## 3. Đăng ký khuôn mặt

- Đăng ký khuôn mặt là **điều kiện bắt buộc của mọi cách chấm công** ở [mục 2](#2-cách-chấm-công). Chưa đăng ký thì không chấm được.
- HR đăng ký khuôn mặt cho **mọi nhân viên vào ngày nhận việc**, chụp 3–5 ảnh. Nhân viên không tự đăng ký.
- Nhân viên đọc và tự xác nhận bản hiện hành ở trang **Đồng ý dữ liệu khuôn mặt** trước khi HR đăng ký. Hệ thống lưu phiên bản và nguyên văn hai ngôn ngữ đã xác nhận. Thay phiên bản giữ hiệu lực của hồ sơ đang hoạt động.
- Khuôn mặt thay đổi nhiều (để râu, phẫu thuật, đổi kính...) và máy hay không nhận ra thì nhân viên liên hệ HR để **đăng ký lại**.
- Nhân viên có quyền **rút lại sự đồng ý** trên cùng trang. HR nhận thông báo và hoàn tất việc gỡ khuôn mặt để dừng nhận diện chấm công. Công của người đó được xử lý theo [mục 8](#8-không-có-cách-chấm-thay-thế).
- Khi nhân viên **nghỉ việc**, khuôn mặt được gỡ khỏi hệ thống.

## 4. Đi muộn và về sớm

- So với **giờ làm áp dụng** của ngày đó ([mục 1](#1-giờ-làm-việc)), tính đến **giây**.
- **Đi muộn:** lần chấm đầu tiên **sau** giờ bắt đầu, dù chỉ 1 giây. Giờ bắt đầu 9:00 thì phải chấm **trước hoặc đúng** 9:00:00; chấm lúc 9:00:01 là muộn. Số phút muộn làm tròn lên (9:00:01 là muộn 1 phút).
- **Về sớm:** lần chấm cuối cùng **trước** giờ kết thúc, dù chỉ 1 giây. Giờ kết thúc 18:00 thì chấm lúc 17:59:59 là về sớm 1 phút.
- Đến muộn rồi ở lại muộn hơn **không bù** cho đi muộn.
- Nghỉ nửa ngày có duyệt: nửa còn lại so với giờ của buổi đó (buổi sáng kết thúc 12:00, buổi chiều bắt đầu 13:00).
- Đi muộn, về sớm được **ghi lại** trên bảng công (số phút) và **tổng hợp trong báo cáo tháng**. Nhân viên có thể gửi **giải trình** kèm lý do ([mục 5](#5-thiếu-lần-chấm-và-giải-trình)).
- Công ty **không phạt tiền** và **không trừ lương** vì đi muộn, về sớm. Bộ luật Lao động 2019 (Điều 127) cấm phạt tiền, cắt lương thay cho xử lý kỷ luật lao động.
- Biết trước sẽ đến muộn hoặc phải về sớm: phải xin **nghỉ nửa ngày** trước (`leave.md`), được duyệt thì buổi đó không tính muộn / sớm. Không được tự ý đến muộn rồi báo sau.

## 5. Thiếu lần chấm và giải trình

| Tình huống | Bảng công ghi | Nhân viên làm gì |
|---|---|---|
| Có giờ vào, không có giờ ra (quên chấm khi về) | Thiếu giờ ra | Gửi giải trình |
| Không có lần chấm nào, cũng không có đơn | Vắng | Gửi giải trình hoặc đơn nghỉ |
| Máy không nhận ra mặt | Thiếu lần chấm | Gửi giải trình |
| Đi công tác, làm ở khách hàng mà chưa có đơn | Vắng | Gửi giải trình |

- Ngày làm tại văn phòng: giờ vào và giờ ra phải cách nhau ít nhất **một nửa khung giờ phải làm**, không đủ thì tính là thiếu giờ ra. Tham số `attendance.min_span_percent` (mặc định 50).
- **Giải trình** là một yêu cầu có duyệt (`approval.md`): ghi ngày, giờ vào/ra thực tế và lý do. Duyệt xong thì bảng công ngày đó được tính lại theo giờ giải trình.
- Nhân viên gửi giải trình trước khi công của mình được chốt ở văn phòng. Trong lúc kỳ còn mở, quản lý và HR chỉ duyệt giải trình của người chưa chốt. Vẫn có thể từ chối hoặc rút giải trình.
- HR có thể **sửa công** trực tiếp, nhưng bắt buộc ghi lý do. Mọi lần sửa đều được lưu vết.

## 6. Sự cố hệ thống chấm công

Khi **cả văn phòng** không chấm được (mất mạng, mất điện, máy chấm công hỏng, hệ thống nhận diện lỗi):

- HR **ghi nhận sự cố** cho văn phòng đó, kèm khung giờ bị ảnh hưởng và lý do.
- Ngày nào của nhân viên văn phòng đó bị thiếu lần chấm **trong khung giờ sự cố** thì **không bị tính vắng hay thiếu giờ**. Bảng công ghi "sự cố hệ thống".
- Nhân viên không cần gửi giải trình cho sự cố đã được ghi nhận.

Lỗi của **riêng một người** (quên chấm, máy không nhận ra mặt) thì dùng giải trình như [mục 5](#5-thiếu-lần-chấm-và-giải-trình), không dùng sự cố.

## 7. Làm việc từ xa và làm ngoài văn phòng

- Ngày **làm việc từ xa (WFH)** có đơn đã duyệt được tính là ngày làm việc. Điều kiện xin WFH xem `remote-work.md`.
- Ngày WFH **bắt buộc** chấm công cá nhân bằng khuôn mặt cả lần vào và lần ra. Tham số `attendance.remote_requires_punch` (mặc định: bắt buộc). Cách tính công ngày WFH xem `remote-work.md` mục 8.
- Chấm công cá nhân vào ngày **không có** đơn WFH đã duyệt vẫn được ghi, nhưng ngày đó bị gắn cờ **"chấm ngoài văn phòng"** để HR rà soát.

## 8. Không có cách chấm thay thế

Hệ thống **không có** cách chấm công nào không dùng khuôn mặt, kể cả theo từng người.

Nhân viên bị gỡ khuôn mặt (rút đồng ý ở [mục 3](#3-đăng-ký-khuôn-mặt)) hoặc tạm thời không chấm được do chấn thương vùng mặt: HR làm việc trực tiếp với nhân viên và **sửa công** có ghi lý do ([mục 5](#5-thiếu-lần-chấm-và-giải-trình)).

## 9. Sau khi chốt công

- Sau khi hết tháng, nhân viên xem bảng công và bấm **Xác nhận** hoặc **Thắc mắc**. HR chốt từng văn phòng khi đã xử lý hết ngày thiếu giờ ra, phiếu làm thêm chờ và thắc mắc chưa trả lời của người chưa chốt. Chưa phản hồi xác nhận chỉ là cảnh báo.
- Bảng công của người đã chốt được giữ nguyên khi họ chuyển văn phòng. HR chốt bổ sung cho người chưa chốt chuyển đến.
- Khi cần sửa trước khi chốt kỳ, HR toàn công ty trả lại công văn phòng và ghi lý do. HR văn phòng nhận thông báo và có thể chốt lại sau khi xử lý.
- HR toàn công ty chốt kỳ khi tất cả người làm việc trong tháng đã được chốt ở văn phòng. Sai sót phát hiện sau đó được ghi nhận để điều chỉnh ở kỳ lương sau.

## 10. Ảnh chấm công

- Mỗi lần chấm công thành công, hệ thống lưu **ảnh khuôn mặt cắt vuông, khổ nhỏ** để đối soát. Lần không nhận ra thì không lưu ảnh.
- Chính nhân viên trong ảnh và HR trong phạm vi dữ liệu được xem ảnh. Quản lý vẫn xem được giờ chấm công của đội, với trường ảnh để trống.
- Ảnh được lưu trong kho riêng tư, chỉ mở qua đường dẫn có hạn.
- Với mỗi ngày công đã qua, chỉ giữ ảnh của lần chấm đầu và cuối của mỗi nhân viên. Khi số ngày đã qua vượt `attendance.photo_retention_days` (mặc định 90 ngày), job hằng đêm xóa hết ảnh của ngày đó và giữ các lần chấm cùng giờ chấm.

---

## 11. Điểm chờ chốt (xóa mục này khi chốt xong)

| # | Điểm | Đề xuất trong bản nháp | Hiện trạng code |
|---|---|---|---|
| 1 | Số phút cho phép đi muộn / về sớm | **Đã chốt 30/10:** không có thời gian cho phép, muộn từ giây đầu tiên (số phút làm tròn lên); nghỉ trưa cố định 12:00–13:00 | Làm ở nhánh `feature/work-schedule` |
| 2 | WFH có bắt buộc chấm công không | **Đã chốt 06/11:** bắt buộc chấm vào và ra, tham số `attendance.remote_requires_punch` mặc định bật | Chưa có, làm cùng đơn WFH |
| 3 | Ghi nhận sự cố (mục 6) | Có, HR ghi nhận theo văn phòng và khung giờ | Đã làm (trang Sự cố chấm công) |
| 4 | Cách chấm thay thế (mục 8) | **Đã chốt 06/11:** không có. Đăng ký khuôn mặt ngày nhận việc là điều kiện của mọi cách chấm; trường hợp ngoại lệ thì HR sửa công có lý do | Không cần làm. HR sửa công thuộc 2.6, chưa có |
| 5 | Đánh dấu "chấm ngoài văn phòng" (mục 7) | **Đã chốt 06/11:** có, gắn cờ theo ngày | Chưa có, làm cùng đơn WFH |
| 6 | Ai xem ảnh (mục 10) | Bản thân và HR trong phạm vi dữ liệu | Đã làm ở T3c BE cho lịch sử chấm công và API file |
| 7 | Thời hạn lưu ảnh | 90 ngày, chỉ giữ ảnh lần đầu và lần cuối mỗi ngày đã qua | Đã làm ở T3c BE. Tham số toàn công ty `attendance.photo_retention_days`, job chạy mỗi đêm |
| 8 | Giờ chấm công | Lúc máy chủ **nhận ảnh** | Hiện lấy lúc nhận diện xong; khớp vừa thì lấy lúc bấm xác nhận (`AttendancePunchService.record`) |
| 9 | Hạn gửi giải trình | Trước khi chốt công | — |
| 10 | Nội dung đồng ý khuôn mặt (mục 3) | Nhân viên tự xác nhận, lưu nguyên văn theo phiên bản và gửi yêu cầu rút lại qua hệ thống | Đã làm ở T3b BE. Nội dung song ngữ bản 1 chờ Trường duyệt |
| 11 | Thiết bị kiosk và IP văn phòng (mục 2) | Thiết bị có mã ghép một lần, nhận diện theo văn phòng và kiểm dải IP theo chính sách | Đã làm ở T3a BE |
