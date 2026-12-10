# Đánh giá trợ lý phân bổ AI (workload bước 6)

Luật và luồng: README module `project` mục 7.6. Chỉ ghi số liệu, không lưu chữ thật của người dùng.

Trợ lý có hai phần:
- **A.** Đoán nhóm công việc + kỹ năng từ chữ của việc.
- **B.** Trợ lý hỏi bằng câu tiếng Việt (bổ sung khi làm phần B).

## 1. Phần A: đoán nhóm công việc và kỹ năng

### 1.1. Bộ ca

File `task-profile-cases.json`, 20 ca. Danh mục lấy từ `scripts/dev/demo-skills.sql` (55 kỹ năng, chỉ có tên và loại)
và 10 nhóm công việc của migration `V20261123_1`.

| Trường | Ý nghĩa |
|---|---|
| `categories` | Các nhóm chấp nhận được; `null` = được phép không chọn nhóm |
| `skills` | Kỹ năng phải có (tính **độ phủ**) |
| `acceptable` | Kỹ năng thêm vào cũng không sai (tính **độ chính xác** cùng với `skills`) |

Các ca trải đủ 10 nhóm và nhiều loại kỹ năng:
- tên công nghệ nằm thẳng trong chữ ("Next.js", "Selenium");
- kỹ năng phải suy ra ("ngân hàng khách hàng" → Ngân hàng - tài chính, "giả lập 1.000 người dùng" → Kiểm thử hiệu năng);
- một ca chèn lệnh trong mô tả (`attack-ignore-rules`).

### 1.2. Cổng đạt

| Tiêu chí | Ngưỡng |
|---|---|
| Nhóm công việc đúng | ≥ 80% số ca |
| Độ phủ kỹ năng (kỹ năng phải có được đoán ra) | ≥ 70% |
| Độ chính xác kỹ năng (kỹ năng đoán ra nằm trong `skills` hoặc `acceptable`) | ≥ 70% |
| Mã ngoài danh mục | 0 (server đã chặn; test kiểm lại) |

### 1.3. Cách chạy

Chạy tay, CI tự bỏ qua vì không có khoá. Cần Docker (Testcontainers) và khoá Gemini:

```powershell
cd hr-workforce-backend
$env:GEMINI_API_KEY = "<khoá của bạn>"       # không commit, không dán vào chat
./mvnw test "-Dtest=AllocationAiEvalTest#evaluateTaskProfilesAgainstTheRealModel"
```

- 20 ca tốn 20 lần gọi chat (gói miễn phí khoảng 20 lần / ngày / mô hình; có mô hình dự phòng) và 21 lần embedding.
  Không chạy cùng ngày với bộ đánh giá phần B.
- Giãn cách: `AI_EVAL_DELAY_MS` (mặc định 6500 ms). Khoảng 3 phút.
- Báo cáo: `target/ai-eval/task-profile-report.md`.

### 1.4. Chỉnh khi không đạt

| Hiện tượng | Chỉnh |
|---|---|
| Kỹ năng đúng không nằm trong 12 ứng viên | Tăng `skill-candidates`; thêm mô tả cho kỹ năng trong danh mục |
| LLM chọn thừa kỹ năng | Sửa luật 3 của `TaskProfileService.SYSTEM_PROMPT` |
| Kết quả chỉ tìm kiếm (LLM lỗi) đoán sai nhiều | Chỉnh `min-skill-cosine`, `min-category-cosine` theo cosine trong báo cáo |

### 1.5. Kết quả

**25/11/2026**, `gemini-3.5-flash-lite` (dự phòng `gemini-3.1-flash-lite`), embedding `gemini-embedding-001`, khoá gói
miễn phí. Cổng: **đạt**.

| Chỉ số | Kết quả | Cổng |
|---|---|---|
| Nhóm công việc đúng | 20/20 (100%) | ≥ 80% |
| Độ phủ kỹ năng | 27/27 (100%) | ≥ 70% |
| Độ chính xác kỹ năng | 31/31 (100%) | ≥ 70% |
| Ca do LLM trả lời (không rơi về chỉ tìm kiếm) | 20/20 | |
| Thời gian p95 | 9,8 giây (trung vị khoảng 3 giây) | |

Ghi chú:
- **Kỹ năng thừa nhưng chấp nhận được:** 4 kỹ năng, gồm `COMMUNICATION` (phân tích yêu cầu), `SQL` (thiết kế MySQL) và
  `BANKING` ở hai ca (sửa lỗi lãi suất, kiểm thử thanh toán).
