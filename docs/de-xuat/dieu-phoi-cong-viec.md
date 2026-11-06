# Đặc tả và thiết kế: điều phối công việc (dự án, đội, việc, sprint, giờ làm)

> Viết cho: Trường, Quang, Cường. Chốt 06/11/2026. Mã việc: 3.1, 3.2, 3.10–3.15 (`04`).
> **Đây là nguồn chính.** Khi khác với 3 file nghiên cứu [`du-an-task-worklog.md`](du-an-task-worklog.md),
> [`du-an-task-worklog-thiet-ke.md`](du-an-task-worklog-thiet-ke.md),
> [`du-an-task-worklog-giao-dien-api.md`](du-an-task-worklog-giao-dien-api.md) thì theo file này. 3 file đó giữ phần
> nghiên cứu Jira, NCC, và phần sau demo (nộp tuần, duyệt, OT).

## 1. Bài toán và định vị

Hệ thống cần trả lời: **giao việc này cho ai là hợp lý, và kế hoạch có còn thực tế không?**

"Sao không dùng Jira?" Jira mạnh ở luồng việc của đội phần mềm, nhưng không biết ai nghỉ phép ngày nào, ai có kỹ năng gì
đã được xác nhận, giờ làm thật của từng người. Hệ thống này có sẵn các dữ liệu đó.

| Nhóm | Tính năng | Vai trò |
|---|---|---|
| Nền tảng, học từ Jira | Mã việc `HRM-12`, List, Board, panel chi tiết, bình luận, lịch sử, sprint | Đủ dùng, không cạnh tranh với Jira |
| **Khác biệt** | Năng lực tính từ lịch văn phòng và đơn nghỉ đã duyệt; cảnh báo việc rủi ro; gợi ý giao lại theo kỹ năng và giờ trống | Lý do tồn tại của module |
| **Cho AI sau này** | Lịch sử mọi thay đổi, ước lượng và thực tế | Lưu ngay từ đầu vì không tính ngược lại được |

Không làm: trường tự tạo, workflow tuỳ biến, JQL, automation, tích hợp Git, Gantt kéo thả.

## 2. Khái niệm

| Khái niệm | Trả lời câu hỏi | Bảng | Đã có? |
|---|---|---|---|
| Văn phòng | Ngồi ở đâu, lịch làm nào | `offices` | Có |
| Phòng ban, team tổ chức | **Báo cáo cho ai** | `departments`, `teams`, `employees.team_id` | Có |
| Chức vụ | Làm nghề gì | `positions` | Có |
| Role hệ thống | Được dùng chức năng nào | `roles`, `user_roles` | Có |
| **Đội dự án** | **Làm việc cùng ai** | `work_teams`, `work_team_members` | Mới |
| **Dự án** | Làm việc gì, cho mục tiêu nào | `projects` | Mới |
| **Vai trò trong dự án** | Được làm gì trên dự án này | `project_members.role` | Mới |

Luật:

| Quan hệ | Số lượng |
|---|---|
| Nhân viên – team tổ chức | Tối đa 1 |
| Nhân viên – đội dự án | Nhiều – nhiều |
| Đội – dự án | Nhiều – nhiều |
| Nhân viên – dự án | Nhiều – nhiều, mỗi dự án có một vai trò |
| Dự án – PM | Mỗi dự án đúng 1 PM; một người làm PM nhiều dự án |

**Ranh giới:** duyệt đơn đi theo team tổ chức, giao việc đi theo dự án. Trưởng đội không có quyền duyệt đơn nhân sự. Đưa
người vào đội hoặc dự án không đổi `team_id` nên không đổi sếp trực tiếp.

## 3. Người dùng và quyền

### 3.1. Quyền chung (permission mới)

| Permission | Gán cho | Ý nghĩa |
|---|---|---|
| `project:create` | ADMIN, HR, HR_COMPANY, MANAGER | Tạo dự án |
| `project:read-all` | ADMIN, HR, HR_COMPANY | Xem mọi dự án ở mức tổng quan, **không** xem nội dung việc |
| `project:admin` | ADMIN | Toàn quyền quản trị mọi dự án |
| `work-team:create` | ADMIN, HR, HR_COMPANY, MANAGER | Tạo đội |
| `work-team:admin` | ADMIN, HR, HR_COMPANY | Sửa mọi đội |

