# Module `ai`: hạ tầng LLM dùng chung và Hỏi đáp chính sách (AI-2)

Người sở hữu: Cường. Đặc tả: `docs/04` mục 5 (AI Lab), `docs/06` A8. Đánh giá: `docs/ai-eval/policy-qa.md`.

> **Trạng thái (18/11):** hạ tầng LLM + hỏi đáp chính sách, trang `/lab/policy-qa`. **Đã qua** cổng đánh giá bằng
> Gemini thật (`gemini-3.1-flash-lite`: 27/27 câu chính sách, 5/5 ngoài phạm vi, 5/5 tấn công, p95 4,4 s; chi tiết
> `docs/ai-eval/policy-qa.md`). Mọi vai trò dùng được (quyền `ai:policy-qa`: Lab gán ADMIN, HR, HR_COMPANY ở
> V20261121_1; V20261122_1 gán thêm MANAGER, EMPLOYEE). Đang dùng khóa miễn phí nên hạn mức thấp (khoảng 20 câu/ngày
> mỗi mô hình); hết hạn mức thì người dùng thấy `AI_SERVICE_UNAVAILABLE`.

## 1. Trợ lý làm gì, không làm gì

Nhân viên hỏi về quy định công ty bằng tiếng Việt hoặc tiếng Anh. Hệ thống tìm các đoạn liên quan trong
`docs/policies/*.md` và trong **bài bảng tin người hỏi được xem**, nhờ LLM trả lời **chỉ từ các đoạn đó** và cho thấy
nguồn. Không nguồn nào liên quan → "không tìm thấy".

Không làm: trả lời từ kiến thức chung, đọc dữ liệu của người cụ thể (đó là AI-4), ghi dữ liệu nghiệp vụ, lưu lịch sử
hội thoại (client giữ, gửi lại vài lượt gần nhất).

## 2. Luồng một câu hỏi

```
POST /api/ai/policy-qa {question, history}
  → kiểm tra độ dài → bật/tắt (FEATURE_DISABLED) → giới hạn tần suất (429)
  → câu nối tiếp ("thì sao", "thế còn", quá ít từ) mới ghép câu hỏi trước; câu độc lập tìm bằng chính nó, và nếu có
    lịch sử thì tìm thêm một lượt kèm 2 câu hỏi trước, nối thêm tối đa 2 đoạn mỗi nguồn vào sau kết quả chính
  → tìm đoạn: BM25 từ khóa (mở rộng viết tắt: đc, ko, nv, wfh, ot...) + vector (cosine), ghép bằng RRF
  → lấy top-k đoạn, kéo thêm các đoạn cùng mục ## (một mục dài bị cắt) trong giới hạn ~10.000 ký tự
  → hỏi "hỏi được gì / có chính sách nào" → thêm đoạn "Danh mục chính sách" tự sinh lên đầu
  → tìm thêm trong bảng tin (xem mục 2.1)
  → cả hai nguồn không có đoạn đủ liên quan → từ chối, KHÔNG gọi LLM
  → tham số chính sách hiện hành của đoạn tìm được (PolicySettings, theo văn phòng người hỏi)
  → LLM trả JSON {answered, answer, sourceIds}
  → server kiểm sourceIds (id lạ bị bỏ; không còn nguồn hợp lệ = không trả lời) và dựng danh sách nguồn
```

- **Giá trị hiện hành thắng số mặc định trong tài liệu.** Tài liệu chỉ ghi mặc định, HR có thể đã đổi. Đoạn nào nhắc
  khóa tham số dạng `` `leave.annual_days` `` thì `PolicyParameterResolver` đọc giá trị đang có hiệu lực qua
  `PolicySettings.findRaw` (theo văn phòng người hỏi, ngày hôm nay) và thay đổi đã lên lịch qua
  `PolicySettings.nextChange` ("từ ngày X là Y"). Khóa chưa có trong DB (`attendance.photo_retention_days`,
  `leave.carry_over_max_days`, `leave.carry_over_expiry`, `payroll.standard_days_mode`) thì dùng số trong tài liệu.
