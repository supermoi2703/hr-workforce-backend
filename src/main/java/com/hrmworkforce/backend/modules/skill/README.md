# Module `skill` — Kỹ năng

Module này trả lời câu hỏi **"công ty có ai biết Java giỏi không?"**: danh mục kỹ năng (HR quản lý), nhân viên tự khai
kỹ năng và mức độ, quản lý xác nhận hoặc sửa, tìm người theo kỹ năng. Dữ liệu là đầu vào cho gợi ý phân bổ (AI-3) và
tìm người khi phân bổ (3.4). Chủ sở hữu: Quang (việc 3.9).

> **Trạng thái (04/11/2026): bản thật**, backend + màn hình `/skills` (frontend). Bổ sung 04/11: ai có cấp dưới trên sơ
> đồ tổ chức thì xác nhận được, không cần role (mục 3.2); chốt mức khác mức tự khai phải kèm ghi chú.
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
├── dto/                       EmployeeSkillView, SkillRequirement, SkillCatalogEntry — DTO của SkillQueryService (cho module khác)
├── dto/request, dto/response  SkillRequest, DeclareSkillRequest, VerifySkillRequest / SkillResponse, ...
├── entity/                    Skill, EmployeeSkill
├── enums/SkillCategory        nhóm kỹ năng (danh sách cố định)
├── event/                     EmployeeSkillDeclaredEvent (vừa chờ xác nhận), EmployeeSkillConfirmedEvent (vừa
│                              xác nhận / chốt mức); cả hai dành cho thông báo 1.7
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
| `confirmed_note` | Ghi chú của người xác nhận cho nhân viên đọc; bắt buộc khi chốt mức khác mức tự khai (mục 3.2) |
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

### 3.2. Xác nhận / sửa của người khác

**Quy tắc chung (chốt 04/11, áp dụng cho mọi module):**

| Loại quyền | Quyết định bởi | Ví dụ |
|---|---|---|
| Quyền với **cấp dưới của mình** | **Sơ đồ tổ chức**, không cần role | Duyệt đơn (bộ máy duyệt tìm người duyệt bằng `managerOf`), xác nhận kỹ năng |
| Quyền **dùng chức năng / xem rộng** | Role / permission | Quản lý danh mục, tìm người toàn công ty, HR xem cả văn phòng |

Lý do: trưởng team, trưởng phòng **không phải role** mà suy ra từ dữ liệu (README organization mục 2). Nếu bắt trưởng team
phải có role Manager thì sơ đồ và role là hai nguồn sự thật hay lệch nhau: gán trưởng mà quên cấp role thì trưởng team
không xác nhận được cho team mình; đổi trưởng mà quên thu role thì người cũ còn quyền nhưng không còn ai trong phạm vi.

Người được xác nhận cho = **hợp** của hai nguồn (`SkillVerifierScope`), không bao giờ gồm chính mình:

| Nguồn | Ai | Xác nhận được cho |
|---|---|---|
| Sơ đồ tổ chức | Ai có cấp dưới (trưởng team, trưởng phòng, giám đốc), **bất kể role** | Cấp dưới **mọi tầng**: `OrgQueryService.subordinatesOf(me, false)` |
| `skill:verify` phạm vi ALL | Admin, HR toàn công ty (`HR_COMPANY`) | Mọi nhân viên (dự phòng khi team chưa có trưởng) |
| `skill:verify` phạm vi OFFICE | HR văn phòng | Nhân viên cùng văn phòng |
| `skill:verify` phạm vi TEAM / SELF | (Manager) | Không thêm ai ngoài nguồn sơ đồ |

Hệ quả: trưởng team có role Employee **xác nhận được** cho team mình nhưng **không tìm người** toàn công ty (`skill:read`
là quyền dùng chức năng). Manager không làm trưởng đơn vị nào thì không xác nhận được cho ai. Frontend hỏi
`GET /api/employee-skills/verifier-status` để biết có hiện hàng chờ hay không (không đoán theo role).
- **Không bao giờ tự xác nhận** (`SKILL_VERIFY_SELF`), kể cả HR. HR sửa kỹ năng của chính mình qua `/me` = tự khai.
- **Kiểm tra phạm vi trước**, sau đó mới tới hồ sơ người được xác nhận. Người ngoài phạm vi, kể cả id không tồn tại, đều
  nhận `SKILL_VERIFY_OUT_OF_SCOPE` (403), để không dò được ai có trong hệ thống. Người đã nghỉ việc **còn trong phạm vi**
  thì nhận `EMPLOYEE_NOT_WORKING` (409); với phạm vi ALL, id không tồn tại thì nhận 404. TEAM tính bằng `subordinatesOf`
  (không gồm người đã nghỉ), nên Manager nhận 403 với cấp dưới cũ đã nghỉ việc.
- `confirm` chốt đúng mức tự khai (dòng do quản lý thêm hộ thì `SKILL_NOT_SELF_DECLARED`); `PUT` chốt mức khác hoặc
  thêm kỹ năng nhân viên chưa khai. Cả hai không đổi mức tự khai, số năm, ghi chú của nhân viên.
- **Ghi chú của người xác nhận** (`confirmed_note`, tối đa 500 ký tự): **bắt buộc** khi `PUT` chốt mức khác mức tự khai
  (`SKILL_CONFIRM_NOTE_REQUIRED`, 400), để nhân viên biết vì sao và không lặp "khai 4 → chốt 3 → khai lại 4". Không bắt
  buộc khi xác nhận đúng mức (`confirm` nhận body `{note}` tùy chọn) hoặc khi thêm hộ. Nhân viên đổi mức làm mất xác nhận
  thì ghi chú bị xóa cùng; hạ đúng về mức đã chốt thì giữ cả hai.
