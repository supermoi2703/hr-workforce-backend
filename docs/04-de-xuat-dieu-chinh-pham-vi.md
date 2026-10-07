# Giải thích dự án & đề xuất điều chỉnh phạm vi

> Tài liệu bổ sung cho [`00-project-overview.md`](00-project-overview.md). File 00 mô tả **tầm
> nhìn** của đề tài; file này (1) giải thích chi tiết các khái niệm trong file 00 và (2) đề xuất
> phạm vi thực tế cho nguồn lực **3 thành viên trong khoảng 8 tuần**.
>
> Các định hướng đã được nhóm chốt khi lập đề xuất này:
>
> - Tên đề tài: **"Hệ thống quản lý và điều phối nhân lực"**.
> - Trọng tâm đề tài: **điều phối nhân lực + quy trình phê duyệt** (không phải tiền lương).
> - **AI là phần bắt buộc** của đề tài, và **cả 3 thành viên đều có phần việc AI**.
>
> Trạng thái: **đề xuất**, cần cả nhóm (và giảng viên hướng dẫn) thống nhất ở tuần 1 trước khi
> cập nhật lại file 00 và [`01-quy-uoc-du-an-va-cau-truc-file.md`](01-quy-uoc-du-an-va-cau-truc-file.md).

---

## Phần A. Giải thích dự án hiện tại

### A.1. Đề tài trong một câu

**"Hệ thống quản lý và điều phối nhân lực"** gồm hai vế:

- **Quản lý nhân lực:** biết công ty có những ai, thuộc phòng ban nào, chức vụ gì, có kỹ năng gì,
  đang nghỉ phép hay đi làm (hồ sơ, lịch sử công tác, nghỉ phép...).
- **Điều phối nhân lực:** đưa **đúng người**, vào **đúng project**, với **đúng tỷ lệ thời gian**,
  trong **đúng khoảng thời gian**, có **người chịu trách nhiệm duyệt**, và phát hiện sớm khi ai đó
  bị quá tải hoặc trùng lịch.

Vế "điều phối" là **trọng tâm** của đề tài. Phần quản lý (hồ sơ, nghỉ phép) tồn tại chủ yếu để cung
cấp dữ liệu đầu vào cho việc điều phối: muốn biết ai rảnh thì phải biết ai đang nghỉ phép; muốn biết
ai phù hợp thì phải biết ai có kỹ năng gì. AI hỗ trợ tra cứu, phân tích và đề xuất điều phối.

> **Ảnh hưởng của tên đề tài đến tài liệu này:** tên mới khớp với trọng tâm đã chọn, nên phạm vi
> **không cần cắt thêm hay mở rộng lớn**. Thay đổi chủ yếu là: (1) đưa luồng điều phối lên thành
> luồng chính — thêm **nhu cầu nhân lực** của project và **lịch khả dụng/mức tải** (xem C.1, A.7);
> (2) nghỉ phép được nhìn nhận là đầu vào của điều phối (nghỉ phép trùng lịch project thì báo cho PM);
> (3) AI xoay quanh điều phối; (4) chia phần AI cho cả 3 thành viên (F.1). Khi viết báo cáo, nên
> dùng thống nhất thuật ngữ "điều phối" thay cho "workforce".

Điểm khác biệt so với một đồ án quản lý nhân sự thông thường:

| Đồ án HRM thông thường | Đề tài này |
|---|---|
| Thêm/sửa/xóa nhân viên, phòng ban | Có, nhưng chỉ là nền |
| Sửa dữ liệu là có hiệu lực ngay | Thay đổi quan trọng phải **đi qua quy trình duyệt** nhiều bước |
| Không biết ai sửa, sửa lúc nào | Có **audit log**: ai duyệt, lúc nào, giá trị trước/sau |
| Nhân viên chỉ "thuộc" một phòng ban | Nhân viên còn được **phân bổ** vào nhiều project theo % thời gian |
| Không có AI hoặc chatbot tách rời | AI **gắn với dữ liệu và chính sách thật** của hệ thống, tôn trọng phân quyền |

### A.2. Bốn actor và phạm vi dữ liệu

"Actor" là loại người dùng của hệ thống. Mỗi actor được làm những việc khác nhau và **chỉ được
nhìn thấy một phần dữ liệu** (gọi là *data scope*).

| Actor | Làm được gì | Xem được dữ liệu của ai |
|---|---|---|
| **Admin** | Tạo tài khoản, gán vai trò, dựng cơ cấu tổ chức, cấu hình danh mục (loại phép, skill, quy trình duyệt) | Toàn hệ thống (cấu hình), không nhất thiết xem dữ liệu nghiệp vụ nhạy cảm |
| **HR** | Quản lý hồ sơ, hợp đồng; bước duyệt HR trong các quy trình; điều chỉnh số dư phép | Toàn công ty |
| **Manager** | Duyệt/từ chối đơn của cấp dưới; đề xuất điều chuyển; đồng ý/từ chối cho nhân sự của mình sang project khác | Chỉ nhân viên thuộc quyền mình quản lý |
| **Employee** | Xem/cập nhật một phần hồ sơ; xin nghỉ; xem số dư phép; xem mình đang ở project nào | Chỉ dữ liệu của chính mình |

Ví dụ: Bình (Employee, phòng Backend) mở trang "Đơn nghỉ phép" chỉ thấy đơn của Bình. Chị Hoa
(Manager phòng Backend) mở cùng trang đó thấy đơn của cả phòng Backend, nhưng **không** thấy đơn
của phòng Frontend. HR thấy tất cả.

> Quy tắc này phải được kiểm tra ở **backend** (tầng `application`), không chỉ ẩn nút trên
> frontend. Nếu Bình tự gọi `GET /api/leave-requests?employeeId=<người khác>` thì backend phải trả
> lỗi 403.

