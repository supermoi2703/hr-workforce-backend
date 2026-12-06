# Đề xuất: gợi ý phân bổ nhân sự (người và việc)

> Viết cho: Trường, Quang, Cường. Bản nháp 18/11/2026, viết lại sau buổi báo cáo với thầy hướng dẫn và thảo luận trong nhóm.
>
> **Trạng thái (07/12/2026): đã code theo [`goi-y-nhan-su-theo-task.md`](goi-y-nhan-su-theo-task.md)** và README module
> `project`. Chỗ hai file nói khác nhau thì theo hai tài liệu đó. File này giữ làm bối cảnh (góp ý của thầy, hướng AI).
> Ai có câu hỏi về phần này, xem [mục 8](#8-điểm-còn-mở) trước rồi ghi thêm vào đó, đừng hỏi lại từ đầu.
>
> Liên quan: [`dieu-phoi-cong-viec.md`](dieu-phoi-cong-viec.md) (việc, năng lực, gợi ý giao lại),
> README module `project` mục 8 (phân bổ có duyệt 3.4), `docs/06` C5, C8, [`luong-kpi-cong-giao-tiep.md`](luong-kpi-cong-giao-tiep.md).

## 1. Vì sao viết lại

Thầy hỏi: **nhóm muốn giải bài toán nào, đầu vào và đầu ra của mô hình là gì?** Đầu vào, đầu ra quyết định cách train.

Góp ý của thầy:

- **% phân bổ nghe chung chung.** "An 50% cho dự án A" không cho biết An làm việc gì, nặng hay nhẹ.
- **Dùng workload gắn trên từng task.** Task chi tiết hơn thì AI mới có cái để tính. Workload cũng là cách Gantt dùng để xem ai
  quá tải.
- **Một người làm được nhiều dự án đang chạy cùng lúc**, miễn tổng workload không vượt.
- Khoảng tính (ngày, tuần, tháng) do nhóm chọn.

## 2. "Phân bổ" nghĩa là gì

**Phân bổ là hành động sắp xếp người và việc cho người đó.** Nó không gắn với một giai đoạn nào của dự án. Phân bổ một người có
thể là điều chuyển task của họ **trong cùng dự án** (trong A) hoặc **sang dự án khác** (từ A sang B).

## 3. Hai giai đoạn của một dự án

| | GĐ1. Thiết lập dự án | GĐ2. Vận hành |
|---|---|---|
| Có gì | Thông tin dự án, team dự án, **các hạng mục tổng quát** (chưa có mô tả chi tiết) và ước lượng lấy từ các dự án trước | **Task chi tiết** lấy từ hạng mục: PM chọn hạng mục, thêm mô tả, giao người. Thay đổi hằng ngày |
| Ví dụ | Game X: Thiết kế, Implement, Testing, Phân tích thị trường, Game test | Hạng mục "Testing" → X-41 "Test màn đăng nhập trên Android", 6 giờ, hạn 27/11, ưu tiên cao, giao Chi |
| Giống Jira | Epic | Task, Sub-task (ước lượng, giờ đã log, ưu tiên, timeline/Gantt) |
| Đủ để | Biết dự án cần kỹ năng gì, khoảng bao nhiêu giờ, để chọn team | Giao việc cụ thể theo kỹ năng và tình hình hiện tại của từng người |

Hạng mục chưa đủ chi tiết để giao, nhưng đủ thông tin để lúc vận hành PM chọn và giao chi tiết hơn. Cách mô tả và giao việc có
thể khác nhau theo từng dự án.

Code hiện có (`work_items`): `type`, `parent_id` (việc con một cấp), `estimate_minutes`, `remaining_minutes`, `logged_minutes`,
`due_date`, `priority`, `work_item_skills` (chưa có mức). Chưa có: hạng mục tổng quát, ngày bắt đầu dự kiến, mức kỹ năng tối
thiểu, độ khó, Gantt.

## 4. Bốn câu hỏi

Hai giai đoạn, mỗi giai đoạn nhìn từ hai trục, thành bốn câu hỏi.

| | **Trục dự án** (PM nhìn từ dự án hoặc task) | **Trục nhân sự** (PM nhìn từ một người) |
|---|---|---|
| **GĐ1. Thiết lập** | **Câu 1.** Với các hạng mục này, nên chọn ai vào team, ai hợp hạng mục nào? | **Câu 2.** Người X nên vào dự án nào? |
| **GĐ2. Vận hành** | **Câu 3.** Task T (mới tạo, hoặc cần đổi người) nên giao cho ai? | **Câu 4.** Task của X nên điều chuyển thế nào? |

### Câu 1: GĐ1, trục dự án

- **Hỏi:** dự án Game X có 5 hạng mục, mỗi hạng mục có kỹ năng cần. Ai hợp?
- **Input:** các hạng mục (kỹ năng và mức, ước lượng giờ, khoảng thời gian), nhân sự trong phạm vi.
- **Output:** với mỗi hạng mục, danh sách người xếp hạng, bên cạnh là kỹ năng, kinh nghiệm, giờ còn trống và lý do bằng lời.
  PM chọn người vào team và gán hạng mục.
- **Ví dụ:** "Testing (QA ≥3, khoảng 120 giờ) → Chi 0,86: QA mức 4 đã xác nhận, 2 dự án game trước, còn trống 15 giờ/tuần."

### Câu 2: GĐ1, trục nhân sự

- **Hỏi:** người X nên vào dự án nào?
- **Input:** X (kỹ năng, dự án đang làm, workload hiện tại), các dự án đang thiết lập hoặc đang chạy và hạng mục của chúng.
- **Output:** danh sách dự án (và hạng mục) hợp với X, kèm lý do.
- **Hai trường hợp:**
  - X **chưa ở dự án nào** (mới vào, hoặc vừa hết dự án): hợp thì PM cho vào.
  - X **đang làm dự án A**: workload còn trống thì gợi ý hạng mục hoặc task của dự án B.
- PM thoả thuận với X **ngoài hệ thống** (không có chat nội bộ): X đồng ý thì làm, không thì thôi.

### Câu 3: GĐ2, trục dự án

- **Hỏi:** task X-41 vừa tạo (hoặc người làm xin nghỉ) nên giao cho ai?
- **Input:** task (hạng mục gốc, mô tả, kỹ năng, workload, ngày, ưu tiên), nhân sự trong dự án A **và ở dự án khác**.
- **Output:** danh sách người xếp hạng, kèm workload sau khi nhận và lý do.
- Gần với gợi ý giao lại đang có (`AssigneeSuggestionService`), nhưng mở rộng ra người ở dự án khác.

### Câu 4: GĐ2, trục nhân sự

- **Hỏi:** X còn trống thì nên nhận thêm task nào, ở dự án A hay B?
- **Input:** X (kỹ năng, task đang làm, workload theo ngày), task đang mở trên các dự án.
- **Output:** danh sách task xếp hạng, kèm workload sau khi nhận và lý do.
- **Ví dụ** (số minh hoạ): An đang làm A-1 và A-2, tuần 48 có 21/40 giờ.

| Gợi ý | Kỹ năng | Workload tuần sau khi nhận | Kết luận |
|---|---|---|---|
| B-2: Java ≥3, 6 giờ | Khớp | 27/40 | Nhận được |
| D-7: SQL ≥2, 4 giờ | Khớp | 25/40 | Nhận được |
| C-4: React ≥2, 22 giờ | Khớp | **43/40** | Vượt, PM thoả thuận với An (mục 7) |

- Trường hợp X **quá tải** (cần chuyển bớt task đi): **chưa có câu trả lời**, xem mục 7.

### Một mô hình cho cả bốn câu

Cả bốn câu đều chấm điểm một cặp **(người, việc)**. GĐ1 thì việc là hạng mục, GĐ2 thì việc là task chi tiết. Trục dự án giữ việc
cố định rồi xếp người; trục nhân sự giữ người cố định rồi xếp việc.

```mermaid
flowchart LR
    P[Người<br/>kỹ năng và mức, kinh nghiệm,<br/>dự án đang làm, workload, ngày nghỉ] --> M
    W[Việc<br/>hạng mục hoặc task: kỹ năng, mức,<br/>workload, ngày, độ khó, ưu tiên] --> M
    M[Mô hình<br/>chấm điểm cặp người, việc] --> S[Điểm phù hợp / xác suất<br/>kèm các con số đã dùng]
    S --> L[LLM<br/>viết lý do bằng lời]
    S --> UI[Danh sách xếp hạng cho PM]
    L --> UI
```

## 5. Nguyên tắc chung

| # | Nguyên tắc |
|---|---|
| 1 | Một người làm được nhiều dự án đang chạy cùng lúc, miễn workload không vượt |
| 2 | Mỗi lần hỏi, AI chỉ trả lời **một ý**: một danh sách xếp hạng cho đúng câu hỏi đó. Không làm khung trả lời nhiều ý |
| 3 | Đầu ra của mô hình là **điểm phù hợp hoặc xác suất**. PM không hiểu con số trơn, nên có **LLM viết lý do bằng lời** từ các con số đã dùng để chấm |
| 4 | Hệ thống chỉ gợi ý, không tự giao (`docs/00` mục 8). Thoả thuận giữa PM và nhân sự diễn ra ngoài hệ thống |
| 5 | Phân bổ một người là điều chuyển task trong dự án hoặc sang dự án khác |
| 6 | % phân bổ không nhập nữa, mà **tính ra từ workload** và hiện cạnh gợi ý để PM tham khảo (Quang đồng ý) |

## 6. Luồng qua hai giai đoạn

```mermaid
flowchart TD
    subgraph G1[GĐ1. Thiết lập dự án]
        A1[Tạo dự án] --> A2[Lập hạng mục tổng quát<br/>kỹ năng, ước lượng từ dự án trước]
        A2 --> Q1[Câu 1: ai hợp hạng mục nào]
        Q2[Câu 2: người X nên vào dự án nào] --> A3
        Q1 --> A3[PM chọn team, gán hạng mục<br/>thoả thuận ngoài hệ thống]
    end
    subgraph G2[GĐ2. Vận hành]
        B1[Tạo task chi tiết từ hạng mục<br/>mô tả, workload, ngày, ưu tiên] --> Q3[Câu 3: task này giao ai]
        Q4[Câu 4: X nhận thêm task nào] --> B2
        Q3 --> B2[Giao task, trong dự án hoặc sang dự án khác]
        B2 --> B3[Làm, log giờ]
        B3 --> B4[Dữ liệu thực tế<br/>giờ thật, đúng hạn]
    end
    A3 --> B1
    B4 -. ước lượng cho dự án sau .-> A2
    B4 -. dữ liệu train .-> M[Mô hình]
```

### Workload

- Đơn vị **giờ** (người-giờ), chia task nhỏ theo kiểu Jira.
- Đề xuất tính **theo ngày**, xem theo tuần. Lý do: tổng cả tuần có thể ổn nhưng có ngày bị dồn. Ví dụ An cả tuần 27/40, nhưng
  thứ Năm và thứ Sáu là 8,4/8 giờ.
- Năng lực mỗi ngày lấy theo lịch văn phòng trừ ngày nghỉ đã duyệt (đã có trong `CapacityCalculator`).

## 7. Chưa có câu trả lời: khi mọi người đều bận

Có thể tại một thời điểm ai cũng bận, hoặc nhận thêm việc thì vượt workload. Hiện coi đây là chuyện **PM và nhân sự thoả thuận với
nhau**. Muốn hệ thống hỗ trợ phần này thì phải phân tích lại cả cụm nghiệp vụ, vì nó kéo theo:

| Phần | Bị ảnh hưởng thế nào |
|---|---|
| Thiết kế task, dự án | Có được nhận việc vượt workload không, ai đồng ý, ghi lại ở đâu; câu 4 có gợi ý chuyển bớt task không |
| OT | Phần làm vượt giờ là OT: luật bắt buộc trả OT, cần nhân viên đồng ý, có trần giờ. Hiện HR nhập tổng giờ OT theo tháng |
| KPI | Phần nhận thêm việc, xong đúng hạn có được tính vào KPI không. Hiện HR nhập tay hệ số KPI |

Hướng đang nghĩ, **chưa chốt**: tách "vượt workload nhưng vẫn trong giờ làm" (hiệu suất, sang KPI) với "vượt giờ làm" (OT, trả lương
OT theo giờ đã duyệt).

## 8. Điểm còn mở

| # | Câu hỏi | Ghi chú |
|---|---|---|
| 1 | Khi mọi người đều bận hoặc nhận thêm thì vượt workload | Mục 7. Chưa có câu trả lời |
| 2 | Hạng mục tổng quát lưu thế nào: danh mục dùng chung để lấy ước lượng từ dự án trước, hay mỗi dự án tự đặt | Ước lượng "từ dự án trước" cần biết hạng mục nào tương ứng với hạng mục nào |
| 3 | Mô hình chấm điểm học từ dữ liệu gì (nhãn là gì) | Ứng viên: task giao xong đúng hạn, giờ thật so với ước lượng (worklog). Dữ liệu thật chưa đủ, cần dữ liệu mô phỏng |
| 4 | Người mới chưa có lịch sử | Chấm theo kỹ năng tự khai, hiện "độ tin thấp" |
| 5 | Người chưa ở dự án B nhận task của B bằng cách nào | Phải là thành viên B. Hiện vào dự án qua đề xuất phân bổ có duyệt (3.4) |
| 6 | Ai mở được câu 2 và câu 4 (xem workload của người ở dự án khác) | Hiện PM không xem được % của người ở dự án khác (README `project` 8.6) |
| 7 | Gantt | `dieu-phoi-cong-viec.md` ghi "không làm Gantt kéo thả". Có thể làm Gantt chỉ xem kèm biểu đồ workload theo người |
| 8 | Ai làm phần nào | Chưa chia; phần lớn nằm trong module `project` của Quang |

## 9. Ảnh hưởng tới phần đã làm (dự kiến)

| Phần | Thay đổi | Của |
|---|---|---|
| 3.4 Phân bổ có duyệt | Đề xuất chỉ để vào dự án; % thành số tính ra từ workload | Quang |
| Dashboard 3.6 | Utilization tính từ workload thay cho % nhập | Quang |
| Task | Thêm hạng mục tổng quát, ngày bắt đầu dự kiến, mức kỹ năng tối thiểu, độ khó | Module `project` |
| Gợi ý giao lại 3.12 | Thành câu 3, mở rộng ra người ở dự án khác | |
| OT, KPI | Mục 7, chờ phân tích lại | Trường |

## 10. Việc tiếp theo

1. Chốt các điểm ở mục 8, trước hết là mục 7.
2. Kiểm dữ liệu: task, worklog, kỹ năng hiện có đủ để làm hạng mục và train chưa; dữ liệu mẫu thiếu gì.
3. Tìm tài liệu về giao việc theo kỹ năng và cân bằng tải để trích dẫn trong báo cáo.
4. Plan chi tiết, rồi chia việc với Quang.
