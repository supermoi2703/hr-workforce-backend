# Module `skill` — Kỹ năng

Module này trả lời câu hỏi **"công ty có ai biết Java giỏi không?"**: danh mục kỹ năng (HR quản lý), nhân viên tự khai
kỹ năng và mức độ, quản lý xác nhận hoặc sửa, tìm người theo kỹ năng. Dữ liệu là đầu vào cho gợi ý phân bổ (AI-3) và
tìm người khi phân bổ (3.4). Chủ sở hữu: Quang (việc 3.9).

> **Trạng thái (31/10/2026): bản thật**, backend. Màn hình `/skills` ở frontend làm sau (~05/11).
>
> - Nghiệp vụ: `docs/06-dac-ta-phan-vung-va-luong-nghiep-vu.md` mục C3. Thang mức và luật cho nhân viên đọc:
>   [`docs/policies/skill.md`](../../../../../../../../docs/policies/skill.md) (**chờ nhóm đồng ý**). ERD: `docs/07` mục A2b.

```
Hà (HR) tạo danh mục  →  An tự khai  →  Bình (sếp An) xác nhận / sửa  →  Lan (PM) / AI-3 tìm người
   "Java, Spring..."       "Java mức 4"     "Đúng, 4" hoặc "Sửa: 3"         "Ai Java ≥ 3?"
```

---

## 1. Cấu trúc thư mục

```
skill/
├── constant/SkillConstants    mẫu mã kỹ năng, mức 1–5, số yêu cầu tối đa khi tìm
├── controller/                SkillController (danh mục), EmployeeSkillController (tự khai, xác nhận, hàng chờ, tìm)
├── dto/                       EmployeeSkillView, SkillRequirement — DTO của SkillQueryService (cho module khác)
├── dto/request, dto/response  SkillRequest, DeclareSkillRequest, VerifySkillRequest / SkillResponse, ...
├── entity/                    Skill, EmployeeSkill
├── enums/SkillCategory        nhóm kỹ năng (danh sách cố định)
├── event/                     EmployeeSkillDeclaredEvent (kỹ năng vừa chờ xác nhận; dành cho thông báo 1.7)
├── mapper/SkillMapper         MapStruct
├── repository/                SkillRepository, EmployeeSkillRepository
└── service/
    ├── SkillQueryService      interface — service public cho module khác (mục 4)
    ├── SkillQueryServiceImpl  bản thật
    ├── SkillAdminService      CRUD danh mục
    ├── EmployeeSkillService   tự khai, xác nhận / sửa, hàng chờ
    ├── SkillVerifierScope     ai được xác nhận cho ai (mục 3.2)
    └── SkillSearchService     tìm theo kỹ năng cho API
```

Migration: `V20261031_1__create_skill_tables.sql`. Seed local: `scripts/dev/demo-skills.sql` (mục 6).

---

## 2. Bảng

- **`skills`**: danh mục. `code` ổn định (seed và AI-3 tham chiếu theo mã), `name` không trùng (không phân biệt hoa
  thường), `category`, `active`. Không xóa, chỉ ngừng dùng.
- **`employee_skills`**: một dòng = một nhân viên × một kỹ năng (unique). Lưu **hai mức**:

| Cột | Nghĩa |
|---|---|
| `self_level` | Mức nhân viên tự khai (1–5); null = quản lý thêm hộ |
| `confirmed_level` | Mức quản lý chốt (1–5); null = chưa xác nhận |
| mức hiệu lực | `confirmed_level` nếu có, không thì `self_level` (`EmployeeSkill.effectiveLevel()`) |

Ví dụ: An khai Java 4 (chờ xác nhận, mức hiệu lực 4) → Bình thấy cao, chốt 3 (mức hiệu lực 3, đã xác nhận; mức tự khai 4
vẫn giữ để đối chiếu).

`employee_id`, `confirmed_by_employee_id` là `employees.id`, **chưa có khóa ngoại** (thêm cùng đợt FK của bảng tổ chức).
Lịch sử thay đổi: `audit_logs` (mục 5), không có bảng lịch sử riêng.

---

## 3. Luật

### 3.1. Tự khai

