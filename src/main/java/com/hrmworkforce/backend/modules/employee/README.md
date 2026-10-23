# Module `employee` — Hồ sơ nhân sự

> **Trạng thái:**
> - Đã có schema (0.3, `V20261022_1__create_employees.sql`) và **`EmployeeQueryService`** (0.4) để module khác đọc hồ sơ.
> - Màn hình hồ sơ, việc nhân viên tự sửa thông tin và thông tin nhạy cảm làm ở **1.4**.

## 0. Cách module khác dùng (0.4)

```
employee/
├── entity/Employee                 employee_code do DB cấp (insertable/updatable = false, @Generated)
├── enums/EmployeeLevel, EmploymentType, EmployeeStatus, Gender   ← danh mục DUY NHẤT, module khác import lại
├── dto/EmployeeSummary             chỉ cột tổ chức / công việc — KHÔNG có thông tin cá nhân
├── dto/EmployeeSearchCriteria
├── repository/EmployeeRepository   CHỈ dùng trong module này
└── service/EmployeeQueryService    service public
```

| Hàm | Trả về |
|---|---|
| `findById(id)` | `Optional<EmployeeSummary>` |
| `findByIds(ids)` | `List<EmployeeSummary>` (bỏ qua id không tồn tại) |
| `search(criteria, pageable)` | Lọc theo văn phòng / phòng ban / team / trạng thái / từ khóa (mã hoặc tên) |
| `idsInTeam(teamId)`, `idsInOffice(officeId)` | `Set<UUID>` |
| `exists(id)` | `boolean` |

> ⚠️ **`EmployeeQueryService` KHÔNG tự lọc theo phạm vi dữ liệu.** Đây là service nội bộ, coi như module gọi tới được tin cậy. API công khai (ví dụ danh sách đơn nghỉ) phải tự lọc qua `DataScopeService`, xem README `datascope`.

- **Lưu `employee_id`:** module nghiệp vụ lưu `employee_id`, không lưu `user_id`.
- **Lấy người đang đăng nhập:** `CurrentUserProvider.requireEmployeeId()` (trong `common/security`). Tài khoản chưa gắn hồ sơ thì nhận lỗi `403 EMPLOYEE_PROFILE_REQUIRED`.
- **`employeeId` nằm trong JWT** (claim `eid`) và trong `MeResponse.employeeId`. Gắn hoặc đổi hồ sơ cho một tài khoản chỉ có hiệu lực từ lần refresh token tiếp theo, tức là chậm tối đa 15 phút.
- **Trong test:** dùng `TestEmployeeFactory.create(...)` và `link(user, employee)`, rồi `TestTokens.bearer(user)` để có token kèm `eid`.

Module này là **nguồn gốc duy nhất** về một nhân viên (06 A5): module khác chỉ tham chiếu `employee_id`, không chép dữ liệu.

---

## 1. Vì sao tách `employees` khỏi `users`

|  | `users` (module `auth`/`user`) | `employees` (module này) |
|---|---|---|
| Trả lời | "Ai đang **đăng nhập** và được làm gì?" | "Người này là **ai trong công ty**?" |
| Chứa | Email đăng nhập, mật khẩu (hash), Google sub, trạng thái tài khoản, role | Mã NV, họ tên, văn phòng, phòng ban, team, chức vụ, level, loại nhân viên, ngày vào làm… |
| Ai quản lý | Admin | HR |

Liên kết: `users.employee_id` → `employees.id`. Một nhân viên có **0 hoặc 1** tài khoản. Dùng liên kết, **không dùng kế thừa**, vì hai bên có vòng đời khác nhau:

- **Có hồ sơ trước khi có tài khoản:** HR tạo hồ sơ (`ONBOARDING`) trước, sau đó Admin mới cấp tài khoản.
- **Có tài khoản không phải nhân viên:** Admin hệ thống, tài khoản kiểm thử.
- **Nghỉ việc:** tài khoản bị khóa, còn hồ sơ **giữ lại** vì công, lương, hợp đồng, audit các năm trước vẫn trỏ tới.
- **Module nghiệp vụ không đọc bảng chứa mật khẩu.** Các module này chỉ làm việc qua `EmployeeQueryService`.

**Quy ước:** module nghiệp vụ (công, phép, lương, dự án…) lưu `employee_id`. Module auth dùng `user_id`. `CurrentUserProvider` (0.4) trả cả `userId` và `employeeId`. `employeeId` để `Optional` vì Admin có thể không gắn với hồ sơ nào.

## 2. ERD

