# Đề xuất: gợi ý nhân sự theo task (task → người)

> Viết cho: Trường, Quang, Cường. Soạn 18/11/2026, **chốt 22/11/2026** (Quang làm chính phần workload).
>
> **Trạng thái: đã chốt, đang làm.** Các quyết định ở mục 9. Code làm theo thứ tự mục 8, mỗi bước một PR. Đổi luật hay
> con số nào thì sửa file này trong PR đó.
>
> File này **bổ sung** cho đề xuất gốc `docs/de-xuat/phan-bo-theo-workload.md` của Trường (đã ở
> `main`). Hai file nói khác nhau ở vài chỗ: **code làm theo file này** và README module `project`. Khái niệm
> workload, nhóm công việc (loại task), AI học giữ như đề
> xuất gốc. File này chỉ thêm ba phần: **hướng bài toán**, **luật tính tải cụ thể** và **trả lời mục 9** của đề xuất gốc.
>
> Liên quan: README module `project` mục 7, 8 (đặc biệt 8.6), [`dieu-phoi-cong-viec.md`](dieu-phoi-cong-viec.md).

## 1. Tóm tắt

- **Hướng chính là task → người.** PM hỏi "task A ở dự án B nên giao cho ai?". Hệ thống trả danh sách người có kỹ năng phù
  hợp, mà tải trong khoảng thời gian của task không vượt ngưỡng, kèm lý do. Hệ thống chỉ gợi ý, PM quyết định.
- **Hướng người → task** (trục chính trong đề xuất gốc) **không bỏ, chỉ để sau M5.** Hai hướng dùng chung một hàm chấm cặp
  (người, task), chỉ khác cái được giữ cố định.
- **PM nhập tổng giờ** của task. Hệ thống rải số giờ còn lại theo ngày, rồi xem theo tuần.
- **Vượt ngưỡng không chặn cứng**: chia ba vùng xanh, vàng, đỏ.
- **Trước M5 (29/11), đủ 6 bước** (mục 8):
  - dữ liệu task, lõi tính tải, bỏ ô %;
  - lõi gợi ý theo luật;
  - Gantt chỉ xem và lịch tải theo người;
  - ô prompt (LLM gọi lõi), nếu kịp.
- **Sau M5:** AI học (dự đoán giờ thật từ worklog).

## 2. Vì sao chọn task → người

| Tiêu chí | Task → người | Người → task |
|---|---|---|
| Khớp cách làm việc | PM luôn bắt đầu từ việc cần làm | Chỉ dùng khi có người dưới tải |
| Hệ thống hiện có | Nâng cấp gợi ý giao lại 3.12 (`AssigneeSuggestionService`) | Làm mới hoàn toàn |
| Ai quyết | PM của task tự giao | Người hỏi không có quyền giao task của dự án khác |
| Lộ dữ liệu | PM thấy tải của người ở dự án khác (mục 5.3) | Lộ danh sách task của mọi dự án |
| Hỏi bằng prompt | Tự nhiên: "gợi ý người Java cho task này" | Gượng |

**Hành trình một task (ví dụ):**
1. PM dự án CRM tạo task "API chấm công", chọn nhóm "API CRUD". Form điền sẵn 8 giờ, Java ≥2, SQL ≥2. PM sửa thành
   40 giờ, đặt 06/04 → 17/04.
2. PM bấm "Gợi ý người", hoặc gõ "gợi ý người Java cho task này, ưu tiên văn phòng Hà Nội".
3. Kết quả:
   - An: xanh, tuần cao nhất 14/40;
   - Bình: vàng, 46/40, cần thoả thuận;
   - Chi: xanh, chưa ở dự án.
4. PM giao cho An. Nếu chọn Chi:
   - tạo đề xuất "vào dự án" (3.4) cho 06/04–17/04;
   - trưởng phòng của Chi + PM duyệt;
   - giao task.

   Hiện code chỉ cho giao task cho thành viên dự án (`TaskService.validateAssignee`), nên bước "vào dự án" là bắt buộc.
5. An log giờ hằng ngày. Phần còn lại tự giảm (`TaskQueryService.applyLogged`), nên tải các ngày sau giảm theo.

## 3. Workload, năng lực, tải