### A.3. Vai trò phân quyền (system role) và vai trò nghiệp vụ (business role)

Đây là khái niệm dễ nhầm nhất trong file 00.

- **System role**: dùng để **phân quyền** truy cập chức năng — `ADMIN`, `HR`, `MANAGER`,
  `EMPLOYEE`. Gắn với **tài khoản**, lưu trong bảng kiểu `user_roles`.
- **Business role**: là **vị trí trong tổ chức hoặc trong một project cụ thể** — Trưởng phòng,
  Team Lead, Project Manager (PM), Developer trong project X... Gắn với **phòng ban/project**, lưu
  ở nơi khác:
  - Trưởng phòng: `departments.manager_id`.
  - Vai trò trong project: `project_members.role` (PM, DEV, QA, BA...).

Ví dụ: An có system role là `EMPLOYEE` (An không có quyền vào trang quản trị HR), nhưng An là
**PM của project "Website Bán hàng"**. Khi có yêu cầu phân bổ nhân sự vào project này, hệ thống
phải gửi cho **An** duyệt — dù An chỉ là `EMPLOYEE`.

Vì sao phải tách? Nếu gộp chung, ta sẽ phải tạo system role `PM` cho An, và khi đó An có quyền PM
ở **mọi** project, hoặc phải tạo role kiểu `PM_PROJECT_1`, `PM_PROJECT_2`... — sai và không mở
rộng được. Cách đúng: quyền chức năng lấy từ system role, còn "ai duyệt cái gì" lấy từ business
role tại thời điểm đó.

### A.4. Quy trình phê duyệt (approval workflow)

Một đơn (nghỉ phép, điều chuyển, phân bổ) không phải là một bản ghi được sửa tùy ý, mà là một
**máy trạng thái** (state machine): đơn chỉ được chuyển giữa các trạng thái theo những đường đi cho
phép.

Ví dụ trạng thái của đơn nghỉ phép:

```
           gửi đơn                duyệt bước cuối
 DRAFT ───────────► PENDING ──────────────────────► APPROVED
   │                  │  │                              │
   │ xóa nháp         │  │ từ chối (bắt buộc ghi lý do)  │ hủy (trước ngày nghỉ)
   ▼                  │  ▼                              ▼
(xóa)                 │ REJECTED                    CANCELLED
                      │                          (hoàn lại ngày phép)
                      │ người tạo rút đơn
                      ▼
                  WITHDRAWN
```

`PENDING` có thể gồm **nhiều bước**. Mỗi bước có một "người duyệt" được **xác định tự động** theo
quy tắc (gọi là *approver resolver*), không chọn tay:

| Loại người duyệt | Cách hệ thống tìm ra người đó |
|---|---|
| `DIRECT_MANAGER` | Quản lý trực tiếp của người tạo đơn (theo lịch sử công tác hiện hành) |
| `DEPARTMENT_MANAGER` | `manager_id` của phòng ban mà nhân viên đang thuộc |
| `HR` | Bất kỳ ai có system role `HR` (ai duyệt trước thì bước đó xong) |
| `PROJECT_MANAGER` | Thành viên có `role = PM` của project liên quan |

Ví dụ: Bình xin nghỉ phép năm 5 ngày → theo chính sách, nghỉ trên 3 ngày cần 2 bước:
(1) `DIRECT_MANAGER` = chị Hoa, (2) `HR`. Chị Hoa duyệt → đơn chuyển sang bước 2 và HR nhận thông
báo. HR duyệt → `APPROVED`, trừ 5 ngày phép, gửi thông báo cho Bình. Bất kỳ lúc nào, Bình cũng thấy
đơn đang ở bước nào và ai đang cần duyệt.

Thay vì viết code riêng cho từng loại đơn, ta xây **một bộ máy duyệt dùng chung** (generic approval
engine). Nghỉ phép, điều chuyển, phân bổ... đều dùng chung bộ máy này. Các bước duyệt được **cấu
hình bằng dữ liệu**:

```
approval_policies        (request_type = LEAVE, điều kiện: số ngày > 3)
  └─ approval_policy_steps  (bước 1: DIRECT_MANAGER, bước 2: HR)

approval_requests        (loại đơn, id đơn gốc, người tạo, trạng thái, bước hiện tại)
  └─ approval_actions       (bước, người duyệt, APPROVE/REJECT, ghi chú, thời điểm)
```

Các trường hợp biên cần xử lý (và nên ghi vào tài liệu đặc tả):

- Người tạo đơn **chính là** người duyệt của bước đó (ví dụ trưởng phòng tự xin nghỉ) → bỏ qua bước
  đó, chuyển lên cấp trên hoặc HR.
- Không tìm được người duyệt (phòng ban chưa có trưởng phòng) → chuyển cho HR.
- Hủy đơn **đã duyệt** → phải hoàn lại tác động (cộng lại ngày phép, kết thúc phân bổ).

### A.5. Audit / history

Audit log trả lời ba câu hỏi: **ai** làm, **lúc nào**, **dữ liệu trước và sau** là gì. Mỗi thay
đổi quan trọng (duyệt đơn, đổi phòng ban, đổi chức vụ, sửa số dư phép, phân bổ) sinh ra một bản ghi
**chỉ được thêm, không được sửa/xóa**:

```json
{
  "entityType": "EMPLOYEE_ASSIGNMENT",
  "entityId": 42,
  "action": "TRANSFER_APPROVED",
  "actorId": 7,
  "occurredAt": "2026-11-03T09:15:00+07:00",
  "before": { "departmentId": 2, "positionId": 5 },
  "after":  { "departmentId": 3, "positionId": 5 },
  "reference": "approval_request#118"
}
```

