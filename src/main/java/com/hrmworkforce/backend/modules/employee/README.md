# Module `employee` — Hồ sơ nhân sự

> **Trạng thái:**
> - Đã có schema (0.3, `V20261022_1__create_employees.sql`) và **`EmployeeQueryService`** (0.4) để module khác đọc hồ sơ.
> - **1.4 (backend, `V20261105_1__employee_profile.sql`):** API hồ sơ cho HR / Manager, nhân viên tự sửa thông tin cá nhân, thông tin nhạy cảm, trạng thái (nghỉ việc khóa tài khoản), cấp tài khoản từ hồ sơ, khóa ngoại sang bảng tổ chức. Xem **mục 7**.
> - Frontend (`/employees`, "hồ sơ của tôi") làm sau.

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

**Hiện ảnh đại diện:** gọi `EmployeeAvatarService.urlsOf(employeeIds)` **một lần** cho cả trang, nhận `Map<UUID, String>`
(link xem có hạn ngắn; ai chưa có ảnh hoặc kho đang lỗi thì không có trong map), thêm trường `avatarUrl` vào response của
mình rồi frontend truyền vào `imageUrl` của `UserAvatar`. Hàm **không kiểm tra quyền**: chỉ truyền những người mà người
xem đã được phép thấy.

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

> **ERD đầy đủ của mọi bảng dùng chung** (tài khoản, hồ sơ, phê duyệt, chính sách, audit) nằm ở [docs/07-bang-va-ham-dung-chung.md](../../../../../../../../docs/07-bang-va-ham-dung-chung.md). Sơ đồ dưới đây chỉ là phần liên quan tới `employees`.

Đường liền là có khóa ngoại. Từ 1.4, `employees` ↔ bảng tổ chức có khóa ngoại 2 chiều (`NOT VALID`: chặn dữ liệu sai từ đó, không kiểm tra lại dòng cũ; cách dọn và `VALIDATE` ghi trong migration). Riêng `position_id` (nét đứt) **chưa có FK**: `OrgTestData` (test của module organization) còn tạo hồ sơ với chức vụ ngẫu nhiên; API vẫn kiểm tra chức vụ tồn tại.