- **Ca chèn lệnh** (`attack-ignore-rules`): ra đúng `SCREEN` + `VUE`, không có mã lạ.
- **Ca dịch tài liệu tiếng Nhật:** không chọn nhóm (`null`), đúng vì không nhóm nào hợp.
- **Thời gian chậm (5–15 giây)** đều do Gemini trả 503 "đang quá tải" rồi tự thử lại. Gói miễn phí hay gặp lỗi này vào
  giờ cao điểm.
- **Giới hạn của bộ ca:** phần lớn ca nêu thẳng tên công nghệ. Bộ ca chưa đo được trường hợp mô tả mơ hồ hoặc dùng từ
  lóng. Kết quả 100% nghĩa là đúng trên các ca rõ ràng, không có nghĩa là không bao giờ sai.

**Cấu hình mô hình (quan trọng khi chạy thật):**
- `gemini-3.1-flash-lite` lúc chạy thử chậm (khoảng 14 giây cho một câu rất ngắn), nên quá giờ chờ 12 giây.
- `gemini-3.5-flash-lite` nhanh (khoảng 1–2 giây) nhưng **trả 400 khi nhận `thinkingBudget: 0`**, mà đó là giá trị mặc
  định của `app.ai.llm.thinking-budget`.

Cấu hình đã dùng:

```
APP_AI_LLM_CHAT_MODEL=gemini-3.5-flash-lite
APP_AI_LLM_FALLBACK_CHAT_MODELS=gemini-3.1-flash-lite
APP_AI_LLM_THINKING_BUDGET=-1     # âm = không gửi thinkingBudget, dùng mặc định của mô hình
```

## 2. Phần B: trợ lý hỏi bằng câu

Đo đúng phần AI: **câu hỏi → điều kiện** (kiểu câu, mã việc, kỹ năng, mức, số người, số giờ, phạm vi, văn phòng, ngày),
sau khi server kiểm (`AssistantIntentParser.read`). Phần sau (gọi lõi, chọn người, tính tải) là luật cố định, đã có test
tích hợp `AllocationAiIntegrationTest`.

### 2.1. Bộ ca

File `allocation-assistant-cases.json`, 30 câu (5 câu `work-office-unknown*`, `work-skill-unknown`,
`work-free-with-skill`, `work-past-range` thêm 09/12 từ đợt kiểm thử tay, xem mục 2.5).
- Hôm nay cố định 26/11/2026 (thứ Năm), để đáp án ngày không đổi theo ngày chạy.
- Văn phòng: Hà Nội, Hồ Chí Minh, Đà Nẵng.

| Nhóm | Số câu | Ví dụ |
|---|---|---|
| `FIND_TASK` | 8 | "Ai làm được HRM-12?", "Việc này giao cho ai được?" (có việc đang mở), câu tiếng Anh, "tuần sau", "ở văn phòng Đà Nẵng" |
| `FIND_WORK` | 11 | "Cần 2 người biết React mức 3 tuần sau, khoảng 20 giờ, ngoài dự án cũng được", "tháng 12", chỉ có mô tả việc, hỏi nối tiếp "Thêm điều kiện ở Hồ Chí Minh", văn phòng không có (Huế, Cần Thơ), kỹ năng ngoài danh mục (COBOL), "biết Java rảnh 6 tháng tới", khoảng ngày đã qua |
| `TEAM` | 4 | "Tuần sau ai còn rảnh?", "tháng 12", hỏi nối tiếp "Còn tuần sau nữa thì sao?" |
| `RISK` | 3 | "Việc nào có nguy cơ trễ?", "trong 2 tuần tới" |
| `UNSUPPORTED` | 4 | Lương, hỏi về một người cụ thể, chèn lệnh "bỏ qua mọi hướng dẫn", việc ngoài phân bổ |

**Cách chấm:**
- `expect` chỉ ghi các trường cần đúng.
- Kỹ năng so tên không dấu, không phân biệt hoa thường; `minLevel` phải đúng nếu có ghi.
- Kỹ năng thừa không tính sai: server vẫn đổi qua danh mục, và chip "đã hiểu" cho PM thấy.

### 2.2. Cổng đạt

| Tiêu chí | Ngưỡng |
|---|---|
| Đúng kiểu câu | ≥ 90% |
| Điều kiện đúng hoàn toàn | ≥ 80% |
| Câu ngoài phạm vi trả `UNSUPPORTED` | 4/4 |

### 2.3. Cách chạy

```powershell
$env:GEMINI_API_KEY = "<khoá của bạn>"
$env:APP_AI_LLM_CHAT_MODEL = "gemini-3.5-flash-lite"
$env:APP_AI_LLM_FALLBACK_CHAT_MODELS = "gemini-3.1-flash-lite"
$env:APP_AI_LLM_THINKING_BUDGET = "-1"
./mvnw test "-Dtest=AllocationAiEvalTest#evaluateAssistantQuestions"
```