- **Viết tài liệu:** mọi khóa trong danh sách trắng phải được nhắc tên (câu "Tham số `...`.") ngay tại đoạn ghi con số,
  không cách dòng trống. Thiếu thì HR đổi giá trị mà trợ lý vẫn đọc số cũ; `PolicyDocumentLoaderTest` kiểm tra việc này.
- **Danh sách trắng** (`PolicyParameterWhitelist`): chỉ quy định mà nhân viên được biết (phép, WFH, giờ làm, ngưỡng duyệt,
  tham số lương theo luật). Không bao giờ có `face.*`, cửa sổ chống chấm trùng, tham số chốt công, KPI... Là hằng số
  trong code, có test; thêm khóa phải qua review.
- **Số liệu cá nhân:** trợ lý không xem được phép còn lại, lương, chấm công của người hỏi; prompt dặn nói rõ điều đó
  và chỉ trang để xem, rồi mới nêu quy định chung.
- **Trả lời một phần thay vì từ chối:** tài liệu chỉ có một phần câu trả lời thì LLM trả lời phần đó và nói phần nào
  chưa quy định; chỉ từ chối khi không đoạn nào liên quan. Câu hỏi rộng (công thức, quy trình) trả lời dạng danh sách.
- **Tìm từ khóa không dùng tên tài liệu:** tên tài liệu lặp ở mọi đoạn của file (vd "Quy chế tính lương") nên chỉ đưa
  vào vector, không vào BM25 (`PolicyChunk.keywordText`).