Đường liền là có khóa ngoại. Nét đứt (`..`) là tham chiếu `uuid` **chưa có FK**, theo C4: sẽ thêm FK sau khi bảng tổ chức của Quang (1.3) merge.

```mermaid
erDiagram
    users |o..o| employees : "employee_id (FK)"
    employees }o..|| offices : "office_id"
    employees }o..|| departments : "department_id"
    employees }o..o| teams : "team_id"
    employees }o..|| positions : "position_id"
    departments ||--o{ teams : "department_id"
    users ||--o{ user_roles : ""
    roles ||--o{ user_roles : ""
    roles ||--o{ role_permissions : ""
    permissions ||--o{ role_permissions : ""
    users ||--o{ user_sessions : "user_id"

    employees {
        uuid id PK
        varchar employee_code UK "NV00001, hệ thống cấp"
        varchar full_name
        citext work_email UK "nguồn gốc email"
        uuid office_id
        uuid department_id
        uuid team_id "có thể trống"
        uuid position_id
        varchar level
        varchar employment_type
        varchar status
        date hire_date
        date termination_date
        varchar phone
        citext personal_email
        date date_of_birth
        varchar gender
        varchar address
    }
    users {
        uuid id PK
        citext email UK
        uuid employee_id UK "FK employees"
        varchar status
    }
    offices {
        uuid id PK "Quang (1.3)"
    }
    departments {
        uuid id PK "Quang (1.3)"
        uuid head_employee_id
    }
    teams {
        uuid id PK "Quang (1.3)"
        uuid lead_employee_id
    }
    positions {
        uuid id PK "Quang (1.3)"
    }
```

Các bảng dùng chung khác của 0.3:
- **Đã có:** `audit_logs` (module `audit`, không có FK tới `users`), `user_sessions`, `roles` / `permissions`.
- **`policy_definitions` / `policy_values`** (S4): tham số chính sách có ngày hiệu lực, cho phép ghi đè theo văn phòng. ERD và hướng dẫn xem [README module policy](../policy/README.md).
- **`approval_requests` / `approval_steps` / `approval_step_approvers` / `approval_watchers` / `approval_history`** (S3): bộ máy phê duyệt dùng chung. Người tạo và người duyệt tham chiếu `users.id` (FK), `requester_employee_id` tham chiếu `employees.id` (FK). ERD và hướng dẫn xem [README module approval](../approval/README.md).

## 3. Các cột

| Cột | Bắt buộc | Ai sửa | Ghi chú |
|---|---|---|---|
| `employee_code` | Có | Không ai (DB cấp) | `NV` + tối thiểu 5 số, lấy từ `employee_code_seq` qua hàm `next_employee_code()`. Không đổi kể cả khi nghỉ rồi vào lại. **Seed không tự điền** |
| `full_name` | Có | HR | |
| `work_email` | Có | HR | Unique, lưu chữ thường (CHECK). **Nguồn gốc email**: tài khoản của nhân viên lấy và đồng bộ theo cột này (1.4) |
| `office_id`, `department_id`, `position_id` | Có | HR (đổi qua điều chuyển 1.9) | Tham chiếu bảng của Quang, chưa FK |
| `team_id` | Không | HR | Nhân viên có thể không thuộc team nào |
| `level` | Có | HR (thăng level qua A7) | `INTERN`, `FRESHER`, `JUNIOR`, `MIDDLE`, `SENIOR`, `LEAD`, `PRINCIPAL` |
| `employment_type` | Có | HR | `FULL_TIME` (chính thức), `PROBATION` (thử việc), `INTERN` (thực tập), `CONTRACTOR` (cộng tác viên) |
| `status` | Có | HR | `ONBOARDING` (đã nhận việc, chưa tới ngày vào), `ACTIVE`, `ON_LEAVE` (nghỉ dài: thai sản, không lương), `TERMINATED` |
| `hire_date` | Có | HR | |
| `termination_date` | Không | HR | `>= hire_date` (CHECK). `TERMINATED` thì phải có (kiểm tra ở service 1.4 / 1.9) |
| `phone`, `personal_email`, `date_of_birth`, `gender`, `address` | Không | **Nhân viên tự sửa** (1.4) | `gender`: `MALE`, `FEMALE`, `OTHER` |