### 3.2. Vai trò trong dự án

`PM`, `MEMBER`, `VIEWER` lưu ở `project_members`. **Người tạo dự án** (`owner_employee_id`) có quyền quản trị dự án như
PM dù không ở trong dự án.

| Hành động (`ProjectAction`) | PM | Người tạo | Thành viên | Quan sát | read-all | admin |
|---|---|---|---|---|---|---|
| `VIEW_PROJECT`: thông tin, thành viên, tổng quan | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| `VIEW_TASKS`: nội dung việc, board, bình luận | ✓ | ✓ | ✓ | ✓ | – | ✓ |
| `MANAGE_PROJECT`: sửa dự án, đổi PM, đóng dự án, bật sprint | ✓ | ✓ | – | – | – | ✓ |
| `MANAGE_MEMBERS`: gắn đội, thêm, bớt người | ✓ | ✓ | – | – | – | ✓ |
| `CREATE_TASK` | ✓ | ✓ | ✓ | – | – | ✓ |
| `EDIT_ANY_TASK`: sửa, giao lại, huỷ, xoá mọi việc | ✓ | ✓ | – | – | – | ✓ |
| `COMMENT` | ✓ | ✓ | ✓ | ✓ | – | ✓ |
| `MANAGE_SPRINT` | ✓ | ✓ | – | – | – | ✓ |
| `LOG_WORK` | ✓ | – | ✓ | – | – | – |

- Thành viên sửa và đổi trạng thái được việc **mình tạo hoặc được giao**. Không huỷ, không xoá.
- Không được xem dự án trả **404** (không lộ dự án tồn tại). Xem được nhưng không được làm trả **403**.
- API trả kèm `myRole` và `can`; frontend chỉ đọc `can`, không chép bảng quyền.
- Bảng trên nằm đúng một chỗ trong code: `ProjectPermissions`.

### 3.3. Đội

| Việc | Ai |
|---|---|
| Tạo đội | `work-team:create` |
| Sửa đội, thêm bớt người, đổi trưởng đội, ngừng dùng | Người tạo đội, trưởng đội, `work-team:admin` |
| Xem danh sách đội | Mọi người đã đăng nhập |

## 4. User story và tiêu chí chấp nhận

| # | Là | Tôi muốn | Để | Tiêu chí chấp nhận |
|---|---|---|---|---|
| US1 | Manager | Tạo đội gồm người nhiều phòng ban | Không đổi quan hệ quản lý | Employee nhận 403. `managerOf` của thành viên không đổi |
| US2 | Trưởng đội | Thêm, bớt người | Đội luôn đúng người | Người đã nghỉ việc không thêm được. Người ngoài đội nhận 403 |
| US3 | Manager | Tạo dự án, chỉ định PM | Có người chịu trách nhiệm | Mã trùng nhận 409. PM thành thành viên vai trò PM |
| US4 | PM | Gắn đội vào dự án | Không thêm tay từng người | Thành viên đội vào dự án vai trò MEMBER, người đã có giữ nguyên vai trò |
| US5 | PM | Thêm người lẻ, đặt vai trò, % thời gian | Lấy người ngoài đội | Bớt người thì việc đang mở của họ về "chưa giao" |
| US6 | PM, thành viên | Tạo, sửa việc | Theo dõi công việc | Mã tăng dần theo dự án, không trùng khi tạo đồng thời. Người ngoài dự án không được giao việc |
| US7 | Nhân viên | Xem việc của tôi trên mọi dự án | Làm việc ở một chỗ | Chỉ có việc chưa xong, gom quá hạn, tuần này, sau này |
| US8 | Thành viên | Kéo việc trên Board | Cập nhật tiến độ | Trình duyệt khác thấy sau tối đa 3 giây. Hai người sửa cùng lúc thì người sau nhận 409 |
| US9 | Thành viên | Bình luận, xem lịch sử | Trao đổi tại chỗ | Mọi thay đổi có người, thời điểm, giá trị cũ và mới |
| US10 | PM | Bật sprint, lập kế hoạch theo năng lực | Không nhận quá sức | Thanh năng lực trừ ngày nghỉ. Mỗi dự án chỉ 1 sprint đang chạy |
| US11 | PM | Xem tổng quan dự án | Biết rủi ro | 4 thẻ: chưa giao, ưu tiên cao, trễ hạn, bị chặn |
| US12 | PM | Thấy cảnh báo khi người làm nghỉ | Giao lại kịp | Đơn nghỉ duyệt xong, cảnh báo hiện ở lần tải sau |
| US13 | PM | Được gợi ý người thay thế | Quyết định nhanh | Danh sách có lý do. Hệ thống không tự giao |
| US14 | Thành viên | Log giờ trên việc | So ước lượng với thực tế | Không log ngày tương lai, ngày nghỉ cả ngày. Giờ còn lại tự trừ |
| US15 | HR | Xem dự án ở mức tổng quan | Nắm tình hình | Không đọc được nội dung việc |
| US16 | Sếp trực tiếp | Vẫn duyệt đơn nghỉ theo team tổ chức | Quan hệ quản lý không bị dự án làm rối | Luồng duyệt không đổi |