| Từ | Nghĩa | Ví dụ |
|---|---|---|
| **Workload** (ước lượng) | Tổng giờ dự kiến của task, PM nhập (`estimate_minutes` đã có) | 40 giờ |
| **Worklog** | Giờ đã làm thật (`worklogs`) | Thứ Hai 3 giờ |
| **Còn lại** | Ước lượng − đã log, tự giảm khi log | Còn 10 giờ |
| **Năng lực** | Giờ làm task được trong một ngày (mục 3.2) | 8; nghỉ nửa ngày còn 4 |
| **Tải** | Tổng giờ các task rơi vào ngày hoặc tuần đó | Tuần 48: 14 giờ |
| **%** | Chỉ để hiển thị = tải ÷ năng lực, không nhập | 35% |

### 3.1. Nhập tổng giờ, tính theo ngày, xem theo tuần

- **PM nhập tổng giờ**, giống Jira (Original estimate / Remaining / Log work) và Azure DevOps. MS Project cũng nhập *Work*
  (tổng giờ) và *Duration*, rồi tự tính ra % (*Units*). Đây là lý do % trở thành số tính ra.
- **Tính theo ngày:** phần còn lại ÷ số ngày người đó đi làm, từ max(hôm nay, ngày bắt đầu) tới hạn. Rải đều giống kiểu
  mặc định "Flat" của MS Project.
- **Xem theo mức phóng to:** Gantt thu nhỏ (tháng, quý) thì hiện tuần, phóng to thì hiện ngày.
- **Mỗi task một người.** Task cần hai người thì chia hai task.

Ví dụ: task 40 giờ, 06/04 → 17/04 (10 ngày làm việc) → 4 giờ/ngày → 20 giờ/tuần. Tới 13/04 đã log 30 giờ, còn 10 giờ cho
5 ngày → 2 giờ/ngày.

### 3.2. Năng lực theo ngày

```
Năng lực(người, ngày) = giờ cho task mỗi ngày  ×  phần ngày đi làm         +  phần cộng thêm
                        (tham số, mặc định 8)     (1; nghỉ nửa ngày 0,5;       (bây giờ = 0;
                                                   nghỉ cả ngày, lễ: 0)         sau = giờ OT đã duyệt)
```

- Phần lịch văn phòng và nghỉ phép đã có trong `CapacityCalculator.personDays`.
- **Giờ cho task mỗi ngày** là tham số. Đội thực tế thường chỉ tính 6–7 giờ/ngày cho task vì còn họp, việc vặt.
- **Phần cộng thêm** là chỗ cắm đơn OT sau này: đơn OT được duyệt thì năng lực ngày đó tăng.
- Task chỉ được rải trên **những ngày người đó đi làm**.
- Đơn nghỉ **đang chờ duyệt** không trừ năng lực, chỉ gắn cờ.

### 3.3. Ba vùng

Màu quyết định **theo tuần**, vì người làm tự xếp việc trong tuần. Lấy tuần cao nhất trong khoảng của task.

| Vùng | Điều kiện | Hệ thống làm gì |
|---|---|---|
| 🟢 Xanh | Tuần cao nhất ≤ 100% | Gợi ý bình thường |
| 🟡 Vàng | 100% → 125% | Vẫn gợi ý, xếp sau, cờ "cần thoả thuận" (làm nhanh hơn hoặc OT) |
| 🔴 Đỏ | > 125%, **hoặc** giờ vượt trong một tháng > 40, **hoặc** có ngày > 1,5 × năng lực ngày (12 giờ) | Không gợi ý; nêu trong phần "đã loại vì…" |

Hai mốc đỏ thêm dựa trên Bộ luật Lao động 2019, Điều 107 (**cần kiểm lại**). Điều này quy định giờ OT:
- không quá 50% giờ làm bình thường trong ngày, tức tối đa 12 giờ/ngày tính cả OT;
- không quá 40 giờ/tháng;
- không quá 200 giờ/năm (một số ngành 300).

Vùng vàng 125% ≈ 10 giờ OT/tuần, kéo dài 4 tuần là chạm 40 giờ/tháng. Mọi mốc đều là tham số chính sách, thay
`project.allocation_max_percent`.

## 4. Ví dụ: một người làm song song hai dự án

Ngưỡng minh hoạ 20 giờ/tuần. An đang giữ hai task ở HRM, PM cần người cho task 1 ở CRM.