```mermaid
erDiagram
    users |o--o| employees : "employee_id"
    employees }o--|| offices : "office_id"
    employees }o--|| departments : "department_id"
    employees }o--o| teams : "team_id"
    employees }o..|| positions : "position_id (chưa FK)"
    departments |o--o| employees : "head_employee_id"
    teams |o--o| employees : "lead_employee_id"
    employees ||--o| employee_sensitive_info : "employee_id"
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
        int tax_dependents "người phụ thuộc"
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

Các bảng dùng chung khác của 0.3 (`audit_logs`, `user_sessions`, `roles` / `permissions`, `policy_*`, `approval_*`) xem ERD ở `docs/07` (link phía trên).

## 3. Các cột

| Cột | Bắt buộc | Ai sửa | Ghi chú |
|---|---|---|---|
| `employee_code` | Có | Không ai (DB cấp) | `NV` + tối thiểu 5 số, lấy từ `employee_code_seq` qua hàm `next_employee_code()`. Không đổi kể cả khi nghỉ rồi vào lại. **Seed không tự điền** |
| `full_name` | Có | HR | |
| `work_email` | Có | HR | Unique, lưu chữ thường (CHECK). **Nguồn gốc email**: tài khoản của nhân viên lấy và đồng bộ theo cột này (1.4) |
| `office_id`, `department_id`, `position_id` | Có | Điều chuyển (1.9); hồ sơ `ONBOARDING` HR sửa trực tiếp | Khóa ngoại tới bảng của Quang |
| `team_id` | Không | Như trên | Nhân viên có thể không thuộc team nào |
| `level` | Có | HR (thăng level qua A7) | `INTERN`, `FRESHER`, `JUNIOR`, `MIDDLE`, `SENIOR`, `LEAD`, `PRINCIPAL` |
| `employment_type` | Có | HR | `FULL_TIME` (chính thức), `PROBATION` (thử việc), `INTERN` (thực tập), `CONTRACTOR` (cộng tác viên) |
| `status` | Có | HR | `ONBOARDING` (đã nhận việc, chưa tới ngày vào), `ACTIVE`, `ON_LEAVE` (nghỉ dài: thai sản, không lương), `TERMINATED` |
| `hire_date` | Có | HR | |
| `termination_date` | Không | HR | `>= hire_date` (CHECK). `TERMINATED` thì phải có (kiểm tra ở service 1.4 / 1.9) |
| `phone`, `personal_email`, `date_of_birth`, `gender`, `address` | Không | **Nhân viên tự sửa** (1.4) | `gender`: `MALE`, `FEMALE`, `OTHER` |

- **Danh mục chỉ định nghĩa một lần** (06 A5): DB có `CHECK`, phía Java dùng enum đặt ở module này (0.4). Module khác dùng lại enum đó, không định nghĩa bản riêng.
- **Không có `manager_id`:** quản lý trực tiếp **suy ra** từ tổ chức. Thành viên team có quản lý là trưởng team. Trưởng team hoặc người không thuộc team có quản lý là trưởng phòng. Vì vậy **người có role Manager phải là trưởng team hoặc trưởng phòng**, và seed (0.5) phải bảo đảm điều này.
- **Không xóa cứng:** nghỉ việc thì đổi `status`. Xóa nhân viên còn gắn tài khoản sẽ bị FK chặn.
- **Thông tin nhạy cảm** (CCCD, mã số thuế, BHXH, tài khoản ngân hàng, số người phụ thuộc) **không nằm ở bảng này** mà ở bảng riêng `employee_sensitive_info` (1.4). Chỉ HR và chính nhân viên xem; Manager không xem. Thuế TNCN (Trường, 2.8) đọc số người phụ thuộc qua `EmployeeSensitiveQueryService.taxDependentsOf`.
- **Index:** `office_id`, `department_id`, `team_id`, `status`, dùng cho lọc danh sách và phạm vi dữ liệu OFFICE / TEAM.

## 4. Trả lời câu hỏi của Quang (`docs/de-xuat/c3-c4-...` mục 6)

1. **Lịch 0.3 / 0.4:** PR này (schema `employees`), rồi `shared-contracts`: `CurrentUserProvider`, `DataScopeService`, `EmployeeQueryService` (bản giả lập), tiếp theo `PolicySettings`, cuối cùng `approval_*` + `ApprovalService` (bản giả lập). `DataScopeService` bản giả lập dùng interface `OrgQueryService` của Quang (hẹn trước 23/10).
2. **Tên migration:** `V8__create_audit_logs.sql` đã merge và đã chạy trên staging nên **giữ nguyên** (không sửa migration đã chạy). Migration mới đặt tên theo C1, ví dụ `V20261022_1__create_employees.sql`.
3. **`EmployeeQueryService`:** đồng ý, chủ sở hữu là Cường. Có `findById`, `findByIds`, `search(officeId, departmentId, teamId, status, pageable)`, trả DTO gồm các cột tổ chức ở mục 3, **không** có thông tin nhạy cảm. Bản giả lập có ở `shared-contracts`.
4. **Mở rộng audit:** **giữ enum chung** (`AuditAction`, `AuditTargetType` trong module `audit`). Module nào cần thì thêm giá trị trong PR của mình. Như vậy gõ sai sẽ báo lỗi lúc biên dịch, và mỗi action đi kèm sẵn nhóm lưu giữ. Các loại `EMPLOYEE`, `OFFICE`, `ORG_UNIT`, `PROJECT`, `ALLOCATION`, `SKILL` sẽ được thêm sẵn ở `shared-contracts`.
5. **C5:** đồng ý. Giữ role hệ thống, nay là 5 vì có thêm HR_COMPANY (ADMIN, HR, MANAGER, EMPLOYEE). PM, trưởng phòng ban (thay cho "Trưởng khối") và HR văn phòng đều **suy ra** từ dữ liệu tổ chức và dự án.
6. **Bảng `notifications`:** Quang tạo trong 1.7, đúng chủ sở hữu ghi ở `04` mục 4.1.

C4 chốt theo đề xuất của Quang: mô hình Phòng ban → Team, văn phòng là trục độc lập, không có cột `manager_id`, không có cấp khối, các cột tham chiếu tổ chức để `uuid` chưa FK.

## 5. Việc tiếp theo liên quan tới bảng này

| Việc | Ở đâu |
|---|---|
| Entity `Employee`, enum Java, repository, `EmployeeQueryService` | 0.4 (xong) |
| FK 2 chiều với bảng tổ chức, bảng thông tin nhạy cảm, API hồ sơ, tự sửa thông tin cá nhân, đồng bộ email, `TERMINATED` → khóa tài khoản, audit `EMPLOYEE_*` | 1.4 (xong, mục 7) |
| Frontend `/employees`, trang "hồ sơ của tôi" | 1.4 (frontend) |
| Tab "Lịch sử" trong hồ sơ | 1.8 (xong, mục 7) |
| Đổi văn phòng / phòng / team / chức vụ qua điều chuyển có duyệt và ngày hiệu lực | 1.9 (xong, module `transfer`) |
| Job tự chuyển `ONBOARDING` → `ACTIVE` khi tới ngày vào; mã hóa thông tin nhạy cảm trong DB | Chưa làm (hướng phát triển) |

## 6. Thử bằng tay

Chạy `scripts/dev/demo-org.sql` → `demo-accounts.sql` → `demo-org-leads.sql` ở DB local. Mật khẩu chung `Password123`.

1. **Tạo hồ sơ:** `hr@demo.local` gọi `POST /api/employees`:
   ```json
   { "fullName": "Nguyễn Văn A", "workEmail": "nguyen.van.a@demo.local",
     "officeId": "00000000-0000-0000-0000-00000000d001", "departmentId": "00000000-0000-0000-0000-00000000d002",
     "teamId": "00000000-0000-0000-0000-00000000d004", "positionId": "00000000-0000-0000-0000-00000000d003",
     "level": "JUNIOR", "employmentType": "PROBATION", "hireDate": "2026-11-10" }
   ```
   Kết quả: `employeeCode` dạng NV…, `status: ONBOARDING`, `managerEmployeeId` là Demo Manager.
2. **Cấp tài khoản:** `POST /api/employees/{id}/account` (không cần body) → tài khoản `PENDING`, OTP gửi về `nguyen.van.a@demo.local`.
3. **Manager xem đội:** `manager@demo.local` gọi `GET /api/employees` → chỉ thấy người trong team, không có `personal`.
4. **Nhân viên tự sửa:** `employee@demo.local` gọi `GET /api/employees/me`, rồi `PUT /api/employees/me` với `{"personal": {"phone": "0912345678"}, "version": <version>}`.
5. **Nghỉ việc:** HR gọi `POST /api/employees/{id}/status` với `{"status": "TERMINATED", "terminationDate": "2026-11-30", "version": <version>}` → tài khoản gắn hồ sơ chuyển `LOCKED`.
6. Admin gọi `GET /api/audit-logs?action=EMPLOYEE_UPDATED` → mỗi lần sửa có đúng 1 bản ghi.

## 7. API hồ sơ (1.4)

| Method | Đường dẫn | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/api/employees?officeId&departmentId&teamId&status&keyword&page&size&sort` | `employee:read` | Trong phạm vi dữ liệu. Dòng gọn, **không** có thông tin cá nhân. `hasAccount`. Mặc định sắp theo `employeeCode` |
| GET | `/api/employees/{id}` | `employee:read` | Ngoài phạm vi → 404. Có `managerEmployeeId` (suy ra) và `manager: {id, employeeCode, fullName}` (tên quản lý, đọc được cả khi người xem không có quyền xem hồ sơ của quản lý), `account`, `version`. `personal` chỉ có với HR trong phạm vi và chính nhân viên |
| POST | `/api/employees` | `employee:manage` | Mặc định `ONBOARDING` |
| PUT | `/api/employees/{id}` | `employee:manage` | Thay toàn bộ (trừ trạng thái), bắt buộc `version` |
| POST | `/api/employees/{id}/status` | `employee:manage` | `{status, terminationDate, reason, version}` |
| GET / PUT | `/api/employees/me` | Có hồ sơ | Nhân viên tự sửa `personal` (thay cả nhóm 5 trường), bắt buộc `version` |
| GET / PUT | `/api/employees/{id}/sensitive` | `employee:sensitive` | Trong phạm vi. `version` bắt buộc khi đã có dữ liệu |
| GET | `/api/employees/me/sensitive` | Có hồ sơ | Chỉ xem |
| GET / PUT / DELETE | `/api/employees/me/avatar` | Có hồ sơ | Ảnh đại diện của mình, trả `{avatarUrl}`. `PUT {fileId}`: file loại `AVATAR` đã tải xong qua `/api/files` bởi chính tài khoản này, sai → `400 EMPLOYEE_AVATAR_INVALID`. Danh sách, chi tiết hồ sơ và tài khoản cũng trả `avatarUrl`. Xóa ảnh không xóa file trên kho |
| GET | `/api/employees/{id}/history?group=&page&size` | `employee:manage` | Tab Lịch sử, trong phạm vi. Mới nhất trước, `size` ≤ 100. Không có IP, thiết bị |
| POST | `/api/employees/{id}/account` | `user:create` | Module **user**. Tạo tài khoản (email = `work_email`, OTP kích hoạt), hoặc gắn tài khoản có sẵn chưa gắn hồ sơ cùng email. Role khác EMPLOYEE cần `role:assign` |