## 5. Luồng nghiệp vụ

### 5.1. Từ tổ chức tới việc

```mermaid
flowchart LR
    HR[HR tạo hồ sơ, gán team tổ chức] --> M[Manager tạo đội]
    M --> P[Manager tạo dự án, chỉ định PM]
    P --> A[PM gắn đội, thêm người lẻ]
    A --> T[Tạo việc, ước lượng, giao người]
    T --> W[Thành viên đổi trạng thái, log giờ]
    W --> O[Tổng quan, năng lực, metric]
```

### 5.2. Điểm nhấn demo: đơn nghỉ ảnh hưởng tới việc

```mermaid
sequenceDiagram
    actor An
    actor Binh as Bình (sếp trực tiếp)
    actor Lan as Lan (PM)
    participant L as leave
    participant P as project
    An->>L: Xin nghỉ 12–13/11
    Binh->>L: Duyệt ở /approvals
    Lan->>P: Mở Tổng quan (tự tải lại)
    P->>L: approvedLeaveDays(các thành viên)
    P-->>Lan: Cảnh báo HRM-12 hạn 12/11 trùng ngày nghỉ của An
    Lan->>P: Xem gợi ý thay thế
    P-->>Lan: Chi: đủ kỹ năng, trống 16 giờ, không nghỉ
    Lan->>P: Giao lại cho Chi
    P-->>Lan: Hết cảnh báo, lịch sử ghi lần đổi người
```

### 5.3. Trạng thái việc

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

Giữa 4 trạng thái `TODO`, `IN_PROGRESS`, `IN_REVIEW`, `DONE` được chuyển tự do (kéo trên Board). `CANCELLED` chỉ người có
`EDIT_ANY_TASK` đổi vào và đổi ra.

| Khi | Hệ thống tự làm |
|---|---|
| Lần đầu sang `IN_PROGRESS` | Ghi `started_at` |
| Sang `DONE` | Ghi `completed_at`, `remaining_minutes = 0` |
| Rời `DONE` | Xoá `completed_at`, `remaining_minutes = max(ước lượng − đã log, 0)` |

**Bị chặn** không phải trạng thái: tính từ liên kết, có việc chặn nó chưa xong thì là bị chặn. Liên kết không được tạo
vòng và phải cùng dự án.

### 5.4. Kanban và Scrum

Không có template cứng. Dự án nào cũng có Việc (List) và Board. `sprint_enabled` bật thêm Backlog.

| Lúc tạo chọn | Lưu | Có thêm |
|---|---|---|
| Liên tục (Kanban) | `sprint_enabled = false` | Không |
| Theo sprint (Scrum) | `sprint_enabled = true` | Tab Sprint, Board có bộ lọc sprint |

Đổi sau được, dữ liệu không mất. Dữ liệu việc và giờ giống hệt nhau, chỉ khác cách lập kế hoạch và cách đọc chỉ số.

Vòng đời sprint: `PLANNED` → `ACTIVE` → `CLOSED`.
- Bắt đầu: chụp `committed_minutes` là tổng ước lượng việc trong sprint. Mỗi dự án tối đa 1 sprint `ACTIVE`.
- Đóng: việc chưa xong về backlog hoặc sang sprint chỉ định.
- Thêm việc sau khi đã bắt đầu được ghi sự kiện `SPRINT_CHANGED`, dùng đo thay đổi phạm vi.

## 6. Luật tính

### 6.1. Năng lực

Một ngày làm việc là 480 phút.