Lưu ý: `approval_actions` đã là lịch sử của từng đơn. Audit log là lịch sử **chung** cho toàn hệ
thống, dùng cho màn hình "Lịch sử thay đổi" và trả lời các câu hỏi kiểu "Ai đã đổi phòng ban của
Bình?".

### A.6. Dữ liệu có ngày hiệu lực (effective dating)

Nhiều thông tin của nhân viên **thay đổi theo thời gian**: phòng ban, chức vụ, quản lý trực tiếp,
phân bổ project. Nếu chỉ lưu một cột `department_id` trong bảng `employees` rồi ghi đè, ta mất lịch
sử và không trả lời được câu hỏi "Tháng 3 Bình thuộc phòng nào?".

Cách làm: lưu thành các **dòng có khoảng hiệu lực**:

| employee | department | position | manager | effective_from | effective_to |
|---|---|---|---|---|---|
| Bình | Backend | Junior Dev | Hoa | 2025-01-01 | 2026-10-31 |
| Bình | Platform | Middle Dev | Long | 2026-11-01 | *(null = hiện tại)* |

- "Lịch sử công tác" = đọc các dòng này theo thứ tự.
- Điều chuyển/thăng chức được duyệt = **đóng** dòng cũ (`effective_to`) và **mở** dòng mới, chứ
  không sửa dòng cũ.
- Điều chuyển có thể có ngày hiệu lực **trong tương lai** (duyệt hôm nay, áp dụng từ ngày 1 tháng
  sau).

Phân bổ project (A.7) cũng có `from/to` theo cùng nguyên tắc này.

### A.7. Điều phối nhân lực: nhu cầu, phân bổ và mức tải

Đây là luồng chính của đề tài. Luồng điều phối đầy đủ gồm 4 bước:

```
① PM khai báo NHU CẦU NHÂN LỰC  ──►  ② Tìm người phù hợp (thủ công hoặc AI gợi ý)
        (vị trí, skill, %, thời gian)                │
                                                    ▼
④ Theo dõi MỨC TẢI / xung đột     ◄──  ③ Tạo PHÂN BỔ, đi qua quy trình duyệt hai bên
   (vượt tải, trùng nghỉ phép)
```

**Nhu cầu nhân lực (staffing request):** PM không chỉ "gán người", mà trước hết khai báo **cần gì**:

> *Project "Website Bán hàng" cần 1 Backend Developer, skill Java ≥ 3 và Spring Boot ≥ 3, **50%**
> thời gian, từ 01/12 đến 31/01.*

Một nhu cầu có trạng thái `OPEN` → `PARTIALLY_FILLED` → `FILLED` (hoặc `CANCELLED`). Mỗi phân bổ
được duyệt sẽ "lấp" một phần nhu cầu. Nhờ đó hệ thống trả lời được câu hỏi "project nào đang
thiếu người?", và AI có đầu vào rõ ràng để gợi ý (C.2 ③).

**Phân bổ (allocation):** một nhân viên **thuộc** một phòng ban (do Department Manager quản lý)
nhưng có thể **làm việc cho** nhiều project (do PM quản lý). Phân bổ là bản ghi:

> *Bình làm cho project "Website Bán hàng", vai trò DEV, **60%** thời gian, từ 01/11 đến 31/12.*

**Vì sao cần hai bên đồng ý?** Department Manager "sở hữu" con người (phải đảm bảo phòng mình còn
đủ người làm việc khác), còn PM là người "cần" người. Quy trình mặc định:

```
PM tạo yêu cầu phân bổ ──► Department Manager của nhân viên đồng ý ──► (PM xác nhận) ──► ACTIVE
```

Nếu yêu cầu do Department Manager chủ động đề xuất thì đảo chiều: PM là người đồng ý. Cả hai trường
hợp đều chạy trên **cùng bộ máy duyệt** ở A.4.

**Phát hiện phân bổ vượt 100%:** với một nhân viên và một khoảng thời gian, cộng % của mọi phân bổ
`ACTIVE` (và đang chờ duyệt) **có giao nhau về thời gian**:

```
Bình:  Project A  60%  [01/11 ──────────── 31/12]
       Project B  50%            [01/12 ── 31/01]
                              ▲ từ 01/12 đến 31/12: 110% → cảnh báo vượt tải
```

Gợi ý quy ước: `> 100%` = vượt tải (hiển thị cảnh báo khi tạo/duyệt, người duyệt vẫn có thể quyết
định); `80–100%` = đầy; `< 80%` = còn trống. Thông tin này là nền tảng cho dashboard "ai đang quá
tải" và cho AI đề xuất nhân sự (phần C).

**Lịch khả dụng (availability/capacity view):** màn hình dạng lưới, mỗi dòng là một nhân viên, mỗi
cột là một tuần, ô được tô màu theo mức tải (trống/đầy/vượt), còn ngày nghỉ phép đã duyệt được
đánh dấu riêng. Đây là màn hình "điều phối" mà Department Manager và PM dùng nhiều nhất, và cũng là
màn hình nên dùng khi demo.

**Xung đột với nghỉ phép:** khi một đơn nghỉ phép được duyệt mà rơi vào thời gian nhân viên đang
được phân bổ cho project, hệ thống gửi thông báo cho PM của project đó (ví dụ: "Bình nghỉ 22–26/12,
đang phân bổ 60% cho project A"). Tính năng này rẻ (chỉ là một truy vấn giao nhau về thời gian + một
thông báo) nhưng thể hiện rõ việc nghỉ phép là đầu vào của điều phối.

### A.8. Các thuật ngữ AI