- Khai mới chỉ với kỹ năng **đang dùng** (`SKILL_INACTIVE`). Kỹ năng đã khai trước khi bị ngừng dùng vẫn sửa / xóa được.
- **Đổi mức** → xóa xác nhận cũ, trừ khi mức mới **bằng mức đã chốt** (ví dụ An tự hạ xuống đúng mức Bình chốt). Chỉ sửa
  số năm / ghi chú → giữ xác nhận. Gửi lại đúng giá trị đang có → không làm gì.
- Khi kỹ năng chuyển sang chờ xác nhận (khai mới, hoặc đổi mức làm mất xác nhận) → phát `EmployeeSkillDeclaredEvent`.
- Tài khoản chưa gắn hồ sơ nhân viên → `EMPLOYEE_PROFILE_REQUIRED` (403).

### 3.2. Xác nhận / sửa của người khác (`skill:verify`)

Phạm vi lấy độ rộng từ `DataScopeService.scopeOf("skill:verify")`, nhưng **TEAM tính theo sơ đồ tổ chức**:

| Phạm vi | Ai | Xác nhận được cho |
|---|---|---|
| ALL | Admin, HR toàn công ty (`HR_COMPANY`) | Mọi nhân viên (dự phòng khi team chưa có trưởng) |
| OFFICE | HR văn phòng | Nhân viên cùng văn phòng |
| TEAM | Manager | Cấp dưới **mọi tầng**: `OrgQueryService.subordinatesOf(me, false)` |
| SELF | — | Không ai |

Cột "Ai" theo phân quyền thật 1.2 (Cường: cột `roles.data_scope`, HR = OFFICE, role `HR_COMPANY`). Trước khi 1.2 merge,
bản giả lập của `DataScopeService` cho role HR phạm vi ALL. Code ở đây không phân biệt: chỉ đọc phạm vi.

- **Vì sao không dùng thẳng `visibleEmployeeIds` cho TEAM:** bản giả lập của `DataScopeService` hiểu TEAM là "cùng
  `team_id`", nên trưởng phòng Chi (không ở team nào) sẽ không thấy An. Khi 1.2 chuyển TEAM sang `subordinatesOf` thì hai
  cách cho cùng kết quả.
- **Không bao giờ tự xác nhận** (`SKILL_VERIFY_SELF`), kể cả HR. HR sửa kỹ năng của chính mình qua `/me` = tự khai.
- **Kiểm tra phạm vi trước**, sau đó mới tới hồ sơ người được xác nhận. Người ngoài phạm vi, kể cả id không tồn tại, đều
  nhận `SKILL_VERIFY_OUT_OF_SCOPE` (403), để không dò được ai có trong hệ thống. Người đã nghỉ việc **còn trong phạm vi**
  thì nhận `EMPLOYEE_NOT_WORKING` (409); với phạm vi ALL, id không tồn tại thì nhận 404. TEAM tính bằng `subordinatesOf`
  (không gồm người đã nghỉ), nên Manager nhận 403 với cấp dưới cũ đã nghỉ việc.
- `confirm` chốt đúng mức tự khai (dòng do quản lý thêm hộ thì `SKILL_NOT_SELF_DECLARED`); `PUT` chốt mức khác hoặc
  thêm kỹ năng nhân viên chưa khai. Cả hai không đổi mức tự khai, số năm, ghi chú của nhân viên.
- Không đi qua bộ máy duyệt (`ApprovalService`): bấm là xong.

### 3.3. Xem và tìm (`skill:read`)

- Manager, HR, Admin xem kỹ năng của bất kỳ ai và tìm trên **toàn công ty** (kỹ năng không phải dữ liệu nhạy cảm;
  trưởng phòng cần tìm người ở team khác). Nhân viên chỉ xem của mình.
- **PM là Employee** chưa tìm được: chốt ở 3.4 (hướng: PM của dự án còn hoạt động).
- Tìm: nhân viên **đang làm việc** đạt **mọi** yêu cầu, mặc định tính cả mức chưa xác nhận (`confirmedOnly=false`). Kỹ
  năng đã ngừng dùng vẫn tìm được khi chọn đích danh.

---

## 4. `SkillQueryService` — cho module khác (AI-3, 3.4)