```
năng_lực(người, khoảng) = Σ ngày làm việc theo lịch văn phòng của người đó × 480
                          − phút nghỉ đã duyệt (cả ngày 480, nửa ngày 240)
tải(người, khoảng)      = Σ giờ còn lại của việc đang mở, trên mọi dự án, có hạn trong khoảng
                          (việc đã quá hạn tính vào tuần hiện tại, việc không hạn không tính)
trống(người, khoảng)    = năng_lực − tải
```

Ví dụ: tuần 5 ngày, An nghỉ cả thứ Năm, năng lực là 1.920 phút (32 giờ). An đang có 36 giờ việc hạn trong tuần thì quá tải
4 giờ.

| Cờ | Điều kiện |
|---|---|
| `OVERLOADED` | Tải lớn hơn năng lực |
| `ON_LEAVE` | Có ngày nghỉ đã duyệt trong tuần |
| `IDLE` | Tải dưới 20% năng lực |

% phân bổ ở `project_members` là kế hoạch, hiện ở bảng thành viên. Tổng vượt 100% chỉ cảnh báo, việc chặn thuộc 3.4.

### 6.2. Việc rủi ro

Xét việc đang mở, có người làm, có hạn, thuộc dự án.

| Mã | Điều kiện | Mức |
|---|---|---|
| `DUE_ON_LEAVE` | Hạn rơi vào ngày người làm nghỉ cả ngày | Cao |
| `NOT_ENOUGH_TIME` | Năng lực từ hôm nay tới hạn nhỏ hơn giờ còn lại | Cao |
| `OVERDUE` | Đã quá hạn | Cao |
| `LEAVE_BEFORE_DUE` | Có ngày nghỉ từ hôm nay tới hạn | Vừa |
| `BLOCKED` | Bị việc khác chặn | Vừa |

### 6.3. Gợi ý giao lại

Ứng viên là thành viên `PM`, `MEMBER` đang hiệu lực, trừ người đang làm.

```
xếp theo: không nghỉ vào ngày hạn → số kỹ năng cần đạt được → giờ trống tới hạn (nhiều trước) → tên
```

Mỗi ứng viên trả `reasons` để PM tự đánh giá. Hệ thống không tự giao. Đây là chỗ AI-3 thay phần xếp hạng sau này.

## 7. Metric cho thống kê và AI

Chỉ cần lưu một kiểu dữ liệu: `tasks`, `task_events`, `worklogs`.

| Chỉ số | Cách tính | Có khi |
|---|---|---|
| Thời gian hoàn thành | `completed_at − started_at` | Mọi dự án |
| Số việc xong mỗi tuần | Đếm `completed_at` | Mọi dự án |
| Tỉ lệ đúng hạn | Xong trước hoặc đúng hạn / việc đã xong có hạn | Mọi dự án |
| Sai số ước lượng | `(đã log − ước lượng) / ước lượng` | Có log giờ |
| Số lần đổi người | Đếm sự kiện `ASSIGNEE_CHANGED` | Mọi dự án |
| Thời gian ở từng trạng thái | Từ các sự kiện `STATUS_CHANGED` | Mọi dự án, tìm việc kẹt |
| Tỉ lệ hoàn thành sprint | Giờ ước lượng đã xong / `committed_minutes` | Có sprint |
| Thay đổi phạm vi | Giờ thêm sau khi sprint bắt đầu | Có sprint |

**Không dùng số giờ log làm KPI cá nhân**, vì sẽ khuyến khích log khống.

## 8. Dữ liệu

```mermaid
erDiagram
    employees ||--o{ work_team_members : ""
    work_teams ||--o{ work_team_members : ""
    work_teams ||--o{ project_teams : ""
    projects ||--o{ project_teams : ""
    projects ||--o{ project_members : ""
    employees ||--o{ project_members : ""
    projects ||--o{ sprints : ""
    projects ||--o{ tasks : ""
    sprints |o--o{ tasks : ""
    tasks |o--o{ tasks : "parent"
    tasks ||--o{ task_links : ""
    tasks ||--o{ task_comments : ""
    tasks ||--o{ task_events : ""
    tasks ||--o{ task_skills : ""
    tasks ||--o{ worklogs : ""
```