- API kỹ năng của **một người** (`/me/skills`, `/employees/{id}/skills`, kết quả `confirm` / `PUT`) trả thêm
  `confirmedByName` (họ tên người xác nhận). Kết quả tìm và hàng chờ không điền (null) để khỏi tra hồ sơ cho cả trang.
- Mỗi lần xác nhận / chốt mức / thêm hộ phát `EmployeeSkillConfirmedEvent` (cho thông báo 1.7 báo nhân viên).
- Không đi qua bộ máy duyệt (`ApprovalService`): bấm là xong.

### 3.3. Xem và tìm (`skill:read`)

- Manager, HR, Admin xem kỹ năng của bất kỳ ai và tìm trên **toàn công ty** (kỹ năng không phải dữ liệu nhạy cảm;
  trưởng phòng cần tìm người ở team khác). Nhân viên chỉ xem của mình.
- Tìm theo **tên / mã** (`keyword`, từ 10/12): mở kỹ năng của một người mà không phải đoán kỹ năng họ có. Cùng quyền
  `skill:read`, cùng luật người đang làm việc.
- **PM là Employee** không tìm toàn công ty. PM tìm người cho task bằng "Gợi ý người" trong dự án (workload bước 4,
  README module `project` mục 8).
- Tìm: nhân viên **đang làm việc** đạt **mọi** yêu cầu, mặc định tính cả mức chưa xác nhận (`confirmedOnly=false`). Kỹ
  năng đã ngừng dùng vẫn tìm được khi chọn đích danh.
- Hàng chờ xác nhận và kết quả tìm có `avatarUrl` (link xem ảnh hồ sơ, hạn khoảng 10 phút; `null` = chưa có ảnh), ký
  một lần cho cả trang bằng `EmployeeAvatarService.urlsOf`. Tìm không lọc theo phạm vi dữ liệu (như tên ở trên): ảnh đi
  cùng tên, không lộ thêm gì người xem chưa thấy.

---

## 4. `SkillQueryService` — cho module khác (AI-3, 3.4)

```java
List<EmployeeSkillView> skillsOf(UUID employeeId);
Map<UUID, List<EmployeeSkillView>> skillsOf(Collection<UUID> employeeIds);
Set<UUID> employeesMatching(List<SkillRequirement> requirements, boolean confirmedOnly);
boolean skillExists(UUID skillId);
List<SkillCatalogEntry> activeSkills();   // danh mục đang dùng, theo tên (trợ lý phân bổ AI đọc để đoán kỹ năng)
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
| POST | `/api/employees/{employeeId}/skills/{skillId}/confirm` | Cấp trên trên sơ đồ, hoặc phạm vi `skill:verify` | Chốt đúng mức tự khai; body `{note}` tùy chọn |
| PUT | `/api/employees/{employeeId}/skills/{skillId}` | Như trên | `{level, note}`; `note` bắt buộc nếu khác mức tự khai |
| GET | `/api/employee-skills/verifier-status` | Đã đăng nhập | `{canVerify, reach: ALL / OFFICE / SUBORDINATES / NONE}` |
| GET | `/api/employee-skills/pending?page=&size=` | Đã đăng nhập | Cũ nhất trước, không gồm mình; rỗng nếu không xác nhận được cho ai |
| GET | `/api/employee-skills/search?require=JAVA:3&require=SPRING_BOOT&keyword=&officeId=&departmentId=&teamId=&confirmedOnly=` | `skill:read` | 0–10 yêu cầu, thiếu mức = 1; `keyword` (tên / mã, ≥ 2 ký tự) lọc thêm theo người, hoặc thay yêu cầu để tìm một người theo tên (khi đó `matchedSkills` rỗng). Không có yêu cầu lẫn từ khóa → 400; sắp theo tên |

Audit: `SKILL_CREATED / UPDATED / DEACTIVATED / ACTIVATED` (target `SKILL`); `EMPLOYEE_SKILL_DECLARED / REMOVED /
CONFIRMED` (target `EMPLOYEE`, meta `skill` = mã, `before` / `after` = mức; `CONFIRMED` có thêm `note` nếu có).

Danh mục (`GET /api/skills`) **không phân trang**: ~50 kỹ năng, công ty 1.000 người thực tế 100–200; tải một lần và lọc ở
frontend nhanh hơn. Vượt ~300 kỹ năng thì thêm phân trang cả hai phía.

---

## 6. Seed local

`scripts/dev/demo-skills.sql`, chạy **sau** `demo-org.sql` → `demo-accounts.sql` → `demo-org-leads.sql`. Tạo ~50 kỹ năng và
kỹ năng của ba tài khoản demo đủ ba trạng thái (đã xác nhận, chờ, quản lý hạ mức). Chạy lại không lỗi. Test:
`DemoSkillScriptTest`.

**Quy tắc cho bộ sinh seed 1.000 người (0.5, Trường):** tham chiếu kỹ năng theo `code`; mỗi người 3–6 kỹ năng hợp với
chức vụ; khoảng 60% đã xác nhận (`confirmed_by_employee_id` = sếp trực tiếp); mức nghiêng về 2–3.

---

## 7. Việc còn lại

- Quyền tìm cho PM (3.4). Thông báo (1.7) đã nối: khai → báo quản lý trực tiếp; không có quản lý thì HR văn phòng,
  rồi HR toàn công ty (HR là dự phòng, mục 3.2); xác nhận / chốt mức → báo nhân viên kèm ghi chú
  (`modules/notification/README.md` mục 2).
- Khóa ngoại `employee_skills.employee_id` → `employees`.
- Nhóm đồng ý thang mức ở `docs/policies/skill.md`.