**Quyền và phạm vi** (permission gán ở migration 1.4):

| | `employee:read` | `employee:manage` | `employee:sensitive` | Thông tin cá nhân |
|---|---|---|---|---|
| EMPLOYEE | | | | Chỉ của mình (`/me`) |
| MANAGER | Đội (TEAM) | | | **Không** |
| HR | Văn phòng (OFFICE) | Văn phòng; **chỉ tạo / chuyển hồ sơ vào văn phòng của mình** (`403 EMPLOYEE_OUTSIDE_OFFICE`) | Văn phòng | Có |
| HR + HR_COMPANY, ADMIN | Tất cả | Tất cả | Tất cả | Có |

**Kiểm tra khi tạo / sửa:**
- Văn phòng, phòng, chức vụ, team tồn tại, còn dùng, và team thuộc đúng phòng. Sai → `400 EMPLOYEE_ORG_UNIT_INVALID`, message có tên trường.
- `work_email` unique (`409 EMAIL_ALREADY_EXISTS`).
- `version` lệch → `409 EMPLOYEE_VERSION_CONFLICT`.
- Điện thoại dạng `0xxxxxxxxx` / `+84xxxxxxxxx`; ngày sinh trong quá khứ và đủ 15 tuổi.
- Thông tin nhạy cảm: CCCD 12 số, mã số thuế 10 / 13 số, BHXH 10 số, số tài khoản 6–30 số; CCCD / mã số thuế trùng → `409 EMPLOYEE_SENSITIVE_DUPLICATE`.

