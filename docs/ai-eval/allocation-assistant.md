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
./mvnw test "-Dtest=AllocationAiEvalTest"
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

Bổ sung khi làm phần B.
