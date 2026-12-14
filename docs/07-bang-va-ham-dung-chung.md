# 07. Bảng dùng chung, hàm dùng chung và tài khoản demo

> Bàn giao của **0.3** (bảng dùng chung + ERD) và **0.4** (hàm dùng chung) trong `04-phan-cong-nhiem-vu.md`.
> Chủ sở hữu: Cường. **Trường và Quang approve ERD bằng cách approve PR của file này.**

Tài liệu gồm ba phần:
- **A. ERD:** các bảng đang có trong migration, cộng các bảng của người khác mà bảng dùng chung tham chiếu tới.
- **B. Hàm dùng chung:** module khác gọi gì, bản nào còn là giả lập, đang chờ ai.
- **C. Tài khoản demo:** dùng để thử API ở máy local.

---

## A. ERD các bảng dùng chung

**Quy ước:**

| Ký hiệu | Nghĩa |
|---|---|
| Đường liền `--` | Có khóa ngoại (FK) trong DB |
| Đường đứt `..` | Chỉ lưu `uuid`, **chưa có FK**: bảng đích thuộc người khác và chưa merge (C4), hoặc cố ý không FK (audit) |
| Bảng có ghi chú "placeholder" | Chưa có trong repo, do chủ sở hữu ghi bên cạnh tạo sau |

**Chủ sở hữu** (`04` mục 4.1):
- **Cường:** `users`, `roles`, `permissions`, `user_roles`, `role_permissions`, `user_sessions`, `employees`, `approval_*`, `audit_logs`, `policy_*`.
- **Quang:** `offices`, `departments`, `teams`, `positions`, `org_unit_head_history`, `skills`, `employee_skills`, `projects`, `project_members`, `allocation_requests`, `notifications`.

