# Quy định khai báo và xác nhận kỹ năng

> Chính sách giả định của công ty cho đồ án (việc 3.9, phần của Quang).
> **Trạng thái: đề xuất 31/10/2026, chờ nhóm đồng ý.** Thang mức ở mục 2 là luật nghiệp vụ: nhóm sửa ở đây trước,
> code đọc theo file này.
> Viết cho nhân viên đọc và để trợ lý hỏi đáp chính sách (AI-2) trích dẫn. Gợi ý phân bổ (AI-3) dùng mức ở mục 2.
> Hệ thống thực hiện ở module `skill` (xem `src/main/java/.../modules/skill/README.md`).

## 1. Danh mục kỹ năng

- HR quản lý danh mục kỹ năng của công ty (Java, Spring Boot, Tiếng Anh...). Mỗi kỹ năng thuộc một nhóm: ngôn ngữ lập
  trình, framework, cơ sở dữ liệu, cloud / DevOps, kiểm thử, ngoại ngữ, kỹ năng mềm, nghiệp vụ, khác.
- Nhân viên **chỉ chọn kỹ năng có trong danh mục**. Cần kỹ năng chưa có thì nhắn HR để thêm.
- HR không xóa kỹ năng, chỉ **ngừng dùng**: nhân viên không khai mới được nữa, nhưng kỹ năng đã khai vẫn giữ nguyên và
  hiển thị nhãn "ngừng dùng".

## 2. Thang mức độ

Mỗi kỹ năng được đánh giá từ **1 đến 5**, theo **việc làm được**, không theo cảm nhận:

| Mức | Tên | Làm được gì |
|---|---|---|
| 1 | Cơ bản | Đã học hoặc làm thử; cần người hướng dẫn từng bước |
| 2 | Làm được có hỗ trợ | Làm được task thường ngày, thỉnh thoảng cần hỏi |
| 3 | Thành thạo | Tự làm độc lập task thường ngày trong dự án thật |
| 4 | Chuyên sâu | Xử lý được vấn đề khó; review và hướng dẫn người khác |
| 5 | Chuyên gia | Quyết định thiết kế; là người cả phòng tìm đến hỏi |

Mức kỹ năng **không** gắn với cấp bậc (Junior, Senior...) trong hồ sơ: một Senior Java có thể chỉ ở mức 1 với React.

> **Nguồn tham khảo:** thang 5 mức mô tả theo việc làm được là cách làm phổ biến. Bài hướng dẫn khung năng lực của
> MISA AMIS đưa ví dụ 5 cấp độ gần giống bảng trên (mới bắt đầu → làm được khi có hướng dẫn → tự làm độc lập → hướng
> dẫn người khác → chuyên gia). Nền tảng của các thang này là mô hình 5 giai đoạn học một kỹ năng của Dreyfus, từ
> người mới đến chuyên gia.
> - [Khung năng lực là gì? (MISA AMIS)](https://amis.misa.vn/36711/khung-nang-luc/)
> - [Dreyfus & Dreyfus (1980), mô hình 5 giai đoạn](https://www.uio.no/studier/emner/matnat/ifi/IN3220/v22/pensumliste/dreyfus.pdf)

## 3. Nhân viên tự khai

- Mỗi nhân viên tự khai kỹ năng của mình: mức (bắt buộc), số năm kinh nghiệm và ghi chú (không bắt buộc).
- **Ngoại ngữ:** chọn mức theo bảng ở mục 2 như các kỹ năng khác. Có chứng chỉ thì ghi vào ô ghi chú (ví dụ
  "IELTS 6.5", "TOEIC 850", "JLPT N2") để người xác nhận và người tìm người tham khảo.
- Kỹ năng vừa khai ở trạng thái **chờ xác nhận**.
- Nhân viên **đổi mức** của kỹ năng đã được xác nhận thì kỹ năng quay về chờ xác nhận, trừ khi mức mới đúng bằng mức quản
  lý đã chốt. Chỉ sửa số năm hoặc ghi chú thì vẫn giữ xác nhận.
- Nhân viên được xóa kỹ năng của mình; lịch sử thay đổi vẫn được lưu.

## 4. Quản lý xác nhận hoặc sửa

- **Quản lý** xác nhận kỹ năng của **mọi cấp dưới** trong sơ đồ tổ chức: trưởng team cho thành viên team, trưởng phòng
  cho mọi người trong phòng (kể cả thành viên các team). Ai được giao làm trưởng team / trưởng phòng là có quyền này, **không
  phụ thuộc vai trò tài khoản** (một trưởng team có tài khoản Nhân viên vẫn xác nhận được cho team mình).
- Quản lý có thể **xác nhận** đúng mức nhân viên khai, hoặc **chốt mức khác** nếu thấy chưa đúng. Mức tự khai của nhân viên
  vẫn được giữ để đối chiếu.
- **Chốt mức khác thì phải ghi lý do** (ví dụ "Chưa tự làm được phần bảo mật, cần thêm một dự án"). Nhân viên thấy lý do,
  tên người chốt và ngày chốt. Xác nhận đúng mức thì ghi chú không bắt buộc. Không đồng ý thì nhân viên trao đổi trực tiếp
  với quản lý, hoặc khai lại mức (kỹ năng quay về chờ xác nhận).
- Quản lý có thể thêm hộ kỹ năng nhân viên chưa khai; kỹ năng đó coi như đã xác nhận.
- **HR** là người dự phòng (ví dụ khi team chưa có trưởng): HR văn phòng xác nhận hoặc sửa được cho nhân viên cùng văn
  phòng; HR toàn công ty cho mọi nhân viên.
- **Không ai tự xác nhận kỹ năng của chính mình**, kể cả quản lý và HR.
- Xác nhận không đi qua quy trình phê duyệt: quản lý bấm xác nhận là xong.

## 5. Mức được dùng khi tìm người

- Khi tìm người theo kỹ năng hoặc gợi ý phân bổ, hệ thống dùng **mức đã xác nhận** nếu có, nếu chưa thì dùng **mức tự
  khai** và ghi rõ là "chưa xác nhận".
- Người tìm có thể chọn chỉ xem người đã được xác nhận.
- Quản lý, HR và Admin tìm được trên toàn công ty. Nhân viên chỉ xem được kỹ năng của chính mình.
