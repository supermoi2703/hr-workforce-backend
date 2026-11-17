# Đề xuất: gợi ý phân bổ nhân sự theo workload của task

> Viết cho: Trường, Quang, Cường. Bản nháp 17/11/2026 sau buổi báo cáo với thầy hướng dẫn.
>
> **Trạng thái: đang lập plan, chưa code.** Trường đang làm tiếp phần plan trên nhánh `truongnd/feature/workload-allocation`.
> Ai có câu hỏi về phần này, xem [mục 9](#9-điểm-còn-mở) trước rồi ghi thêm vào đó, đừng hỏi lại từ đầu.
>
> Liên quan: [`dieu-phoi-cong-viec.md`](dieu-phoi-cong-viec.md) (việc, năng lực, gợi ý giao lại),
> README module `project` mục 8 (phân bổ có duyệt 3.4), `docs/06` C5, C8, [`luong-kpi-cong-giao-tiep.md`](luong-kpi-cong-giao-tiep.md).

## 1. Vì sao viết lại

Thầy hỏi: **nhóm muốn giải bài toán nào, đầu vào và đầu ra của mô hình là gì?** Vì đầu vào, đầu ra quyết định cách train.

Ý kiến của thầy:

- **% phân bổ nghe chung chung.** "An 50% cho dự án A" không cho biết An đang làm việc gì, nặng hay nhẹ.
- **Dùng workload gắn trên từng task.** Task chi tiết hơn thì AI mới có cái để tính. Workload cũng là cách biểu đồ Gantt dùng để
  xem ai quá tải.
- **Cho phép một người làm nhiều dự án cùng lúc**, miễn tổng workload không vượt trần.
- Khoảng tính (ngày, tuần, tháng) do nhóm chọn.

Hiện trạng trên `main` (17/11):

| Phần | Có | Thiếu cho bài toán mới |
|---|---|---|
| Phân bổ có duyệt 3.4 | Đề xuất %, trưởng phòng + PM duyệt, trần 100% theo ngày | Không gắn với việc cụ thể |
| Gợi ý giao lại 3.12 | `AssigneeSuggestionService`: xếp người **đã ở trong dự án** theo luật | Không nhìn sang dự án khác; xếp theo thứ tự cứng, không có điểm |
| AI-3 / C8 | Chưa có code, chưa có nhánh | Toàn bộ |
| Task | `estimate_minutes`, `remaining_minutes`, `due_date`, `work_item_skills` | Ngày bắt đầu dự kiến, mức kỹ năng tối thiểu, độ khó, loại task |

## 2. Bài toán đã chọn

**Trục chính là nhân viên:** một người còn trống thời gian thì nên nhận thêm task nào, ở dự án nào.
**Trục phụ là task:** task này cần người, ai hợp. Hai trục dùng **cùng một hàm chấm cặp (người, task)**, chỉ khác cái được giữ cố định.

| | Trục nhân viên (chính) | Trục task (phụ) |
|---|---|---|
| Câu hỏi | An còn trống, nên nhận thêm task nào? | Task B-2 cần người, ai hợp? |
| Giữ cố định | Một người | Một task |
| Xếp hạng | Task đang mở trên mọi dự án | Nhân viên |

Ví dụ (số minh hoạ): An ở dự án A, đang làm A-1 (12 giờ) và A-2 (15 giờ, kéo sang tuần sau). Tuần 48 (23–27/11) An có
21/40 giờ: 12 giờ của A-1 và 9 giờ của A-2 (bảng ở mục 3).

| Gợi ý | Kỹ năng | Tải tuần sau khi thêm | Kết luận |
|---|---|---|---|
| B-2: Java ≥3, 6 giờ, hạn 27/11 | Khớp | 27/40 | Nhận được (nhưng xem tải theo ngày ở mục 3) |
| D-7: SQL ≥2, 4 giờ | Khớp | 25/40 | Nhận được |
| C-4: React ≥2, 22 giờ trong tuần 48 | Khớp | **43/40** | Vượt 3 giờ, cần thoả thuận (mục 6) |

## 3. Khái niệm

| Khái niệm | Nghĩa | Trạng thái |
|---|---|---|
| **Workload** | Công sức cần cho một task, đơn vị **giờ** (người-giờ). Chia task nhỏ theo kiểu Jira | Đã thống nhất |
| **Loại task** | Mẫu lập sẵn: kỹ năng phù hợp kèm mức tối thiểu, giờ ước lượng mặc định, độ khó. PM tạo task thì chọn loại, form điền sẵn, PM sửa được | Đã thống nhất ý; phạm vi danh mục còn mở |
| **Tải theo ngày** | Workload còn lại ÷ số ngày làm việc từ ngày bắt đầu dự kiến tới hạn. Cộng mọi task của một người | Đề xuất |
| **Năng lực** | Giờ làm việc theo lịch văn phòng trừ ngày nghỉ đã duyệt (đã có trong `CapacityCalculator`) | Đã có |
| **% phân bổ** | Không nhập nữa. **Tính ra** = workload ở dự án ÷ năng lực, hiện cạnh gợi ý để PM tham khảo | Đã thống nhất (Quang đồng ý) |
| **Dữ liệu nhìn lại** | Theo loại task: kế hoạch so với thực tế (giờ, đúng hạn, lý do chênh) | Đã thống nhất ý |

Ví dụ loại task "API CRUD": Java ≥2, SQL ≥2, mặc định 8 giờ, độ khó 2/5. Màn nhìn lại của loại này:

| | Kế hoạch | Thực tế (12 task đã xong) |
|---|---|---|
| Giờ trung bình | 8 | 10,5 (+31%) |
| Đúng hạn | | 9/12 |
| Lý do chênh hay gặp | | Yêu cầu đổi giữa chừng (5), chờ người khác (3) |

Lý do chênh chọn từ danh sách khi task xong lệch kế hoạch nhiều (ngưỡng chưa chốt), có ô ghi chú. Chữ tự do không thống kê được.

### Vì sao tính theo ngày, xem theo tuần

| Task | Workload | Khoảng | Giờ/ngày |
|---|---|---|---|
| A-1 | 12 | 23–27/11 | 2,4 |
| A-2 | 15 | 25/11–01/12 (5 ngày làm việc) | 3,0 |
| Gợi ý B-2 | 6 | 26–27/11 | 3,0 |

| Ngày | T2 23 | T3 24 | T4 25 | T5 26 | T6 27 |
|---|---|---|---|---|---|
| Hiện tại | 2,4 | 2,4 | 5,4 | 5,4 | 5,4 |
| Thêm B-2 | 2,4 | 2,4 | 5,4 | **8,4** | **8,4** |
| Năng lực | 8 | 8 | 8 | 8 | 8 |

Cả tuần 27/40, nhìn tổng thì ổn, nhưng thứ Năm và thứ Sáu vượt. Hệ thống gợi ý dời B-2 sang 30/11, hoặc đánh dấu cần thoả thuận.

Workload khác KPI: workload nhìn **trước** (còn rảnh để nhận không), tính theo ngày; KPI nhìn **sau** (làm tốt tới đâu), tính theo
tháng. Nối nhau ở chỗ workload đã xong đúng hạn trong tháng là một tiêu chí KPI (mục 7).

## 4. Luồng tổng thể

```mermaid
flowchart LR
    TT[Loại task<br/>kỹ năng, giờ mặc định, độ khó] --> T[PM tạo task<br/>chọn loại, sửa giờ, ngày bắt đầu, hạn]
    T --> L[Tải theo ngày<br/>của từng người]
    CAP[Năng lực<br/>lịch văn phòng − nghỉ] --> L
    L --> S[Gợi ý<br/>trục nhân viên / trục task]
    M[Mô hình dự đoán<br/>giờ thật, khả năng đúng hạn] --> S
    S --> D{Vượt trần?}
    D -- Không --> G[Giao task<br/>người ngoài dự án: mượn theo task]
    D -- Có --> N[PM thoả thuận với nhân viên] --> OT[Đơn OT dự kiến] --> G
    G --> W[Làm, log giờ]
    W --> R[Dữ liệu nhìn lại<br/>kế hoạch so với thực tế]
    R --> M
    R --> K[KPI cuối tháng]
    W --> OTR[Giờ OT đã duyệt] --> P[Lương]
    K --> P
```

Hệ thống chỉ gợi ý, không tự giao (giữ nguyên nguyên tắc ở `docs/00` mục 8).

## 5. Đầu vào và đầu ra

### 5.1. Phụ thuộc giữa các module

```mermaid
flowchart TD
    subgraph IN[Đầu vào]
        E[employee<br/>cấp bậc, văn phòng, ngày vào làm]
        SK[skill<br/>mức tự khai, mức xác nhận, số năm]
        CAL[calendar<br/>ngày làm việc]
        LV[leave<br/>ngày nghỉ đã duyệt]
        TY[project: loại task<br/>mới]
        TK[project: task<br/>workload, ngày, kỹ năng, độ khó]
        WL[worklog<br/>giờ thật]
        OTQ[OT<br/>giờ OT gần đây, mới]
    end
    subgraph CORE[Gợi ý]
        F[Lọc bằng luật<br/>dự án đóng, nghỉ ngày hạn, trần cứng]
        PR[Mô hình dự đoán<br/>giờ thật, xác suất đúng hạn]
        RK[Chấm điểm, xếp hạng<br/>kèm lý do]
    end
    subgraph OUT[Đầu ra]
        SG[Danh sách gợi ý]
        GT[Gantt chỉ xem + biểu đồ tải]
        PCT[% tính ra cho PM xem]
        RET[Màn nhìn lại theo loại task]
    end
    E --> RK
    SK --> F
    SK --> PR
    CAL --> F
    LV --> F
    TY --> TK
    TK --> F
    TK --> PR
    WL --> PR
    WL --> RET
    OTQ --> RK
    F --> PR --> RK --> SG
    TK --> GT
    PR --> GT
    TK --> PCT
```

### 5.2. Hàm gợi ý

| | Trục nhân viên | Trục task |
|---|---|---|
| **Đầu vào** | Người e: kỹ năng và mức, các task đang làm (workload còn lại, ngày), ngày nghỉ, năng lực. Các task đang mở: dự án, loại, kỹ năng và mức, workload, ngày bắt đầu, hạn, độ khó, ưu tiên | Task t, các nhân viên trong phạm vi |
| **Đầu ra** | Danh sách `(task, điểm, giờ dự đoán, tải sau khi thêm, cờ, lý do)` | Danh sách `(người, điểm, giờ dự đoán, tải sau khi thêm, cờ, lý do)` |
| Ví dụ | `(B-2, 0,82, 6,5 giờ, 27,5/40, OK, "khớp Java 3/3, hạn trước ngày nghỉ")` | `(Chi, 0,77, 9 giờ, 26/40, OK, "người mới, độ tin thấp")` |

Luật cứng nằm **ngoài** mô hình: dự án đã đóng, người nghỉ việc hoặc nghỉ dài hạn, thiếu mức kỹ năng tối thiểu, task bị chặn,
vượt trần cứng.

### 5.3. Phần AI học (đề xuất, chưa chốt: mục 9 câu 1)

```
Input : (người e, task t) — loại task, độ khó, kỹ năng và mức của e, số dự án e đang làm song song,
                            lịch sử của e với loại task này (có thể không có)
Output: giờ thật dự đoán, xác suất xong đúng hạn
Nhãn  : khi task xong — giờ đã log (worklog), xong trước hay sau hạn
```

| Ứng viên cho task loại "API CRUD" (mặc định 8 giờ) | Lịch sử | Không có mô hình | Có mô hình |
|---|---|---|---|
| An | 5 task, trung bình 6 giờ, đúng hạn cả 5 | 8 giờ | 6 giờ, đúng hạn cao |
| Bình | 4 task, trung bình 11 giờ, trễ 2 | 8 giờ | 11 giờ, đúng hạn thấp |
| Chi (mới vào) | Chưa có | 8 giờ | Theo mức kỹ năng và loại task, **độ tin thấp** |

Lý do chọn: đầu vào, đầu ra và nhãn đều có sẵn trong hệ thống; dữ liệu nhìn lại của PM và dữ liệu train là một nguồn. Dữ liệu
thật chưa đủ nên cần bộ sinh dữ liệu mô phỏng; khi bảo vệ nói rõ là kiểm chứng phương pháp trên dữ liệu mô phỏng, và so với
cách không có mô hình (dùng giờ mặc định).

## 6. Vượt trần

Nhóm đề xuất: task làm tổng workload vượt trần thì **không chặn cứng**; PM thảo luận với nhân viên, nhân viên đồng ý thì nhận,
phần dôi ra được ghi nhận. Phải tách hai trường hợp:

| | Vượt workload nhưng **trong giờ làm** | Vượt **giờ làm** |
|---|---|---|
| Ví dụ | 43/40 theo ước lượng, An làm nhanh, vẫn xong trong 40 giờ | An làm thêm 3 giờ tối thứ Năm |
| Bản chất | Hiệu suất | Làm thêm giờ (OT) |
| Ghi nhận bằng | Tiêu chí KPI, sang thưởng vượt KPI | Lương OT theo giờ đã duyệt. Luật bắt buộc trả OT, không thay bằng thưởng KPI; cần nhân viên đồng ý và có trần giờ |

```mermaid
sequenceDiagram
    actor PM as PM dự án C
    actor An
    participant S as Gợi ý
    participant OT as Đơn OT
    participant Pay as Lương, KPI
    PM->>S: Xem gợi ý cho An
    S-->>PM: C-4 vượt 3 giờ tuần 48
    PM->>An: Đề nghị nhận C-4, dôi 3 giờ
    An-->>PM: Đồng ý
    PM->>OT: Đơn OT dự kiến 3 giờ (sếp trực tiếp hoặc PM duyệt)
    An->>OT: Log giờ thật
    OT->>Pay: Giờ OT đã duyệt → lương OT
    Pay->>Pay: C-4 xong đúng hạn → điểm KPI
```

Trần cứng (vượt tối đa bao nhiêu kể cả khi đồng ý, trần giờ OT) là tham số, nhóm chốt. Mô hình không học việc gợi ý quá tải: cờ vượt
trần là luật.

## 7. Ảnh hưởng tới OT, KPI, lương

| | Hiện tại | Đổi thành |
|---|---|---|
| **OT** | HR nhập tổng giờ tháng (`OT_HOURS_NORMAL`, `OT_HOURS_WEEKLY_OFF`, `OT_HOURS_HOLIDAY`) | Đơn OT theo ngày, gắn task hoặc dự án, có bước nhân viên đồng ý và bước duyệt; loại OT suy từ lịch văn phòng. Lương đọc tổng OT đã duyệt; ô nhập tay giữ làm dự phòng. Ngày có OT đã duyệt thì worklog cho log quá 8 giờ |
| **KPI** | HR nhập tay hệ số (`KPI_COEFFICIENT`) | Giữ cổng `KpiQueryService`. Thêm tiêu chí từ task: workload xong đúng hạn, phần nhận thêm ngoài dự án chính. Chiều dữ liệu một chiều: task → KPI, không dùng hệ số KPI để xếp hạng gợi ý (tránh vòng lặp "được giao nhiều thì được giao thêm") |
| **Lương** | | Không đổi công thức; chỉ đổi nguồn giờ OT và hệ số KPI |
| **Gợi ý** | | Dùng giờ OT gần đây làm điểm trừ, để không dồn việc mãi cho cùng một người |

## 8. Ảnh hưởng tới phần đã làm

| Phần | Thay đổi | Của |
|---|---|---|
| 3.4 Phân bổ có duyệt | Đề xuất chỉ để **vào dự án** (ai được làm cho dự án nào, từ ngày nào). Trần 100% chuyển sang trần workload. % thành số tính ra | Quang |
| Dashboard 3.6 | Utilization theo kế hoạch tính từ workload thay cho % nhập | Quang |
| Task | Thêm loại task, ngày bắt đầu dự kiến, mức kỹ năng tối thiểu, độ khó, lý do chênh khi xong | Module `project` |
| Gợi ý giao lại 3.12 | Thay bằng trục task của hàm gợi ý mới | |
| Gantt | `dieu-phoi-cong-viec.md` ghi "không làm Gantt kéo thả". Đề xuất Gantt **chỉ xem** kèm biểu đồ tải theo người, vẽ bằng CSS | |
| OT, KPI | Mục 7 | Trường |

## 9. Điểm còn mở

| # | Câu hỏi | Đề xuất hiện tại |
|---|---|---|
| 1 | Phần AI học có phải là "dự đoán giờ thật + xác suất đúng hạn của từng người trên từng loại task" không | Có (mục 5.3) |
| 2 | Danh mục loại task: cả công ty, theo phòng hay theo dự án | Cả công ty, PM sửa giá trị mặc định khi tạo task |
| 3 | Người mới chưa có lịch sử | Dự đoán theo mức kỹ năng và loại task, hiện "độ tin thấp" |
| 4 | Ai bấm gợi ý trục nhân viên: PM dự án khác, trưởng phòng của người đó, hay chính người đó | Chưa chốt. Lưu ý: hiện PM không xem được % của người ở dự án khác (README `project` 8.6) |
| 5 | Người chưa ở dự án B nhận task B-2 bằng cách nào | "Mượn theo task": đề xuất làm một task trong một khoảng, trưởng phòng hoặc PM dự án gốc duyệt |
| 6 | Trần cứng khi vượt, trần giờ OT | Tham số, nhóm chốt |
| 7 | Ngưỡng lệch để bắt chọn lý do chênh | Chưa chốt |
| 8 | Chấm điểm xếp hạng: các thành phần và trọng số | Chốt cùng bộ kịch bản đánh giá `docs/ai-eval/allocation-scenarios.md` (chưa có) |
| 9 | Ai làm phần nào | Chưa chia; phần lớn nằm trong module `project` của Quang |

## 10. Việc tiếp theo

1. Trường chốt các điểm ở mục 9.
2. Kiểm dữ liệu: task, worklog, kỹ năng hiện có đủ làm loại task và train chưa; dữ liệu mẫu thiếu gì.
3. Tìm tài liệu về dự đoán effort và cân bằng tải để trích dẫn trong báo cáo.
4. Plan chi tiết: bảng loại task, hàm gợi ý, Gantt chỉ xem, đơn OT, nối KPI, bộ sinh dữ liệu mô phỏng.
5. Chia việc với Quang.