**LLM** (Large Language Model): mô hình ngôn ngữ như Claude, GPT, Gemini. Mô hình này **không biết
gì** về công ty hay dữ liệu của hệ thống, trừ khi ta đưa thông tin vào cho nó trong mỗi lần hỏi.

**RAG** (Retrieval-Augmented Generation, "tìm rồi mới trả lời"): dùng để hỏi đáp về **chính sách**.
1. Chia tài liệu chính sách (quy chế nghỉ phép, quy trình duyệt...) thành các đoạn nhỏ, chuyển mỗi
   đoạn thành một vector số (*embedding*) và lưu vào DB.
2. Khi người dùng hỏi, tìm vài đoạn có vector gần với câu hỏi nhất.
3. Đưa các đoạn đó cùng câu hỏi cho LLM, yêu cầu **chỉ trả lời dựa trên các đoạn này** và trích dẫn
   nguồn. Không tìm thấy thông tin thì trả lời "không có trong quy định".

**Tool-calling** (gọi công cụ): dùng để hỏi đáp về **dữ liệu**. Ta khai báo cho LLM một danh sách
"công cụ" (thực chất là các hàm Java), ví dụ `getMyLeaveBalance()` hoặc
`getPendingApprovalsForMe()`. Khi người dùng hỏi "Tôi còn bao nhiêu ngày phép?", LLM quyết định gọi
`getMyLeaveBalance`. Backend chạy hàm đó **dưới danh nghĩa người đang đăng nhập**, trả kết quả cho
LLM, và LLM diễn đạt lại thành câu trả lời.

**Vì sao không dùng text-to-SQL** (cho LLM tự viết câu SQL rồi chạy)? Vì LLM có thể sinh ra câu SQL
đọc dữ liệu ngoài quyền của người hỏi (ví dụ lương của người khác), và rất khó kiểm soát. Với
tool-calling, mỗi công cụ gọi qua service đã có sẵn kiểm tra quyền, nên AI **không thể** thấy nhiều
hơn những gì người hỏi được phép thấy.

---

## Phần B. Vấn đề của phạm vi hiện tại (file 00)

Nguồn lực thực tế: 3 người × 8 tuần ≈ **24 người-tuần**, cho **cả backend lẫn frontend**, trừ
khoảng 1 tuần cuối để viết báo cáo và chuẩn bị demo. Đối chiếu với file 00:

1. **Core quá rộng.** File 00 có 9 nhóm core. Riêng tiền lương, KPI/đánh giá, bộ máy duyệt và phân
   bổ nhân sự, mỗi phần đã có độ phức tạp ngang một đồ án nhỏ. Làm hết sẽ dẫn đến module nào cũng
   nông, trái với mục tiêu "đi sâu nghiệp vụ" của chính file 00.
2. **Mâu thuẫn "một doanh nghiệp cụ thể nhưng chưa có chính sách".** Lý do chọn single-tenant là để
   có chính sách cụ thể, nhưng mục 3 lại để chính sách "làm rõ sau". Không có chính sách thì phải
   làm phần cấu hình tổng quát, tức là quay lại độ khó của multi-tenant. Phần AI tra cứu chính sách
   cũng không có dữ liệu nguồn.
3. **Chưa quyết định cách làm quy trình duyệt** (viết cứng cho từng loại đơn hay dùng bộ máy chung).
   Đây là quyết định kiến trúc ảnh hưởng tới nhiều module nhất.
4. **AI phụ thuộc vào module mở rộng.** "Ai đang quá tải" cần worklog, "đề xuất theo skill" cần
   skill; cả hai đều nằm ở nhóm mở rộng. Chấm công chỉ đo *có mặt*, không đo *khối lượng việc*.
5. **Chấm công khuôn mặt lệch trọng tâm và có rủi ro pháp lý.** Đây là bài toán thị giác máy tính
   (cần chống giả mạo bằng ảnh), và dữ liệu sinh trắc học là **dữ liệu cá nhân nhạy cảm** theo quy
   định bảo vệ dữ liệu cá nhân của Việt Nam.
6. **Thiếu các nghiệp vụ nền.** Chưa có ca làm việc/ngày lễ (không có thì không xác định được đi trễ,
   không tính được số ngày nghỉ), dữ liệu có ngày hiệu lực (A.6), quy tắc hủy đơn đã duyệt, quy tắc
   vượt tải khi phân bổ.
7. **Thiếu các yếu tố quản lý dự án:** quy mô nhóm, mốc thời gian, tiêu chí hoàn thành; mục
   "Dashboard và báo cáo" chưa nói rõ gồm những báo cáo nào.

---

## Phần C. Phạm vi đề xuất sau điều chỉnh

### C.1. Bảng phân loại