- **Đoạn danh mục** (`catalog.md`, tự sinh từ tên tài liệu và các mục ##): không tham gia xếp hạng thường, không tính
  vào số tài liệu ở `/status`.
- **Chống bịa nguồn:** LLM chỉ trả id đoạn, server tự dựng nguồn từ id hợp lệ.
- **Chống chèn lệnh:** câu hỏi, lịch sử, tài liệu đều là dữ liệu đặt trong thẻ; LLM không có dữ liệu nhạy cảm nào để
  lộ vì hệ thống chỉ đưa các đoạn đã chọn và giá trị trong danh sách trắng.

### 2.1 Nguồn bảng tin (`AnnouncementIndex`)

- **Không có chỉ mục chung.** Mỗi câu hỏi lấy bài qua `AnnouncementService.searchableForCurrentUser` (cùng luật quyền với
  trang bảng tin) rồi mới tìm, nên người hỏi không bao giờ nhận đoạn của bài mình không được xem, và bài vừa sửa / gỡ có
  hiệu lực ngay. Chỉ vector được giữ trong bộ nhớ, tính lại khi nội dung bài đổi.
- Bài đăng trong 24 tháng gần đây (bài ghim không tính tuổi), tối đa 200 bài; đưa tối đa 3 đoạn, mỗi đoạn phải tự đủ
  liên quan.
- **Hiểu câu hỏi (`NewsQuery`)**, chỉ ảnh hưởng cách tìm:
  - Nhắc bảng tin / thông báo / bài đăng / sự kiện mà không nêu chủ đề thì trả danh sách ("cho tôi xem thông báo",
    "tháng 6 có hoạt động nào"): tối đa 10 bài mới nhất, lọc theo loại bài và tháng / năm, không kèm đoạn chính sách. Còn
    bài thì dặn mô hình nói danh sách chưa đủ.
  - Hỏi trợ lý làm được gì, "bạn là ai" hoặc chỉ chào: đưa 5 bài mới nhất cùng danh mục chính sách; câu có nhắc bảng tin
    thì chỉ đưa bài.
  - Từ chỉ thời gian và từ chung ("cuối năm nay", "lịch", "thông báo") không tính vào tỷ lệ trùng; năm, tháng cụ thể chỉ
    dùng để xếp thứ tự.
  - Danh sách từ đồng nghĩa nhỏ (tất niên, du lịch, khám sức khỏe), thêm khi gặp từ mới. Gõ sai chính tả không được sửa.
  - Tìm được cả theo tên loại bài và ngày đăng.
- Đoạn gửi kèm **ngày đăng**. Tài liệu chính sách là quy định chính; hỏi về một thời điểm ("năm ngoái") thì mô hình chọn
  theo ngày ghi trong bài. Không lọc cứng theo năm đăng.
- Bài đăng không mang khóa tham số. Chữ nằm trong ảnh bìa không đọc được.
- **Nội dung bài đăng, kể cả bài chỉ gửi một văn phòng / phòng ban, được gửi tới Google Gemini** (tính vector và trả lời).

## 3. Cấu trúc

```
ai/
├── config/AiProperties        app.ai.llm.*: khóa, mô hình chat/embedding, timeout, token tối đa
├── config/AiConfig            tạo cổng Gemini; KHÔNG dùng starter nên không có khóa thì app vẫn chạy
├── llm/ChatGateway, EmbeddingGateway   giao diện LLM (AI-3, AI-4 dùng lại; test thay bằng bản giả)
├── llm/Gemini*Gateway, DisabledGateways
├── controller/PolicyQaController       /api/ai/policy-qa, /api/ai/policy-qa/status
└── policyqa/
    ├── PolicyDocumentLoader   đọc classpath policies/*.md, bỏ khối ghi chú và mục chưa chốt, cắt đoạn theo tiêu đề
    ├── PolicyIndex, KeywordIndex, TextNormalizer   tìm đoạn (bỏ dấu tiếng Việt), chế độ dự phòng
    ├── AnnouncementIndex      tìm đoạn trong bài bảng tin người hỏi được xem
    ├── NewsQuery              hiểu câu hỏi về bảng tin: danh sách, thời gian, từ đồng nghĩa
    ├── PolicyParameterResolver, PolicyParameterWhitelist
    ├── PolicyQaPromptBuilder, PolicyQaService, PolicyQaRateLimiter, PolicyQaStartup
    └── dto/PolicyQaDtos
```

Tài liệu được copy từ `docs/policies/*.md` vào classpath `policies/` lúc build (`pom.xml`), nên chạy ở mọi môi trường.
Khi chia đoạn bỏ: khối `>` ngay sau tiêu đề file (ghi chú cho nhóm) và các mục "Điểm chờ chốt" / "Cần đối chiếu".
**Người viết `docs/policies`:** giữ hai quy ước này nếu muốn nội dung còn được trợ lý trích.

## 4. Cấu hình

| Khóa | Mặc định | Ý nghĩa |
|---|---|---|
| `app.ai.llm.api-key` | trống | Khóa Gemini. Đặt bằng biến môi trường `APP_AI_LLM_API_KEY` hoặc `GEMINI_API_KEY`; **không ghi vào file cấu hình**. Trống → tính năng AI trả `FEATURE_DISABLED` |
| `app.ai.llm.chat-model` | `gemini-3.8-flash` | Mô hình trả lời chính (`gemini-2.5-flash` Google không còn cấp cho tài khoản mới) |
| `app.ai.llm.fallback-chat-models` | trống | Mô hình dự phòng theo thứ tự, ví dụ `APP_AI_LLM_FALLBACK_CHAT_MODELS=a,b`. Mỗi mô hình có hạn mức riêng |
| `app.ai.llm.embedding-model` | `gemini-embedding-001` | Mô hình vector; đổi thì chỉ mục lập lại lúc khởi động |
| `app.ai.llm.timeout` | `12s` | Chờ tối đa một lần gọi. Tổng thời gian chờ một câu hỏi tối đa gấp đôi |
| `app.ai.llm.max-output-tokens` | `1024` | Giới hạn độ dài câu trả lời |
| `app.ai.llm.thinking-budget` | `0` | 0 = tắt "suy nghĩ" (nhanh, rẻ); âm = mặc định của mô hình |
| `app.ai.policy-qa.enabled` | `false` | Bật trợ lý hỏi đáp |
| `app.ai.policy-qa.top-k` | `8` | Số đoạn tìm được đưa cho LLM (chưa kể đoạn cùng mục kéo theo) |
| `app.ai.policy-qa.min-cosine` | `0.55` | Ngưỡng "đủ liên quan" (có embedding); chỉnh ở cổng đánh giá |
| `app.ai.policy-qa.min-keyword-coverage` | `0.5` | Ngưỡng khi chỉ có từ khóa |
| `app.ai.policy-qa.max-question-length` | `500` | Độ dài câu hỏi |
| `app.ai.policy-qa.max-history-turns` | `3` | Số lượt hỏi đáp trước được nhớ |
| `app.ai.policy-qa.rate-per-user-per-minute` | `5` | Câu hỏi mỗi người mỗi phút |
| `app.ai.policy-qa.rate-per-minute-total` | `10` | Câu hỏi mỗi phút của cả hệ thống (đặt dưới hạn mức nhà cung cấp) |
| `app.ai.policy-qa.announcements-enabled` | `true` | Trả lời thêm từ bảng tin; `false` để tắt nhanh |
| `app.ai.policy-qa.announcement-months` | `24` | Chỉ đọc bài đăng trong chừng này tháng (bài ghim không tính tuổi) |
| `app.ai.policy-qa.announcement-top-k` | `3` | Số đoạn bảng tin tối đa đưa cho LLM |

Bật tính năng trên môi trường chạy: `APP_AI_POLICY_QA_ENABLED=true` và `GEMINI_API_KEY=...`. Không đụng
`application.yaml` / `application-cloud.yaml`.

## 5. Chế độ tìm đoạn và độ bền

- `HYBRID`: có embedding. `KEYWORD_ONLY`: embedding lỗi hoặc chưa có, vẫn trả lời bằng từ khóa và tự thử lập lại chỉ mục
  sau mỗi 60 giây khi có câu hỏi. `NOT_READY`: chưa nạp được tài liệu. Xem `GET /api/ai/policy-qa/status`.
- Chỉ mục nằm trong bộ nhớ, tính lại lúc khởi động (~vài chục đến trăm đoạn, vài lần gọi theo lô). Nhiều instance: mỗi
  instance tự lập chỉ mục.
- Gọi LLM qua `FailoverChatGateway`: 503/hết giờ thì thử lại 1 lần, 429/404/403 thì chuyển ngay sang mô hình dự phòng.
  **Gói miễn phí Gemini chỉ cho khoảng 20 request/ngày/mô hình** nên cần mô hình dự phòng hoặc bật thanh toán để chạy
  bộ đánh giá và demo.
- Hết đường (mọi mô hình lỗi, JSON hỏng) → `503 AI_SERVICE_UNAVAILABLE`; vượt giới hạn → `429` kèm `Retry-After`.
- Log chỉ ghi chế độ, kết quả, số token, thời gian; **không ghi câu hỏi hay câu trả lời**. Câu hỏi được gửi tới Google Gemini
  (gói miễn phí có thể dùng dữ liệu để cải thiện sản phẩm): giao diện nhắc người dùng không nhập thông tin cá nhân.

## 6. Dùng lại cho AI-3, AI-4

Chỉ phụ thuộc `ChatGateway` / `EmbeddingGateway` (không biết nhà cung cấp), tự thêm cờ `app.ai.<tính năng>.enabled`,
giới hạn tần suất và lỗi `AI_SERVICE_UNAVAILABLE`. Đổi nhà cung cấp: thêm cặp `XxxChatGateway` / `XxxEmbeddingGateway`
và chọn trong `AiConfig`.

## 7. Test

| Lớp | Nội dung |
|---|---|
| `PolicyDocumentLoaderTest`, `PolicyIndexTest`, `PolicyParameterWhitelistTest`, `PolicyQaServiceTest` | Cắt đoạn trên tài liệu thật, tìm đoạn và chế độ dự phòng, danh sách trắng, nguồn không bịa được, JSON hỏng, tắt tính năng, lịch sử |
| `PolicyUpcomingValueTest` | `PolicySettings.nextChange` |
| `PolicyQaIntegrationTest` | Quyền, luồng trả lời, giá trị hiện hành theo văn phòng và ngày, giới hạn tần suất, lỗi nhà cung cấp |
| `PolicyQaEvalTest` | **Chạy tay** với Gemini thật (cần `GEMINI_API_KEY`), CI bỏ qua |

Test CI dùng cổng giả (`support/FakeAiConfiguration`), không gọi LLM thật.