```java
List<EmployeeSkillView> skillsOf(UUID employeeId);
Map<UUID, List<EmployeeSkillView>> skillsOf(Collection<UUID> employeeIds);
Set<UUID> employeesMatching(List<SkillRequirement> requirements, boolean confirmedOnly);
boolean skillExists(UUID skillId);
// EmployeeSkillView(employeeId, skillId, skillCode, skillName, category, level, confirmed, yearsExperience, skillActive)
```

- Id là `employees.id`. Id không tồn tại → rỗng / `false`, không ném lỗi.
- `level` là **mức hiệu lực**; `confirmed = false` là mức tự khai. Cách tính điểm cho mức chưa xác nhận (ví dụ nhân 0,8)
  là việc của AI-3, ghi ở `docs/ai-eval/allocation-scenarios.md`.
- `employeesMatching` bỏ người đã nghỉ việc; `skillsOf` thì không (để xem lại hồ sơ cũ).
- **Không lọc theo quyền** người đang đăng nhập: module gọi tự kiểm tra trước khi trả ra API.

---

## 5. API

| Method | Đường dẫn | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/api/skills?includeInactive=&category=&q=` | Đã đăng nhập | Sắp theo nhóm rồi tên |
| GET | `/api/skills/{id}` | Đã đăng nhập | |
| POST | `/api/skills` | `skill:manage` | `SKILL_CODE_EXISTS`, `SKILL_NAME_EXISTS` |
| PUT | `/api/skills/{id}` | `skill:manage` | Chỉ nên đổi mã khi vừa tạo nhầm |
| POST | `/api/skills/{id}/deactivate`, `/activate` | `skill:manage` | |
| GET | `/api/employees/me/skills` | Có hồ sơ nhân viên | |
| PUT | `/api/employees/me/skills/{skillId}` | Có hồ sơ nhân viên | `{level, yearsExperience, note}` |
| DELETE | `/api/employees/me/skills/{skillId}` | Có hồ sơ nhân viên | 204 |
| GET | `/api/employees/{employeeId}/skills` | Chính mình, `skill:read`, hoặc xác nhận được | |
| POST | `/api/employees/{employeeId}/skills/{skillId}/confirm` | `skill:verify` + phạm vi | Chốt đúng mức tự khai |
| PUT | `/api/employees/{employeeId}/skills/{skillId}` | `skill:verify` + phạm vi | `{level}` |
| GET | `/api/employee-skills/pending?page=&size=` | `skill:verify` | Cũ nhất trước, không gồm mình |
| GET | `/api/employee-skills/search?require=JAVA:3&require=SPRING_BOOT&officeId=&departmentId=&teamId=&confirmedOnly=` | `skill:read` | 1–10 yêu cầu, thiếu mức = 1; sắp theo tên |

Audit: `SKILL_CREATED / UPDATED / DEACTIVATED / ACTIVATED` (target `SKILL`); `EMPLOYEE_SKILL_DECLARED / REMOVED /
CONFIRMED` (target `EMPLOYEE`, meta `skill` = mã, `before` / `after` = mức).

---

## 6. Seed local

`scripts/dev/demo-skills.sql`, chạy **sau** `demo-org.sql` → `demo-accounts.sql` → `demo-org-leads.sql`. Tạo ~50 kỹ năng và
kỹ năng của ba tài khoản demo đủ ba trạng thái (đã xác nhận, chờ, quản lý hạ mức). Chạy lại không lỗi. Test:
`DemoSkillScriptTest`.

**Quy tắc cho bộ sinh seed 1.000 người (0.5, Trường):** tham chiếu kỹ năng theo `code`; mỗi người 3–6 kỹ năng hợp với
chức vụ; khoảng 60% đã xác nhận (`confirmed_by_employee_id` = sếp trực tiếp); mức nghiêng về 2–3.

---

## 7. Việc còn lại

- Frontend `/skills`: tự khai, hàng chờ xác nhận cho Manager, quản trị danh mục cho HR (~05/11).
- Quyền tìm cho PM (3.4). Thông báo cho quản lý khi có kỹ năng chờ xác nhận (1.7, nghe `EmployeeSkillDeclaredEvent`).
- Khóa ngoại `employee_skills.employee_id` → `employees`.
- Nhóm đồng ý thang mức ở `docs/policies/skill.md`.