- **Danh mục chỉ định nghĩa một lần** (06 A5): DB có `CHECK`, phía Java dùng enum đặt ở module này (0.4). Module khác dùng lại enum đó, không định nghĩa bản riêng.
- **Không có `manager_id`:** quản lý trực tiếp **suy ra** từ tổ chức. Thành viên team có quản lý là trưởng team. Trưởng team hoặc người không thuộc team có quản lý là trưởng phòng. Vì vậy **người có role Manager phải là trưởng team hoặc trưởng phòng**, và seed (0.5) phải bảo đảm điều này.
- **Không xóa cứng:** nghỉ việc thì đổi `status`. Xóa nhân viên còn gắn tài khoản sẽ bị FK chặn.
- **Thông tin nhạy cảm** (CCCD, mã số thuế, số người phụ thuộc cho giảm trừ gia cảnh, tài khoản ngân hàng) **không nằm ở bảng này**. Sẽ có bảng riêng ở 1.4, chỉ HR và chính nhân viên được xem; Manager không xem được. Thuế TNCN (Trường, 2.8) đọc số người phụ thuộc qua service của bảng đó.
- **Index:** `office_id`, `department_id`, `team_id`, `status`, dùng cho lọc danh sách và phạm vi dữ liệu OFFICE / TEAM.

## 4. Trả lời câu hỏi của Quang (`docs/de-xuat/c3-c4-...` mục 6)

1. **Lịch 0.3 / 0.4:** PR này (schema `employees`), rồi `shared-contracts`: `CurrentUserProvider`, `DataScopeService`, `EmployeeQueryService` (bản giả lập), tiếp theo `PolicySettings`, cuối cùng `approval_*` + `ApprovalService` (bản giả lập). `DataScopeService` bản giả lập dùng interface `OrgQueryService` của Quang (hẹn trước 23/10).
2. **Tên migration:** `V8__create_audit_logs.sql` đã merge và đã chạy trên staging nên **giữ nguyên** (không sửa migration đã chạy). Migration mới đặt tên theo C1, ví dụ `V20261022_1__create_employees.sql`.
3. **`EmployeeQueryService`:** đồng ý, chủ sở hữu là Cường. Có `findById`, `findByIds`, `search(officeId, departmentId, teamId, status, pageable)`, trả DTO gồm các cột tổ chức ở mục 3, **không** có thông tin nhạy cảm. Bản giả lập có ở `shared-contracts`.
4. **Mở rộng audit:** **giữ enum chung** (`AuditAction`, `AuditTargetType` trong module `audit`). Module nào cần thì thêm giá trị trong PR của mình. Như vậy gõ sai sẽ báo lỗi lúc biên dịch, và mỗi action đi kèm sẵn nhóm lưu giữ. Các loại `EMPLOYEE`, `OFFICE`, `ORG_UNIT`, `PROJECT`, `ALLOCATION`, `SKILL` sẽ được thêm sẵn ở `shared-contracts`.
5. **C5:** đồng ý. Giữ 4 role hệ thống (ADMIN, HR, MANAGER, EMPLOYEE). PM, trưởng phòng ban (thay cho "Trưởng khối") và HR văn phòng đều **suy ra** từ dữ liệu tổ chức và dự án.
6. **Bảng `notifications`:** Quang tạo trong 1.7, đúng chủ sở hữu ghi ở `04` mục 4.1.

C4 chốt theo đề xuất của Quang: mô hình Phòng ban → Team, văn phòng là trục độc lập, không có cột `manager_id`, không có cấp khối, các cột tham chiếu tổ chức để `uuid` chưa FK.

## 5. Việc tiếp theo liên quan tới bảng này

| Việc | Ở đâu |
|---|---|
| Entity `Employee`, enum Java, repository, `EmployeeQueryService` (bản giả lập) | 0.4 `shared-contracts` |
| FK `employees` → `offices` / `departments` / `teams` / `positions` | Migration riêng, sau khi 1.3 merge |
| Bảng thông tin nhạy cảm, nhân viên tự sửa thông tin cơ bản, đồng bộ email hồ sơ → tài khoản | 1.4 |
| Hồ sơ chuyển `TERMINATED` → tự khóa tài khoản (06 A1) | 1.9 (nghỉ việc) |
| Tab "Lịch sử" trong hồ sơ, audit `EMPLOYEE_*` | 1.8 |

## 6. Thử bằng tay (psql)

```sql
INSERT INTO employees (full_name, work_email, office_id, department_id, position_id,
                       level, employment_type, status, hire_date)
VALUES ('Nguyễn Văn A', 'nguyen.van.a@test.com', gen_random_uuid(), gen_random_uuid(), gen_random_uuid(),
        'JUNIOR', 'PROBATION', 'ONBOARDING', '2026-11-01')
RETURNING id, employee_code;          -- employee_code = NV00001

UPDATE users SET employee_id = '<id ở trên>' WHERE email = 'employee@test.com';
```