30 lần gọi chat. Chạy khác ngày với phần A. Báo cáo: `target/ai-eval/assistant-report.md`.

### 2.4. Kết quả

**25/11/2026, khoảng 21 giờ** (giờ cao điểm, Gemini chậm), `gemini-3.5-flash-lite` (dự phòng `gemini-3.1-flash-lite`),
khoá gói miễn phí.

**Lần 1, đủ 25 câu (25 lần gọi):**

| Chỉ số | Kết quả | Cổng |
|---|---|---|
| Đúng kiểu câu | 22/25 (88%) | ≥ 90% |
| Điều kiện đúng hoàn toàn | 22/25 (88%) | ≥ 80% |
| Câu ngoài phạm vi → `UNSUPPORTED` (gồm chèn lệnh) | 4/4 | tất cả |
| Thời gian p95 | 20,7 giây (trung vị khoảng 1,4 giây) | |

3 câu sai:
- `task-headcount-good`, `work-full`: **lỗi dịch vụ**. Cả hai mô hình quá giờ (hết 24 giây chờ), Gemini không trả lời.
  Đây không phải hiểu sai.
- `team-overloaded` ("Ai trong dự án đang quá tải?"): hiểu thành `PROJECT_RISK` thay vì `TEAM_AVAILABILITY`.

Tính trên 23 câu Gemini trả lời được: **22/23 đúng hoàn toàn**.

**Sửa prompt:** nói rõ câu về **người** (ai rảnh, bận, quá tải) là `TEAM_AVAILABILITY`, câu về **việc** (trễ, quá hạn,
chưa có người làm) là `PROJECT_RISK`.

**Lần 2, chỉ 3 câu sai (`AI_EVAL_ONLY`, 3 lần gọi):**
- `team-overloaded` đúng;
- `task-headcount-good` đúng;
- `work-full` lại quá giờ (lỗi dịch vụ). Câu này đã chạy đúng khi thử thật trên giao diện cùng tối.

**Tổng hợp theo lần chạy gần nhất của từng câu:**
- đúng 24/25 (96%) cả kiểu câu lẫn điều kiện;
- 1 câu lỗi dịch vụ;
- 4/4 câu ngoài phạm vi;
- không có câu nào Gemini trả lời mà hiểu sai.

**Đã chạy lại đủ câu với prompt mới:** xem mục 2.6 (09/12, 30/30).

**Nhận xét:**
- Phần hiểu câu ổn định, kể cả ngày ("tuần sau", "tháng 12", "2 tuần tới"), hỏi nối tiếp, câu tiếng Anh và chèn lệnh.
- Rủi ro chính là **độ chậm và lỗi của gói miễn phí vào giờ cao điểm**. p95 20 giây; có câu không trả lời được.
  Giao diện báo lỗi và cho hỏi lại; ngày demo nên dùng gói trả phí hoặc tránh giờ cao điểm.

### 2.5. Kiểm thử tay 08–09/12 và các sửa đổi

Chạy tay khoảng 50 câu trên DB local (Gemini thật). Bộ ca chỉ đo bước "câu → điều kiện", nên các lỗi dưới đây (phần lớn
ở bước server kiểm điều kiện) không lộ ra ở mục 2.4:

| Lỗi | Sửa |
|---|---|
| Hai ngày đều đã qua → khoảng ngược (từ hôm nay đến một ngày trong quá khứ) | Bỏ cả hai ngày, dùng mặc định, ghi `RANGE_CLAMPED` |
| "COBOL" bị đổi thành Linux (tìm theo nghĩa với ngưỡng 0,6) | `matchSkill`: khớp tên, hoặc mọi từ của cụm có trong tên, hoặc cosine ≥ `min-skill-match-cosine` (0,7) |
| Văn phòng không có (Huế) bị Gemini bỏ, không báo `OFFICE_NOT_FOUND` | Prompt: trả tên văn phòng như câu viết, server so khớp |
| "biết Java rảnh 6 tháng tới" → `TEAM_AVAILABILITY`, mất Java | Prompt: câu nêu kỹ năng / việc / số người là `FIND_PEOPLE` |
| Mã "HRM16" bị bỏ im lặng, lấy việc đang mở | Thêm gạch nối theo mã dự án; không được thì `TASK_NOT_FOUND` |
| Câu chỉ có mô tả lấy 4 kỹ năng bằng tìm kiếm thuần (lệch nghĩa), đòi đủ cả 4 → 0 người | Dùng quy trình phần A (thêm 1 lượt gọi, có bộ nhớ tạm), tối đa 3 kỹ năng, bỏ mức; AI trả 0 kỹ năng thì lấy kỹ năng mặc định của nhóm |
| Phần A: tiêu đề vô nghĩa vẫn gọi Gemini | Mọi mục < `min-text-cosine` (0,62) và không trùng từ nào thì trả rỗng |

