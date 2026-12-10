# Đặc tả thống nhất: điều phối công việc (dự án, việc, sprint, giờ làm)

> Viết cho: Quang, Trường, Cường. Bản 07/11/2026, sau khi đối chiếu nhánh `feature/project-tasks-worklog` với
> `quangnn/feature/project` và `quangnn/feature/projects-ui`. Hai nhánh đã merge vào `feature/project-tasks-worklog`,
> commit của Quang giữ nguyên.
>
> **Trạng thái: đề xuất, chờ thống nhất.** Điểm chưa chốt ở [mục 13](#13-điểm-cần-xem-thêm).
>
> Liên quan: góp ý của Quang [`du-an-task-worklog-gop-y.md`](du-an-task-worklog-gop-y.md); phần dự án và quyền ở
> [README module `project`](../../src/main/java/com/hrmworkforce/backend/modules/project/README.md). Ba file `du-an-task-worklog*.md` giữ
> phần nghiên cứu Jira, NCC và phần sau demo.

## 1. Mục tiêu

Hệ thống trả lời: **giao việc này cho ai là hợp lý, và kế hoạch có còn thực tế không?**

Câu hỏi "sao không dùng Jira?": Jira mạnh ở luồng việc của đội phần mềm, nhưng không biết ai nghỉ phép ngày nào, kỹ năng nào
đã được xác nhận. Hệ thống này có sẵn các dữ liệu đó.

| Nhóm | Tính năng | Vai trò |
|---|---|---|
| Nền tảng, học từ Jira | Mã việc `HRM-12`, List, Board, Sprint, panel chi tiết, bình luận, lịch sử | Đủ dùng, không cạnh tranh với Jira |
| **Khác biệt** | Năng lực từ lịch văn phòng và đơn nghỉ đã duyệt; cảnh báo việc rủi ro; gợi ý giao lại theo kỹ năng và giờ trống | Lý do module tồn tại |
| **Cho AI sau này** | Lịch sử mọi thay đổi, ước lượng và thực tế | Lưu từ đầu vì không tính ngược lại được |

Không làm: trường tự tạo, workflow tuỳ biến, JQL, automation, tích hợp Git, Gantt kéo thả.

## 2. Quyết định dự kiến chốt

| # | Điểm | Đề xuất |
|---|---|---|
| 1 | Phạm vi | Hướng tới mức B: có List, Board, Sprint, log giờ, năng lực |
| 2 | Ai tạo dự án | Trưởng phòng cho phòng mình, giám đốc mọi phòng. HR không tạo, Admin gỡ rối |
| 3 | Ai xem | Mọi nhân viên xem thông tin chung và người tham gia. Mô tả, task, % phân bổ chỉ người liên quan |
| 4 | Quyền quản lý | PM sửa thông tin vận hành. Trưởng phòng chủ quản, giám đốc đổi PM, loại, tính phí, đóng dự án |
| 5 | Lưu PM | Một dòng `project_members`, có lịch sử theo ngày |
| 6 | Đội dự án | **Không có bảng đội.** Khi thêm người, chọn nguồn là team tổ chức hoặc dự án cũ rồi tick từng người |
| 7 | Thông tin bắt buộc | Có phòng chủ quản, văn phòng chủ quản, ngày bắt đầu |
| 8 | Đóng dự án | Chỉ đọc, mọi người rời dự án, không mở lại. Thêm điều kiện: không còn việc đang mở |
| 9 | Dữ liệu việc | Giữ lịch sử `work_item_history`, có task chung (`is_common`) |
| 10 | Phụ trách | Theo bảng chia việc ở mục 15 |
| 11 | Cách làm nhánh | Nhánh chung để thống nhất lần này; từ sau theo `docs/02`, PR nhỏ vào `main` |

### Vì sao không có bảng đội

Đã cân nhắc bảng đội riêng kiểu Jira, rồi bỏ vì hai vấn đề:

| Cách | Vấn đề |
|---|---|
| Gắn trực tiếp đội vào dự án | Đội đổi người thì dự án đổi theo; dự án mới cần ít người hơn phải sửa cả đội |
| Gắn bản sao | Phải có cơ chế đồng bộ; người vừa bớt khỏi dự án có thể bị thêm lại |

Nhu cầu thật chỉ là **chọn nhanh nhiều người**, nên làm bước chọn thay vì một bảng dữ liệu:

```
Thêm thành viên → chọn nguồn:  Team tổ chức   → hiện người của team, tick sẵn
                               Dự án khác     → hiện người của dự án đó, tick sẵn
                               Từng người     → tìm theo tên hoặc mã
               → bỏ tick người không cần → chọn % → xác nhận
```

Ví dụ: dự án mới của Lan chọn nguồn "Dự án HRM", hiện 6 người, bỏ tick An, xác nhận. Không phải sửa gì ở nơi khác.

## 3. Hai quan hệ

| | Quan hệ quản lý | Quan hệ làm việc |
|---|---|---|
| Trả lời câu hỏi | Báo cáo cho ai | Đang làm dự án nào |
| Lưu ở | `employees.team_id`, số lượng tối đa 1 | `project_members`, nhiều dự án |
| Ai quyết | HR | Trưởng phòng, PM |
| Dùng để | Duyệt đơn nghỉ, xác nhận kỹ năng | Giao việc, log giờ |

**Ranh giới:** duyệt đơn đi theo sơ đồ tổ chức, giao việc đi theo dự án. Vào dự án không đổi sếp trực tiếp. Một người có thể là
thành viên nhiều dự án và là PM nhiều dự án.

## 4. Quyền

Bảng quyền nằm một chỗ: `ProjectPermissionTable`. Frontend chỉ đọc `can` từ API.

| Hành động (`ProjectAction`) | PM | Thành viên | Quan sát | Trưởng phòng chủ quản, giám đốc | HR | Admin |
|---|---|---|---|---|---|---|
| Xem thông tin chung, người tham gia | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| `VIEW_TASK_CONTENT`: mô tả, việc, bình luận | ✓ | ✓ | ✓ | ✓ | – | ✓ |
| `VIEW_ALLOCATION`: % của mọi người | ✓ | – | – | ✓ | ✓ | ✓ |
| `EDIT_DETAILS`: tên, mô tả, thời gian | ✓ | – | – | ✓ | – | ✓ |
| `MANAGE_SETTINGS`: đổi PM, phòng, loại, tính phí | – | – | – | ✓ | – | ✓ |
| `CLOSE` | – | – | – | ✓ | – | ✓ |
| `MANAGE_OBSERVERS` | ✓ | – | – | ✓ | – | ✓ |
| `MANAGE_MEMBERS`: thêm, bớt thành viên (tạm, tới khi có 3.4) | ✓ | – | – | ✓ | – | ✓ |
| `CREATE_TASK` | ✓ | ✓ | – | ✓ | – | ✓ |
| `EDIT_ANY_TASK`: sửa, huỷ, xoá, giao lại mọi việc | ✓ | – | – | ✓ | – | ✓ |
| `COMMENT` | ✓ | ✓ | ✓ | ✓ | – | ✓ |
| `MANAGE_SPRINT` | ✓ | – | – | ✓ | – | ✓ |
| `LOG_WORK` | ✓ | ✓ | – | – | – | – |

- Thành viên sửa và đổi trạng thái được việc **mình tạo hoặc được giao**. Không huỷ, không xoá.
- HR xem tổng quan và năng lực nhờ `VIEW_ALLOCATION`, không có tên việc.
- Năng lực, ngày nghỉ của từng người chỉ người có `VIEW_ALLOCATION` xem. Cảnh báo rủi ro và gợi ý giao lại chỉ người có
  `EDIT_ANY_TASK` xem, vì có ngày nghỉ của từng người.
- Ghi chú worklog chỉ người log và người có `EDIT_ANY_TASK` đọc được. Người khác thấy tên và số giờ.
- Dự án đã đóng: mọi thao tác ghi trả `PROJECT_CLOSED`, kể cả xoá giờ đã log.

Bảng trên theo **tư cách trên dự án**, không theo role. Cách tư cách suy ra từ role và sơ đồ tổ chức: `docs/08-vai-tro-va-phan-quyen.md`.

## 5. User story

| # | Là | Tôi muốn | Tiêu chí chấp nhận |
|---|---|---|---|
| US1 | Trưởng phòng | Tạo dự án cho phòng mình, chỉ định PM | Phòng khác nhận `PROJECT_CREATE_FORBIDDEN`. Trưởng team, HR, Employee không tạo được, trừ khi người đó là trưởng phòng |
| US1a | Giám đốc | Tạo dự án cho mọi phòng | Chọn được phòng bất kỳ |
| US1b | Admin | Tạo dự án khi phòng trống trưởng | Chỉ để gỡ rối, không phải luồng hằng ngày |
| US2 | PM, trưởng phòng chủ quản, giám đốc | Thêm người từ team tổ chức hoặc dự án cũ | Bỏ tick được từng người; người đã ở dự án được đánh dấu. Thành viên, quan sát, HR nhận 403. Tạm, thay bằng 3.4 |
| US2a | PM, trưởng phòng chủ quản, giám đốc | Thêm, bớt người quan sát | Người quan sát không nhận việc, không log giờ |
| US2b | Trưởng phòng chủ quản, giám đốc | Đổi PM | PM cũ rời dự án, việc đang mở của họ về "chưa giao" |
| US3 | PM | Bớt thành viên | Việc đang mở của người đó về "chưa giao" |
| US4 | PM, thành viên | Tạo, sửa việc | Mã tăng dần theo dự án, không trùng khi tạo đồng thời |
| US5 | Nhân viên | Xem việc của tôi trên mọi dự án | Gom quá hạn, tuần này, sau đó, không có hạn |
| US6 | Thành viên | Kéo việc trên Board | Trình duyệt khác thấy sau khoảng 1–3 giây (tín hiệu WebSocket, `project/README.md` mục 7.8); mất kết nối thì tối đa 15 giây. Sửa cùng lúc thì người sau nhận 409 |
| US7 | Thành viên | Bình luận, xem lịch sử | Mọi thay đổi có người, thời điểm, giá trị cũ và mới |
| US8 | PM | Bật sprint, lập kế hoạch theo năng lực | Thanh năng lực trừ ngày nghỉ. Mỗi dự án 1 sprint đang chạy |
| US9 | PM | Xem tổng quan | 4 thẻ: chưa giao, ưu tiên cao, trễ hạn, bị chặn |
| US10 | PM | Thấy cảnh báo khi người làm nghỉ | Đơn nghỉ duyệt xong, cảnh báo hiện ở lần tải sau |
| US11 | PM | Được gợi ý người thay thế | Danh sách có lý do. Hệ thống không tự giao |
| US12 | Thành viên | Log giờ trên việc | Chặn theo mục 7.4. Giờ còn lại tự trừ, log cùng lúc không mất giờ |
| US13 | HR | Xem dự án ở mức tổng quan | Không đọc được nội dung việc |
| US14 | Sếp trực tiếp | Vẫn duyệt đơn theo sơ đồ tổ chức | Luồng duyệt không đổi |
| US15 | PM | Không bị mất việc khi có người nghỉ | Nghỉ việc: rời dự án, việc về "chưa giao". Nghỉ dài hạn: hiện cảnh báo, không giao thêm |
| US16 | PM | Không xoá nhầm dữ liệu | Có xác nhận. Chỉ xoá được việc mới tạo, chưa có giờ, việc con, bình luận; việc khác huỷ để giữ lịch sử |

## 6. Luồng

### 6.1. Từ tổ chức tới việc

```mermaid
flowchart LR
    H[Trưởng phòng tạo dự án, chỉ định PM] --> A[PM thêm người từ team hoặc dự án cũ]
    A --> T[Tạo việc, ước lượng, giao người]
    T --> W[Đổi trạng thái, bình luận, log giờ]
    W --> O[Tổng quan, năng lực, metric]
    O --> C[Trưởng phòng đóng dự án]
```

### 6.2. Điểm nhấn demo: đơn nghỉ ảnh hưởng tới việc

```mermaid
sequenceDiagram
    actor An
    actor Binh as Bình (sếp trực tiếp)
    actor Lan as Lan (PM)
    participant L as leave
    participant P as project
    An->>L: Xin nghỉ 12–13/11
    Binh->>L: Duyệt ở /approvals
    Lan->>P: Mở Tổng quan
    Note over Lan,P: Trang mở sẵn từ trước: cảnh báo hiện sau tối đa 60 giây<br/>(duyệt đơn nghỉ không phát tín hiệu realtime của bảng việc)
    P->>L: approvedLeaveDays(người làm)
    P-->>Lan: Cảnh báo HRM-12 hạn 12/11 trùng ngày nghỉ của An
    Lan->>P: Xem gợi ý thay thế
    P-->>Lan: Chi: đủ kỹ năng, trống 16 giờ, không nghỉ
    Lan->>P: Giao lại cho Chi
    P-->>Lan: Hết cảnh báo, lịch sử ghi lần đổi người
```

### 6.3. Trạng thái việc

```mermaid
stateDiagram-v2
    [*] --> TODO
    TODO --> IN_PROGRESS
    IN_PROGRESS --> IN_REVIEW
    IN_REVIEW --> DONE
    DONE --> IN_PROGRESS: mở lại
    TODO --> CANCELLED: PM
    IN_PROGRESS --> CANCELLED: PM
    IN_REVIEW --> CANCELLED: PM
    CANCELLED --> TODO: PM
```

Giữa 4 trạng thái được chuyển tự do để kéo trên Board. `CANCELLED` cần `EDIT_ANY_TASK`.

| Khi | Hệ thống tự làm |
|---|---|
| Lần đầu sang `IN_PROGRESS` | Ghi `started_at` |
| Sang `DONE` | Ghi `completed_at`, giờ còn lại về 0 |
| Rời `DONE` | Xoá `completed_at`, còn lại = max(ước lượng − đã log, 0) |

**Bị chặn** không phải trạng thái: có việc chặn nó chưa xong thì là bị chặn. Liên kết cùng dự án, không tạo vòng.

### 6.4. Kanban và Scrum

Không có template cứng. Dự án nào cũng có Việc và Board. `sprint_enabled` bật thêm tab Sprint và bộ lọc sprint, đổi được về sau,
dữ liệu không mất.

| Thành phần | Kanban | Scrum |
|---|---|---|
| Lập kế hoạch | Việc vào liên tục | Chọn việc vào sprint |
| Dữ liệu việc, giờ | Giống nhau | Giống nhau |
| Thống kê | Thời gian hoàn thành, việc xong mỗi tuần, việc kẹt | Thêm tỉ lệ xong so với cam kết |
| Năng lực | Giờ trống theo tuần | Giờ năng lực của sprint so với giờ đã nhận |

Nộp tuần, duyệt giờ, OT không phụ thuộc cách làm này.

Vòng đời sprint: `PLANNED` → `ACTIVE` → `CLOSED`. Bắt đầu thì chụp `committed_minutes`. Đóng thì việc dở về backlog hoặc sprint
chỉ định.

## 7. Luật tính

### 7.1. Năng lực

Một ngày làm việc là 480 phút.

```
năng_lực(người, khoảng) = Σ ngày làm việc theo lịch văn phòng × 480 − phút nghỉ đã duyệt (cả ngày 480, nửa ngày 240)
tải(người, khoảng)      = Σ giờ còn lại của việc đang mở trên mọi dự án, có hạn trong khoảng
                          (việc quá hạn tính vào hôm nay, việc không hạn không tính)
```

Ví dụ: tuần 5 ngày, An nghỉ cả thứ Năm, năng lực là 32 giờ. An có 36 giờ việc hạn trong tuần thì quá tải 4 giờ.

Cờ: `OVERLOADED` (tải lớn hơn năng lực), `ON_LEAVE` (có ngày nghỉ), `IDLE` (tải dưới 20%).

### 7.2. Việc rủi ro

| Mã | Điều kiện | Mức |
|---|---|---|
| `DUE_ON_LEAVE` | Hạn rơi vào ngày người làm nghỉ cả ngày | Cao |
| `NOT_ENOUGH_TIME` | Năng lực từ hôm nay tới hạn nhỏ hơn giờ còn lại | Cao |
| `OVERDUE` | Đã quá hạn | Cao |
| `LEAVE_BEFORE_DUE` | Có ngày nghỉ từ hôm nay tới hạn | Vừa |
| `BLOCKED` | Bị việc khác chặn | Vừa |
| `ASSIGNEE_UNAVAILABLE` | Người làm đã rời dự án, nghỉ việc hoặc nghỉ dài hạn | Cao |

### 7.3. Gợi ý giao lại

Ứng viên là PM và thành viên còn làm, không nghỉ dài hạn, trừ người đang làm. Xếp theo: không nghỉ vào ngày hạn → số kỹ năng cần đạt được → giờ trống tới hạn
→ tên. Hệ thống không tự giao. Đây là chỗ AI-3 thay phần xếp hạng sau này.

### 7.4. Log giờ

| Luật | Giá trị | Lỗi |
|---|---|---|
| Bước | Chia hết cho 15 phút | `WORKLOG_STEP` |
| Ngày | Không tương lai, không quá 30 ngày, phải là ngày làm việc của văn phòng | `WORKLOG_DAY_NOT_ALLOWED` |
| Nghỉ | Nghỉ cả ngày không log; nghỉ nửa ngày tối đa 4 giờ | `WORKLOG_DAY_NOT_ALLOWED`, `WORKLOG_DAY_LIMIT` |
| Trần | Tổng mọi việc 8 giờ một ngày | `WORKLOG_DAY_LIMIT` |
| Thành viên | Là PM hoặc thành viên **đúng ngày đó** | `WORKLOG_NOT_MEMBER_ON_DAY` |
| Việc | Không log việc đã huỷ, hoặc đã xong quá 7 ngày | `WORKLOG_TASK_CLOSED` |
| Xoá | Người log, hoặc PM / người có `EDIT_ANY_TASK` để chỉnh log sai (người log được báo). Dự án đã đóng thì không xoá | `FORBIDDEN`, `PROJECT_CLOSED` |
| Đồng thời | Khoá theo người để không vượt trần, khoá dòng việc để không mất giờ | |

OT chưa chốt nên trần ngày hiện chỉ tính giờ thường, ngày nghỉ tuần chưa log được.

## 8. Metric cho thống kê và AI

Chỉ cần lưu một kiểu dữ liệu: `work_items`, `work_item_history`, `worklogs`.

| Chỉ số | Cách tính |
|---|---|
| Thời gian hoàn thành | `completed_at − started_at` |
| Việc xong mỗi tuần | Đếm `completed_at` |
| Tỉ lệ đúng hạn | Xong đúng hạn / việc đã xong có hạn |
| Sai số ước lượng | `(đã log − ước lượng) / ước lượng` |
| Số lần đổi người | Đếm sự kiện `ASSIGNEE_CHANGED` |
| Thời gian ở từng trạng thái | Từ các sự kiện `STATUS_CHANGED` |
| Tỉ lệ hoàn thành sprint | Giờ ước lượng đã xong / `committed_minutes` |

**Không dùng số giờ log làm KPI cá nhân**, vì sẽ khuyến khích log khống.

### 8.1. Từ việc tới phân bổ nhân sự

Phân bổ (3.4) là **kế hoạch**: ai dành bao nhiêu % cho dự án nào. Việc và giờ log là **thực tế**. So hai bên mới biết kế hoạch đúng
hay sai, nên phần việc là đầu vào của phân bổ, không thay phân bổ.

```mermaid
flowchart LR
    C[Lịch văn phòng] --> N[Năng lực từng người]
    L[Đơn nghỉ đã duyệt] --> N
    T[Việc: ước lượng, còn lại, hạn] --> K[Tải]
    N --> S[Giờ trống]
    K --> S
    H[Lịch sử, giờ log] --> M[Metric: thời gian xong, đúng hạn, sai số ước lượng]
    S --> A[Phân bổ 3.4, gợi ý AI-3]
    M --> A
    KN[Kỹ năng] --> A
```

| Câu hỏi khi phân bổ | Dữ liệu trả lời | Ở đâu |
|---|---|---|
| Người này còn rảnh không | Năng lực trừ tải theo tuần | Tab Năng lực |
| Sắp có ai nghỉ không | Đơn nghỉ đã duyệt trong khoảng | Cảnh báo, tab Năng lực |
| Ai làm được việc này | Kỹ năng đã xác nhận, kỹ năng trên việc | Gợi ý giao lại |
| Có nên tin ước lượng không | Sai số ước lượng theo loại việc | Metric |
| Dự án có đang thiếu người không | Tải lớn hơn năng lực nhiều tuần | Tab Năng lực, 3.6 |

Ví dụ: dự án HRM phân bổ An 50%, tức khoảng 20 giờ một tuần. Tuần sau An có 36 giờ việc đến hạn, lại nghỉ một ngày. Tab Năng lực hiện
quá tải, PM xem gợi ý để giao bớt hoặc đề xuất thêm phân bổ. Phần này dừng ở cung cấp số liệu; đề xuất, duyệt và trần 100% thuộc 3.4.

## 9. Dữ liệu

`V20261106_2` của Quang tạo `projects`, `project_members`. `V20261107_1` thêm phần sau.

```mermaid
erDiagram
    projects ||--o{ project_members : ""
    projects ||--o{ sprints : ""
    projects ||--o{ work_items : ""
    sprints |o--o{ work_items : ""
    work_items |o--o{ work_items : "parent"
    work_items ||--o{ work_item_links : ""
    work_items ||--o{ work_item_comments : ""
    work_items ||--o{ work_item_history : ""
    work_items ||--o{ work_item_skills : ""
    work_items ||--o{ worklogs : ""
```

| Bảng | Cột chính | Ghi chú |
|---|---|---|
| `projects` (thêm) | `sprint_enabled`, `next_task_no` | |
| `sprints` | `project_id`, `name`, `goal`, `status`, `start_date`, `end_date`, `committed_minutes` | Tối đa 1 `ACTIVE` mỗi dự án |
| `work_items` | `project_id`, `number`, `task_key`, `parent_id`, `type`, `is_common`, `title`, `description`, `status`, `priority`, `assignee_employee_id`, `reporter_employee_id`, `sprint_id`, `due_date`, `estimate_minutes`, `remaining_minutes`, `logged_minutes`, `started_at`, `completed_at` | Việc con một cấp |
| `work_item_links` | `blocker_work_item_id`, `blocked_work_item_id` | Không vòng |
| `work_item_skills` | `work_item_id`, `skill_id` | Cho gợi ý và AI-3 |
| `work_item_comments` | `work_item_id`, `author_employee_id`, `body` | |
| `work_item_history` | `work_item_id`, `project_id`, `actor_employee_id`, `kind`, `from_value`, `to_value`, `occurred_at` | Chỉ thêm, không sửa |
| `worklogs` | `work_item_id`, `project_id`, `employee_id`, `work_date`, `minutes`, `note`, `status` | `status` chừa cho nộp tuần |

Trong code, bảng `work_items` ứng với entity `Task` và API `/api/tasks`, theo đúng tên ở `giao-dien-api`.

## 10. Liên kết thành phần

```mermaid
flowchart TD
    W[worklog] --> P[project]
    P --> E[employee]
    P --> O[organization]
    P --> C[calendar]
    P --> L[leave]
    P --> S[skill]
    W --> L
```

| Lớp | Việc | Của |
|---|---|---|
| `ProjectPermissionTable`, `ProjectAccessService` | Bảng quyền, tư cách người dùng | Quang |
| `ProjectService`, `ProjectMemberService`, `ProjectReadService` | Dự án, PM, người quan sát | Quang |
| `ProjectQueryService`, `AllocationQueryService` | Service public | Quang |
| `ProjectWorkAccess` | Luật theo từng việc, chặn ghi khi đã đóng | Nhánh chung |
| `ProjectStaffingService` | Chọn người (team tổ chức, dự án cũ, kèm % còn trống) cho đề xuất phân bổ 3.4 | Nhánh chung, Quang sửa ở 3.4 |
| `TaskService`, `TaskActivityService`, `TaskEventRecorder` | Việc, bình luận, liên kết, lịch sử | Nhánh chung |
| `SprintService` | Sprint, backlog | Nhánh chung |
| `CapacityCalculator`, `CapacityService` | Công thức thuần và phần đọc dữ liệu | Nhánh chung |
| `ProjectInsightService`, `AssigneeSuggestionService` | Tổng quan, rủi ro, metric, gợi ý | Nhánh chung |
| `TaskQueryService` | Service public cho `worklog` | Nhánh chung |

`project` không đọc `worklog`: giờ đã log nằm ở `work_items.logged_minutes`. Khi `leave` cần hỏi PM làm người theo dõi đơn nghỉ thì
dùng SPI như `leave/spi/EmployeeScheduleProvider`, theo đề xuất của Quang.

Frontend một feature `src/features/projects`. File của Quang giữ nguyên tên; phần việc nằm ở `work-api.ts`, `work-hooks.ts`,
`work-rules.ts`, `work-types.ts`, namespace `ProjectWork`. Không thêm thư viện: kéo thả bằng HTML5, biểu đồ bằng CSS.

## 11. Giao diện

| Màn | Đường dẫn | Nội dung |
|---|---|---|
| Danh sách, tạo dự án | `/projects` | Của Quang, thêm lựa chọn dùng sprint |
| Tổng quan | `/projects/HRM?tab=overview` | 4 thẻ, tiến độ, cảnh báo có nút Giao lại, tải theo người, metric, hoạt động |
| Việc | `?tab=list` | Bảng lọc, đổi trạng thái trên dòng |
| Board | `?tab=board` | 4 cột, kéo thả, lọc theo người và sprint, cập nhật tức thì qua WebSocket (mất kết nối thì tự tải lại 15 giây) |
| Sprint | `?tab=sprint` | Sprint đang chạy, kế hoạch, backlog, thanh năng lực |
| Năng lực | `?tab=capacity` | Người × 6 tuần |
| Người tham gia | `?tab=members` | Của Quang, thêm nút Thêm thành viên |
| Thông tin | `?tab=info` | Của Quang, thêm công tắc sprint |
| Panel việc | `?task=HRM-12` | Thông tin, liên kết, log giờ, bình luận, lịch sử |
| Việc của tôi | `/my-work` | Quá hạn, tuần này, sau đó |

Người ngoài dự án chỉ thấy Thông tin và Người tham gia. HR thấy thêm Tổng quan và Năng lực, không có nội dung việc.

Giao diện học cách bố cục của Jira, dựng bằng component của dự án, không dùng logo hay icon của Atlassian.

## 12. API

Phần dự án và người quan sát: README module `project` mục 5. Phần thêm:

| Method | Path | Quyền |
|---|---|---|
| GET | `/api/projects/{id}/member-candidates?sourceTeamId&sourceProjectId` | `MANAGE_MEMBERS` |
| POST | `/api/projects/{id}/allocation-requests` `{employeeIds, percent, fromDate, toDate, note}` (3.4, thay thêm người trực tiếp) | `MANAGE_MEMBERS` hoặc trưởng phòng của người được đề xuất |
| POST | `/api/projects/{id}/members/{employeeId}/end` `{lastDay}` (kết thúc sớm, không cần duyệt) | `MANAGE_MEMBERS` |
| PUT | `/api/projects/{id}/sprint-mode` `{enabled}` | `MANAGE_SPRINT` |
| GET | `/api/projects/{id}/overview`, `/capacity` | Xem việc hoặc xem phân bổ |
| GET | `/api/projects/{id}/risks`, `/metrics` | `VIEW_TASK_CONTENT` |
| GET, POST | `/api/projects/{id}/tasks` | Xem việc, `CREATE_TASK` |
| GET | `/api/projects/{id}/board?sprintId&assigneeId` | `VIEW_TASK_CONTENT` |
| GET | `/api/tasks/by-key/{key}` | `VIEW_TASK_CONTENT` |
| PUT, DELETE | `/api/tasks/{id}` | Sửa được việc, `EDIT_ANY_TASK` |
| POST | `/api/tasks/{id}/transitions`, `/assign`, `/sprint` | Sửa được việc, `MANAGE_SPRINT` |
| GET, POST | `/api/tasks/{id}/comments` | Xem việc, `COMMENT` |
| POST, DELETE | `/api/tasks/{id}/links` | Sửa được việc |
| GET | `/api/tasks/{id}/events` | `VIEW_TASK_CONTENT` |
| GET | `/api/tasks/{id}/assignee-suggestions` | `EDIT_ANY_TASK` |
| GET | `/api/my-work` | Có hồ sơ nhân viên |
| GET, POST | `/api/projects/{id}/sprints` | Xem việc, `MANAGE_SPRINT` |
| POST | `/api/sprints/{id}/start`, `/close` | `MANAGE_SPRINT` |
| GET | `/api/sprints/{id}/capacity` | `VIEW_TASK_CONTENT` |
| GET, POST | `/api/tasks/{id}/worklogs` | Xem việc, `LOG_WORK` |
| DELETE | `/api/worklogs/{id}` | Chính người log |

## 13. Điểm cần xem thêm

| # | Điểm | Đề xuất hiện tại |
|---|---|---|
| 1 | `ProjectStaffingService` cho thêm người trực tiếp | **Đã thay ở 3.4**: thêm người là tạo đề xuất phân bổ; bước chọn nguồn giữ nguyên (README `project` mục 8) |
| 2 | `ProjectService.close` thêm điều kiện hết việc đang mở | Đúng ghi chú ở README mục 3. Điều kiện về tuần chờ duyệt thêm khi có 3.15 |
| 3 | `CreateProjectRequest`, `ProjectResponse`, `can` có thêm trường | Đổi tương thích, test sẵn có vẫn chạy |
| 3a | PM cũ, người nghỉ việc | `ProjectStaffListener` đưa việc đang mở về "chưa giao". PM nghỉ việc chưa có luồng chuyển PM tự động |
| 4 | Chia việc | Theo bảng ở mục 15 |
| 5 | OT | **Chưa chốt.** Xem mục 5 của file góp ý. Chưa có code OT |
| 6 | Trần 100% | **Đã làm ở 3.4**: chặn lúc tạo đề xuất (tính cả đề xuất đang chờ), lúc duyệt, lúc gán PM. Năng lực sprint tính theo % phân bổ |
| 7 | Mức độ của việc | Đang dùng một trường ưu tiên (`priority`), chưa tách mức nghiêm trọng riêng cho lỗi |

## 14. Kiểm thử

Test tự động: `ProjectWorkIntegrationTest` (các T dưới đây và phần lỗi đã sửa), `WorklogConcurrencyIntegrationTest` (log cùng lúc),
`ProjectIntegrationTest`, `ProjectPermissionTableTest`, `CapacityCalculatorTest`.

| # | Tình huống | Mong đợi |
|---|---|---|
| T1 | Trưởng phòng tạo dự án phòng khác | 403 `PROJECT_CREATE_FORBIDDEN` |
| T2 | Chọn nguồn dự án cũ, bỏ tick 1 người | Người đó không vào dự án mới, dự án cũ không đổi |
| T3 | Chọn nguồn có người đã ở dự án | Người đó được đánh dấu, không thêm lại |
| T4 | Bớt thành viên đang có việc mở | Việc về chưa giao, có sự kiện |
| T5 | Người ngoài dự án mở việc | Việc 404, thông tin chung vẫn xem được |
| T6 | HR mở tổng quan, rồi mở việc | Tổng quan 200, việc 404 |
| T7 | Quan sát tạo việc | 403 |
| T8 | Thành viên sửa việc người khác, huỷ việc | 403 |
| T9 | 2 người tạo việc đồng thời | Khác số, không lỗi |
| T10 | 2 người kéo một việc với `version` cũ | Người sau nhận 409 |
| T11 | Sang `IN_PROGRESS`, `DONE`, mở lại | `started_at` giữ, `completed_at` có rồi mất, còn lại tính lại |
| T12 | A chặn B, rồi B chặn A | 400 `TASK_LINK_CYCLE` |
| T13 | Giao việc cho người ngoài hoặc người quan sát | 400 `PROJECT_MEMBER_INVALID` |
| T14 | Bắt đầu sprint thứ 2 | 409 `SPRINT_ALREADY_ACTIVE` |
| T15 | Đóng sprint có việc dở | Việc về backlog |
| T16 | Đơn nghỉ duyệt trùng hạn việc | Rủi ro `DUE_ON_LEAVE`, giao lại thì hết |
| T17 | Log ngày tương lai, ngày nghỉ cả ngày | 400 |
| T18 | Log 2 giờ, xoá log | Giờ đã log và còn lại về như cũ |
| T19 | Xoá việc đã có giờ | 409 |
| T20 | Đóng dự án còn việc mở | 409 `PROJECT_HAS_OPEN_TASKS`; việc chung không chặn; sprint đang chạy tự đóng; sau đó mọi thao tác ghi bị chặn, kể cả xoá log |
| T21 | Thành viên xem năng lực, cảnh báo, năng lực sprint | 403 |
| T22 | Người khác đọc ghi chú worklog | Ghi chú rỗng; người log và PM đọc được |
| T23 | Log trước ngày vào dự án, việc đã huỷ, Chủ nhật, quá 30 ngày | Bị chặn theo mục 7.4 |
| T24 | Tổng giờ trong ngày vượt 8 giờ, nghỉ nửa ngày vượt 4 giờ | 400 `WORKLOG_DAY_LIMIT` |
| T25 | 6 người log cùng lúc một việc | Đều thành công, tổng giờ đúng |
| T26 | Một người bấm log 4 lần cùng lúc | Chỉ 1 lần qua, không vượt trần |
| T27 | Nhân viên nghỉ việc | Rời dự án, việc về chưa giao, không còn ở lưới năng lực |
| T28 | Nhân viên nghỉ dài hạn | Cảnh báo `ASSIGNEE_UNAVAILABLE`, không có trong gợi ý, không giao thêm được |
| T29 | Đổi PM | Việc đang mở của PM cũ về chưa giao |
| T30 | Xoá việc có bình luận, việc con, đã bắt đầu | 409 `TASK_NOT_DELETABLE`; việc mới tạo xoá được |
| T31 | Việc chung | Không nằm trên Board, không tính vào thẻ chưa giao, tiến độ |

**Kịch bản demo:** chấm công khuôn mặt → PM tạo việc, giao người → kéo Board, trình duyệt thứ 2 thấy đổi → nhân viên xin nghỉ, sếp
duyệt ở `/approvals` → Tổng quan hiện cảnh báo → xem gợi ý, giao lại → cảnh báo biến mất.

## 15. Chia việc

Phần điều phối, phân bổ do người phụ trách cụm Workforce làm sâu. Bản đang có của việc và thống kê là bản chạy được để hỗ trợ.

| Mã | Việc | Người |
|---|---|---|
| 3.1, 3.2 | Dự án, thành viên, quyền | Quang |
| 3.4 | Phân bổ có duyệt, trần 100%, thay `ProjectStaffingService` | Quang |
| 3.11 | Việc, chi tiết việc, người làm, trạng thái, ưu tiên, Board | Trường hỗ trợ bản chạy được |
| 3.12 | Thống kê, năng lực, rủi ro, gợi ý giao lại | Trường hỗ trợ bản chạy được, Quang nối vào 3.6, AI-3 |
| 3.13 | Sprint, backlog | Trường hỗ trợ bản chạy được |
| 3.14 | Log giờ cơ bản | Trường hỗ trợ bản chạy được |
| 3.15 | Nộp tuần, duyệt, khoá kỳ | Chốt sau, cùng với OT |