| Bảng | Cột chính | Ghi chú |
|---|---|---|
| `work_teams` | `code` (UK), `name`, `description`, `lead_employee_id`, `owner_employee_id`, `active` | |
| `work_team_members` | `work_team_id`, `employee_id` | UK cặp |
| `projects` | `code` (UK, 2–10 chữ in hoa), `name`, `description`, `type`, `billable`, `status`, `pm_employee_id`, `owner_employee_id`, `owner_department_id`, `sprint_enabled`, `start_date`, `end_date`, `next_task_no` | |
| `project_teams` | `project_id`, `work_team_id` | UK cặp |
| `project_members` | `project_id`, `employee_id`, `role`, `source` (`DIRECT`, `TEAM`), `source_team_id`, `allocation_percent`, `joined_on`, `left_on` | UK một dòng đang hiệu lực cho mỗi người. Giữ dòng cũ để biết lịch sử |
| `sprints` | `project_id`, `name`, `goal`, `status`, `start_date`, `end_date`, `committed_minutes` | Tối đa 1 `ACTIVE` mỗi dự án |
| `tasks` | `project_id`, `number`, `task_key` (UK), `parent_id`, `type`, `title`, `description`, `status`, `priority`, `assignee_employee_id`, `reporter_employee_id`, `work_team_id`, `sprint_id`, `due_date`, `estimate_minutes`, `remaining_minutes`, `logged_minutes`, `started_at`, `completed_at` | Việc con một cấp |
| `task_links` | `blocker_task_id`, `blocked_task_id` | Không vòng |
| `task_skills` | `task_id`, `skill_id` | Cho gợi ý và AI-3 |
| `task_comments` | `task_id`, `author_employee_id`, `body` | |
| `task_events` | `task_id`, `project_id`, `actor_employee_id`, `kind`, `from_value`, `to_value`, `occurred_at` | Chỉ thêm, không sửa |
| `worklogs` | `task_id`, `project_id`, `employee_id`, `work_date`, `minutes`, `note`, `status` | `status` để `DRAFT`, chừa cho nộp tuần |

Migration: `V20261106_2__create_project_tables.sql`.

## 9. Liên kết thành phần

### 9.1. Module backend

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

| Module | Dùng gì của module khác | Để làm gì |
|---|---|---|
| `project` | `EmployeeQueryService` | Tên, văn phòng, trạng thái nhân viên |
| | `OrgQueryService.departmentExists` | Phòng chủ quản |
| | `OfficeCalendarService.schedulesOf` | Ngày làm việc |
| | `LeaveQueryService.approvedLeaveDays` | Ngày nghỉ |
| | `SkillQueryService.skillsOf`, `skillExists` | Kỹ năng cho gợi ý |
| `worklog` | `ProjectQueryService` của `project` | Quyền log, cộng giờ vào việc |
| | `LeaveQueryService` | Chặn log ngày nghỉ cả ngày |

Không có chiều ngược: `leave`, `timesheet`, `approval` không biết `project`. Cảnh báo nghỉ phép được tính lúc đọc nên không
cần event. `project` không đọc `worklog`: giờ đã log nằm sẵn ở `tasks.logged_minutes`.

### 9.2. Trong module `project`

| Lớp | Việc |
|---|---|
| `ProjectPermissions` | Bảng quyền, hàm thuần, không đọc DB |
| `ProjectAccessService` | Tính người đang đăng nhập là ai trên dự án, `require`, `can` |
| `ProjectService`, `ProjectMemberService`, `WorkTeamService` | Dự án, thành viên, đội |
| `TaskService`, `TaskCommentService`, `TaskEventRecorder` | Việc, bình luận, lịch sử |
| `SprintService` | Sprint, backlog |
| `CapacityCalculator` | Hàm thuần: năng lực, tải, rủi ro. Có unit test |
| `CapacityService` | Đọc dữ liệu rồi gọi `CapacityCalculator` |
| `ProjectInsightService` | Tổng quan, rủi ro, metric |
| `AssigneeSuggestionService` | Gợi ý giao lại |
| `ProjectQueryService` | Service public cho module khác |

### 9.3. Frontend

Một feature `src/features/projects`, gồm cả đội, việc, sprint, log giờ. Không dùng thư viện mới: kéo thả bằng HTML5, biểu
đồ bằng CSS.