| Task | Thời gian | Workload/tuần |
|---|---|---|
| HRM – task 1 | 01/03 → 03/04 | 8 |
| HRM – task 2 | 01/02 → 03/05 | 6 |
| **CRM – task 1 (cần giao)** | **04/04 → 04/06** | **8** |

```
            02      03      04      05      06
HRM-1 (8)           ████████|
HRM-2 (6)   ████████████████████████|
CRM-1 (8)                   |███████████████████|
                            04/04   03/05       04/06

Trong khoảng của CRM-1:
  04/04 → 03/05 : HRM-2 + CRM-1 = 6 + 8 = 14 ≤ 20
  04/05 → 04/06 : CRM-1         = 8          ≤ 20
  → Tuần cao nhất 14/20 → xanh
```

> Lý do: An có Java mức 3. Một việc ở dự án HRM kết thúc 03/04, trước khi task bắt đầu. 04/04–03/05 làm song song một việc
> khác ở HRM, tải cao nhất 14/20. Từ 04/05 chỉ còn task này (8/20).

Nếu HRM-1 kéo tới 03/06 thì đoạn 04/04–03/05 là 8 + 6 + 8 = **22/20** (110%): vùng vàng.

**Điểm rút ra:** không chỉ hỏi "task cũ xong chưa". Phải xét từng tuần (và ngày) trong suốt khoảng của task mới, lấy chỗ
cao nhất, vì task có thể chỉ trùng một phần.

## 5. Hàm gợi ý (lõi theo luật)

```
Bước 1  LỌC          Bỏ: thiếu hẳn kỹ năng yêu cầu, nghỉ việc, nghỉ dài hạn. Dưới mức tối thiểu vẫn hiện, xếp sau
Bước 2  LẤY TASK     Task đang mở (TODO, IN_PROGRESS, IN_REVIEW) của từng ứng viên, ở dự án đang chạy
Bước 3  RẢI GIỜ      Phần còn lại rải đều lên những ngày người đó đi làm trong khoảng của task
Bước 4  SO NGƯỠNG    Cộng task mới → so năng lực từng ngày, tuần, tháng → vùng (mục 3.3)
Bước 5  XẾP HẠNG     Vùng (xanh trước) → mức kỹ năng (đã xác nhận trước tự khai) → tuần cao nhất thấp hơn
                     → không nghỉ trong khoảng task
        LÝ DO        Kỹ năng khớp, việc nào kết thúc khi nào, tuần cao nhất, các cờ
```

### 5.1. Ba chỗ trong cách tính tải hiện tại cần sửa

| Vấn đề | Hiện trạng | Đề xuất |
|---|---|---|
| **Task cha – con bị cộng hai lần** | `TaskRepository.openAssignedTo` cộng cả task cha lẫn việc con: story 40 giờ chia 4 việc con 10 giờ thành 80 giờ | Task đã có việc con thì chỉ tính các việc con. Task cha chưa chia thì tính như task thường |
| **Task không có ngày thì không được tính** | Task không có hạn bị bỏ qua (`CapacityCalculator.countsInWeek`) | Task trong sprint: mặc định từ ngày bắt đầu sprint tới hạn (không có hạn thì tới ngày kết thúc sprint). Task backlog không ngày: không tính, lý do ghi "còn X giờ chưa lên lịch". Task cần gợi ý bắt buộc có ngày |
| **Không nhìn xa được** | Bỏ % thì dự án tháng sau chưa chia task trông như ai cũng rảnh | PM tạo task cha thô để giữ chỗ ("CRM – giai đoạn 2, 120 giờ, tháng 5"); chia việc con thì luật trên tự thay. Dashboard ghi "chưa lên lịch", không ghi "rảnh" |

Thêm: task **quá hạn** dồn vào các ngày còn lại của tuần này, gắn cờ "quá hạn", và không dùng để xét mốc ngày.

### 5.2. Kỹ năng

Dữ liệu kỹ năng có `level`, `confirmed`, `yearsExperience`. Lọc theo `level`. Mức chưa xác nhận thì ghi "(tự khai, chưa xác
nhận)" trong lý do và xếp người đó sau người đã được xác nhận.

### 5.3. Lý do nói tới đâu với PM dự án khác

Theo README `project` 8.6, PM chỉ thấy **tổng % còn trống** của người ở dự án khác.