| Mức | Nội dung |
|---|---|
| **Bắt buộc – nền tảng** | Đăng nhập JWT + phân quyền theo 4 system role + giới hạn dữ liệu theo vai trò; Tổ chức (phòng ban, team, chức vụ); Hồ sơ nhân viên + hợp đồng (chỉ lưu thông tin: loại, thời hạn, file) + lịch sử công tác có ngày hiệu lực; Thông báo trong ứng dụng; Audit log |
| **Bắt buộc – quy trình** | **Bộ máy duyệt dùng chung** (A.4); Nghỉ phép: loại phép, số dư, nghỉ nửa ngày, hủy đơn đã duyệt, lịch ngày lễ; Điều chuyển/thăng chức qua quy trình duyệt (A.6) |
| **Bắt buộc – điều phối** *(trọng tâm)* | Project + thành viên + vai trò trong project; **Nhu cầu nhân lực** của project (vị trí, skill, %, thời gian, trạng thái lấp đầy); Phân bổ % theo thời gian, cần hai bên đồng ý, cảnh báo vượt tải; **Lịch khả dụng** dạng lưới theo tuần; Thông báo cho PM khi nghỉ phép trùng thời gian phân bổ (A.7); Skill tối thiểu (danh mục skill + level 1–5 cho mỗi nhân viên) |
| **Bắt buộc – AI** | Một **trợ lý AI chung** với ① tra cứu chính sách (RAG), ② hỏi đáp dữ liệu theo quyền (tool-calling), ③ gợi ý nhân sự cho nhu cầu nhân lực — chi tiết ở C.2. Mỗi thành viên sở hữu một phần (F.1) |
| **Nên có (nếu kịp)** | ④ AI hỗ trợ người duyệt (C.2); Dashboard điều phối 4–5 chỉ số: tỷ lệ phân bổ toàn công ty, số người vượt tải/còn trống, nhu cầu nhân lực đang mở, đơn đang chờ duyệt; Chấm công web đơn giản (1 ca cố định, check-in/out, đánh dấu đi trễ/về sớm, tổng hợp theo tháng) |
| **Ngoài phạm vi (ghi vào "Hướng phát triển" của báo cáo)** | Tiền lương/bảng lương; KPI/OKR/đánh giá hiệu suất; task/worklog; tuyển dụng/onboarding/offboarding; chấm công khuôn mặt; multi-tenant; gửi email |

### C.2. Các tính năng AI

Người dùng chỉ thấy **một trợ lý AI** (một khung chat), nhưng bên trong trợ lý có nhiều "năng lực".
Mỗi năng lực do một thành viên sở hữu (F.1). Trợ lý tự chọn năng lực phù hợp với câu hỏi (A.8,
tool-calling). Riêng ③ và ④ có thêm nút bấm trực tiếp trên màn hình nghiệp vụ.

| # | Năng lực | Ví dụ | Cách hoạt động | Phụ thuộc | Mức |
|---|---|---|---|---|---|
| ① | **Tra cứu chính sách** | "Nghỉ cưới được mấy ngày?", "Nghỉ 5 ngày thì ai duyệt?" | RAG trên bộ tài liệu chính sách ở phần D; câu trả lời kèm trích dẫn mục chính sách | Phần D (chính sách) | Bắt buộc |
| ② | **Hỏi đáp dữ liệu theo quyền** | Employee: "Tôi còn bao nhiêu ngày phép?", "Tôi đang ở project nào?". Manager: "Có đơn nào chờ tôi duyệt?", "Đội tôi ai đang vượt tải tháng 12?" | Tool-calling. Mỗi tool gọi service `application` của domain tương ứng dưới danh nghĩa người hỏi. **Chỉ có tool đọc, không có tool ghi** | Mọi domain | Bắt buộc |
| ③ | **Gợi ý nhân sự cho nhu cầu nhân lực** | PM mở một nhu cầu nhân lực đang `OPEN`, bấm "Gợi ý ứng viên", hoặc hỏi trợ lý: "Gợi ý 3 người cho vị trí Backend 50% từ 01/12 đến 31/01" | **Bước 1 – chấm điểm bằng quy tắc** (không dùng LLM, kết quả lặp lại được, dễ kiểm thử): lọc theo mức trống; điểm = 0,6 × độ khớp skill + 0,4 × mức trống. **Bước 2 – LLM giải thích** vì sao xếp hạng như vậy. Từ gợi ý, PM bấm "Tạo yêu cầu phân bổ" → đi qua quy trình duyệt bình thường | Skill, nhu cầu nhân lực, phân bổ, nghỉ phép | Bắt buộc |
| ④ | **Hỗ trợ người duyệt** | Manager mở một đơn nghỉ phép hoặc yêu cầu phân bổ, thấy khung "AI tóm tắt": *"Bình còn 7 ngày phép. Thời gian nghỉ trùng phân bổ 60% ở project A (PM: An). Trong team đã có 2/6 người nghỉ cùng tuần."* | Gom dữ liệu bằng chính các tool của ②, sau đó LLM tóm tắt và nêu điểm cần lưu ý. **Không** đưa ra quyết định duyệt hay từ chối | ②, A.7 | Nên có |

Cách tính chi tiết cho ③ (để nhóm chốt):

- **Mức trống** trong khoảng thời gian = 100% − (tổng % phân bổ cao nhất tại một thời điểm trong
  khoảng đó). Trừ thêm theo tỷ lệ số ngày nghỉ phép đã duyệt trong khoảng.
- **Độ khớp skill** = trung bình của `min(level thực tế / level yêu cầu, 1)` trên các skill mà vị trí
  yêu cầu.
- Loại khỏi danh sách những người có mức trống < % yêu cầu (hoặc vẫn hiển thị kèm cảnh báo).

Nhờ cách tách này, phần "thông minh" của ③ **kiểm thử được bằng unit test**, còn LLM chỉ đóng vai
trò diễn giải. Hướng làm này cũng đúng với nguyên tắc ở mục 8 của file 00: AI chỉ đề xuất, không
quyết định.

### C.3. Vì sao cắt các phần còn lại

- **Tiền lương:** cần chính sách tính lương, thuế và bảo hiểm (file 00 đã loại phần pháp lý), cộng
  với chạy kỳ, chốt kỳ, phiếu lương. Phần này nặng, và không thuộc "quản lý và điều phối nhân lực"
  theo đúng tên đề tài.
- **KPI/đánh giá hiệu suất:** cần chu kỳ đánh giá, mẫu đánh giá, tự đánh giá và quản lý đánh giá.
  Đây là một module độc lập, không phục vụ luồng chính. Đưa vào hướng phát triển.
- **Task/worklog:** đo mức tải bằng **% phân bổ** thay cho worklog là đủ cho đồ án và đơn giản hơn
  nhiều.