| Route | Component chính |
|---|---|
| `/projects` | `projects-page`, `project-form-dialog` |
| `/projects/[code]` | `project-detail-page` + các tab |
| `/my-work` | `my-work-page` |
| `/work-teams` | `work-teams-page`, `work-team-sheet` |

## 10. Giao diện

| Màn | Đường dẫn | Nội dung |
|---|---|---|
| S1 Danh sách dự án | `/projects` | Bảng: mã, tên, PM, trạng thái, số người, vai trò của tôi. Nút tạo theo `canCreate` |
| S2 Tạo dự án | Hộp thoại | Mã, tên, loại, PM, phòng chủ quản, thời gian, cách làm: Liên tục hoặc Theo sprint |
| S3 Tổng quan | `/projects/HRM?tab=overview` | 4 thẻ, thanh theo trạng thái, cảnh báo rủi ro có nút Giao lại, tải theo người, hoạt động gần đây |
| S4 Việc | `?tab=list` | Bảng lọc theo trạng thái, người làm, từ khoá. Sửa nhanh trạng thái và người làm |
| S5 Board | `?tab=board` | 4 cột, kéo thả, lọc theo avatar, lọc sprint, tự tải lại 3 giây khi tab đang mở |
| S6 Sprint | `?tab=sprint` | Sprint đang chạy, sprint kế hoạch, backlog, thanh năng lực từng người |
| S7 Năng lực | `?tab=capacity` | Lưới người × 6 tuần, màu theo mức tải, cờ |
| S8 Thành viên | `?tab=members` | Đội đã gắn, thành viên, vai trò, % thời gian, tổng phân bổ |
| S9 Cài đặt | `?tab=settings` | Sửa dự án, bật sprint, đóng dự án |
| S10 Panel việc | `?task=HRM-12` | Trạng thái, người làm, ưu tiên, hạn, ước lượng, kỹ năng, việc con, liên kết, log giờ, bình luận, lịch sử |
| S11 Việc của tôi | `/my-work` | Quá hạn, tuần này, sau này |
| S12 Đội | `/work-teams` | Danh sách đội, panel thành viên |

```
 HRM · Hệ thống nhân sự     PM Lan · Theo sprint                                [+ Việc mới]
 [Tổng quan] [Việc] [Board] [Sprint] [Năng lực] [Thành viên] [Cài đặt]
 ┌ Chưa giao 2 ┐ ┌ Ưu tiên cao 4 ┐ ┌ Trễ hạn 1 ┐ ┌ Bị chặn 1 ┐
 ┌ Cảnh báo ──────────────────────────────────────────────────────────┐
 │ HRM-12 Sửa đăng nhập · An · hạn 12/11  Trùng ngày nghỉ  [Giao lại] │
 └────────────────────────────────────────────────────────────────────┘
```

Giao diện học cách bố cục của Jira, dựng bằng component của dự án. Không dùng logo, icon hay ảnh của Atlassian.

Mọi màn có trạng thái đang tải, lỗi, rỗng. Nút hiện theo `can`.

## 11. API

Quy ước: `ApiResponse<T>`, thời lượng luôn là số phút, ngày `yyyy-MM-dd`. Bản ghi sửa được gửi kèm `version`, lệch trả 409
`STALE_VERSION`.

### 11.1. Đội

| Method | Path | Quyền |
|---|---|---|
| GET | `/api/work-teams?q` | Đã đăng nhập |
| POST | `/api/work-teams` | `work-team:create` |
| GET, PUT | `/api/work-teams/{id}` | Xem: đã đăng nhập. Sửa: mục 3.3 |
| PUT, DELETE | `/api/work-teams/{id}/members/{employeeId}` | Mục 3.3 |

### 11.2. Dự án

| Method | Path | Quyền |
|---|---|---|
| GET | `/api/projects?q&status&mine` | Lọc theo quyền xem |
| POST | `/api/projects` | `project:create` |
| GET | `/api/projects/by-code/{code}` | `VIEW_PROJECT` |
| PUT | `/api/projects/{id}` | `MANAGE_PROJECT` |
| POST | `/api/projects/{id}/close`, `/reopen` | `MANAGE_PROJECT` |
| GET | `/api/projects/{id}/members` | `VIEW_PROJECT` |
| POST | `/api/projects/{id}/members` | `MANAGE_MEMBERS` |
| PUT, DELETE | `/api/projects/{id}/members/{employeeId}` | `MANAGE_MEMBERS` |
| POST | `/api/projects/{id}/teams` `{workTeamId}` | `MANAGE_MEMBERS` |
| POST | `/api/projects/{id}/teams/{workTeamId}/sync` | `MANAGE_MEMBERS` |
| DELETE | `/api/projects/{id}/teams/{workTeamId}` | `MANAGE_MEMBERS` |