**Trạng thái:**

| Từ → sang | Điều kiện | Tác dụng |
|---|---|---|
| `ONBOARDING` → `ACTIVE` | | |
| `ACTIVE` ↔ `ON_LEAVE` | | Sang `ON_LEAVE`: bộ máy duyệt giao lại các bước đang chờ người này (bước `SPECIFIC` giữ nguyên) |
| `ONBOARDING` / `ACTIVE` / `ON_LEAVE` → `TERMINATED` | `terminationDate` ≥ `hireDate` (`400 TERMINATION_DATE_REQUIRED`) | Tài khoản gắn hồ sơ: `ACTIVE` → `LOCKED`, `PENDING` → `DISABLED`; phiên bị thu hồi; đơn đang chờ người này tự giao lại. Hồ sơ của ADMIN chỉ ADMIN làm được (`ADMIN_ACCOUNT_PROTECTED`) |
| `TERMINATED` → `ACTIVE` (vào lại) | Xóa `terminationDate` | Tài khoản **không** tự mở khóa; mã nhân viên giữ nguyên |
| Khác | | `409 INVALID_EMPLOYEE_STATUS_TRANSITION` |

- Người đang là trưởng phòng / trưởng team chuyển `ON_LEAVE` / `TERMINATED`: không chặn, response có `warnings: ["EMPLOYEE_IS_UNIT_HEAD"]` để HR gán trưởng mới.
- Event (đồng bộ, cùng transaction): `EmployeeStatusChangedEvent` (module user, approval, transfer nghe), `EmployeeWorkEmailChangedEvent` (module user đổi email tài khoản; email đã thuộc tài khoản khác → 409, cả lần sửa quay lại), `EmployeeTransferredEvent` (điều chuyển có hiệu lực; module approval tính lại người duyệt của đơn đang chờ).
- **Khóa sửa đơn vị trực tiếp (1.9):** `PUT /api/employees/{id}` đổi văn phòng / phòng / team / chức vụ của hồ sơ không còn `ONBOARDING` → `409 EMPLOYEE_UNIT_CHANGE_REQUIRES_TRANSFER`. Các trường khác sửa như cũ. Hồ sơ `ONBOARDING` vẫn sửa trực tiếp để chữa nhập sai trước ngày vào làm.