- **Chấm công:** giữ ở mức "nên có" vì đây là tính năng HR quen thuộc khi demo, nhưng không có tính
  năng bắt buộc nào phụ thuộc vào nó.

### C.4. Ảnh hưởng đến cấu trúc package (`docs/01` mục 2)

| Package | Trạng thái mới |
|---|---|
| `common`, `identity`, `organization`, `employee`, `leave`, `notification` | Core, giữ nguyên |
| `workforce` | Chuyển từ "mở rộng" thành **core**: domain "điều phối" (project, nhu cầu nhân lực, phân bổ, mức tải, skill). Giữ tên package `workforce` để không phải sửa quy ước |
| `ai` | Chuyển từ "mở rộng" thành **core**. Chia package con theo năng lực (xem phần E) để 3 người làm song song ít xung đột |
| `approval` *(mới)* | Bộ máy duyệt dùng chung. Các domain khác gọi qua service của `approval` |
| `audit` *(mới, hoặc đặt trong `common`)* | Ghi và tra cứu audit log |
| `attendance`, `reporting` | Nên có |
| `payroll`, `performance` | **Chưa tạo** |

---

## Phần D. Hồ sơ công ty giả định (bản nháp, chốt ở tuần 1)

Hệ thống phục vụ "một doanh nghiệp cụ thể", vì vậy nhóm cần **tự định nghĩa doanh nghiệp đó** ngay
từ đầu. Bản nháp dưới đây là điểm xuất phát; các con số được chọn để demo được đủ các nhánh của quy
trình, **không phải** quy định pháp luật thực tế.

**Công ty:** công ty phần mềm khoảng 60 nhân viên.

**Cơ cấu:** Ban Giám đốc; phòng Nhân sự (HR); phòng Kỹ thuật (team Backend, team Frontend, team
QA); phòng Kinh doanh. Có 6–8 project chạy song song, mỗi project có 1 PM.

**Lịch làm việc:** thứ 2 – thứ 6, 08:30 – 17:30, nghỉ trưa 12:00 – 13:00. Ngày lễ do HR khai báo
theo năm.

**Loại phép:**

| Loại | Số ngày/năm | Trừ quỹ phép năm | Ghi chú |
|---|---|---|---|
| Phép năm | 12 | Có | Được nghỉ nửa ngày; tối đa 5 ngày phép tồn chuyển sang quý 1 năm sau |
| Nghỉ ốm | không giới hạn | Không | Trên 2 ngày cần đính kèm giấy tờ |
| Nghỉ cưới | 3 | Không | |
| Nghỉ tang | 3 | Không | |
| Nghỉ không lương | không giới hạn | Không | Luôn cần HR duyệt |

**Ma trận phê duyệt:**

| Loại yêu cầu | Điều kiện | Các bước |
|---|---|---|
| Nghỉ phép | ≤ 3 ngày | Quản lý trực tiếp |
| Nghỉ phép | > 3 ngày, hoặc nghỉ không lương | Quản lý trực tiếp → HR |
| Điều chuyển / thăng chức | — | Quản lý hiện tại → HR |
| Phân bổ vào project | PM tạo | Department Manager của nhân viên |
| Phân bổ vào project | Department Manager tạo | PM của project |

**Danh mục skill (10–15 mục):** Java, Spring Boot, React, Next.js, PostgreSQL, Docker, Kiểm thử tự
động, Kiểm thử thủ công, Phân tích nghiệp vụ, UI/UX, DevOps, Quản lý dự án... Level từ 1 (cơ bản)
đến 5 (chuyên gia).

> Bộ chính sách này cần được viết lại thành tài liệu văn bản hoàn chỉnh (ví dụ
> `docs/policies/*.md`), vì đây cũng là **dữ liệu nguồn cho AI ①**.

---

## Phần E. Kiến trúc AI đề xuất

```
Frontend: khung chat chung            Nút "Gợi ý ứng viên" / khung "AI tóm tắt"
   │ POST /api/ai/chat (JWT)             │ POST /api/ai/staffing-suggestions, /api/ai/approval-summaries
   ▼                                     ▼
ai/api ──► ai/application/core  (trợ lý chung: LLM + danh sách tool + ghi log)       [TV1]
             │  LLM tự chọn tool phù hợp với câu hỏi
             ├─ searchPolicy ─────────► ai/application/policy (pgvector → đoạn chính sách)  [TV2]
             ├─ tool employee/org ────► employee/application, organization/application   [TV1]
             ├─ tool leave/approval ──► leave/application, approval/application           [TV2]
             └─ tool điều phối ───────► workforce/application (mức tải, nhu cầu, chấm điểm) [TV3]
                                         (mọi service đều kiểm tra quyền như API thường)
```

Gợi ý cấu trúc package `ai/` (vẫn giữ 3 tầng `api`/`application`/`domain` theo `docs/01`, chỉ
chia thêm package con trong `application/` để mỗi người làm ở thư mục riêng):

```
ai/
├── api/                    # ChatController, StaffingSuggestionController, ApprovalSummaryController
├── application/
│   ├── core/               # TV1 – cấu hình LLM, AssistantService, đăng ký tool, ghi log, prompt hệ thống
│   ├── policy/             # TV2 – nạp tài liệu chính sách, chia đoạn, embedding, tìm kiếm, tool searchPolicy
│   ├── tools/              # Mỗi file một domain, do chủ domain viết:
│   │                       #   EmployeeTools, OrganizationTools (TV1); LeaveTools, ApprovalTools (TV2);
│   │                       #   WorkforceTools (TV3)
│   ├── staffing/           # TV3 – gọi chấm điểm của workforce, nhờ LLM giải thích (③)
│   └── approvalassist/     # TV2 – tóm tắt đơn cho người duyệt (④, nếu kịp)
└── domain/                 # Bảng ai_chat_logs, policy_chunks (vector)
```