### 11.3. Việc

| Method | Path | Quyền |
|---|---|---|
| GET | `/api/projects/{id}/tasks?status&assigneeId&q&page&size` | `VIEW_TASKS` |
| GET | `/api/projects/{id}/board?sprintId&assigneeId` | `VIEW_TASKS` |
| POST | `/api/projects/{id}/tasks` | `CREATE_TASK` |
| GET | `/api/tasks/by-key/{key}` | `VIEW_TASKS` |
| PUT | `/api/tasks/{id}` | Mục 3.2 |
| POST | `/api/tasks/{id}/transitions` `{to, version}` | Mục 3.2 |
| DELETE | `/api/tasks/{id}` | `EDIT_ANY_TASK`, chưa có giờ log |
| GET, POST | `/api/tasks/{id}/comments` | `VIEW_TASKS`, `COMMENT` |
| POST, DELETE | `/api/tasks/{id}/links` | Sửa được việc |
| GET | `/api/tasks/{id}/events` | `VIEW_TASKS` |
| GET | `/api/tasks/{id}/assignee-suggestions` | `EDIT_ANY_TASK` |
| GET | `/api/my-work` | Đã có hồ sơ nhân viên |

Ví dụ tạo việc:

```json
POST /api/projects/{id}/tasks
{ "type": "TASK", "title": "Sửa đăng nhập", "priority": "HIGH", "assigneeId": "…",
  "dueDate": "2026-11-12", "estimateMinutes": 480, "skillIds": ["…"] }
→ 201 { "id": "…", "key": "HRM-12", "status": "TODO", "remainingMinutes": 480, "version": 0, "can": { "edit": true } }
```

### 11.4. Sprint, phân tích, giờ

| Method | Path | Quyền |
|---|---|---|
| GET, POST | `/api/projects/{id}/sprints` | `VIEW_TASKS`, `MANAGE_SPRINT` |
| POST | `/api/sprints/{id}/start` | `MANAGE_SPRINT` |
| POST | `/api/sprints/{id}/close` `{moveToSprintId}` | `MANAGE_SPRINT` |
| GET | `/api/sprints/{id}/capacity` | `VIEW_TASKS` |
| GET | `/api/projects/{id}/overview` | `VIEW_PROJECT`. Người không có `VIEW_TASKS` không nhận tên việc |
| GET | `/api/projects/{id}/risks` | `VIEW_TASKS` |
| GET | `/api/projects/{id}/capacity?from&weeks` | `VIEW_PROJECT` |
| GET | `/api/projects/{id}/metrics` | `VIEW_TASKS` |
| GET, POST | `/api/tasks/{id}/worklogs` | `VIEW_TASKS`, `LOG_WORK` |
| DELETE | `/api/worklogs/{id}` | Chính người log |

### 11.5. Mã lỗi

| Mã | HTTP | Khi nào |
|---|---|---|
| `PROJECT_NOT_FOUND`, `TASK_NOT_FOUND`, `WORK_TEAM_NOT_FOUND`, `SPRINT_NOT_FOUND` | 404 | Không có hoặc không được xem |
| `PROJECT_CODE_EXISTS`, `WORK_TEAM_CODE_EXISTS` | 409 | Trùng mã |
| `PROJECT_CLOSED` | 409 | Sửa dự án đã đóng |
| `PROJECT_MEMBER_INVALID` | 400 | Người đã nghỉ việc, hoặc không thuộc dự án |
| `PROJECT_PM_REMOVAL` | 409 | Bớt PM khi chưa đổi PM |
| `STALE_VERSION` | 409 | Người khác đã sửa trước |
| `TASK_INVALID_PARENT`, `TASK_LINK_INVALID`, `TASK_LINK_CYCLE` | 400 | Sai cấp cha con, sai liên kết, tạo vòng |
| `TASK_HAS_WORKLOG` | 409 | Xoá việc đã có giờ |
| `SPRINT_DISABLED`, `SPRINT_ALREADY_ACTIVE`, `SPRINT_INVALID_STATE` | 409 | Sai trạng thái sprint |
| `WORKLOG_DAY_NOT_ALLOWED` | 400 | Ngày tương lai hoặc nghỉ cả ngày |
| `WORKLOG_STEP` | 400 | Không chia hết cho 15 phút |