**Thêm bảng mới phải cập nhật ERD ở file này.** Test `ErdDocumentationTest` kiểm tra mọi bảng trong DB đều có mặt ở đây, quên thì CI đỏ. Khi làm báo cáo đồ án, dán từng khối Mermaid vào [mermaid.live](https://mermaid.live) để xuất PNG.

### A0. Tổng quan

```mermaid
erDiagram
    users }o--o{ roles : "user_roles"
    roles }o--o{ permissions : "role_permissions"
    users ||--o{ user_sessions : "phiên đăng nhập"
    users |o--o| employees : "employee_id"
    employees }o--|| offices : "office_id"
    employees }o--|| departments : "department_id"
    employees }o--o| teams : "team_id"
    employees }o..|| positions : "position_id (chưa FK)"
    employees ||--o| employee_sensitive_info : "employee_id"
    employees ||--o{ employment_contracts : "employee_id"
    employment_contracts ||--|{ contract_salaries : "contract_id"
    employees ||--o{ employee_transfers : "employee_id"
    offices ||--o{ announcements : "office_id (đối tượng nhận)"
    departments ||--o{ announcements : "department_id (đối tượng nhận)"
    users ||--o{ approval_requests : "người tạo"
    approval_requests ||--|{ approval_steps : ""
    approval_steps ||--o{ approval_step_approvers : "người duyệt (users)"
    approval_requests ||--o{ approval_watchers : "người theo dõi (users)"
    approval_requests ||--o{ approval_history : "dòng thời gian"
    policy_definitions ||--o{ policy_values : ""
    policy_values }o..o| offices : "ghi đè theo văn phòng"
    audit_logs }o..o| users : "actor_id (snapshot)"
    employees ||..o{ employee_skills : "employee_id"
    skills ||--o{ employee_skills : "skill_id"
    notifications }o--|| users : "recipient_user_id"
```

### A1. Tài khoản và quyền

```mermaid
erDiagram
    users ||--o{ user_roles : "user_id"
    roles ||--o{ user_roles : "role_id"
    roles ||--o{ role_permissions : "role_id"
    permissions ||--o{ role_permissions : "permission_id"
    users ||--o{ user_sessions : "user_id"

    users {
        uuid id PK
        citext email UK "lưu chữ thường"
        varchar password_hash "null = chưa đặt mật khẩu"
        varchar google_sub UK
        varchar display_name
        varchar status "PENDING ACTIVE LOCKED DISABLED"
        uuid employee_id UK "FK employees"
        timestamptz password_changed_at
        timestamptz email_verified_at
        timestamptz last_login_at
    }
    roles {
        uuid id PK
        varchar code UK "ADMIN HR MANAGER EMPLOYEE + role tự tạo"
        varchar name
        varchar description
        boolean is_system
    }
    permissions {
        uuid id PK
        varchar code UK "resource:action"
        varchar name
        varchar description
    }
    user_roles {
        uuid user_id PK, FK
        uuid role_id PK, FK
        timestamptz assigned_at
    }
    role_permissions {
        uuid role_id PK, FK
        uuid permission_id PK, FK
    }
    user_sessions {
        uuid id PK
        uuid user_id FK
        varchar token_hash UK "SHA-256 của refresh token"
        uuid family_id "phát hiện dùng lại token"
        varchar ip_address
        varchar user_agent
        timestamptz expires_at
        timestamptz last_used_at
        timestamptz revoked_at
        varchar revoked_reason
    }
```

- Mọi bảng kế thừa `BaseEntity` có thêm `created_at`, `updated_at`, `created_by`, `updated_by`, `version`. Các sơ đồ không vẽ lại những cột này. Ngoại lệ: `user_roles`, `role_permissions` (bảng nối), `audit_logs` và `approval_history` (chỉ ghi thêm).
- Chi tiết: [modules/auth/README.md](../src/main/java/com/hrmworkforce/backend/modules/auth/README.md), [modules/user/README.md](../src/main/java/com/hrmworkforce/backend/modules/user/README.md).

### A2. Hồ sơ nhân viên và tổ chức

```mermaid
erDiagram
    users |o--o| employees : "employee_id (FK)"
    employees }o--|| offices : "office_id"
    employees }o--|| departments : "department_id"
    employees }o--o| teams : "team_id"
    employees }o..|| positions : "position_id (chưa FK)"
    departments |o--o| employees : "head_employee_id"
    teams |o--o| employees : "lead_employee_id"
    employees ||--o| employee_sensitive_info : "employee_id"
    departments ||--o{ teams : "department_id"
    departments ||..o{ org_unit_head_history : "unit_id (DEPARTMENT)"
    teams ||..o{ org_unit_head_history : "unit_id (TEAM)"

    employees {
        uuid id PK
        varchar employee_code UK "NV00001, DB cấp"
        varchar full_name
        citext work_email UK "nguồn gốc email"
        uuid office_id
        uuid department_id
        uuid team_id "có thể trống"
        uuid position_id
        varchar level "INTERN ... PRINCIPAL"
        varchar employment_type "FULL_TIME PROBATION INTERN CONTRACTOR"
        varchar status "ONBOARDING ACTIVE ON_LEAVE TERMINATED"
        date hire_date
        date termination_date
        varchar phone
        citext personal_email
        date date_of_birth
        varchar gender
        varchar address
    }
    employee_sensitive_info {
        uuid employee_id PK "FK employees"
        varchar national_id UK "CCCD 12 số"
        date national_id_issued_on
        varchar national_id_issued_place
        varchar tax_code UK "10 hoặc 13 số"
        varchar social_insurance_no "BHXH 10 số"
        varchar bank_name
        varchar bank_account_no
        varchar bank_account_holder
        int tax_dependents "người phụ thuộc (thuế TNCN)"
    }
    offices {
        uuid id PK
        varchar code UK "HN, DN... (lưu chữ HOA)"
        varchar name
        varchar city
        varchar address
        varchar timezone "IANA, mặc định Asia/Ho_Chi_Minh"
        varchar min_wage_region "I II III IV, có thể trống"
        boolean active "false = ngừng dùng"
    }
    departments {
        uuid id PK
        varchar code UK
        varchar name
        uuid head_employee_id "trưởng phòng (employees.id)"
        boolean is_executive "Ban Giám đốc, tối đa một phòng"
        boolean active
    }
    teams {
        uuid id PK
        varchar code UK
        varchar name
        uuid department_id FK
        uuid lead_employee_id "trưởng team (employees.id)"
        boolean active
    }
    positions {
        uuid id PK
        varchar code UK
        varchar name "chức danh, không có level"
        boolean active
    }
    org_unit_head_history {
        uuid id PK
        varchar unit_type "DEPARTMENT TEAM"
        uuid unit_id "departments.id hoặc teams.id"
        uuid employee_id "người giữ"
        date valid_from
        date valid_to "null = đang giữ"
    }
```

- **Không có `manager_id`.** Quản lý trực tiếp được suy ra: thành viên team có quản lý là trưởng team; trưởng team hoặc người không thuộc team có quản lý là trưởng phòng (C4); trưởng phòng có quản lý là **giám đốc** (trưởng phòng Ban Giám đốc, `departments.is_executive`); giám đốc không có quản lý. Cấp nào trống thì lên cấp kế tiếp. Lý do: [`de-xuat/to-chuc-va-luat-duyet.md`](de-xuat/to-chuc-va-luat-duyet.md) mục 2.
- **Bảng tổ chức (Quang, 1.3):** không xóa đơn vị, chỉ ngừng dùng (`active`); đơn vị còn nhân viên đang làm việc thì không ngừng dùng được. `org_unit_head_history` ghi ai làm trưởng phòng / trưởng team từ ngày nào đến ngày nào (giờ Việt Nam). Chi tiết: [modules/organization/README.md](../src/main/java/com/hrmworkforce/backend/modules/organization/README.md) mục 9.
- **Khóa ngoại (1.4):** `employees` → `offices` / `departments` / `teams` và `departments.head_employee_id` / `teams.lead_employee_id` → `employees`. Tạo với `NOT VALID` (không kiểm tra lại dữ liệu cũ; cách dọn ghi trong migration `V20261105_1`). `position_id` **chưa có FK** cho tới khi `OrgTestData` của module organization tạo chức vụ thật; API hồ sơ vẫn kiểm tra chức vụ tồn tại.
- **Thông tin nhạy cảm** (CCCD, mã số thuế, BHXH, tài khoản ngân hàng, người phụ thuộc): bảng riêng `employee_sensitive_info` (1.4). Chỉ HR (`employee:sensitive`) và chính nhân viên xem; Manager không xem.
- Chi tiết cột và lý do tách `users` / `employees`: [modules/employee/README.md](../src/main/java/com/hrmworkforce/backend/modules/employee/README.md).

### A2b. Kỹ năng (Quang, 3.9)

```mermaid
erDiagram
    skills ||--o{ employee_skills : "skill_id (FK)"
    employees ||..o{ employee_skills : "employee_id"
    employees ||..o{ employee_skills : "confirmed_by_employee_id"

    skills {
        uuid id PK
        varchar code UK "JAVA, SPRING_BOOT (lưu chữ HOA)"
        varchar name "unique không phân biệt hoa thường"
        varchar category "PROGRAMMING_LANGUAGE FRAMEWORK DATABASE ..."
        varchar description
        boolean active "false = ngừng dùng, không cho khai mới"
    }
    employee_skills {
        uuid id PK
        uuid employee_id "employees.id; unique cùng skill_id"
        uuid skill_id FK
        integer self_level "1-5 nhân viên tự khai; null = quản lý thêm hộ"
        integer confirmed_level "1-5 quản lý chốt; null = chưa xác nhận"
        numeric years_experience
        varchar note
        uuid confirmed_by_employee_id "người xác nhận"
        timestamptz confirmed_at
        varchar confirmed_note "lý do của người xác nhận; bắt buộc khi chốt khác mức tự khai"
    }
```

- **Mức hiệu lực** = `confirmed_level` nếu có, không thì `self_level`. Module khác đọc qua `SkillQueryService` (mức + cờ `confirmed`), không đọc thẳng bảng. Thang mức: [`policies/skill.md`](policies/skill.md).
- Nhân viên đổi mức tự khai thì xác nhận cũ bị xóa (trừ khi mức mới bằng mức đã chốt). Lịch sử thay đổi nằm ở `audit_logs`, không có bảng lịch sử riêng.
- Chi tiết: [modules/skill/README.md](../src/main/java/com/hrmworkforce/backend/modules/skill/README.md).

### A2c. Dự án, thành viên, phân bổ (Quang, 3.1 + 3.2 + 3.4)

```mermaid
erDiagram
    departments ||--o{ projects : "owner_department_id"
    offices ||--o{ projects : "office_id"
    employees |o--o{ projects : "appointed_by_employee_id"
    projects ||--o{ project_members : "project_id"
    employees ||--o{ project_members : "employee_id"
    projects ||--o{ allocation_requests : "project_id"
    employees ||--o{ allocation_requests : "employee_id, requested_by_employee_id"

    projects {
        uuid id PK
        varchar code UK "2-10 ký tự, không đổi"
        varchar name
        varchar description
        varchar type "TIME_AND_MATERIAL FIXED_PRICE ODC PRODUCT TRAINING INTERNAL"
        boolean billable
        uuid owner_department_id FK
        uuid office_id FK
        date start_date
        date end_date "ngày kết thúc dự kiến"
        varchar status "ACTIVE CLOSED"
        date closed_on
        uuid appointed_by_employee_id FK "người chỉ định PM"
    }
    project_members {
        uuid id PK
        uuid project_id FK
        uuid employee_id FK
        varchar role "PM MEMBER OBSERVER"
        int allocation_percent "bội số của 5; OBSERVER không có"
        date from_date
        date to_date "null = chưa kết thúc"
    }
    allocation_requests {
        uuid id PK
        uuid project_id FK
        uuid employee_id FK "người được phân bổ"
        int percent "bội số của 5, từ 5 đến 100"
        date from_date
        date to_date "null = không có ngày kết thúc"
        varchar note
        varchar status "PENDING APPROVED REJECTED WITHDRAWN"
        uuid requested_by_employee_id FK "null: Admin không có hồ sơ"
        uuid approval_request_id "yêu cầu duyệt loại ALLOCATION"
        timestamptz decided_at
    }
```

- **PM là một dòng `project_members`**, không phải cột của `projects`, vì vai trò có hiệu lực theo ngày. Mỗi dự án có một PM đang giữ, mỗi người có một dòng đang mở trong một dự án (unique index có điều kiện).
- **Đề xuất phân bổ** (`V20261108_2`, 3.4): "từ ngày A đến ngày B, X% cho dự án". Trưởng phòng của nhân viên + PM duyệt qua bộ máy approval (loại `ALLOCATION`); duyệt xong thì phân bổ trong khoảng đó thành một dòng `MEMBER` với X%, ngoài khoảng giữ nguyên. Trần 100% tính cả đề xuất đang chờ. Luật: README module mục 8.
- Module khác đọc qua `ProjectQueryService`, `ProjectAccessService`, `AllocationQueryService`.
- Chi tiết: [modules/project/README.md](../src/main/java/com/hrmworkforce/backend/modules/project/README.md).

**Việc, sprint, giờ làm** (`V20261107_1`; ngày bắt đầu, nhóm công việc, mức kỹ năng: `V20261123_1`). Đặc tả:
[`de-xuat/dieu-phoi-cong-viec.md`](de-xuat/dieu-phoi-cong-viec.md), workload:
[`de-xuat/goi-y-nhan-su-theo-task.md`](de-xuat/goi-y-nhan-su-theo-task.md).

```mermaid
erDiagram
    projects ||--o{ sprints : "project_id"
    projects ||--o{ work_items : "project_id"
    sprints |o--o{ work_items : "sprint_id"
    work_items ||--o{ work_item_links : "blocker, blocked"
    work_items ||--o{ work_item_skills : "work_item_id"
    work_items ||--o{ work_item_comments : "work_item_id"
    work_items ||--o{ work_item_attachments : "work_item_id"
    work_items ||--o{ work_item_history : "work_item_id"
    work_items ||--o{ worklogs : "work_item_id"
    work_categories |o--o{ work_items : "work_category_id"
    work_categories ||--o{ work_category_skills : "work_category_id"
    sprints {
        uuid id PK
        uuid project_id FK
        varchar status
        date start_date
        date end_date
        int committed_minutes
    }
    work_items {
        uuid id PK
        uuid project_id FK
        varchar task_key UK
        uuid parent_id FK
        boolean is_common
        varchar status
        uuid assignee_employee_id FK
        uuid sprint_id FK
        uuid work_category_id FK "nhóm công việc, null = không chọn"
        date planned_start_date "null: lấy ngày bắt đầu sprint khi đọc"
        date due_date "null: lấy ngày kết thúc sprint khi đọc"
        int estimate_minutes
        int remaining_minutes
        int logged_minutes
        int baseline_estimate_minutes "mốc KPI, chụp lần đầu IN_PROGRESS"
        date baseline_due_date "mốc KPI, chỉ PM sửa kèm lý do"
        timestamptz baseline_set_at
    }
    work_item_links {
        uuid blocker_work_item_id FK
        uuid blocked_work_item_id FK
    }
    work_item_skills {
        uuid work_item_id FK
        uuid skill_id FK
        int min_level "1-5, null = chỉ cần có kỹ năng"
    }
    work_categories {
        uuid id PK
        varchar code UK "API, SCREEN, BUG_FIX..."
        varchar name
        varchar phase "ANALYSIS_DESIGN DEVELOPMENT TESTING_OPERATIONS MANAGEMENT_SUPPORT"
        int default_minutes "giờ gợi ý khi tạo việc"
        int sort_order
        boolean active
    }
    work_category_skills {
        uuid work_category_id FK
        uuid skill_id FK
        int min_level "1-5"
    }
    work_item_comments {
        uuid work_item_id FK
        uuid author_employee_id FK
        text body
    }
    work_item_attachments {
        uuid work_item_id FK
        uuid file_id FK "stored_files, UNIQUE"
        uuid uploaded_by_employee_id FK
        varchar file_name
        varchar content_type
        bigint size_bytes
    }
    work_item_history {
        uuid work_item_id FK
        varchar kind
        varchar from_value
        varchar to_value
        timestamptz occurred_at
        varchar note "lý do sửa mốc"
    }
    worklogs {
        uuid work_item_id FK
        uuid employee_id FK
        date work_date
        int minutes
        varchar status
        varchar ot_state "NONE WAIT OK"
        int over_cap_minutes "phút vượt trần thường"
    }
```

### A3. Phê duyệt, chính sách, audit, thông báo

```mermaid
erDiagram
    approval_requests ||--|{ approval_steps : "request_id"
    approval_steps ||--o{ approval_step_approvers : "step_id"
    approval_requests ||--o{ approval_watchers : "request_id"
    approval_requests ||--o{ approval_history : "request_id"
    users ||--o{ approval_requests : "requester_user_id"
    employees |o--o{ approval_requests : "requester_employee_id"
    employees |o--o{ approval_requests : "subject_employee_id"
    users ||--o{ approval_step_approvers : "approver_user_id"
    users ||--o{ approval_watchers : "user_id"
    policy_definitions ||--o{ policy_values : "policy_key"
    users |o..o{ audit_logs : "actor_id (không FK)"
    users ||--o{ notifications : "recipient_user_id"

    approval_requests {
        uuid id PK
        varchar type "LEAVE ALLOCATION ..."
        uuid ref_id "id bản ghi ở module gốc"
        uuid requester_user_id FK
        uuid requester_employee_id FK
        uuid subject_employee_id FK "người được đề xuất"
        uuid office_id "văn phòng người được đề xuất lúc gửi"
        varchar title "snapshot cho hộp việc"
        varchar summary
        varchar status "PENDING APPROVED REJECTED WITHDRAWN"
        int current_step_no
        timestamptz submitted_at
        timestamptz completed_at
    }
    approval_steps {
        uuid id PK
        uuid request_id FK
        int step_no
        varchar name
        varchar rule "DIRECT_MANAGER DEPARTMENT_HEAD OFFICE_HR SPECIFIC"
        varchar mode "ALL ANY"
        boolean requester_counts_as_approval
        uuid_array specific_employee_ids
        varchar status "WAITING IN_PROGRESS APPROVED REJECTED CANCELLED"
        timestamptz started_at
        timestamptz completed_at
    }
    approval_step_approvers {
        uuid id PK
        uuid step_id FK
        uuid approver_user_id FK
        uuid approver_employee_id
        varchar decision "PENDING APPROVED REJECTED NOT_REQUIRED"
        varchar assignment "RULE ESCALATED_* REQUESTER_PRE_APPROVED"
        varchar comment
        timestamptz decided_at
    }
    approval_watchers {
        uuid id PK
        uuid request_id FK
        uuid user_id FK
    }
    approval_history {
        uuid id PK
        uuid request_id FK
        int step_no
        varchar action "SUBMITTED STEP_STARTED ESCALATED ..."
        uuid actor_user_id "null = hệ thống"
        varchar comment
        jsonb metadata
        timestamptz created_at
    }
    policy_definitions {
        varchar key PK "module.ten_khoa"
        varchar value_type "INTEGER DECIMAL BOOLEAN STRING DURATION TIME"
        varchar description
        varchar owner_module
        numeric min_value
        numeric max_value
        boolean office_overridable
    }
    policy_values {
        uuid id PK
        varchar policy_key FK
        uuid office_id "null = toàn công ty"
        varchar value
        date valid_from
    }
    audit_logs {
        uuid id PK
        varchar action
        varchar category "AUTHENTICATION ACCOUNT ADMINISTRATION WORKFLOW"
        varchar outcome "SUCCESS FAILURE"
        uuid actor_id
        varchar actor_email "snapshot"
        varchar target_type
        varchar target_id
        varchar target_label "snapshot"
        uuid subject_employee_id "nhân viên mà dòng nói về (không FK)"
        varchar ip_address
        varchar user_agent
        jsonb metadata
        timestamptz created_at
    }
    notifications {
        uuid id PK
        uuid recipient_user_id FK "xóa tài khoản thì xóa theo"
        varchar type "APPROVAL_PENDING SKILL_CONFIRMED ..."
        jsonb params "tham số câu; frontend tự dịch"
        varchar link "đường dẫn frontend"
        varchar dedup_key "chống gửi trùng (job nhắc)"
        timestamptz read_at "null = chưa đọc"
        timestamptz created_at
    }
    stored_files {
        uuid id PK
        varchar purpose "CHECKIN_PHOTO LEAVE_ATTACHMENT"
        varchar object_key UK "khóa trên kho S3, không lưu URL"
        varchar content_type
        bigint size_bytes
        varchar status "PENDING ACTIVE DELETED"
        uuid owner_user_id
        timestamptz uploaded_at
    }
```

- **Phê duyệt:** mỗi bản ghi gốc chỉ có một yêu cầu đang chờ (index unique theo `(type, ref_id)` với `status = 'PENDING'`). Xem [modules/approval/README.md](../src/main/java/com/hrmworkforce/backend/modules/approval/README.md).
- **Chính sách:** giá trị có ngày hiệu lực, cho phép ghi đè theo văn phòng. Xem [modules/policy/README.md](../src/main/java/com/hrmworkforce/backend/modules/policy/README.md). Tham số lương là các khóa `payroll.*` (migration `V20261119_2`, không ghi đè theo văn phòng, biểu thuế tách `payroll.tax_bracket_<bậc>_upto/_rate`), `PayrollParamsProvider` dựng `PayrollParams` theo ngày cuối kỳ và báo lỗi nếu thiếu khóa.
- **Audit:** chỉ ghi thêm, không FK tới `users`, để bản ghi vẫn còn khi tài khoản đổi hoặc bị xóa. Xem [modules/audit/README.md](../src/main/java/com/hrmworkforce/backend/modules/audit/README.md).
- **Thông báo:** lưu loại + tham số, không lưu câu đã dịch. Module thông báo nghe event của bộ máy duyệt, kỹ năng, dự án; module khác gọi `NotificationService`. Unique một phần `(recipient_user_id, dedup_key)` chống gửi trùng. Xem [modules/notification/README.md](../src/main/java/com/hrmworkforce/backend/modules/notification/README.md).
- **File:** nội dung nằm trên kho S3 (MinIO / Supabase), bảng chỉ giữ metadata. Module khác lưu `xxx_file_id` trỏ tới `stored_files.id`, không lưu URL. Xem [modules/file/README.md](../src/main/java/com/hrmworkforce/backend/modules/file/README.md).

### A4. Chấm công khuôn mặt (Trường, bản demo)

```mermaid
erDiagram
    employees ||--o| face_profiles : "employee_id"
    employees ||--o{ face_consent_records : "employee_id"
    face_consent_versions |o--o{ face_consent_records : "policy_version"
    face_consent_records |o--o| face_profiles : "consent_record_id"
    face_profiles ||--o{ face_templates : "profile_id"
    stored_files |o--o| face_templates : "photo_file_id"
    employees ||--o{ attendance_punches : "employee_id"
    stored_files |o--o| attendance_punches : "photo_file_id"
    offices ||--o{ kiosk_devices : "office_id"
    offices ||--o{ office_ip_ranges : "office_id"
    kiosk_devices |o--o{ attendance_punches : "kiosk_device_id"

    face_profiles {
        uuid id PK
        uuid employee_id UK "FK employees"
        varchar status "ACTIVE REVOKED"
        varchar model "buffalo_l: embedding khác model không so được"
        varchar consent_version
        timestamptz consented_at
        uuid consent_recorded_by "tài khoản xác nhận"
        uuid consent_record_id FK
        timestamptz enrolled_at
        timestamptz revoked_at
    }
    face_consent_versions {
        integer version PK
        text content_vi
        text content_en
        timestamptz published_at
    }
    face_consent_records {
        uuid id PK
        uuid employee_id FK
        integer policy_version FK
        varchar legacy_version "chỉ HR_RECORDED"
        varchar source "EMPLOYEE HR_RECORDED"
        text content_vi "nguyên văn khi xác nhận"
        text content_en "nguyên văn khi xác nhận"
        uuid recorded_by_user_id
        timestamptz consented_at
        timestamptz withdrawal_requested_at
        timestamptz withdrawn_at
    }
    face_templates {
        uuid id PK
        uuid profile_id FK
        real_array embedding "512 số"
        numeric det_score
        uuid photo_file_id FK "ảnh mẫu"
    }
    attendance_punches {
        uuid id PK
        uuid employee_id FK
        uuid office_id "snapshot"
        date work_date "theo giờ văn phòng"
        timestamptz punched_at "giờ máy chủ"
        varchar source "KIOSK WEB"
        numeric match_score
        varchar match_level "HIGH MEDIUM"
        boolean user_confirmed
        uuid photo_file_id FK
        varchar client_ip
        uuid kiosk_device_id FK
        boolean outside_network
        uuid recorded_by "tài khoản chấm cá nhân hoặc kiosk cũ"
    }
    kiosk_devices {
        uuid id PK
        uuid office_id FK
        varchar name
        varchar status "UNPAIRED ACTIVE REVOKED"
        varchar pairing_code_hash UK
        timestamptz pairing_code_expires_at
        varchar token_hash UK
    }
    office_ip_ranges {
        uuid id PK
        uuid office_id FK
        cidr cidr "duy nhất trong văn phòng"
        varchar note
    }
```

- **Một lần quét = một dòng** `attendance_punches`, chỉ ghi thêm; check-in = lần đầu trong ngày, check-out = lần cuối. Không có cột vào/ra.
- **Gỡ khuôn mặt** xóa `face_templates` (dữ liệu sinh trắc học), giữ dòng `face_profiles` trạng thái `REVOKED`.
- Mỗi lần đồng ý giữ nguyên cả hai bản ngôn ngữ tại thời điểm ghi nhận. Các hồ sơ cũ đang hoạt động có nguồn `HR_RECORDED`.
- Xem [modules/attendance/README.md](../src/main/java/com/hrmworkforce/backend/modules/attendance/README.md).

### A5. Lịch văn phòng, giờ làm riêng, bảng công ngày (Trường)

```mermaid
erDiagram
    employees ||--o{ shift_change_requests : "employee_id"
    employees ||--o{ employee_work_schedules : "employee_id"
    shift_change_requests |o--o| employee_work_schedules : "request_id"
    employees ||--o{ timesheet_days : "employee_id"
    employees ||--o{ attendance_explanations : "employee_id"
    employees ||--o{ timesheet_day_decisions : "employee_id"
    employees ||--o{ timesheet_manual_adjustments : "employee_id"
    employees ||--o{ timesheet_change_log : "employee_id"
    offices ||--o{ attendance_incidents : "office_id"
    attendance_explanations |o--o{ timesheet_day_decisions : "explanation_id"
    timesheet_day_decisions |o--o{ timesheet_days : "decision_id"
    attendance_incidents |o--o{ timesheet_days : "incident_id"
    employees ||--o{ timesheet_late_changes : "employee_id"
    timesheet_periods ||--o{ timesheet_late_changes : "period_id"
    users |o--o{ timesheet_periods : "locked_by, closing_started_by"
    users |o--o{ timesheet_late_changes : "created_by"
    employees ||--o{ timesheet_confirmations : "employee_id"
    users |o--o{ timesheet_confirmations : "handled_by"
    timesheet_periods ||--o{ timesheet_office_closings : "period_month"
    offices ||--o{ timesheet_office_closings : "office_id"
    users ||--o{ timesheet_office_closings : "closed_by"
    users |o--o{ timesheet_office_closings : "reopened_by"
    timesheet_office_closings ||--o{ timesheet_office_closing_employees : "period_month, closing_id"
    employees ||--o{ timesheet_office_closing_employees : "employee_id"

    timesheet_office_closings {
        uuid id PK
        date period_month FK
        uuid office_id FK "tối đa một dòng chưa trả lại mỗi tháng và văn phòng"
        uuid closed_by FK
        timestamptz closed_at
        uuid reopened_by FK
        timestamptz reopened_at
        varchar reopen_reason
    }
    timesheet_office_closing_employees {
        date period_month PK,FK
        uuid employee_id PK,FK
        uuid closing_id FK
    }
    timesheet_periods {
        uuid id PK
        date period_month UK "ngày 1 của tháng; tạo lười, chưa có dòng = OPEN"
        date start_date
        date end_date
        varchar status "OPEN LOCKED, không có đường LOCKED về OPEN"
        timestamptz closing_started_at "dấu đang có người chốt (claim), null khi không ai chốt"
        uuid closing_started_by FK
        timestamptz locked_at
        uuid locked_by FK
        jsonb lock_summary "số nhân viên, số ngày, cảnh báo lúc chốt"
        bigint version
    }
    timesheet_late_changes {
        uuid id PK
        uuid employee_id FK
        date work_date
        uuid period_id FK "kỳ đã LOCKED"
        varchar source "EXPLANATION_APPROVED LEAVE_APPROVED WFH_APPROVED INCIDENT HR_REQUEST"
        varchar ref_type
        uuid ref_id
        numeric proposed_paid_units "null = chưa đề xuất số công"
        varchar reason
        uuid created_by FK "null = hệ thống"
        timestamptz created_at
        date consumed_payroll_period "lương gán khi đã tạo ADJUST"
    }
    timesheet_confirmations {
        uuid id PK
        uuid employee_id FK "UK cùng period_month"
        date period_month "ngày 1 của tháng"
        varchar kind "CONFIRM DISPUTE"
        varchar note "bắt buộc khi DISPUTE"
        numeric paid_units "tổng công lúc trả lời"
        timestamptz responded_at
        varchar handled_note "HR trả lời thắc mắc"
        uuid handled_by FK
        timestamptz handled_at
    }
    calendar_special_days {
        uuid id PK
        uuid office_id "null = mọi văn phòng"
        date day
        varchar kind "HOLIDAY WORKDAY"
        varchar name
    }
    shift_change_requests {
        uuid id PK
        uuid employee_id FK
        time start_time "null = về giờ văn phòng"
        varchar reason
        varchar status "PENDING APPROVED REJECTED WITHDRAWN"
        date effective_from "ghi khi duyệt"
        timestamptz decided_at
    }
    employee_work_schedules {
        uuid id PK
        uuid employee_id FK
        uuid office_id "văn phòng lúc duyệt"
        time start_time
        date effective_from
        date effective_to "không gồm; null = đang dùng"
        uuid request_id FK
    }
    timesheet_days {
        uuid id PK
        uuid employee_id FK
        date work_date "UK cùng employee_id"
        uuid office_id
        varchar day_type "WORKING_DAY WEEKLY_OFF HOLIDAY"
        varchar status "WORK LATE EARLY ..."
        time scheduled_start
        time scheduled_end
        timestamptz first_in
        timestamptz last_out
        int late_minutes
        int early_minutes
        int worked_minutes
        numeric paid_units "0 đến 1 theo tỷ lệ giờ, làm tròn 0.1; null = chờ quyết"
        varchar leave_part "FULL_DAY MORNING AFTERNOON; null = không nghỉ"
        varchar leave_type_code
        timestamptz computed_at
        varchar remote_part "buổi WFH đã duyệt"
        boolean outside_office "chấm cá nhân không có đơn WFH"
        varchar paid_units_source "SCAN EXPLANATION HR_DECISION HR_ADJUST INCIDENT"
        uuid decision_id FK "quyết định HR đang áp"
        uuid incident_id FK "sự cố đang áp"
        boolean needs_review "HR xem lại: quyết định thắng đơn nghỉ/WFH duyệt sau"
    }
    attendance_explanations {
        uuid id PK
        uuid employee_id FK
        date work_date
        timestamptz claimed_in "giờ vào khai"
        timestamptz claimed_out "giờ ra khai"
        varchar reason
        uuid attachment_file_id FK
        varchar status "PENDING APPROVED REJECTED WITHDRAWN"
        uuid approval_request_id FK "null nếu MISSING_OUT do HR quyết"
        varchar applied_as
        boolean is_current
        uuid superseded_by FK
    }
    timesheet_day_decisions {
        uuid id PK
        uuid employee_id FK
        date work_date "UK dòng hiện hành cùng employee_id"
        varchar choice "FULL HALF ZERO"
        numeric paid_units "1 / 0.5 / 0"
        varchar reason
        boolean no_explanation
        uuid explanation_id FK
        boolean is_current
        uuid superseded_by FK
    }
    attendance_incidents {
        uuid id PK
        uuid office_id FK
        timestamptz start_at
        timestamptz end_at
        varchar reason
        varchar status "ACTIVE CANCELLED"
        boolean is_current
        uuid superseded_by FK
    }
    timesheet_manual_adjustments {
        uuid id PK
        uuid employee_id FK
        date work_date
        numeric new_paid_units
        timestamptz new_in
        timestamptz new_out
        varchar reason
        boolean is_current
        uuid superseded_by FK
    }
    timesheet_change_log {
        uuid id PK
        uuid employee_id FK
        date work_date
        uuid office_id
        varchar action "EXPLAIN_SUBMIT DECISION_SET MANUAL_ADJUST ..."
        uuid actor_user_id FK "null = hệ thống"
        jsonb before_json
        jsonb after_json
        varchar time_source_before
        varchar time_source_after
        varchar reason
        varchar ref_type
        uuid ref_id
        timestamptz created_at "chỉ thêm, không sửa"
    }
```

- **Giờ bắt đầu mặc định của văn phòng** là tham số `calendar.work_start` (`policy_values`, theo văn phòng, có ngày hiệu lực). Nghỉ trưa cố định 12:00–13:00, một ngày 8 giờ, nên chỉ cần lưu giờ bắt đầu.
- **Giờ riêng** chỉ lưu bản đã duyệt, theo khoảng hiệu lực; đổi giờ thì đóng dòng cũ, thêm dòng mới.
- **`timesheet_change_log`** chỉ thêm: ghi qua `TimesheetChangeLogService.append` (cùng giao dịch với thay đổi, bắt buộc lý do với giải trình / quyết định / sửa công / sự cố), đọc qua `history(employeeId, from, to)`; `recompute` không ghi vết.
- **Nguồn công** của ngày (`paid_units_source`) do `TimesheetDayResolver` chọn; tham số làm tròn công và khoảng cách vào/ra tối thiểu (`attendance.paid_units_rounding_mode`, `attendance.paid_units_rounding_step`, `attendance.min_span_percent`) đọc từ `policy_values` theo văn phòng và ngày hiệu lực.
- **HR quyết ngày thiếu giờ ra** (`MissingOutDecisionService`, quyền `attendance:manage`): ghi `timesheet_day_decisions` (đổi quyết định = dòng mới, dòng cũ `is_current = false` và `superseded_by` trỏ dòng mới), rồi `TimesheetService.recompute` cùng giao dịch dưới khóa theo nhân viên; ngày vẫn `MISSING_OUT` nhưng `paid_units` = 1 / 0,5 / 0 kèm `decision_id`. Không có bảng mới. API: `GET /api/timesheet-days/pending-decisions`, `POST /api/timesheet-days/decisions`, `POST /api/timesheet-days/decisions/batch`.
- **Giải trình công** (`AttendanceExplanationService`, `AttendanceExplanationApprovalHandler`): ghi `attendance_explanations` (không bảng mới). Gửi: ngày của chính mình, đã qua, trong 7 ngày dương lịch (múi giờ văn phòng), có lý do, không gửi chồng đơn chờ; ngày `MISSING_OUT` đi đường HR (`approval_request_id` null, HR `attendance:manage` duyệt / từ chối kèm lý do, không xử lý đơn của chính mình, người sau 409), ngày khác tạo yêu cầu `ApprovalType.ATTENDANCE_EXPLANATION` một bước `DIRECT_MANAGER`. Duyệt: đổi sang APPROVED, `recompute` cùng giao dịch dưới `lockEmployee`, ghi vết `EXPLAIN_APPROVED` (từ chối / hủy: `EXPLAIN_REJECTED` / `EXPLAIN_WITHDRAWN`, không đổi công). Handler đăng ký theo mẫu `ShiftChangeApprovalHandler` (không sửa enum, `ATTENDANCE_EXPLANATION` đã có). API: `POST /api/attendance-explanations`, `POST .../{id}/cancel`, `GET .../me`, `GET .../hr-queue`, `POST .../{id}/hr-approve`, `POST .../{id}/hr-reject`.
- **Kỳ công** (`timesheet_periods`, V20261119_1): một kỳ cho cả công ty theo tháng, trạng thái `OPEN` / `LOCKED`, tạo lười (kỳ chưa có dòng là `OPEN`). Chốt (`TimesheetPeriodService.lock`, quyền `attendance:manage` và phạm vi toàn công ty): claim bằng `closing_started_at`, tính lại cả tháng theo lô, rồi một giao dịch ngắn `for update` kiểm lại `MISSING_OUT` chưa quyết, đặt `LOCKED`, ghi `lock_summary` và audit `TIMESHEET_PERIOD_LOCKED`. Không có thao tác mở lại kỳ. Khóa theo thứ tự: dòng kỳ trước, khóa advisory nhân viên sau. `TimesheetPeriodGuard`: hành động người dùng gặp kỳ `LOCKED` thì 409 `PERIOD_LOCKED`; đường hệ thống bỏ qua ngày đã khóa. Sự kiện nghiệp vụ muộn (đơn nghỉ / WFH, giải trình duyệt sau chốt, HR đề xuất) ghi `timesheet_late_changes` để lương tạo `ADJUST` kỳ sau; không sửa `timesheet_days` của kỳ đã khóa.
- **`timesheet_days`** tính lại mỗi lần đọc và sau mỗi lần chấm (upsert) cho tới khi kỳ chứa ngày đó `LOCKED`; từ đó đọc trả dòng đã lưu, không upsert.
- Xem [modules/timesheet/README.md](../src/main/java/com/hrmworkforce/backend/modules/timesheet/README.md).

### A6. Nghỉ phép: loại nghỉ, đơn nghỉ, sổ phép năm (Trường)

```mermaid
erDiagram
    leave_types ||--o{ leave_requests : "leave_type_code"
    employees ||--o{ leave_requests : "employee_id"
    employees ||--o{ remote_work_requests : "employee_id"
    employees ||--o{ leave_balance_entries : "employee_id"
    leave_requests |o--o{ leave_balance_entries : "request_id"

    leave_types {
        varchar code PK "ANNUAL PERSONAL_PAID SICK UNPAID"
        varchar name
        boolean paid
        boolean deducts_balance "trừ quỹ phép năm"
        boolean notice_required "gửi muộn thì đánh dấu gấp"
        boolean backdate_allowed "được gửi sau (nghỉ ốm)"
        numeric max_days_per_request
        int sort_order
        boolean active
    }
    leave_requests {
        uuid id PK
        uuid employee_id FK
        varchar leave_type_code FK
        date start_date
        date end_date
        varchar part "FULL_DAY MORNING AFTERNOON; nửa ngày chỉ khi một ngày"
        numeric days "số ngày làm việc thực"
        varchar reason
        boolean short_notice
        varchar status "PENDING APPROVED REJECTED WITHDRAWN CANCELLED"
        timestamptz decided_at
        varchar cancel_status "yêu cầu hủy: PENDING APPROVED REJECTED WITHDRAWN"
        varchar cancel_reason
    }
    remote_work_requests {
        uuid id PK
        uuid employee_id FK
        date work_date "mỗi đơn một ngày"
        varchar part "FULL_DAY MORNING AFTERNOON"
        varchar reason_code "HEALTH FAMILY PERSONAL_TRAVEL DISASTER OFFICE_INCIDENT WORK_REQUIRED"
        varchar detail
        boolean short_notice
        varchar status "PENDING APPROVED REJECTED WITHDRAWN CANCELLED"
        timestamptz decided_at
        varchar cancel_status "yêu cầu hủy: PENDING APPROVED REJECTED WITHDRAWN"
        varchar cancel_reason
    }
    leave_balance_entries {
        uuid id PK
        uuid employee_id FK
        int leave_year
        varchar kind "ACCRUAL HOLD RELEASE DEDUCT REFUND ADJUSTMENT"
        numeric days "có dấu; số dư = tổng theo năm"
        uuid request_id FK
        date period "ACCRUAL: tháng được cộng, UK cùng employee_id"
        varchar note
    }
```

- **Đơn nghỉ** là bản ghi gốc của yêu cầu duyệt `LEAVE`; hủy đơn đã duyệt là yêu cầu `LEAVE_CANCEL` cùng `ref_id`.
- **Sổ phép** chỉ ghi thêm: gửi đơn thì tạm giữ (`HOLD`), duyệt thì trả tạm giữ và trừ (`RELEASE` + `DEDUCT`), từ chối / rút thì trả tạm giữ, hủy đơn đã duyệt thì hoàn (`REFUND`). Cộng phép tháng (`ACCRUAL`) được bù khi đọc số dư.
- Xem [modules/leave/README.md](../src/main/java/com/hrmworkforce/backend/modules/leave/README.md).

### A7. Hợp đồng và lịch sử lương (Cường, 1.5)

```mermaid
erDiagram
    employees ||--o{ employment_contracts : "employee_id"
    employment_contracts ||--|{ contract_salaries : "contract_id"
    employees ||--o{ contract_salaries : "employee_id"

    employment_contracts {
        uuid id PK
        uuid employee_id FK
        varchar contract_number UK
        varchar type "PROBATION FIXED_TERM INDEFINITE INTERNSHIP SERVICE"
        date start_date
        date end_date "ngày cuối, tính cả ngày đó; null = không thời hạn"
        boolean employment_synced
    }
    contract_salaries {
        uuid id PK
        uuid contract_id FK
        uuid employee_id FK
        date effective_from
        numeric base_salary
        numeric lunch_allowance
        numeric other_allowance
        numeric insurance_salary
        varchar reason
    }
```

- Không có `valid_to`: mức lương áp dụng tới ngày trước mức kế tiếp. Cùng `effective_from` thì mức tạo sau thắng.
- Xem [modules/contract/README.md](../src/main/java/com/hrmworkforce/backend/modules/contract/README.md).

### A8. Điều chuyển và lịch sử công tác (Cường, 1.9)

```mermaid
erDiagram
    employees ||--o{ employee_transfers : "employee_id"
    employee_transfers }o..o| approval_requests : "ref_id (type TRANSFER, không FK)"

    employee_transfers {
        uuid id PK
        uuid employee_id FK
        uuid from_office_id "ảnh chụp lúc tạo, không FK"
        uuid from_department_id
        uuid from_team_id
        uuid from_position_id
        uuid to_office_id "trạng thái đích đầy đủ"
        uuid to_department_id
        uuid to_team_id
        uuid to_position_id
        date effective_date "hồ sơ chỉ đổi khi tới ngày này"
        varchar reason
        varchar status "PENDING APPROVED APPLIED REJECTED WITHDRAWN CANCELLED"
        date applied_on
        varchar cancel_reason
    }
```

- Mỗi nhân viên chỉ một đề xuất đang chạy (`PENDING` hoặc `APPROVED`): index duy nhất một phần.
- Dòng `APPLIED` là **lịch sử công tác**, giữ vĩnh viễn (audit chỉ giữ 365 ngày).
- Xem [modules/transfer/README.md](../src/main/java/com/hrmworkforce/backend/modules/transfer/README.md).

### A9. Bảng tin nội bộ (Cường, announcement)

```mermaid
erDiagram
    offices ||--o{ announcements : "office_id (đối tượng nhận)"
    departments ||--o{ announcements : "department_id (đối tượng nhận)"
    announcements }o..o| users : "published_by (không FK)"
    announcement_categories ||--o{ announcements : "category_id"
    stored_files ||--o{ announcements : "cover_file_id (ảnh bìa)"

    announcement_categories {
        uuid id PK
        varchar name "tiếng Việt, duy nhất không phân biệt hoa thường, tối đa 50"
        varchar name_en "tiếng Anh, không bắt buộc, duy nhất khi có"
        varchar color "SLATE BLUE GREEN AMBER ROSE VIOLET"
        int sort_order
        boolean active "ngừng dùng thay vì xóa"
    }

    announcements {
        uuid id PK
        varchar title "tối đa 200"
        text content "Markdown thô, tối đa 20000"
        uuid category_id FK
        uuid cover_file_id FK "ảnh bìa, không bắt buộc"
        varchar status "DRAFT PUBLISHED REMOVED"
        boolean pinned
        varchar audience_type "COMPANY OFFICE DEPARTMENT"
        uuid office_id FK "chỉ khi OFFICE"
        uuid department_id FK "chỉ khi DEPARTMENT"
        timestamptz published_at
        uuid published_by "user id người đăng"
        timestamptz removed_at
    }
```

- Đối tượng nhận nhất quán theo `audience_type` (CHECK trong DB). Phòng ban không thuộc văn phòng nào nên `DEPARTMENT` là người của phòng ở mọi văn phòng.
- Gỡ bài là đổi `status`, không xóa dòng.
- Loại bài là bảng riêng (4 loại có sẵn, id cố định `…c001` đến `…c004`): HR toàn công ty và Admin thêm / sửa, **không xóa** loại, chỉ ngừng dùng.
- Ảnh bìa trỏ tới `stored_files` (kho riêng tư): không lưu URL, backend ký link ngắn hạn khi trả bài cho người được xem.
- Xem [modules/announcement/README.md](../src/main/java/com/hrmworkforce/backend/modules/announcement/README.md).

### A10. Kỳ lương, khoản nhập, phiếu lương (Trường, 2.7 + 2.8 + 2.9)

```mermaid
erDiagram
    users |o--o{ payroll_periods : "locked_by, calculated_by, submitted_by, approved_by, published_by, closed_by"
    approval_requests |o--o{ payroll_periods : "approval_request_id"
    payroll_periods ||--o{ payroll_inputs : "period_id"
    payroll_periods |o--o{ payroll_inputs : "adjust_source_period_id (kỳ gốc của ADJUST)"
    employees ||--o{ payroll_inputs : "employee_id"
    payroll_inputs |o--o| payroll_inputs : "superseded_by"
    payroll_periods ||--o{ payslips : "period_id"
    employees ||--o{ payslips : "employee_id"
    payslips ||--o{ payslip_lines : "payslip_id"
    payroll_periods ||--o{ payroll_status_log : "period_id"
    users ||--o{ payroll_status_log : "actor_user_id"
    payslips ||--o| payslip_feedback : "payslip_id"
    payroll_inputs |o--o| payslip_feedback : "adjust_input_id"
    users |o--o{ payslip_feedback : "handled_by"
    payroll_periods ||--o{ payslip_mail_logs : "period_id"
    positions |o--o{ payroll_performance_rates : "position_id"

    payroll_performance_rates {
        uuid id PK
        varchar level
        uuid position_id FK "null = mức chung của bậc"
        numeric amount "VND"
        date effective_from
        timestamptz created_at
        timestamptz updated_at
        uuid created_by
        uuid updated_by
        bigint version
    }
    employees ||--o{ payslip_mail_logs : "employee_id"

    payroll_periods {
        uuid id PK
        date period_month UK "ngày 1 của tháng; một kỳ cho cả công ty"
        date start_date
        date end_date
        varchar status "OPEN LOCKED CALCULATED APPROVED PUBLISHED CLOSED"
        timestamptz locked_at "OPEN sang LOCKED khi kỳ công LOCKED"
        uuid locked_by FK
        timestamptz calc_run_started_at "dấu đang tính, null khi không ai tính"
        uuid calc_run_started_by FK
        timestamptz calculated_at "lần tính gần nhất"
        uuid calculated_by FK
        timestamptz submitted_at "lần gửi duyệt gần nhất"
        uuid submitted_by FK
        uuid approval_request_id FK "đơn chờ duyệt do ApprovalService giữ, kỳ vẫn CALCULATED"
        timestamptz approved_at "xóa khi thu hồi duyệt"
        uuid approved_by FK
        timestamptz published_at
        uuid published_by FK
        date complaint_deadline "hết hạn thắc mắc"
        timestamptz closed_at
        uuid closed_by FK
        jsonb summary "số phiếu, số cảnh báo lần tính gần nhất"
        bigint version
    }
    payroll_inputs {
        uuid id PK
        uuid period_id FK
        uuid employee_id FK
        varchar code "BONUS KPI_BONUS ADJUST OT_HOURS_* (6 mã, ngày + đêm) KPI_COEFFICIENT"
        numeric amount "VND: thưởng >= 0, ADJUST có dấu khác 0"
        numeric quantity "giờ OT hoặc hệ số KPI"
        varchar reason "bắt buộc"
        uuid adjust_source_period_id FK "chỉ ADJUST: kỳ gốc"
        boolean is_current "sửa tạo dòng mới, dòng cũ false"
        uuid superseded_by FK
        timestamptz deleted_at "xóa mềm"
        uuid deleted_by FK
        varchar delete_reason
        bigint version
    }
    payslips {
        uuid id PK
        uuid period_id FK
        uuid employee_id FK "duy nhất cùng period_id"
        uuid office_id "văn phòng lúc tính"
        varchar contract_type
        numeric standard_days "N"
        numeric paid_days "W"
        numeric base_salary "snapshot hợp đồng"
        numeric lunch_allowance
        numeric other_allowance
        numeric performance_salary "lương hiệu suất tiềm năng"
        numeric insurance_salary
        int dependents
        numeric kpi_coefficient "hệ số KPI đã dùng"
        numeric ot_hours_normal
        numeric ot_hours_weekly_off
        numeric ot_hours_holiday
        numeric ot_hours_night_normal "giờ OT 22:00-06:00 ngày thường"
        numeric ot_hours_night_weekly_off
        numeric ot_hours_night_holiday
        jsonb salary_segments "các đoạn lương trong tháng"
        jsonb params "tham số đã resolve theo ngày cuối kỳ"
        jsonb inputs_snapshot "khoản nhập lúc tính"
        numeric block_a "khối A"
        numeric block_b "khối B"
        numeric adjust_total
        numeric gross
        numeric si_employee "BH người lao động"
        numeric taxable_income "chịu thuế"
        numeric assessable_income "tính thuế"
        numeric pit
        numeric net "có thể âm"
        boolean non_deductible "thực tập, HĐ dịch vụ: Net = Gross"
        jsonb warnings
        varchar ack_status "PENDING CONFIRMED DISPUTED"
        timestamptz ack_at
        timestamptz calculated_at
        bigint version
    }
    payslip_lines {
        uuid id PK
        uuid payslip_id FK "duy nhất cùng line_code, xóa theo phiếu"
        varchar line_code "BASIC ALLOWANCE_LUNCH OT_NORMAL SI_EMP PIT ..."
        varchar line_group "INCOME_A INCOME_B ADJUST DEDUCTION INFO"
        varchar name
        numeric base_amount "cơ sở, không làm tròn"
        numeric rate "tỷ lệ, không làm tròn"
        numeric amount "đã làm tròn một lần"
        varchar explanation "chuỗi cách tính"
        int sort_order
    }
    payroll_status_log {
        uuid id PK
        uuid period_id FK
        varchar from_status "null = tạo kỳ"
        varchar to_status
        uuid actor_user_id FK
        varchar reason "bắt buộc khi thu hồi duyệt"
        timestamptz created_at
    }
    payslip_feedback {
        uuid id PK
        uuid payslip_id FK "một phản hồi mỗi phiếu"
        varchar kind "CONFIRM DISPUTE"
        varchar note "bắt buộc khi DISPUTE"
        varchar status "OPEN RESOLVED"
        varchar decision "ACCEPTED REJECTED"
        varchar decision_reason "bắt buộc khi REJECTED"
        uuid handled_by FK
        timestamptz handled_at
        uuid adjust_input_id FK "ADJUST kỳ sau sinh ra khi ACCEPTED"
        bigint version
    }
    payslip_mail_logs {
        uuid id PK
        uuid period_id FK "duy nhất cùng employee_id"
        uuid employee_id FK
        varchar masked_email "đã che, không lưu địa chỉ đầy đủ"
        varchar status "PENDING SENT FAILED"
        varchar last_error "mã lỗi ngắn, vd NO_EMAIL"
        int attempts
        timestamptz sent_at
        bigint version
    }
```

- `payroll_periods`: kỳ lương của một tháng cho cả công ty, 6 trạng thái. "Chờ duyệt" không phải trạng thái: đơn nằm ở `approval_requests`, kỳ vẫn `CALCULATED`. Chỉ có đường `APPROVED` về `CALCULATED` (thu hồi duyệt), không mở lại kỳ.
- `payroll_inputs`: khoản HR nhập (thưởng, ADJUST, giờ OT, hệ số KPI) kèm lý do. Sửa tạo dòng mới (`is_current`, `superseded_by`), xóa là xóa mềm. Số người phụ thuộc đọc từ `employee_sensitive_info`, không lưu ở đây.
- `payroll_performance_rates`: mức lương hiệu suất theo bậc và chức danh, duy nhất theo `(level, position_id, effective_from)` kể cả mức chung có `position_id` null. Payroll tra theo ngày cuối kỳ.
- `payslips`: một phiếu mỗi (kỳ, nhân viên) kèm snapshot (N, W, lương, tham số, khoản nhập) và các tổng; tính lại thay toàn bộ phiếu của kỳ.
- `payslip_lines`: các dòng của phiếu, số tiền làm tròn một lần kèm chuỗi giải thích; xóa theo phiếu.
- `payroll_status_log`: nhật ký chuyển trạng thái kỳ, chỉ thêm, không có số tiền.
- `payslip_feedback`: "Đúng" hoặc "Thắc mắc" của nhân viên và kết quả xử lý của HR.
- `payslip_mail_logs`: nhật ký gửi mail thông báo phiếu lương theo từng người (mail chỉ có link, không có số tiền); email lưu dạng đã che.
- Số tiền không ghi vào `audit_logs` (chỉ mã, tháng, nhân viên, lý do). Xem [modules/payroll/README.md](../src/main/java/com/hrmworkforce/backend/modules/payroll/README.md).
- Giờ OT trên phiếu lấy từ `overtime_requests` đã `SETTLED` (A11). HR nhập bất kỳ mã `OT_HOURS_*` nào cho một người thì sáu mã nhập tay thay cả sáu số của hệ thống (cảnh báo `OT_MANUAL_OVERRIDE`).

### A11. Làm thêm giờ trong dự án (Trường, đề xuất OT)

```mermaid
erDiagram
    employees ||--o{ overtime_requests : "employee_id"
    employees ||--o{ overtime_requests : "requested_by_employee_id"
    projects |o--o{ overtime_requests : "project_id"
    work_items |o--o{ overtime_requests : "task_id"
    approval_requests |o--o| overtime_requests : "approval_request_id (chỉ CLAIMED)"

    overtime_requests {
        uuid id PK
        uuid employee_id FK "người làm thêm"
        uuid project_id FK "null để dành cho OT không gắn dự án"
        uuid task_id FK
        varchar task_key "bản chụp"
        varchar task_title "bản chụp"
        date work_date "cả phiếu tính cho ngày này, kể cả phần qua nửa đêm"
        timestamptz start_at
        timestamptz end_at "không muộn hơn overtime.latest_end_next_day"
        varchar kind "ASSIGNED CLAIMED"
        varchar status "WAIT_EMPLOYEE WAIT_APPROVAL ACTIVE REJECTED CANCELLED EXPIRED SETTLED"
        varchar reason
        uuid requested_by_employee_id FK "PM giao hoặc chính người khai"
        uuid approval_request_id FK
        timestamptz responded_at
        varchar response_note "lý do từ chối / hủy"
        varchar close_reason "PM_CANCELLED WITHDRAWN LEAVE_APPROVED"
        int paid_minutes_normal "phút ngoài 22:00-06:00, đã làm tròn xuống"
        int paid_minutes_night "phút trong 22:00-06:00"
        varchar day_type "WORKING_DAY WEEKLY_OFF HOLIDAY theo work_date"
        varchar punch_issue "ODD_PUNCHES NO_PUNCHES"
        timestamptz settled_at
        bigint version
    }
```

- `overtime_requests`: một bảng cho hai luồng. `ASSIGNED`: PM giao, nhân viên đồng ý / từ chối trước giờ bắt đầu, quá giờ chưa trả lời thì `EXPIRED`. `CLAIMED`: nhân viên khai sau khi làm (trong `overtime.claim_window_working_days` ngày làm việc), PM duyệt qua `approval_requests` (loại `OVERTIME`).
- Phút được trả tính từ lần chấm (`attendance_punches`) giao với khung phiếu, trừ giờ làm chuẩn, tách đêm, làm tròn xuống `overtime.rounding_minutes`. Lương chỉ đọc phiếu `SETTLED`. Phiếu còn `WAIT_EMPLOYEE` / `WAIT_APPROVAL` trong tháng chặn chốt văn phòng (`OFFICE_CLOSE_BLOCKED`). Kiểm tra khi chốt kỳ vẫn trả `LOCK_BLOCKED_PENDING_OVERTIME` nếu còn phiếu chờ.
- Không có số tiền trong bảng. Xem [modules/overtime/README.md](../src/main/java/com/hrmworkforce/backend/modules/overtime/README.md).

### A12. KPI theo task (Trường, đề xuất KPI)

```mermaid
erDiagram
    kpi_periods ||--o{ kpi_reviews : "period_id"
    kpi_periods ||--o{ kpi_project_ratings : "period_id"
    kpi_reviews ||--o{ kpi_review_tasks : "review_id (xóa theo)"
    employees ||--o{ kpi_reviews : "employee_id"
    employees |o--o{ kpi_reviews : "adjusted_by_employee_id, locked_by_employee_id"
    employees ||--o{ kpi_project_ratings : "employee_id, rater_employee_id"
    projects ||--o{ kpi_project_ratings : "project_id"
    users |o--o{ kpi_periods : "rating_started_by, review_started_by, locked_by, unlocked_by"
    work_items |o..o{ kpi_review_tasks : "task_id (bản chụp, không FK)"

    kpi_periods {
        uuid id PK
        date period_month UK "ngày 1 của tháng, một kỳ cho cả công ty"
        varchar status "OPEN RATING REVIEW LOCKED"
        timestamptz opened_at
        timestamptz rating_started_at
        uuid rating_started_by FK
        timestamptz review_started_at
        uuid review_started_by FK
        timestamptz locked_at
        uuid locked_by FK
        timestamptz unlocked_at "HR công ty mở khóa"
        uuid unlocked_by FK
        varchar unlock_reason
        timestamptz computed_at "lần tính máy gần nhất"
        bigint version
    }
    kpi_reviews {
        uuid id PK
        uuid period_id FK
        uuid employee_id FK "UK cùng period_id"
        uuid office_id "văn phòng lúc tính"
        varchar status "IN_REVIEW LOCKED"
        int task_minutes "giờ mốc (phút) của task có hạn được tính"
        int on_time_minutes "phần đúng hạn"
        int no_baseline_tasks "task chưa có mốc"
        numeric on_time_ratio "null = thiếu"
        numeric on_time_score "min(tỷ lệ / mức đạt, trần tiêu chí)"
        numeric paid_units "W"
        int standard_days "N"
        numeric attendance_ratio
        numeric attendance_score
        int rating_projects "dự án cần PM chấm"
        int rated_projects "dự án PM đã chấm"
        numeric rating_score "hệ số chấm, trung bình theo giờ mốc"
        numeric machine_coefficient "3 chữ số thập phân"
        timestamptz computed_at
        numeric adjusted_coefficient "sếp trực tiếp sửa"
        varchar adjust_reason "bắt buộc khi sửa"
        uuid adjusted_by_employee_id FK
        timestamptz adjusted_at
        uuid locked_by_employee_id FK "khác employee_id"
        timestamptz locked_at
        bigint version
    }
    kpi_review_tasks {
        uuid id PK
        uuid review_id FK
        uuid task_id "UK cùng review_id"
        varchar task_key
        uuid project_id
        int baseline_minutes
        boolean no_baseline
        date baseline_due_date
        timestamptz completed_at "lần xong đầu, null = trễ chưa xong"
        boolean on_time
    }
    kpi_project_ratings {
        uuid id PK
        uuid period_id FK
        uuid employee_id FK "người được chấm"
        uuid project_id FK "UK (period_id, employee_id, project_id)"
        uuid rater_employee_id FK "PM, khác employee_id"
        smallint rating "1-5"
        varchar note
        timestamptz rated_at
        bigint version
    }
```

- Hệ số máy = tổng trọng số x điểm thành phần, chia lại trọng số khi thiếu thành phần, kẹp `payroll.kpi_cap`, dưới `payroll.kpi_min_threshold` thì 0. Điểm đúng hạn và chuyên cần chia cho mức đạt (`kpi.target_*`) rồi kẹp `kpi.criterion_cap`; điểm PM đổi qua `kpi.rating_factor_1..5`.
- Tính lại (`KpiComputeService`) chỉ ghi phần máy, không đụng dòng `LOCKED` và tháng có kỳ `LOCKED`. Danh sách task chụp lại mỗi lần tính.
- Không có số tiền trong bảng. Xem [modules/kpi/README.md](../src/main/java/com/hrmworkforce/backend/modules/kpi/README.md).

---

## B. Hàm dùng chung

**Quy tắc:**
- Module chỉ gọi **service public** của module khác, không gọi repository của module khác.
- Đổi chữ ký, DTO hoặc hành vi của các service dưới đây thì phải ghi vào mục "Ảnh hưởng hàm dùng chung" của PR và báo người đang dùng.

| Service | Dùng để làm gì | Hàm chính | Trạng thái | Bản thật | README |
|---|---|---|---|---|---|
| `CurrentUserProvider` (`common/security`) | Người đang đăng nhập | `current()`, `require()`, `userId()`, `employeeId()`, `requireEmployeeId()`, `hasPermission()`, `hasRole()` | **Thật** | — | [employee](../src/main/java/com/hrmworkforce/backend/modules/employee/README.md) |
| `DataScopeService` | Lọc dữ liệu theo phạm vi SELF / TEAM / OFFICE / ALL | `scopeOf(perm)`, `visibleEmployeeIds(perm)` (`Optional.empty()` = tất cả), `canAccessEmployee()`, `requireAccess()` | **Thật** (1.2): phạm vi theo cột `roles.data_scope` (EMPLOYEE SELF, MANAGER TEAM theo sơ đồ tổ chức, HR **OFFICE**, `HR_COMPANY` / ADMIN ALL) | — | [datascope](../src/main/java/com/hrmworkforce/backend/modules/datascope/README.md) |
| `EmployeeQueryService` | Đọc hồ sơ nhân viên (không có thông tin cá nhân) | `findById`, `findByIds`, `search`, `idsInTeam`, `idsInOffice`, `exists` | **Thật** (không tự lọc phạm vi). API hồ sơ `/api/employees` có từ 1.4 | — | [employee](../src/main/java/com/hrmworkforce/backend/modules/employee/README.md) |
| `EmployeeSensitiveQueryService` | Phần thông tin nhạy cảm cần cho nghiệp vụ (thuế TNCN 2.8) | `taxDependentsOf(employeeId)` (chưa khai → 0) | **Thật** (1.4; không trả CCCD / ngân hàng, không kiểm tra quyền) | — | [employee](../src/main/java/com/hrmworkforce/backend/modules/employee/README.md) |
| Event của hồ sơ (`modules/employee/event`) | Phản ứng khi hồ sơ đổi | `EmployeeStatusChangedEvent(employeeId, from, to)`, `EmployeeWorkEmailChangedEvent`, `EmployeeTransferredEvent` (đồng bộ, cùng transaction) | **Thật** (1.4): module user khóa tài khoản khi `TERMINATED`, đổi email tài khoản; module approval giao lại đơn khi `ON_LEAVE`; module transfer rút / hủy điều chuyển khi `TERMINATED`. **1.9:** `EmployeeTransferredEvent` (điều chuyển có hiệu lực): module approval tính lại người duyệt của đơn đang chờ | — | [employee](../src/main/java/com/hrmworkforce/backend/modules/employee/README.md) |
| `ContractQueryService` | Hợp đồng và lương theo ngày cho tính lương, dashboard, thông báo | `salaryOn`, `salaryPeriods`, `salaryPeriodsOf(ids, from, to)`, `contractOn`, `expiringBetween` | **Thật** (1.5; không tự lọc phạm vi, không kiểm tra quyền) | — | [contract](../src/main/java/com/hrmworkforce/backend/modules/contract/README.md) |
| `AnnouncementPublishedEvent` (`modules/announcement/event`) | Báo cho người nhận khi một bài bảng tin được đăng | `AnnouncementPublishedEvent(announcementId, title, audienceType, officeId, departmentId, publishedBy)`, phát đúng một lần khi bài chuyển `DRAFT → PUBLISHED` (đồng bộ, cùng transaction) | **Thật** (phát event). **Chưa có người nghe**: module `notification` (Quang, 1.7) thêm listener `@TransactionalEventListener(AFTER_COMMIT)` | — | [announcement](../src/main/java/com/hrmworkforce/backend/modules/announcement/README.md) |
| `EmployeeEmploymentService` | Module hợp đồng và điều chuyển đổi hồ sơ theo quy trình khác | `applyContractType(employeeId, type)`; `applyTransfer(employeeId, officeId, departmentId, teamId, positionId)` (1.9, phát `EmployeeTransferredEvent`), `requireValidUnits`, `isUnitHead` | **Thật** (không kiểm tra quyền) | — | [employee](../src/main/java/com/hrmworkforce/backend/modules/employee/README.md) |
| `PolicySettings` | Tham số nghiệp vụ có ngày hiệu lực | `getInt / getDecimal / getBoolean / getDuration / getTime / getString(key[, officeId, date])` | **Thật** | — | [policy](../src/main/java/com/hrmworkforce/backend/modules/policy/README.md) |
| `ApprovalService` | Gửi yêu cầu duyệt; nhận kết quả qua `ApprovalHandler` | `submit(SubmitApproval)`, `findActiveOrLatest`, `withdrawByModule` + API `/api/approvals` | **Thật**. Từ 30/10 `DIRECT_MANAGER` / `DEPARTMENT_HEAD` tìm theo sơ đồ tổ chức thật (`ApprovalOrgDirectory` của module organization, bỏ qua người vắng dài). **1.6.1 (04/11):** `SubmitApproval` có thêm `subjectEmployeeId` (người được đề xuất, không bắt buộc; constructor 6 tham số cũ vẫn dùng được), người duyệt tính theo người đó. `ApprovalSummary` / `ApprovalOutcome` có `subjectEmployeeId`. Bước `ALL` không bỏ ghế. Tự giao lại khi người duyệt bị khóa / thôi làm trưởng (`ApprovalReassignedEvent`). **1.9:** `ApprovalType.TRANSFER` đã có handler; đơn đang chờ về người vừa được điều chuyển tự tính lại (lý do `SUBJECT_MOVED`) | — | [approval](../src/main/java/com/hrmworkforce/backend/modules/approval/README.md) |
| `OrgQueryService` (Quang) | Cơ cấu tổ chức: sếp trực tiếp, cấp dưới, văn phòng, HR văn phòng, trưởng phòng, thành viên team, đơn vị còn dùng | `managerOf`, `subordinatesOf`, `officeOf`, `hrOf`, `departmentHeadOf`, `headOfDepartment`, `departmentsHeadedBy`, `directorId`, `departmentRefs`, `officeRefs`, `teamRefs`, `activeOffices`, `teamMembersOf`, `officeExists` / `departmentExists` / `teamExists` / `positionExists` | **Thật** (30/10) | — | [organization](../src/main/java/com/hrmworkforce/backend/modules/organization/README.md) |
| `ProjectQueryService` (Quang) | Dự án, PM theo ngày, PM của các dự án một người đang tham gia | `find`, `findAll(ids)`, `projectManagerOn`, `activeProjectManagersOf(employeeId, from, to)` | **Thật** (06/11; `findAll` 3.6) | — | [project](../src/main/java/com/hrmworkforce/backend/modules/project/README.md) |
| `ProjectAccessService` (Quang) | Vai trò và quyền trên từng dự án | `roleOf(projectId, employeeId, day)`, `can`, `require`, `allowedActions` | **Thật** (06/11) | — | [project](../src/main/java/com/hrmworkforce/backend/modules/project/README.md) |
| `AllocationQueryService` (Quang) | % thời gian của từng người cho từng dự án, **tính từ task** (workload bước 3): mỗi (người, dự án, tuần) một dòng | `allocationsOf(employeeId, from, to)`, `allocationsOf(ids, from, to)`, `allocationsOf(workloads, from, to)`, `allocatedPercentOn(employeeId, day)`, `allocationLimitPercent()` (luôn 100) | **Thật** (06/11; tính ra từ task từ 25/11). Dòng PM chỉ tới ngày kết thúc dự kiến của dự án, đọc theo lô | — | [project](../src/main/java/com/hrmworkforce/backend/modules/project/README.md) |
| `AllocationScopeQuery` (Quang) | Người đang đăng nhập xem được phân bổ, tải của ai (cùng luật lịch `/allocations`) | `viewableEmployees()` (`Optional.empty()` = mọi người), `canView(employeeId)` | **Thật** (3.6) | — | [project](../src/main/java/com/hrmworkforce/backend/modules/project/README.md) |
| `CapacityService` (Quang) | Năng lực theo ngày (lịch văn phòng trừ nghỉ đã duyệt) | `availability(employees, from, to)` | **Thật** (3.6; không kiểm tra quyền). Tải: `WorkloadService` | — | [project](../src/main/java/com/hrmworkforce/backend/modules/project/README.md) |
| `WorkloadService` (Quang) | Tải theo task rải theo ngày, vùng xanh / vàng / đỏ theo tuần, ngày, tháng | `workload(people, from, to)`, `preview(person, extraTask, from, to)`, `thresholds()` | **Thật** (workload bước 2; không kiểm tra quyền). Từ bước 3 là nguồn tải của dashboard, lưới năng lực, năng lực sprint, lịch `/allocations`, xem trước khi giao việc | — | [project](../src/main/java/com/hrmworkforce/backend/modules/project/README.md) |
| SPI `CapacityExtraSource` (`project.spi`, Quang định nghĩa; `overtime` cài) | Phút cộng thêm vào năng lực theo ngày: OT đã duyệt, cả ngày nghỉ | `extraMinutes(employeeIds, from, to)` | **Thật** (25/11; `OvertimeCapacitySource`: phiếu `ACTIVE` theo khung, `SETTLED` theo giờ thật). Giờ làm thêm tháng của workload so với `payroll.ot_monthly_hour_cap` | — | [project](../src/main/java/com/hrmworkforce/backend/modules/project/README.md) |
| `SkillQueryService` (Quang) | Kỹ năng của nhân viên cho AI-3, phân bổ 3.4 | `skillsOf(employeeId)`, `skillsOf(ids)`, `employeesMatching(requirements, confirmedOnly)`, `skillExists` | **Thật** (31/10) | — | [skill](../src/main/java/com/hrmworkforce/backend/modules/skill/README.md) |
| `OfficeCalendarService` (Trường; IP: Quang) | Lịch làm việc văn phòng: giờ làm, ngày lễ, IP, múi giờ | `scheduleOf`, `schedulesOf`, `isHoliday`, `isOfficeIp`, `zoneOf` | **Thật** (31/10, #16): giờ theo tham số `calendar.work_start`, ngày lễ / làm bù ở `calendar_special_days`. IP văn phòng hoãn: `isOfficeIp` tạm coi mạng nội bộ là văn phòng | — | [calendar](../src/main/java/com/hrmworkforce/backend/modules/calendar/README.md) |
| `LeaveQueryService` (Trường) | Ngày nghỉ và buổi WFH đã duyệt của nhân viên (bảng công, dashboard, gợi ý nhân sự) | `approvedLeaveDays(employeeIds, from, to)`, `approvedRemoteDays(employeeIds, from, to)` | **Thật** (không tự lọc phạm vi) | — | [leave](../src/main/java/com/hrmworkforce/backend/modules/leave/README.md) |
| `TimesheetQueryService` (Trường) | Bảng công đã lưu cho lương, dashboard, worklog, thông báo, chốt kỳ: chỉ đọc, theo lô, không tính lại | `daysOf(ids, from, to)`, `summaryOf(ids, from, to)`, `attendanceOf(employees, month)` (W / N cho KPI), `missingCheckouts(day)` | **Thật** (không tự lọc phạm vi; `daysOf` chỉ có dòng đã lưu, chưa tính thì thiếu ngày; chờ quyết `MISSING_OUT` có công null, ngày HR đã quyết có công 1 / 0,5 / 0 và ra khỏi `missingCheckouts`) | — | [timesheet](../src/main/java/com/hrmworkforce/backend/modules/timesheet/README.md) |
| `KpiQueryService` (Trường) | Hệ số KPI theo tháng cho lương (bước K4) | `coefficientsOf(ids, month)`: mọi id có key, `NOT_STARTED` / `IN_REVIEW` (số máy) / `LOCKED` (số cuối) | **Thật** (K2; không kiểm tra quyền; lương chưa nối) | — | [kpi](../src/main/java/com/hrmworkforce/backend/modules/kpi/README.md) |
| `AuditService` | Ghi nhật ký thay đổi. Log nói về một nhân viên (đối tượng không phải `EMPLOYEE`) thì gọi thêm `.subjectEmployee(id)` để hiện ở tab Lịch sử | `record(AuditEvent)`, `recordIndependent(AuditEvent)` | **Thật** | — | [audit](../src/main/java/com/hrmworkforce/backend/modules/audit/README.md) |
| `FileService` | Lưu file (ảnh chấm công, đính kèm đơn) | `store(purpose, bytes, contentType, ownerUserId)` + API `/api/files` (presigned URL) | **Thật** | — | [file](../src/main/java/com/hrmworkforce/backend/modules/file/README.md) |

**`OrgQueryService` đã là bản thật (30/10, Quang):**
- Bộ máy duyệt dùng `ApprovalOrgDirectory` (`StubOrgDirectory` đã xóa ở 1.2). Code gửi duyệt của các module **không phải đổi**.
- `DataScopeService` đã chuyển sang `subordinatesOf` (1.2).
- Đề xuất thay đổi tiếp theo cho bộ máy duyệt, phạm vi dữ liệu, điều chuyển: [`de-xuat/to-chuc-va-luat-duyet.md`](de-xuat/to-chuc-va-luat-duyet.md).

**Thay đổi hành vi từ 1.2** (Trường, Quang kiểm tra lại test của mình):
- **HR chỉ còn thấy văn phòng mình.** Muốn thấy toàn công ty: gán **thêm** role `HR_COMPANY` (giữ cả `HR`). Test cần HR thấy cả công ty thì gán thêm `HR_COMPANY` cho user test.
- Phạm vi TEAM của Manager tính theo sơ đồ tổ chức (cấp dưới nhiều tầng) thay cho `team_id`. Manager không làm trưởng team / phòng nào chỉ thấy mình.
- **Permission mới cấp cho HR thì cấp cả cho `HR_COMPANY`** (`RolePermissionSeedTest` kiểm tra).
- `Clock` của app theo giờ Việt Nam (`common/time/BusinessTime.ZONE`): `LocalDate.now(clock)` là ngày Việt Nam.

---

## C. Tài khoản demo (chỉ dùng ở local)

DB local mới tạo không có tài khoản nào. Chạy [`scripts/dev/demo-accounts.sql`](../scripts/dev/demo-accounts.sql) sau khi app đã khởi động ít nhất một lần (để Flyway tạo bảng). Chạy lại nhiều lần cũng không lỗi.

| Email | Role | Hồ sơ nhân viên |
|---|---|---|
| `admin@demo.local` | ADMIN | Không có |
| `hr@demo.local` | HR | Văn phòng demo (HR văn phòng: chỉ thấy văn phòng này) |
| `hr.company@demo.local` | HR + HR_COMPANY | Văn phòng demo (HR toàn công ty: thấy tất cả) |
| `manager@demo.local` | MANAGER | Văn phòng demo, team demo |
| `employee@demo.local` | EMPLOYEE | Văn phòng demo, team demo (cùng team với Manager) |

- Mật khẩu chung: `Password123`.
- Muốn có hợp đồng và lương demo cho 4 hồ sơ: chạy thêm [`scripts/dev/demo-contracts.sql`](../scripts/dev/demo-contracts.sql).
- Tài khoản đã ACTIVE sẵn, không cần OTP. Riêng chức năng quên mật khẩu không thử được với các email `.local`.
- Nếu đã có hồ sơ trùng `work_email` (ví dụ từ seed của Trường) thì script chỉ gắn tài khoản vào hồ sơ đó, không tạo trùng.
- **Không chạy script này trên staging hoặc cloud.** Mật khẩu đã công khai trong repo.