Lưu ý: **phần chấm điểm của ③ nằm ở `workforce/application`**, không nằm trong `ai/`. Đây là logic
nghiệp vụ thuần, không cần LLM; `ai/` chỉ gọi sang để lấy kết quả rồi giải thích.

- **Framework:** Spring AI, toàn bộ đặt trong package `ai/`. Spring AI hỗ trợ nhiều nhà cung cấp
  LLM, nên đổi nhà cung cấp không ảnh hưởng đến các domain khác.
- **Giao ước chung cho tool** (TV1 chốt ở tuần 2–3): mỗi tool là một method có mô tả rõ ràng (LLM
  đọc mô tả để quyết định có gọi hay không), chỉ đọc dữ liệu, trả về DTO gọn (không trả nguyên
  entity), và luôn đi qua service `application` có kiểm tra quyền.
- **Vector store:** extension **pgvector** trên PostgreSQL đang dùng. Không thêm hạ tầng riêng.
  Thêm bằng một migration Flyway.
- **Nhà cung cấp LLM và mô hình embedding:** chốt ở tuần 1, dựa trên chi phí và hạn mức dùng thử.
  Cấu hình API key qua `application.yaml` (không commit, cập nhật `application.yaml.example`).
- **Phân quyền:** mỗi tool gọi service `application` của domain tương ứng. Tool không gọi thẳng
  repository, đúng quy tắc liên domain trong [`AGENTS.md`](../AGENTS.md). Service chạy với user hiện
  tại từ `SecurityContext`, nên AI tự động chịu cùng giới hạn dữ liệu với người hỏi.
- **Không có tool ghi dữ liệu.** Muốn hành động (tạo yêu cầu phân bổ...), frontend hiển thị nút để
  người dùng tự bấm, và yêu cầu đó đi qua quy trình duyệt thông thường.
- **Ghi log:** lưu câu hỏi, các tool đã gọi và thời gian phản hồi (không lưu dữ liệu nhạy cảm thừa).
  Log này dùng để demo và để viết phần đánh giá trong báo cáo.
- **Đánh giá chất lượng:** **mỗi thành viên** chuẩn bị khoảng 10–15 câu hỏi/tình huống mẫu kèm đáp
  án mong đợi cho năng lực mình sở hữu, chạy lại sau mỗi lần sửa prompt. Riêng ② phải có nhóm câu
  hỏi **cố tình hỏi dữ liệu ngoài quyền** (ví dụ Employee hỏi số dư phép của người khác) và kết quả
  mong đợi là bị từ chối. Kết quả đưa vào báo cáo.

---

## Phần F. Lộ trình 8 tuần và phân công

### F.1. Phân công theo domain

Theo nguyên tắc ở [`docs/01`](01-quy-uoc-du-an-va-cau-truc-file.md) mục 1: mỗi người sở hữu trọn
một số domain, làm cả backend lẫn frontend.

Nguyên tắc: **mỗi người sở hữu một mảng nghiệp vụ VÀ một năng lực AI gắn với mảng đó**. Như vậy
khi bảo vệ, cả 3 người đều trình bày được một phần AI của riêng mình, và phần AI đó dùng chính dữ
liệu do mình xây dựng, nên mỗi người hiểu sâu phần của mình.

| Thành viên | Nghiệp vụ sở hữu | Phần AI sở hữu |
|---|---|---|
| **TV1** | `common` (security, xử lý lỗi), `identity`, `organization`, `employee` (hồ sơ, hợp đồng, lịch sử công tác), `audit`, luồng điều chuyển/thăng chức | **Lõi trợ lý AI + ② hỏi đáp dữ liệu theo quyền:** cấu hình LLM, endpoint chat, cơ chế đăng ký tool, giao ước tool, ghi log, **khung chat trên frontend**; tool employee/org; **kiểm thử chống rò rỉ dữ liệu qua AI** (gắn với phần phân quyền do TV1 làm) |
| **TV2** | `approval` (bộ máy duyệt), `leave` (loại phép, số dư, ngày lễ), `notification`; chấm công nếu kịp | **① tra cứu chính sách (RAG):** viết tài liệu chính sách (phần D), nạp và chia đoạn, embedding, pgvector, trích dẫn nguồn; tool leave/approval; **④ hỗ trợ người duyệt** nếu kịp |
| **TV3** | `workforce`: project, thành viên, **nhu cầu nhân lực**, phân bổ, **lịch khả dụng**, skill, dashboard điều phối | **③ gợi ý nhân sự:** thuật toán chấm điểm + unit test, LLM giải thích, nút "Gợi ý ứng viên"; tool điều phối (mức tải, nhu cầu đang mở, ai vượt tải) |

Phần dùng chung: **tuần 1 cả nhóm cùng làm một bản thử nghiệm AI nhỏ** (gọi LLM, thử pgvector) để
cùng hiểu công nghệ và chọn nhà cung cấp. TV1 dựng lõi trợ lý ở tuần 3 để TV2, TV3 cắm năng lực của
mình vào từ tuần 5. Trước khi có lõi, TV2 và TV3 vẫn phát triển và kiểm thử phần của mình độc lập
(tìm kiếm chính sách và chấm điểm đều không phụ thuộc vào khung chat).

Khi viết báo cáo và slide, mỗi người viết mục AI của phần mình:

- TV1: kiến trúc trợ lý, tool-calling, cách đảm bảo phân quyền.
- TV2: RAG, cách chia đoạn, chất lượng trích dẫn.
- TV3: bài toán gợi ý nhân sự, công thức chấm điểm, vai trò của LLM.

