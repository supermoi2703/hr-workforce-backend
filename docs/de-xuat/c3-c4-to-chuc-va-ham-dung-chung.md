# Đề xuất C3 + C4: bảng tổ chức và hàm dùng chung — phần của Quang

> Trả lời C3 và C4 trong `04-phan-cong-nhiem-vu.md` mục 7. Đây là **bản đề xuất** để Cường chốt bảng
> dùng chung (0.3), hàm dùng chung bản giả lập (0.4) và ERD. Chốt xong thì ghi kết quả vào cột
> "Quyết định" của C3, C4, C5.
>
> `06-dac-ta-phan-vung-va-luong-nghiep-vu.md` (C1, D13) dẫn tới file này làm **chi tiết bảng và cột của
> cơ cấu tổ chức**, nên file được giữ trên `main`. Khi bảng thật đã merge ở 1.3, migration và code là
> nguồn chính; file này chỉ còn giải thích lý do thiết kế.
>
> Người viết: Quang · 15/10/2026, sửa 17/10 và 19/10/2026 (xem [Thay đổi](#7-thay-đổi)).

## 1. Tóm tắt

- **Mô hình tổ chức:** Phòng ban → Team. Văn phòng là **trục độc lập**: một phòng ban hoặc team có thể có
  người ở nhiều văn phòng. Mỗi nhân viên có cả văn phòng lẫn phòng ban/team.
- **Không có cấp "Khối".** "Trưởng khối" trong `04` (3.4) hiểu là **trưởng phòng ban** của nhân viên, khớp
  với `00` ("Department Manager" duyệt phân bổ cùng PM) và hướng đề xuất của C5.
- **Quản lý trực tiếp:** **suy ra** từ tổ chức, không lưu cột riêng: thành viên team → trưởng team;
  trưởng team hoặc người không thuộc team → trưởng phòng; trưởng phòng → không có (mục 5).
- **Chức vụ và cấp bậc tách nhau:** `positions` chỉ là chức danh (Developer, Tester...); cấp bậc
  (`level`) là cột của `employees`, để thăng level (A7 trong `06`) không phải đổi chức vụ.
- **Không có vai trò "Giám đốc văn phòng":** bước duyệt thêm khi đơn vượt ngưỡng là HR văn phòng (`hrOf`),
  khớp `00` và luồng xin nghỉ B2 trong `06`.
- **Bảng tổ chức** (`offices`, `departments`, `teams`, `positions`) do Quang tạo trong 1.3, đúng danh sách
  ở `04` mục 4.1. `employees` (của Cường) chỉ cần thêm các cột tham chiếu ở mục 3.
- **Hàm dùng chung Quang cần** ở mục 4. Riêng `EmployeeQueryService` hiện **chưa có** trong `04`
  mục 4.2.
- **Quang cung cấp** interface + bản giả lập `OrgQueryService` trước 23/10, vì `DataScopeService`
  (TEAM/OFFICE) của Cường cần nó; bản giả lập `OfficeCalendarService` cho Trường đi cùng PR (mục 5).

## 2. C4 — Bảng tổ chức (chủ sở hữu: Quang, tạo trong 1.3)

Mọi bảng theo quy ước hiện có (`V2__create_identity_tables.sql`): khóa `id uuid DEFAULT uuidv7()`, các cột
của `BaseEntity` (`created_at`, `updated_at`, `created_by`, `updated_by`, `version`), tên bảng snake_case
số nhiều. Các cột dưới đây là phần riêng của từng bảng.

| Bảng | Cột | Ghi chú |
|---|---|---|
| `offices` | `code` (unique), `name`, `city`, `address`, `timezone` (mặc định `Asia/Ho_Chi_Minh`), `min_wage_region`, `active` | 10 văn phòng. `min_wage_region`: vùng lương tối thiểu `I`–`IV`, cho phép trống (D10 trong `06`); chỉ module lương của Trường dùng (lương sàn, trần BHTN). Giờ làm, ca, ngày lễ, dải IP thuộc 2.1 (bảng riêng) |
| `departments` | `code` (unique), `name`, `head_employee_id` | Phòng ban dùng chung cho mọi văn phòng. Trưởng phòng duyệt phân bổ (3.4) |
| `teams` | `code` (unique), `name`, `department_id` → `departments`, `lead_employee_id` | Không bắt buộc: nhân viên có thể không thuộc team nào |
| `positions` | `code` (unique), `name` | Chức danh, không kèm cấp bậc: "Developer", không phải "Developer Senior". Cấp bậc nằm ở `employees.level` (mục 3) |

- **Khóa ngoại** chỉ đặt **giữa các bảng tổ chức** với nhau (`teams.department_id`).
- Các cột `head_employee_id` và `lead_employee_id` để `uuid`, **không FK** tới `employees` (theo đề xuất
  C4). Khi cả hai phía đã merge thì thêm FK bằng một migration riêng.
- **"Cây theo văn phòng"** (1.3) = nhóm nhân viên theo `employees.office_id`, không phải một nhánh cây
  riêng. **"Cây theo khối"** (1.3) = cây theo phòng ban: phòng ban → team → nhân viên.
- Nếu sau này cần cấp khối thật, có thể thêm bảng `divisions` và cột `departments.division_id` (cho phép
  trống) mà không ảnh hưởng dữ liệu cũ.
- Bảng khác của Quang làm sau, không thuộc C4: `shifts`, `holidays`, `office_ip_ranges` (2.1),
  `skills`, `employee_skills` (3.9), `projects`, `project_members`, `allocations` (3.1–3.4),
  `notifications` (1.7).

## 3. C4 — Cột Quang cần trong `employees` (chủ sở hữu: Cường, 0.3)

| Cột | Kiểu | Bắt buộc | Dùng ở |
|---|---|---|---|
| `employee_code` | `varchar(20)`, unique | Có | Hiển thị, xuất Excel (3.6) |
| `full_name` | `varchar(150)` | Có | Mọi màn hình |
| `work_email` | `citext` | Có | Liên hệ, khớp với `users.email` |
| `office_id` | `uuid` | Có | 1.3, 2.1, 3.6, AI-3, phạm vi OFFICE |
| `department_id` | `uuid` | Có | 1.3, 1.4 (lọc theo phòng ban), 3.4 (tìm trưởng phòng duyệt), 3.6 |
| `team_id` | `uuid` | Không | 1.3, phạm vi TEAM |
| `position_id` | `uuid` | Có | 3.6, AI-3 |
| `level` | `varchar(20)`: `JUNIOR`, `MIDDLE`, `SENIOR`, `LEAD` | Có | AI-3 (lọc kiểu "Java Senior" = kỹ năng Java + level `SENIOR`), 3.6; đổi khi thăng level (A7 trong `06`) |
| `status` | `varchar(20)`: `ACTIVE`, `ON_LEAVE`, `TERMINATED` | Có | Lọc người đang làm (3.4, 3.6, AI-3) |
| `hire_date` | `date` | Có | 3.6, thâm niên |
| `termination_date` | `date` | Không | Loại người đã nghỉ khỏi phân bổ |

- Các cột tham chiếu tổ chức (`office_id`, `department_id`, `team_id`, `position_id`) để `uuid` **không
  FK** ở 0.3, thêm FK sau như mục 2.
- **Không có cột `manager_id`:** quản lý trực tiếp suy ra từ `teams.lead_employee_id` và
  `departments.head_employee_id`, để chỉ có một nguồn dữ liệu. Nếu sau này cần ghi ngoại lệ thì thêm cột
  `manager_id` (cho phép trống) làm giá trị ghi đè; interface `OrgQueryService` không đổi.
- Index: `office_id`, `department_id`, `team_id`, `status`.
- Liên kết tài khoản giữ nguyên `users.employee_id` (đã có trong V2).

### Sơ đồ

```mermaid
erDiagram
    departments ||--o{ teams : "gồm"
    offices ||--o{ employees : "làm việc tại"
    departments ||--o{ employees : "thuộc"
    teams |o--o{ employees : "thuộc"
    positions ||--o{ employees : "giữ chức vụ"
    users |o--|| employees : "employee_id"

    offices {
        uuid id
        string code
        string name
        string city
        string timezone
        string min_wage_region
        boolean active
    }
    departments {
        uuid id
        string code
        string name
        uuid head_employee_id
    }
    teams {
        uuid id
        string code
        string name
        uuid department_id
        uuid lead_employee_id
    }
    positions {
        uuid id
        string code
        string name
    }
    employees {
        uuid id
        string employee_code
        uuid office_id
        uuid department_id
        uuid team_id
        uuid position_id
        string level
        string status
    }
    users {
        uuid id
        string email
        uuid employee_id
    }
```

## 4. C3 — Hàm dùng chung Quang cần (bản giả lập trước 18/10)

Tên hàm là gợi ý; Cường đặt tên khác cũng được, miễn đủ chức năng.

| Service (chủ sở hữu) | Cần gì | Dùng ở | Cần từ |
|---|---|---|---|
| `CurrentUserProvider` (Cường) | `userId()`, `employeeId()` (`Optional`, tài khoản admin có thể không gắn nhân viên), `roles()`, `hasPermission(code)`. Dùng lại `common/security/AuthenticatedUser` | Mọi việc | 18/10 |
| `DataScopeService` (Cường) | `scopeOf(permission)` → `SELF`/`TEAM`/`OFFICE`/`ALL`; `canAccessEmployee(employeeId)`; một cách lọc danh sách: tập `employeeId` được xem, hoặc `Specification` | 1.3, 3.6, AI-3 | 18/10 |
| **`EmployeeQueryService` (Cường) — chưa có trong `04` mục 4.2** | `findById`, `findByIds`, `search(officeId, departmentId, teamId, status, pageable)`, trả DTO gồm các cột ở mục 3 | 1.3, 3.1, 3.4, 3.6, 3.9, AI-3 | 18/10 |
| `ApprovalService` (Cường) | `submit(type, refId, rounds)`, trong đó một round có **nhiều người duyệt song song** (3.4: trưởng phòng ban của nhân viên + PM); phát Spring event khi duyệt xong hoặc bị từ chối; xem trạng thái theo `refId`. Cần loại yêu cầu `ALLOCATION` | 3.4 | Giả lập 18/10, thật 08/11 |
| `AuditService` (Cường, đã có trên nhánh `cuongvv/features/authentication`) | Dùng `record(AuditEvent)`. Cần thêm loại đối tượng `OFFICE`, `ORG_UNIT`, `PROJECT`, `ALLOCATION`, `SKILL` (xem câu hỏi 4) | 1.3, 3.1, 3.4 | Khi 1.3 merge |
| `PolicySettings` (Cường) | Đọc giá trị theo khóa (`getInt`, `getDecimal`). Khóa Quang cần: giới hạn phân bổ tối đa của một người (100%), ngưỡng cảnh báo quá tải (3.6) | 3.4, 3.6 | 08/11 |

Ngoài nhóm của Cường, sau này Quang cũng cần `LeaveQueryService` (ngày nghỉ sắp tới cho AI-3 và 3.6) và
`TimesheetQueryService` (3.6) của Trường, như đã ghi ở `04` mục 4.2. Không cần ở M1.

## 5. Quang cung cấp lại

`DataScopeService` cần biết ai thuộc đội của ai và ai ở văn phòng nào, nên phụ thuộc `OrgQueryService`
của Quang. Để bản giả lập của Cường không bị chặn, Quang merge **interface + bản giả lập trước 23/10**.
Bản thật làm ở 1.3 (hạn 01/11), nhắm xong khoảng **29/10** vì 1.2 và 1.6 của Cường cần nó:

| Hàm | Trả về | Người dùng |
|---|---|---|
| `managerOf(employeeId)` | Quản lý trực tiếp, suy ra: thành viên team → trưởng team; trưởng team hoặc không thuộc team → trưởng phòng; trưởng phòng → rỗng | Cường (duyệt, phạm vi TEAM), Trường (2.5) |
| `subordinatesOf(employeeId, directOnly)` | Cấp dưới trực tiếp hoặc toàn bộ cấp dưới | Cường (phạm vi TEAM), Quang (3.6) |
| `officeOf(employeeId)` | Văn phòng của nhân viên | Cường (phạm vi OFFICE), Trường (2.2) |
| `hrOf(employeeId)` | Các HR cùng văn phòng (role HR + cùng `office_id`, theo C5) | Cường (luật "mọi round rỗng → HR văn phòng") |
| `departmentHeadOf(employeeId)` | Trưởng phòng ban của nhân viên (người duyệt phân bổ, thay cho "Trưởng khối") | Quang (3.4), Cường |
| `teamMembersOf(teamId)` | Thành viên team | Cường, Quang |
| `exists(officeId / departmentId / teamId / positionId)` | Kiểm tra mã tổ chức hợp lệ | Cường (1.4 hồ sơ, 1.9 điều chuyển) |

Vì quản lý trực tiếp được suy ra, **người có role Manager cần là trưởng team hoặc trưởng phòng**; nếu không,
"nhân viên thuộc quyền quản lý" của họ sẽ rỗng. Seed (0.5) và màn hình gán trưởng team/phòng (1.3) cần
bảo đảm điều này.

`OfficeCalendarService` (giờ làm mặc định, ngày lễ, IP văn phòng; C2 trong `06`) làm thật ở 2.1. Vì 2.2
của Trường (hạn 25/10) cần bản giả lập, interface + bản giả lập của nó đi cùng PR với `OrgQueryService`
(trước 23/10). Chữ ký cụ thể Quang thống nhất với Trường trong PR đó.

## 6. Câu hỏi cần Cường trả lời

1. **Lịch 0.3 và 0.4:** khi nào có nhánh và bản giả lập? 1.3 và 3.9 của Quang phụ thuộc vào `employees`.
2. **Tên migration:** `V8__create_audit_logs.sql` trên nhánh auth nên đổi sang `V<yyyyMMdd>_<n>__...`
   theo C1 trước khi merge.
3. **`EmployeeQueryService`:** đồng ý thêm vào `04` mục 4.2 (chủ sở hữu Cường)?
4. **Mở rộng audit:** module khác thêm giá trị vào enum `AuditTargetType`/`AuditAction` (file của Cường),
   hay chuyển sang mã chuỗi để mỗi module tự khai báo?
5. **C5:** chốt "PM, Trưởng khối (= trưởng phòng ban), HR văn phòng suy ra từ dữ liệu tổ chức và dự án,
   giữ 4 role hệ thống" (mục 5 đang theo hướng này; sau đó thêm `HR_COMPANY` thành 5, xem `08-vai-tro-va-phan-quyen.md`).
6. **Bảng `notifications`:** 0.3 tạo khung, hay để Quang tạo trong 1.7?

## 7. Thay đổi

| Ngày | Nội dung |
|---|---|
| 15/10/2026 | Bản đầu |
| 17/10/2026 | Bỏ cột `employees.manager_id`: quản lý trực tiếp suy ra từ trưởng team, rồi trưởng phòng (một nguồn dữ liệu, tự đúng khi đổi trưởng team, `subordinatesOf` đơn giản, không có vòng lặp). Thêm quy tắc người có role Manager phải là trưởng team hoặc trưởng phòng |
| 17/10/2026 | Bỏ cấp "Khối" (bảng `divisions`, hàm `divisionHeadOf`). "Trưởng khối" trong `04` hiểu là trưởng phòng ban, khớp với `00` và C5. Bảng `employees` không đổi |
| 19/10/2026 | Khớp với `06` (đã merge): chuyển `level` từ `positions` sang `employees` (thăng level không đổi chức vụ); thêm `offices.min_wage_region` (D10); ghi rõ không có vai trò Giám đốc văn phòng; dời hạn bản giả lập `OrgQueryService` sang 23/10 và gộp bản giả lập `OfficeCalendarService` vào cùng PR. Giữ file trên `main` vì `06` dẫn tới |