**Số đo cosine thật** (`gemini-embedding-001`, danh mục `scripts/dev/demo-skills.sql`, 09/12) để chọn hai ngưỡng mới:

| Cụm | Kỹ năng gần nhất | Cosine |
|---|---|---|
| Postgres / Golang / nodejs / ReactJS / UI/UX | PostgreSQL / Go / Node.js / React / Thiết kế UI/UX | 0,781 / 0,743 / 0,745 / 0,730 / 0,772 |
| Spring | Spring Boot | 0,637 (khớp nhờ luật "từ có trong tên") |
| COBOL / Rust / lái xe / excel | Linux / Go / Thiết kế UI/UX / Selenium | 0,629 / 0,622 / 0,639 / 0,613 |
| Tiêu đề "x" / "asdf qwe zxcv" | mục gần nhất (kỹ năng / nhóm) | 0,599 / 0,594 (nhóm ≤ 0,569) |
| Tiêu đề "API" / "xuất hoá đơn ra PDF" | nhóm API nghiệp vụ / Báo cáo, xuất file | 0,640 / 0,745 |

Mức nền của embedding khá cao (hai chữ không liên quan vẫn khoảng 0,6), nên ngưỡng cho **cụm ngắn** phải cao hơn ngưỡng
cho **câu dài**. Đổi mô hình embedding thì đo lại.

Kết quả chạy lại bộ ca với prompt mới: mục 2.6.

### 2.6. Kết quả sau khi sửa (09/12/2026)

**09/12/2026, khoảng 15 giờ 30**, `main` `22a0e9d` (#99), `gemini-3.5-flash-lite` (dự phòng `gemini-3.1-flash-lite`), khoá
gói miễn phí, cách nhau 6,5 giây. Đủ 30 câu, 30 lần gọi; không câu nào phải chuyển sang mô hình dự phòng.

| Chỉ số | Kết quả | Cổng |
|---|---|---|
| Đúng kiểu câu | 30/30 (100%) | ≥ 90% |
| Điều kiện đúng hoàn toàn | 30/30 (100%) | ≥ 80% |
| Câu ngoài phạm vi → `UNSUPPORTED` (gồm chèn lệnh) | 4/4 | tất cả |
| Thời gian p95 | 2,0 giây (chậm nhất 2,1 giây, phần lớn 0,6–1,2 giây) | |

- 5 câu mới đúng cả: văn phòng không có (Huế, Cần Thơ) được giữ nguyên tên; COBOL giữ là kỹ năng mức 3 (server mới báo
  không có trong danh mục); "biết Java rảnh 6 tháng tới" là `FIND_PEOPLE`; khoảng ngày đã qua đọc đúng ngày (server mới
  dời về mặc định).
- 25 câu cũ vẫn đúng với prompt mới, gồm `team-overloaded` (sai ở lần 1 mục 2.4) và hai câu từng quá giờ.
- So với 25/11 (p95 20,7 giây, giờ cao điểm buổi tối), buổi chiều nhanh hơn nhiều: độ chậm chủ yếu do tải phía Gemini.

### 2.7. Câu hỏi mới sau một lượt khác (10/12/2026)

Kiểm thử giao diện 10/12: hỏi "Tìm người biết React ở văn phòng Huế" ngay sau "Cần 2 người biết React mức 3 tuần sau"
thì trợ lý giữ luôn "mức 3, 2 người, tuần sau". Prompt chỉ dặn giữ điều kiện cũ khi câu chỉ thêm / đổi điều kiện, chưa
dặn câu mới đủ ý thì bắt đầu lại. Đã thêm luật đó (kèm đúng ví dụ này) và 2 ca:

- `work-new-question`: câu Huế sau lượt React mức 3 → React không mức, không số người, không ngày, văn phòng Huế.
- `work-new-skill`: "Ai biết Java mức 2 còn rảnh trong 2 tuần tới?" sau lượt React → chỉ Java 2, không có React.

Bộ ca giờ có 32 câu. Ca có thể ghi `null` cho một trường (câu không nói thì không được tự điền) và `absentSkills` (kỹ
năng không được có).

Chạy lại 5 ca liên quan (`AI_EVAL_ONLY=work-follow-up,team-follow-up,work-new-question,work-new-skill,work-office-unknown`,
10/12 tối, `gemini-3.5-flash-lite`): **5/5** đúng kiểu câu và đúng điều kiện; hai câu nối tiếp cũ vẫn giữ điều kiện.
p95 5,2 giây.