### F.2. Mốc theo tuần

| Tuần | TV1 | TV2 | TV3 | Mốc chung |
|---|---|---|---|---|
| 1 | Khung security JWT, xử lý lỗi, layout FE | Thiết kế bảng bộ máy duyệt; viết nháp tài liệu chính sách | Thiết kế bảng project/nhu cầu/phân bổ | **Chốt phần D, ERD, quy ước API. Cả nhóm thử nghiệm AI, chọn LLM** |
| 2 | Tổ chức, nhân viên, hợp đồng | Lõi bộ máy duyệt + unit test | Project, thành viên, skill, nhu cầu nhân lực | |
| 3 | Lịch sử công tác, điều chuyển qua bộ máy duyệt; **lõi trợ lý AI + giao ước tool** | Nghỉ phép (đơn, số dư, ngày lễ) | Tạo yêu cầu phân bổ, tính % trống | |
| 4 | Audit log, màn hình lịch sử; **khung chat FE** | Thông báo, hủy đơn đã duyệt, báo PM khi nghỉ phép trùng phân bổ | Duyệt phân bổ hai bên, cảnh báo vượt tải, lịch khả dụng | **Demo giữa kỳ: toàn luồng điều phối + chat hỏi đáp đơn giản** |
| 5 | **②** tool employee/org, gắn quyền theo người hỏi | **①** nạp tài liệu chính sách, tìm kiếm pgvector | **③** thuật toán chấm điểm + unit test | |
| 6 | **②** kiểm thử rò rỉ dữ liệu qua AI; màn hình tự phục vụ | **①** trích dẫn nguồn, tool searchPolicy; tool leave/approval | **③** LLM giải thích, nút "Gợi ý ứng viên"; tool điều phối | |
| 7 | Dữ liệu mẫu (60 nhân viên), kiểm thử phân quyền | **④** (nếu kịp) / chấm công (nếu kịp) | Dashboard điều phối | **Mỗi người chạy bộ câu hỏi đánh giá AI của mình. Dừng thêm tính năng cuối tuần 7** |
| 8 | Sửa lỗi, báo cáo | Sửa lỗi, báo cáo | Sửa lỗi, báo cáo | **Kịch bản demo, slide (mỗi người trình bày phần AI của mình)** |

---

## Phần G. Rủi ro và phương án dự phòng

| Rủi ro | Dấu hiệu | Phương án |
|---|---|---|
| Bộ máy duyệt tốn quá nhiều thời gian | Hết tuần 2 chưa duyệt được đơn nhiều bước | Cố định tối đa 2 bước, viết cứng phần chọn người duyệt, nhưng **vẫn giữ** bảng `approval_requests`/`approval_actions` chung |
| AI ③ không kịp | Hết tuần 6 chưa xong phần chấm điểm | Giữ phần chấm điểm, bỏ phần LLM giải thích (hoặc ngược lại, chỉ lọc theo mức trống) |
| Lõi trợ lý (TV1) trễ, làm nghẽn phần AI của TV2/TV3 | Hết tuần 3 chưa có endpoint chat gọi được tool | Chốt giao ước tool ngay từ tuần 1–2. TV2/TV3 kiểm thử năng lực của mình qua API riêng (tìm kiếm chính sách, gợi ý ứng viên), sau đó mới cắm vào khung chat |
| Ba người cùng sửa `ai/` gây xung đột code | Nhiều conflict khi merge | Mỗi người chỉ sửa package con của mình (phần E); file dùng chung trong `ai/application/core` chỉ TV1 sửa, người khác sửa qua PR |
| LLM trả lời sai/bịa | Bộ câu hỏi đánh giá có tỷ lệ sai cao | Siết prompt "chỉ trả lời dựa trên ngữ cảnh", bắt buộc trích dẫn, thêm câu trả lời "không tìm thấy" |
| Chi phí/hạn mức LLM | Hết hạn mức dùng thử | Dùng mô hình rẻ khi phát triển, lưu sẵn embedding, chỉ dùng mô hình tốt khi demo |
| Chậm tiến độ chung | Demo tuần 4 không chạy được toàn luồng | Họp đánh giá lại: cắt "nên có" trước, sau đó giảm frontend phần cấu hình (dùng dữ liệu mẫu thay cho màn hình quản trị) |

---

## Phần H. Việc cần làm ngay (tuần 1)

- [ ] Cả nhóm đọc và thống nhất tài liệu này. **Xác nhận với giảng viên hướng dẫn** việc đưa tiền
  lương và KPI ra khỏi phạm vi.
- [ ] Chốt hồ sơ công ty (phần D) và viết thành tài liệu chính sách hoàn chỉnh.
- [ ] Vẽ ERD cho các bảng core: tổ chức, nhân viên, lịch sử công tác, bộ máy duyệt, nghỉ phép,
  project, nhu cầu nhân lực, phân bổ, skill, audit.
- [ ] Cả 3 người cùng làm bản thử nghiệm AI: chọn nhà cung cấp LLM và mô hình embedding, tạo API
  key, gọi thử Spring AI + pgvector. Thống nhất giao ước tool (phần E).
- [ ] Chốt phân công TV1/TV2/TV3 theo F.1 (ai nhận phần nào).
- [ ] Tìm lại file `dac-ta-yeu-cau-hrms-chi-tiet.md`. File này được `docs/01` mục 1 tham chiếu nhưng
  hiện không có trong thư mục `hr-workforce`.
- [ ] Sau khi chốt: cập nhật `docs/00` (tên đề tài "Hệ thống quản lý và điều phối nhân lực" và
  phạm vi) và `docs/01` mục 2 (danh sách package) **ở cả hai repo** theo phần C.4.