| Mức | PM thấy | Ghi chú |
|---|---|---|
| A | "Tuần cao nhất 14/20" | Kín nhất, lý do nghèo |
| B | "Một việc ở dự án HRM kết thúc 03/04; 04/04–03/05 tải 14/20" | Không hiện tên, nội dung task. **Là thay đổi luật 8.6** |
| **B' (chốt cho M5)** | "Một việc ở dự án khác kết thúc 03/04; 04/04–03/05 tải 14/20" | Không nêu tên dự án, **không đổi luật 8.6** |
| C | Tên, nội dung task | Trái 8.6 |

**Chốt 22/11:** dùng B' trước M5, vì không phải đổi luật xem dữ liệu lúc gấp. Mức B để sau M5, khi nhóm đồng ý sửa 8.6
và `docs/08`. Việc ở **cùng dự án** với task cần giao thì nêu tên task như bình thường (PM đã xem được).

### 5.4. Đã làm ở bước 4 (chốt 23/11)

Chi tiết API và luật: README module `project` mục 7.3.

| # | Chốt |
|---|---|
| Ứng viên | Hai nhóm: trong dự án và ngoài dự án (cả công ty, có đủ kỹ năng yêu cầu), lọc văn phòng tuỳ chọn |
| Việc chưa khai kỹ năng | Chỉ xét trong dự án, nhắc PM thêm kỹ năng để tìm ngoài dự án |
| Kỹ năng | Thiếu hẳn thì loại; dưới mức tối thiểu vẫn hiện, xếp sau |
| Việc thiếu giờ hoặc ngày | Vẫn gợi ý theo kỹ năng và tải hiện tại 14 ngày tới, kèm thông báo |
| Người đỏ | Không vào danh sách; cuối danh sách có số người bị loại, mở ra xem được |
| Xếp hạng | Thứ tự luật (mục 5), chưa dùng điểm số; điểm số là phần AI học sau M5 |
| Lý do | Mã + tham số, giao diện dịch, tối đa 3 ý |
| Người ngoài dự án | Nút "Đề xuất vào dự án" mở hộp đề xuất phân bổ, điền sẵn người và khoảng ngày của việc |
| Số người | Trong dự án: tất cả; ngoài dự án: 10 người đầu, "xem thêm" |
| Tiêu chí | Một service lõi nhận tiêu chí; ô prompt (bước 6) chỉ điền tiêu chí rồi gọi cùng hàm |

## 6. Ô prompt

- **Lõi** (mục 5) là luật cố định, nên số liệu và lý do luôn đúng.
- **Lớp prompt:** LLM hiểu câu PM gõ, tách thành điều kiện, gọi lõi, rồi trình bày. **LLM không tự cộng tải và không tự
  chọn người.**