## 12. Kịch bản test

| # | Tình huống | Kết quả mong đợi |
|---|---|---|
| T1 | Employee tạo dự án, tạo đội | 403 |
| T2 | Manager tạo dự án mã trùng | 409 `PROJECT_CODE_EXISTS` |
| T3 | Gắn đội có một người đã là VIEWER | Người đó giữ VIEWER, người khác thành MEMBER |
| T4 | Một người thuộc 2 đội, gỡ 1 đội | Vẫn ở lại nếu vào từ đội kia hoặc thêm trực tiếp |
| T5 | Bớt thành viên đang có việc mở | Việc về chưa giao, có sự kiện |
| T6 | Người ngoài dự án mở việc | 404 |
| T7 | HR mở tổng quan, rồi mở việc | Tổng quan 200, việc 404 |
| T8 | Quan sát tạo việc | 403 |
| T9 | Thành viên sửa việc của người khác | 403 |
| T10 | Thành viên huỷ việc | 403 |
| T11 | 2 người tạo việc đồng thời | Khác số, không lỗi |
| T12 | 2 người cùng kéo một việc với `version` cũ | Người sau nhận 409 |
| T13 | Việc lần đầu sang `IN_PROGRESS`, sang `DONE`, mở lại | `started_at` giữ, `completed_at` có rồi mất, còn lại tính lại |
| T14 | A chặn B, rồi B chặn A | 400 `TASK_LINK_CYCLE` |
| T15 | Giao việc cho người ngoài dự án | 400 `PROJECT_MEMBER_INVALID` |
| T16 | Bắt đầu sprint thứ 2 khi đã có sprint chạy | 409 `SPRINT_ALREADY_ACTIVE` |
| T17 | Đóng sprint có việc dở | Việc về backlog |
| T18 | Năng lực tuần có 1 ngày lễ và 1 ngày nghỉ phép | 3 ngày × 480, tức 1.440 phút |
| T19 | Nghỉ nửa ngày | Trừ 240 phút |
| T20 | Đơn nghỉ duyệt trùng hạn việc | Rủi ro `DUE_ON_LEAVE` |
| T21 | Giao lại cho người khác | Hết rủi ro, có sự kiện `ASSIGNEE_CHANGED` |
| T22 | Gợi ý giao lại | Người nghỉ ngày hạn xếp sau, người thiếu kỹ năng xếp sau |
| T23 | Log ngày tương lai, ngày nghỉ cả ngày | 400 |
| T24 | Log 2 giờ, xoá log | `logged` và `remaining` về như cũ |
| T25 | Xoá việc đã có giờ | 409 |
| T26 | Tạo đội, gắn dự án | `managerOf` và luồng duyệt đơn nghỉ không đổi |

**Kịch bản demo:** chấm công khuôn mặt → PM tạo dự án, gắn đội → tạo và giao việc → kéo Board, trình duyệt thứ 2 thấy đổi →
nhân viên xin nghỉ, sếp duyệt ở `/approvals` → Tổng quan hiện cảnh báo → xem gợi ý, giao lại → cảnh báo biến mất.

## 13. Chia việc và thứ tự

| Mã | Việc | Người | Thứ tự |
|---|---|---|---|
| 3.1, 3.2 | Dự án, thành viên, quyền theo dự án | Trường làm bản demo, Quang nhận lại | 1 |
| 3.10 | Đội dự án | Trường | 1 |
| 3.11 | Việc, Board, bình luận, lịch sử, Việc của tôi | Trường | 2 |
| 3.12 | Năng lực, rủi ro, gợi ý, tổng quan, metric | Trường, Quang nối vào 3.6, AI-3 | 3 |
| 3.13 | Sprint | Trường | 4 |
| 3.14 | Log giờ cơ bản | Trường | 5 |
| 3.4 | Duyệt phân bổ, thay phần nhập % trực tiếp | Quang | Sau demo |
| 3.15 | Nộp tuần, duyệt, khoá kỳ, OT sang lương | Trường | Sau demo |