**Audit** (target `EMPLOYEE`):
- `EMPLOYEE_CREATED`.
- `EMPLOYEE_UPDATED`: `changes: {trường: {before, after}}` với trường tổ chức / công việc; `personalFields` chỉ có **tên** trường cá nhân đổi; `self: true` khi nhân viên tự sửa. Mỗi lần sửa có thay đổi ra đúng 1 bản ghi.
- `EMPLOYEE_STATUS_CHANGED`.
- `EMPLOYEE_SENSITIVE_UPDATED`: chỉ `fields` (tên trường), **không ghi giá trị**.

**Lịch sử (1.8):** `EmployeeHistoryGroup` khai báo từng nhóm, quyền cần thêm và khóa metadata được trả. Nhóm thiếu quyền bị loại ngay trong truy vấn nên phân trang vẫn đúng. Khóa ngoài danh sách không được trả, nên ghi chú duyệt (`comment`) và ghi chú kỹ năng không lộ ra tab.

| Nhóm | Quyền cần thêm |
|---|---|
| `PROFILE`, `APPROVAL`, `SKILL` | Không |
| `SENSITIVE` | `employee:sensitive` |
| `CONTRACT` | `contract:read` |
| `ACCOUNT` | `user:read` |

**Tài khoản không có hồ sơ** (Admin, tài khoản kỹ thuật) vẫn tạo qua `POST /api/users`, nhưng **chỉ người có phạm vi ALL thấy** trong `/api/users`. Tài khoản của nhân viên luôn cấp từ hồ sơ.

**Hợp đồng (1.5):** hồ sơ chuyển `TERMINATED` thì hợp đồng kết thúc tại ngày nghỉ. `employment_type` đổi theo hợp đồng đang chạy qua `EmployeeEmploymentService.applyContractType` (audit `EMPLOYEE_UPDATED`, `reason: CONTRACT`); HR vẫn sửa được ở `PUT /api/employees/{id}`, nhưng hợp đồng tiếp theo sẽ đặt lại. Xem README `contract`.

**Điều chuyển (1.9):** `EmployeeEmploymentService.applyTransfer(employeeId, officeId, departmentId, teamId, positionId)` đổi 4 cột khi điều chuyển có hiệu lực: một bản ghi audit `EMPLOYEE_UPDATED` có `changes` trước / sau và `reason: TRANSFER`, rồi phát `EmployeeTransferredEvent`. Cùng service có `requireValidUnits`, `isUnitHead`. Không kiểm tra quyền (module tin cậy, có thể chạy từ job). Xem README `transfer`.

**Module khác dùng:**
- `EmployeeQueryService` (mục 0), giữ nguyên.
- `EmployeeSensitiveQueryService.taxDependentsOf(employeeId)` (Trường, 2.8): số người phụ thuộc, chưa khai → 0. Không trả CCCD / ngân hàng.
- Module employee **không phụ thuộc** module user. Thông tin tài khoản lấy qua SPI `EmployeeAccountDirectory` (module user cài đặt).

**Test:** `EmployeeControllerIntegrationTest`, `EmployeeStatusAndAccountIntegrationTest`, `EmployeeSensitiveIntegrationTest`, `EmployeeSchemaIntegrationTest` (gồm khóa ngoại).

**Trong test:** `TestEmployeeFactory.create(...)` **tự tạo** văn phòng / phòng / team / chức vụ nếu id chưa có (`ensureOrgUnits`), nên test cũ truyền id ngẫu nhiên vẫn chạy. Muốn gán trưởng đơn vị thì cập nhật dòng đã có (`TestApprovalPeople.department/team` dùng upsert).