| Điều | Đề xuất |
|---|---|
| Dữ liệu cá nhân | LLM chỉ nhận câu PM gõ + danh mục kỹ năng, nhóm công việc, văn phòng, để tách ý thành điều kiện (JSON theo schema). Lý do do mẫu câu trong hệ thống sinh ra. Nếu muốn LLM viết lại cho mượt thì thay tên bằng mã. Cần kiểm điều khoản dữ liệu của gói Gemini đang dùng |
| Kiểm kết quả | Server kiểm mọi người trong câu trả lời đều có trong kết quả lõi. Quyền xem vẫn do lõi áp |
| Điều kiện hỗ trợ | Cố định: kỹ năng và mức; văn phòng; trong hay ngoài dự án; từng làm nhóm công việc này; số người cần; khoảng ngày khác. Ngoài danh sách thì trả lời "chưa hỗ trợ" |
| Khi LLM lỗi | Vẫn hiện danh sách của lõi |
| Phụ thuộc | Hạ tầng LLM của AI-2 (đã merge, #54): gọi `modules/ai/llm/ChatGateway.completeJson`, có cờ bật riêng và giới hạn tần suất như README `ai` mục 6. Endpoint đặt ở module `project` (Quang), chỉ gọi giao diện `ChatGateway`, không sửa module `ai` |

## 7. Timeline: một thành phần, hai màn

Giống MS Project có màn "Gantt" theo task và "Resource Usage" theo người. Chỉ xem, không kéo thả, nên không trái
`dieu-phoi-cong-viec.md`.

| Màn | Mỗi hàng là | Ai xem |
|---|---|---|
| **Gantt dự án** (tab mới) | Một task, nhóm theo người làm, tô màu theo nhóm công việc | PM, thành viên |
| **Lịch tải theo người** (thay trang `/allocations`, vốn đang vẽ %) | Một người: thanh task trên mọi dự án + dải tải theo ngày/tuần, ô vượt tô vàng/đỏ | Như luật 8.6 |

## 8. Ảnh hưởng tới phần đã làm (tóm tắt)

| Phần | Thay đổi |
|---|---|
| Task | Thêm ngày bắt đầu dự kiến, nhóm công việc, mức kỹ năng tối thiểu (không có độ khó, mục 9) |
| 3.4 Phân bổ có duyệt | Giữ luồng duyệt "vào dự án", bỏ ô %. Màn duyệt hiện biểu đồ tải của người được đề xuất |
| Trần 100% | Thành ba vùng (mục 3.3) |
| Năng lực sprint, dự án | Bỏ "× %"; năng lực − tải ở dự án khác |
| 3.12 Gợi ý giao lại | Thay bằng lõi gợi ý (mục 5) |
| Dashboard 3.6 | Đọc % tính ra qua `AllocationQueryService` (giữ chữ ký nên ít phải sửa); "chưa lên lịch" thay "rảnh" |
| Cột % (`allocation_percent`, `percent`) | Để nullable, chưa xoá. Đơn % đang chờ lúc chuyển vẫn duyệt được |

**Trước M5 (29/11), theo thứ tự merge, mỗi bước một PR:**

| Bước | Việc | Coi là xong khi |
|---|---|---|
| 1 | Dữ liệu task: ngày bắt đầu, nhóm công việc, mức kỹ năng tối thiểu; ngày mặc định theo sprint; dữ liệu mẫu | Tạo task chọn nhóm thì form điền sẵn; mọi task mẫu có ngày |
| 2 + 3 | Lõi tính tải (mục 3, 5.1) + bỏ ô % (mục 8), **merge cùng lúc** | Dashboard và lịch không còn % nhập tay |
| 4 | Gợi ý task → người (mục 5) | PM thấy danh sách có màu và lý do |
| 5 | Timeline hai màn (mục 7) | Nhìn được ai quá tải tuần nào |
| 6 | Ô prompt (mục 6) | Gõ câu tiếng Việt ra đúng danh sách như bấm nút |

Nếu trễ thì cắt theo thứ tự: ô prompt → lịch tải theo người (giữ `/allocations` với % tính ra). Bước 1–4 và Gantt dự án
không cắt.

**Sau M5:**
- trang quản lý nhóm công việc (Admin);
- hướng người → task;
- AI học + dữ liệu mô phỏng;
- màn nhìn lại theo nhóm;
- đơn OT, KPI từ task;
- xoá cột %.

## 9. Trả lời mục 9 của đề xuất gốc và các quyết định (chốt 22/11)

| # (đề xuất gốc) | Câu hỏi | Quyết định |
|---|---|---|
| 1 | AI học = dự đoán giờ thật + khả năng đúng hạn | Đồng ý, làm sau M5. Trước M5 dùng luật; bản luật là mốc so sánh |
| 2 | Danh mục loại task | Cả công ty. Đặt tên "nhóm công việc" (`work_category`) để khỏi nhầm với `TaskType` (STORY/TASK/BUG) đã có |
| 3 | Người mới | Đồng ý: theo mức kỹ năng và nhóm, "độ tin thấp" |
| 4 | Ai bấm gợi ý trục nhân viên | Đổi hướng chính sang task → người: PM của task bấm (mục 2). Trục nhân viên để sau |
| 5 | Mượn theo task | Chưa làm luồng mới trước M5; dùng đề xuất "vào dự án" 3.4 với khoảng ngày ngắn |
| 6 | Trần cứng, trần OT | Ba vùng + hai mốc đỏ theo luật (mục 3.3); năng lực đã có chỗ cắm OT (mục 3.2) |
| 7 | Ngưỡng bắt chọn lý do chênh | ±30%, sau M5 |
| 8 | Thành phần chấm điểm | Mục 5. Ví dụ ở mục 4 là kịch bản đầu cho `docs/ai-eval/allocation-scenarios.md` |
| 9 | Ai làm phần nào | Quang làm cả 6 bước (gồm ô prompt). Trường: seed 1.000 người chung, hàm tóm tắt lương cho dashboard; đơn OT và AI học nối với phần của Trường sau M5 |

**Các điểm mới, đã chốt 22/11:**
1. Lý do: **B'** trước M5, mức B sau (mục 5.3).
2. Ngưỡng: **100% / 125%**, đỏ thêm khi giờ vượt trong tháng > 40 hoặc ngày > 12 giờ (mục 3.3). Giờ cho task mỗi ngày:
   **8**. Tất cả là tham số chính sách.
3. Ba luật sửa cách tính tải (mục 5.1): **làm như đề xuất**.
4. Ô prompt: endpoint ở module `project`, gọi `ChatGateway` của module `ai` (mục 6). Kiểm điều khoản dữ liệu của gói Gemini
   trước khi bật.
5. Nhóm công việc: **10 nhóm** ban đầu, cả công ty, chia theo 3 giai đoạn của vòng đời phần mềm; **không làm kích cỡ
   S/M/L**. Mỗi nhóm là "một đơn vị việc điển hình", giờ mặc định là giả định, PM luôn sửa được:

   | Giai đoạn | Nhóm (giờ mặc định) |
   |---|---|
   | Phân tích & thiết kế | Phân tích yêu cầu (8), Thiết kế giao diện (8), Thiết kế kỹ thuật (8) |
   | Lập trình | API nghiệp vụ (8), Màn hình giao diện (12), Báo cáo, xuất file (12), Tích hợp hệ thống ngoài (16) |
   | Kiểm thử & vận hành | Kiểm thử (8), Sửa lỗi (4), Triển khai, CI/CD (8) |

   Kỹ năng gợi ý của nhóm theo công nghệ chính của công ty mẫu (Java + React), ở `scripts/dev/demo-work-categories.sql`;
   dự án khác công nghệ thì PM đổi kỹ năng trên việc. Họp, hỗ trợ dùng "việc chung" (`is_common`), không thành nhóm.
6. **Task không có cột độ khó.** Số giờ đã thể hiện độ lớn; mức kỹ năng tối thiểu đã thể hiện "việc cần người giỏi tới
   đâu". Thêm độ khó chỉ là thêm một ô mà lõi không dùng. AI học sau M5 dùng nhóm công việc, số giờ, mức kỹ năng; nếu
   khi đó thấy thiếu thì thêm cột sau.
7. **Nhóm công việc:** trước M5 chỉ có API (Admin thêm, sửa, ngừng dùng). **Trang quản lý nhóm công việc làm sau M5**
   (đã ghi việc), để thêm nhóm mới khi có yêu cầu mà không cần sửa dữ liệu bằng tay.

**Chốt thêm 22/11 cho bước 2 + 3** (lõi tính tải, bỏ ô %; cách tính chi tiết ở README module `project` mục 7.2):
1. **Giao task cho người vàng hoặc đỏ không bị chặn.** Vàng: cảnh báo "cần thoả thuận". Đỏ: cảnh báo, PM phải bấm xác
   nhận. Việc gấp PM vẫn giao được; chặn hẳn chỉ ở gợi ý (người đỏ không được gợi ý).
2. **Màn duyệt phân bổ** không còn số %: hiện một dòng "tuần nặng nhất trong khoảng đề xuất" kèm danh sách tuần thu gọn.
   Biểu đồ để phần timeline (mục 7).
3. **Chia hai PR:** lõi tính tải (chưa nối, không đổi hành vi) merge trước; bỏ ô % (backend + frontend) merge cùng lúc sau.
4. **Mốc tháng:** cộng phần vượt 100% của các tuần trong tháng (tuần thuộc tháng chứa thứ Năm của nó); quá 40 giờ thì đỏ.
   Bốn tham số chính sách mới: `project.workload_task_hours_per_day` (8), `project.workload_yellow_max_percent` (125),
   `project.workload_day_max_hours` (12), `project.workload_month_overtime_max_hours` (40). **Cập nhật 25/11:** khóa
   tháng bỏ, dùng chung `payroll.ot_monthly_hour_cap`; giờ làm thêm tháng = OT đã duyệt + phần tải vẫn vượt năng lực sau
   khi cộng OT (README module project mục 7.2, `ot-kpi.md` mục 1.6).
