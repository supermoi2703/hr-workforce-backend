# Quy định nghỉ phép

> Chính sách giả định của công ty cho đồ án (docs/04 mục 4.4, phần của Trường).
> Viết cho nhân viên đọc và để trợ lý hỏi đáp chính sách (AI-2) trích dẫn.
> Con số nào là **tham số** thì ghi kèm tên tham số: HR thay đổi được theo ngày hiệu lực, nên con số thực tế có thể khác giá trị mặc định ghi ở đây.
>
> **Trạng thái: bản nháp 29/10/2026.** Các điểm chưa chốt nằm ở [mục 9](#9-điểm-chờ-chốt-xóa-mục-này-khi-chốt-xong).
> Căn cứ: Bộ luật Lao động 2019, Điều 112–115 (theo nguồn tư vấn pháp luật, chưa đối chiếu Công báo).

## 1. Các loại nghỉ

| Loại nghỉ | Có lương | Trừ quỹ phép năm | Ghi chú |
|---|---|---|---|
| **Phép năm** | Có | Có | Xem [mục 2](#2-quỹ-phép-năm) |
| **Việc riêng có lương** | Có | Không | Kết hôn: 3 ngày. Con kết hôn: 1 ngày. Cha, mẹ (cả bên vợ/chồng), vợ/chồng, con mất: 3 ngày |
| **Nghỉ ốm** | Không (công ty không trả) | Không | Chế độ ốm đau do bảo hiểm xã hội chi trả, nằm ngoài hệ thống. Cần giấy của cơ sở y tế |
| **Nghỉ không lương** | Không | Không | Cần lý do |

Nghỉ lễ, Tết theo lịch văn phòng, không cần xin và không trừ phép.

## 2. Quỹ phép năm

- Nhân viên làm đủ 12 tháng được **12 ngày phép năm**. Tham số `leave.annual_days`.
- Phép được **cộng dồn 1 ngày mỗi tháng** làm việc, cộng vào **ngày đầu tháng**. Người vào làm giữa năm được tính theo
  số tháng làm việc trong năm: tháng vào làm được tính nếu vào làm **từ ngày 15 trở về trước** (làm ít nhất nửa tháng,
  theo Nghị định 145/2020/NĐ-CP Điều 66).
- Chỉ dùng được số phép **đã cộng tới thời điểm gửi đơn**. Ví dụ đầu tháng 3 có 3 ngày thì chưa xin được 5 ngày phép năm.
- Nhân viên **thử việc** cũng được cộng phép theo tháng như nhân viên chính thức.
- Phép năm chưa dùng hết được **chuyển sang năm sau tối đa 5 ngày**, và phải dùng **trước 31/3** năm sau. Quá hạn thì phần chuyển sang hết hiệu lực. Tham số `leave.carry_over_max_days`, `leave.carry_over_expiry`.
- Nhân viên xem được **số ngày phép còn lại** bất cứ lúc nào, và xem được lịch sử cộng, trừ, hoàn của từng lần.

## 3. Xin nghỉ

- Nghỉ **cả ngày** hoặc **nửa ngày** (sáng hoặc chiều). Không có nghỉ theo giờ. Nửa ngày chỉ xin cho **một ngày**
  mỗi đơn; nghỉ một ngày rưỡi thì gửi hai đơn.
- Mỗi đơn phải ghi **lý do**, và dài tối đa 30 ngày lịch. Tham số `leave.max_request_days`.
- Hệ thống **tự trừ** thứ Bảy, Chủ nhật và ngày lễ khỏi số ngày nghỉ.
- Một ngày (hoặc một buổi) chỉ thuộc **một đơn**. Không gửi được đơn trùng ngày với đơn nghỉ hoặc đơn làm từ xa đang chờ duyệt hoặc đã duyệt.
- Nghỉ cả ngày hay **nửa ngày** đều phải có đơn. Không có đơn được duyệt thì đến muộn vẫn tính là đi muộn (`attendance.md` mục 4).
- Phép năm, việc riêng, nghỉ không lương phải gửi đơn **trước ít nhất 2 ngày** so với ngày bắt đầu nghỉ. Ví dụ nghỉ thứ Năm
  thì gửi chậm nhất thứ Ba. Tham số `leave.min_notice_days`.
- Việc gấp (ốm con, việc nhà đột xuất) vẫn **gửi được** đơn muộn hơn hạn trên, kể cả nghỉ ngay trong ngày. Đơn đó được
  đánh dấu **"Gấp"** để quản lý thấy khi duyệt, và quản lý được quyền từ chối. Không gửi đơn cho ngày đã qua (trừ nghỉ ốm).
- **Nghỉ ốm** là ngoại lệ: được gửi đơn sau ngày nghỉ, kèm giấy của cơ sở y tế, nhưng phải gửi **trước khi HR chốt công**
  của tháng đó, và không lùi quá 30 ngày. Tham số `leave.backdate_max_days`.

## 4. Không đủ phép

- Đơn **phép năm** vượt số ngày phép còn lại thì **không gửi được**.
- Nhân viên tách đơn: phần còn phép gửi đơn phép năm, phần thiếu gửi đơn **nghỉ không lương**.

## 5. Duyệt đơn

- Đơn nghỉ đi qua quy trình phê duyệt ở `approval.md`: quản lý trực tiếp duyệt. Đơn **từ 3 ngày trở lên** thêm bước HR văn phòng. Tham số `approval.leave_hr_step_min_days`.
- Trong lúc đơn chờ duyệt, số ngày phép xin nghỉ bị **tạm giữ**: chưa trừ hẳn, nhưng không dùng cho đơn khác được.
- Đơn được duyệt: trừ phép chính thức, và ngày đó trên bảng công chuyển thành "nghỉ có lương" hoặc "nghỉ không lương".
- Đơn bị từ chối hoặc nhân viên rút đơn: số ngày tạm giữ được **trả lại**.

## 6. Hủy đơn đã duyệt

- Đơn đã duyệt mà nhân viên không nghỉ nữa: gửi **yêu cầu hủy**, được duyệt như đơn mới (`approval.md` mục 6).
- Hủy được duyệt: số ngày phép được **hoàn lại**, bảng công được tính lại.
- Nếu tháng đó **đã chốt công**: không sửa bảng công tháng cũ. Phần chênh lệch được xử lý ở **kỳ lương sau**.

## 7. Nghỉ việc

- Khi nghỉ việc, nhân viên chưa nghỉ hết phép năm thì được **thanh toán tiền lương cho những ngày chưa nghỉ** (Bộ luật Lao động 2019, Điều 113). Khoản này đưa vào kỳ lương cuối cùng.

## 8. Chưa áp dụng

- Phép thâm niên (cứ đủ 5 năm làm việc được thêm 1 ngày, Điều 114): hệ thống chưa tự cộng. HR cộng tay, có ghi lý do.
- Nghỉ thai sản và các chế độ bảo hiểm xã hội khác: xử lý ngoài hệ thống.

---

## 9. Điểm chờ chốt (xóa mục này khi chốt xong)

| # | Điểm | Đề xuất trong bản nháp |
|---|---|---|
| 1 | Cấp phép đầu năm hay cộng dồn theo tháng | Cộng dồn theo tháng: không phải xử lý trường hợp nghỉ hết phép rồi nghỉ việc |
| 2 | Không đủ phép: chặn hay tự chuyển sang không lương | Chặn, nhân viên tự tách đơn (minh bạch, dễ làm) |
| 3 | Chuyển phép tồn (5 ngày, hạn 31/3) | Giữ là tham số. Job tự hết hạn có thể làm sau, trước đó HR xử lý tay |
| 4 | Phép thâm niên | Chưa tự động (mục 8) |
| 5 | Thanh toán phép chưa nghỉ khi nghỉ việc (mục 7) | Khoản nhập tay có mã ở kỳ lương cuối |
| 6 | Số ngày việc riêng có lương (Điều 115) | Cần đối chiếu văn bản gốc trước khi chốt |
| 7 | Nghỉ ốm: công ty có trả lương những ngày đầu không | Không trả (đơn giản). Có công ty trả một số ngày, nếu cần thì thêm loại nghỉ riêng |
| 8 | Báo trước bao nhiêu ngày | **Đã chốt 30/10:** ít nhất 2 ngày (tham số, công ty gấp có thể giảm còn 1). Nghỉ ốm được gửi sau: đề xuất, chờ chốt |
| 9 | Gửi muộn hơn hạn báo trước | **Code 02/11:** vẫn gửi được, đơn bị đánh dấu "Gấp", quản lý quyết định. Muốn chặn hẳn thì đổi ở `LeaveRequestService.evaluate` |
