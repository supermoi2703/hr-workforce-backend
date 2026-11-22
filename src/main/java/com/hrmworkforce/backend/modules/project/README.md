# Module `project` — Dự án, thành viên, việc

Module này trả lời hai câu: **công ty có dự án nào, ai chịu trách nhiệm** và **ai đang tham gia dự án nào, với vai trò gì**.
Chủ sở hữu: Quang (việc 3.1 + 3.2, phân bổ có duyệt 3.4).

> **Trạng thái (08/11/2026): bản thật**, frontend ở `/projects`. Luật lấy từ đề xuất
> `docs/de-xuat/du-an-task-worklog-gop-y.md` (đã thống nhất, gộp ở #28). Đặc tả gốc: `docs/06` C4, C5.
>
> Phân bổ có duyệt (3.4): [mục 8](#8-phân-bổ-có-duyệt-34). Chưa làm: `worklogApproversOf`. Phần việc, sprint, năng lực ở
> [mục 7](#7-việc-sprint-năng-lực).

```
Trưởng phòng tạo dự án, chỉ định PM  →  PM sửa thông tin, thêm người quan sát  →  Đề xuất phân bổ được duyệt (3.4): có thành viên
                                                                                  →  Trưởng phòng đóng dự án
```

---

## 1. Cấu trúc thư mục

```
project/
├── constant/ProjectConstants   mẫu mã dự án, luật % phân bổ
├── controller/ProjectController, AllocationController (3.4)
├── dto/                        ProjectSummary, AllocationView: DTO của service public; AllocationDtos (3.4)
├── dto/request, dto/response
├── entity/                     Project, ProjectMember, AllocationRequest (3.4)
├── enums/                      ProjectType, ProjectStatus, ProjectRole, ProjectAction, AllocationRequestStatus
├── event/                      ProjectDetailsChangedEvent, ProjectManagerChangedEvent, AllocationChangedEvent: cho 1.7
├── repository/
└── service/
    ├── ProjectQueryService, AllocationQueryService, ProjectAccessService   service public (mục 4)
    ├── ProjectPermissionTable  bảng quyền, chỗ duy nhất (mục 3)
    ├── ProjectReadService      đọc cho API
    ├── ProjectService          tạo, sửa, đổi PM, đóng
    ├── ProjectMemberService    danh sách người tham gia, người quan sát
    ├── ProjectResponses        dựng response theo lô
    ├── AllocationRequestService  đề xuất phân bổ: tạo, xem, kết thúc sớm, tự rút (mục 8)
    ├── AllocationApprovalHandler, AllocationApplier  áp kết quả duyệt vào project_members
    └── AllocationLimit, AllocationLimitChecker       trần 100%: công thức thuần và phần đọc DB
```

Migration: `V20261106_2__create_project_tables.sql`, `V20261108_2__create_allocation_requests.sql` (3.4).

---

## 2. Bảng

- **`projects`**: mã (2–10 ký tự, không đổi, dùng làm tiền tố mã task), tên, mô tả, loại, tính phí, **phòng chủ quản**
  (quyền), **văn phòng chủ quản** (báo cáo), thời gian, trạng thái, người chỉ định PM.
- **`project_members`**: một dòng là một khoảng thời gian một người giữ một vai trò. `to_date` null = chưa có ngày kết thúc.

**PM không có cột trong `projects`**: PM là một dòng `role = 'PM'`, vì vai trò có hiệu lực theo ngày và phải giữ được lịch sử
"ai làm PM ngày nào". Index bảo đảm mỗi dự án có một PM đang giữ, mỗi người có một dòng đang mở trong một dự án.

| Vai trò | Có % phân bổ | Vào dự án bằng cách nào |
|---|---|---|
| `PM` | Có | Trưởng phòng / giám đốc chỉ định |
| `MEMBER` | Có | Đề xuất phân bổ được duyệt (3.4) |
| `OBSERVER` | Không, không tính vào 100% | PM hoặc trưởng phòng chủ quản thêm trực tiếp |

---

## 3. Luật

Ba trục quyền (C5, C14): **permission** quyết định vào được khu dự án (`project:read`, mọi role); **sơ đồ tổ chức** cho trưởng
phòng và giám đốc; **vai trò trong dự án** cho PM, thành viên, quan sát. `ProjectAccessService` gộp lại thành tư cách
(`ProjectActor`), `ProjectPermissionTable` là bảng duy nhất, `ProjectPermissionTableTest` chạy qua mọi ô.

| Hành động | PM | Thành viên | Quan sát | Trưởng phòng chủ quản, giám đốc | HR toàn công ty | Admin (`project:manage`) |
|---|---|---|---|---|---|---|
| Xem thông tin chung, tên và vai trò người tham gia | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| Xem % phân bổ của mọi người | ✓ | – | – | ✓ | ✓ | ✓ |
| Xem mô tả dự án và task | ✓ | ✓ | ✓ | ✓ | – | ✓ |
| Sửa tên, mô tả, thời gian | ✓ | – | – | ✓ | – | ✓ |
| Thêm, bớt người quan sát | ✓ | – | – | ✓ | – | ✓ |
| Đổi PM, phòng và văn phòng chủ quản, loại, tính phí | – | – | – | ✓ | – | ✓ |
| Đóng dự án | – | – | – | ✓ | – | ✓ |

Mọi nhân viên xem được thông tin chung và người tham gia, gồm cả cờ tính phí. Mô tả dự án là chữ tự
do, có thể chứa thông tin khách hàng, nên API trả `null` cho người không được xem. Ngoài bảng: một người luôn xem được % của
chính mình, và **trưởng phòng của một người** xem được % của người đó dù khác phòng chủ quản, vì đó là người duyệt phân bổ.
Ở danh sách người tham gia, ai xem được lịch phân bổ của một người (`AllocationViewerScope`, mục 8.6: cấp trên trên sơ đồ, HR
văn phòng với người văn phòng mình) cũng thấy % của người đó.

Cột HR là tư cách `ALLOCATION_READER`: chỉ gán khi `allocation:read` có phạm vi **cả công ty** (`HR_COMPANY`, Admin). HR văn
phòng không có tư cách này, nên không mở màn năng lực, năng lực sprint, đơn phân bổ, tổng quan dự án (các màn hiện % của cả
đội, có thể có người văn phòng khác); họ xem % người văn phòng mình qua danh sách người tham gia và lịch `/allocations`.

- **Tạo dự án:** trưởng phòng cho phòng mình, giám đốc cho mọi phòng; HR không tạo. `project:manage` chỉ gán ADMIN để gỡ rối
  (phòng trống trưởng, giám đốc vắng). Frontend hỏi `GET /api/projects/create-scope`.
- **PM sửa không cần duyệt:** ghi audit và phát `ProjectDetailsChangedEvent`. Hệ thống không quản lý hợp đồng hay ngân sách;
  thời gian của nhân viên đã đi qua duyệt phân bổ.
- **Kéo dài dự án không tự kéo dài phân bổ.** Rút ngắn hoặc dời ngày bắt đầu mà còn thành viên ngoài khoảng mới thì chặn
  (`PROJECT_MEMBER_OUTSIDE_DATES`, thông báo liệt kê mã nhân viên). PM đầu tiên đi theo ngày bắt đầu của dự án.
- **Đổi PM:** PM cũ giữ tới hôm qua, PM mới từ hôm nay (dự án chưa chạy thì từ ngày bắt đầu). Đổi lại trong cùng ngày coi
  như sửa nhầm, không giữ khoảng rỗng. Người đang quan sát trở thành PM thì kết thúc dòng quan sát; thành viên có phân bổ
  phải kết thúc phân bổ trước. PM phải `ACTIVE`.
- **Vai trò hiệu lực:** quyền trên dự án tính trên dòng chưa kết thúc, nên PM của dự án sắp bắt đầu đã sửa được dự án. Hành
  động gắn với một ngày (log giờ) dùng `roleOf(project, employee, day)`.
- **Đóng dự án:** chỉ đọc từ đó, mọi người rời trong hôm nay (kể cả phân bổ có ngày kết thúc sau hôm nay), đề xuất phân bổ
  đang chờ bị rút, không mở lại được. Điều kiện "không còn task đang làm, không còn tuần chờ duyệt" thêm khi có task và worklog.
- **Đồng thời:** mọi thao tác ghi khóa dòng dự án. API sửa nhận `version`, lệch thì `STALE_VERSION` (409).

Gán PM và đổi % của PM tính vào trần 100% (mục 8.3). Chưa làm: PM khác phòng cần trưởng phòng của PM đồng ý, trưởng phòng tự
làm PM cần giám đốc duyệt (gán PM vẫn làm trực tiếp, chỉ bị chặn khi vượt 100%). Ngừng dùng phòng ban còn dự án đang chạy chưa bị
chặn.

---

## 4. Service public

```java
// ProjectQueryService
Optional<ProjectSummary> find(UUID projectId);
Optional<UUID> projectManagerOn(UUID projectId, LocalDate day);
Set<UUID> activeProjectManagersOf(UUID employeeId, LocalDate from, LocalDate to); // người theo dõi đơn nghỉ
List<ProjectSummary> findAll(Collection<UUID> projectIds);                         // nhiều dự án một lần

// ProjectAccessService
Optional<ProjectRole> roleOf(UUID projectId, UUID employeeId, LocalDate day);
boolean can(UUID projectId, ProjectAction action);      // người đang đăng nhập
void require(UUID projectId, ProjectAction action);     // PROJECT_NOT_FOUND, PROJECT_ACTION_FORBIDDEN

// AllocationQueryService: PM + thành viên của dự án còn chạy, người quan sát không tính. Tính như trần (mục 8.3):
// dòng không có ngày kết thúc chỉ tới ngày kết thúc dự kiến của dự án, toDate là ngày cuối được tính
List<AllocationView> allocationsOf(UUID employeeId, LocalDate from, LocalDate to);
List<AllocationView> allocationsOf(Collection<UUID> employeeIds, LocalDate from, LocalDate to); // đọc theo lô
int allocatedPercentOn(UUID employeeId, LocalDate day);
int allocationLimitPercent();                                                       // trần đang áp dụng

// CapacityService (class public): năng lực và tải việc theo tuần trên mọi dự án, không kiểm tra quyền (dashboard 3.6)
Map<UUID, PersonDays> availability(Collection<EmployeeSummary> employees, LocalDate from, LocalDate to);
Map<UUID, List<WeekLoad>> weeklyLoad(Collection<EmployeeSummary> employees, Map<UUID, PersonDays> days,
                                     List<LocalDate> weekStarts);

// WorkloadService (class public): tải theo task rải theo ngày và vùng xanh / vàng / đỏ, không kiểm tra quyền (mục 7.2)
Map<UUID, PersonWorkload> workload(Collection<EmployeeSummary> people, LocalDate from, LocalDate to);
LoadAssessment preview(EmployeeSummary person, LoadItem extra, LocalDate from, LocalDate to);   // nếu giao thêm một việc
Thresholds thresholds();                                                            // ngưỡng đang áp dụng

// AllocationScopeQuery: người đang đăng nhập xem được % của ai (cùng luật lịch /allocations, mục 8.6)
Optional<Set<UUID>> viewableEmployees();                                            // rỗng = mọi người
boolean canView(UUID employeeId);
```

Id là `employees.id`. Module `leave` sẽ gọi `activeProjectManagersOf`, trong khi màn năng lực của `project` đọc `leave`: khi
làm phần đó, `leave` khai báo SPI để hỏi PM, `project` implement, cùng cách `leave/spi/EmployeeScheduleProvider`.

---

## 5. API

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/api/projects?q=&status=&type=&departmentId=&officeId=&mine=&page=&size=&sort=` | `project:read` | Mặc định sắp theo mã |
| GET | `/api/projects/create-scope` | `project:read` | `{allDepartments, departmentIds}` |
| GET | `/api/projects/people?keyword=` | `project:manage`, giám đốc, trưởng phòng hoặc đang là PM (khác thì 403) | Ô chọn người (PM, quan sát, đề xuất phân bổ): tìm cả công ty, `keyword` ≥ 2 ký tự (thiếu thì 400), tối đa 10 người, chỉ cột danh bạ `{id, employeeCode, fullName, position, department}`. Không dùng `/api/org-chart/members` vì cây tổ chức chỉ cho thấy phòng mình |
| GET | `/api/projects/{id}`, `/api/projects/by-code/{code}` | `project:read` | Có `myRole`, `can`, `version` |
| POST | `/api/projects` | Trưởng phòng phòng mình, giám đốc, Admin `project:manage` | Tạo kèm PM |
| PUT | `/api/projects/{id}` | `EDIT_DETAILS` | Tên, mô tả, thời gian, `version` |
| PUT | `/api/projects/{id}/settings` | `MANAGE_SETTINGS` | Loại, tính phí, phòng, văn phòng, `version` |
| PUT | `/api/projects/{id}/pm` | `MANAGE_SETTINGS` | Đổi PM hoặc đổi % của PM |
| POST | `/api/projects/{id}/close` | `CLOSE` | |
| GET | `/api/projects/{id}/members?date=` | `project:read` | Không có `date`: mọi giai đoạn chưa kết thúc, một người có thể có nhiều dòng |
| POST | `/api/projects/{id}/observers` | `MANAGE_OBSERVERS` | `{employeeId}` |
| DELETE | `/api/projects/{id}/observers/{employeeId}` | `MANAGE_OBSERVERS` | 204 |

Thành viên có phân bổ vào và ra bằng API ở [mục 8.6](#86-api).

Khác `du-an-task-worklog-giao-dien-api.md`: dùng `PUT` tách theo người có quyền thay cho một `PATCH /api/projects/{id}`, để
mỗi API ứng với một ô trong bảng quyền và theo đúng kiểu API của module `organization`.

---

## 6. Dữ liệu mẫu

`scripts/dev/demo-projects.sql` (chạy sau `demo-org-chart.sql`): 10 dự án đủ các trạng thái, đầu file ghi xem bằng tài khoản nào và
lệnh xóa. Dòng `MEMBER` ghi thẳng bằng SQL như dữ liệu có sẵn trước khi có luồng đề xuất (3.4). Dự án có ngày kết thúc thì
`MEMBER` phải có `to_date` trong khoảng đó.

---

## 7. Việc, sprint, năng lực

Đặc tả đầy đủ: `docs/de-xuat/dieu-phoi-cong-viec.md`. Migration: `V20261107_1__create_work_item_tables.sql`. Bảng `work_items` ứng
với entity `Task` và API `/api/tasks`.

| Lớp | Việc |
|---|---|
| `ProjectWorkAccess` | Luật theo từng việc, chặn ghi khi dự án đã đóng; bảng quyền vẫn ở `ProjectPermissionTable` |
| `ProjectStaffingService` | Chọn người từ team tổ chức hoặc dự án cũ (kèm % còn trống) để đề xuất phân bổ; dọn việc khi người rời dự án |
| `TaskService`, `TaskActivityService`, `TaskEventRecorder` | Việc, chuyển trạng thái, bình luận, liên kết, lịch sử |
| `SprintService` | Sprint, backlog, công tắc `sprint_enabled` |
| `CapacityCalculator`, `CapacityService` | Công thức thuần, có unit test, và phần đọc lịch, đơn nghỉ. Năng lực sprint chỉ tính phần % phân bổ cho dự án (mục 8.7) |
| `WorkCategoryService`, `TaskSchedule` | Danh mục nhóm công việc; khoảng ngày hiệu lực của việc (mục 7.1) |
| `WorkloadCalculator`, `WorkloadService` | Tải theo task rải theo ngày, ba vùng (mục 7.2) |
| `ProjectInsightService`, `AssigneeSuggestionService` | Tổng quan, rủi ro, metric, gợi ý giao lại |
| `MyWorkService` | Việc của tôi trên mọi dự án |
| `TaskQueryService` | Service public cho module `worklog` |
| `ProjectStaffListener` | Nhân viên nghỉ việc, đổi PM: đưa việc đang mở về "chưa giao" |

- Mọi thay đổi trên việc phải đi qua `TaskEventRecorder`, vì `work_item_history` là nguồn của metric.
- Không có bảng đội dự án: xem lý do ở đặc tả mục 2.
- Việc chung (`is_common`) không nằm trên Board, không tính vào tiến độ và không chặn đóng dự án.
- Chỉ xoá được việc mới tạo; việc khác dùng `CANCELLED` để giữ lịch sử cho metric.
- Đóng dự án: hết việc đang mở, sprint đang chạy tự đóng.
- Dữ liệu mẫu: `scripts/dev/demo-work-items.sql`, chạy sau `demo-projects.sql`. Tài khoản giám đốc, trưởng phòng để thử tạo dự án: `scripts/dev/demo-project-accounts.sql`.

### 7.1. Nhóm công việc, ngày bắt đầu, mức kỹ năng (workload bước 1)

Bước đầu của việc chuyển phân bổ sang workload theo task. Đề xuất đã chốt:
`docs/de-xuat/goi-y-nhan-su-theo-task.md` (mục 8, 9). Migration
`V20261123_1__create_work_categories.sql`. Bước này **chưa đổi** cách tính tải, % hay trần 100% (bước 2 + 3).

- **Nhóm công việc** (`work_categories`): mẫu việc dùng chung cả công ty, khác `TaskType` (STORY/TASK/BUG). 10 nhóm ban đầu
  theo 3 giai đoạn (phân tích & thiết kế, lập trình, kiểm thử & vận hành), mỗi nhóm có giờ mặc định cho "một đơn vị việc
  điển hình" (một API, một màn hình...). Giờ là giả định, PM luôn sửa được.
- **Kỹ năng của nhóm** (`work_category_skills`, kèm mức tối thiểu) không seed trong migration vì danh mục kỹ năng do công ty
  tự lập; dữ liệu mẫu ở `scripts/dev/demo-work-categories.sql` theo công nghệ chính Java + React. Dự án khác công nghệ thì PM
  đổi kỹ năng trên việc.
- **Server không tự điền** giờ, kỹ năng theo nhóm: giao diện điền sẵn khi chọn nhóm, PM sửa. Đổi nhóm không đổi việc đã tạo.
- **Không có độ khó**: số giờ đã cho biết độ lớn, mức kỹ năng tối thiểu đã cho biết cần người giỏi tới đâu.
- **Ngày bắt đầu** (`planned_start_date`) phải không sau hạn (`TASK_INVALID_DATES`). Đổi ngày ghi sự kiện `START_CHANGED`.
- **Ngày hiệu lực** (`TaskSchedule`, thẻ việc trả `scheduledStart`, `scheduledEnd`): ngày nào việc có thì dùng; ngày nào trống
  mà việc trong sprint thì lấy ngày của sprint; không có sprint thì "chưa lên lịch". Tính khi đọc, không ghi vào việc, nên
  sprint đổi ngày thì việc tự theo. Nếu một đầu lấy từ sprint làm khoảng bị ngược (hạn trước khi sprint bắt đầu) thì co về
  một ngày.
- **Mức kỹ năng** (`work_item_skills.min_level`, 1–5, null = chỉ cần có kỹ năng). API nhận `skills: [{skillId, minLevel}]`;
  trường cũ `skillIds` vẫn nhận để client cũ chạy (giữ mức đã lưu của kỹ năng còn lại). Response có cả `skillIds` và `skills`.
- **Nhóm đã ngừng dùng**: không chọn được cho việc mới (`WORK_CATEGORY_INACTIVE`), việc đang có nhóm đó vẫn sửa được.

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/api/work-categories?includeInactive=` | Đã đăng nhập | Sắp theo `sort_order` (đã theo giai đoạn), kèm kỹ năng và mức |
| GET | `/api/work-categories/{id}` | Đã đăng nhập | |
| POST | `/api/work-categories` | `work-category:manage` (ADMIN) | Mã viết HOA, trùng thì 409 |
| PUT | `/api/work-categories/{id}` | `work-category:manage` | Thay toàn bộ, kể cả danh sách kỹ năng |
| POST | `/api/work-categories/{id}/deactivate`, `/activate` | `work-category:manage` | Audit `WORK_CATEGORY_CREATED`, `WORK_CATEGORY_UPDATED` |

Chưa làm: trang quản lý nhóm công việc cho Admin (sau M5).

### 7.2. Tính tải theo task (workload bước 2)

> **Chưa nối vào màn hình nào.** Bước 3 (PR riêng, merge cùng frontend) mới thay % nhập tay, trần 100%, năng lực sprint và
> dashboard bằng nguồn này. Đề xuất: `docs/de-xuat/goi-y-nhan-su-theo-task.md` mục 3, 5.1. Migration tham số:
> `V20261124_1__add_workload_policies.sql`. Test: `WorkloadCalculatorTest`, `WorkloadServiceIntegrationTest`.

| Lớp | Việc |
|---|---|
| `WorkloadCalculator` | Hàm thuần: rải phần còn lại của từng việc theo ngày (`spread`), xếp vùng (`assess`) |
| `WorkloadService` (public) | Đọc lịch, nghỉ, việc, sprint, chính sách một lần cho nhiều người; `workload`, `preview`, `thresholds` |
| `CapacityCalculator.personDays(..., dayMinutes, extra)` | Năng lực theo ngày với giờ làm task/ngày và phút cộng thêm |

**Năng lực một ngày** = giờ làm task mỗi ngày (`project.workload_task_hours_per_day`, mặc định 8) × phần ngày đi làm (nghỉ
nửa ngày còn một nửa, nghỉ cả ngày, lễ: 0) + phút cộng thêm. Phút cộng thêm hiện luôn 0, là chỗ cắm giờ OT đã duyệt.

**Việc được tính:** đang mở (`TODO`, `IN_PROGRESS`, `IN_REVIEW`), có người làm, ở dự án `ACTIVE`, **chưa chia việc con**
(`TaskRepository.openLoadAssignedTo`): việc cha đã chia thì chỉ tính các việc con, tránh cộng hai lần. Lượng tính là phần
còn lại (ước lượng − đã log). Ngày hiệu lực lấy từ `TaskSchedule` (mục 7.1).

**Rải giờ** (`WorkloadCalculator.spread`), chia theo tỉ lệ năng lực từng ngày (nửa ngày nhận nửa phần), làm tròn kiểu phần
dư lớn nhất để tổng đúng bằng phần còn lại:

| Trường hợp | Rải thế nào |
|---|---|
| Không có hạn hiệu lực | Chưa lên lịch: không rải, cộng vào `unscheduledMinutes` ("còn X giờ chưa lên lịch") |
| Có hạn, không có ngày bắt đầu | Từ hôm nay tới hạn |
| Bình thường | Từ max(hôm nay, ngày bắt đầu) tới hạn, trên các ngày có năng lực |
| Hạn đã qua | Quá hạn: các ngày đi làm còn lại của tuần này (gồm hôm nay); tuần này hết ngày làm thì ngày làm đầu tiên sau đó |
| Khoảng không còn ngày nào có năng lực | Chia đều cho ngày làm việc của văn phòng; không có nữa thì dồn vào hạn. Vùng đỏ sẽ báo |

**Ba vùng** (`WorkloadCalculator.assess`, trong một khoảng ngày; vùng chung là vùng nặng nhất):

| Luật | Xanh | Vàng | Đỏ |
|---|---|---|---|
| Tuần: tải ÷ năng lực tuần | ≤ 100% | ≤ `project.workload_yellow_max_percent` (125%) | Trên mốc vàng; hoặc năng lực 0 mà có tải (`NO_CAPACITY`) |
| Ngày: tải không tính phần quá hạn | | | > `project.workload_day_max_hours` (12 giờ, `DAY_OVER_MAX`) |
| Tháng: cộng phần vượt năng lực của các tuần | | | > `project.workload_month_overtime_max_hours` (40 giờ, `MONTH_OVERTIME`) |

- Hai mốc ngày và tháng theo Bộ luật Lao động 2019 Điều 107 (OT tối đa 12 giờ/ngày tính cả giờ thường, 40 giờ/tháng).
- Một tuần thuộc tháng chứa thứ Năm của tuần đó (quy ước tuần ISO). Luật tháng xét đủ các tuần của những tháng giao với
  khoảng, kể cả tuần nằm ngoài khoảng.
- Phần quá hạn vẫn tính vào tuần nhưng không xét mốc ngày, để một việc trễ không làm người làm đỏ oan.
- Kết quả: vùng, lý do, các tuần (năng lực, tải, phần quá hạn, %, vùng), tuần nặng nhất, ngày đầu tiên quá trần, phút
  vượt theo tháng.

**Xem trước khi giao** (`WorkloadService.preview`): vùng của một người nếu giao thêm một việc; việc đã có trong tải của
người đó thì thay phần cũ. Dùng cho cảnh báo khi giao task (bước 3: vàng cảnh báo, đỏ phải xác nhận, server không chặn) và
gợi ý người (bước 4).

---

## 8. Phân bổ có duyệt (3.4)

Đặc tả: `docs/06` C5. Luật gốc: `docs/de-xuat/to-chuc-va-luat-duyet.md` mục 4. Migration: `V20261108_2`. Test:
`AllocationIntegrationTest` (luồng, quyền), `AllocationLimitTest` (trần 100%).

```
PM hoặc trưởng phòng tạo đề xuất  →  kiểm tra trần 100%, tính cả đề xuất đang chờ
  →  trưởng phòng của nhân viên + PM cùng duyệt (một bước, cần đủ; bên tạo coi như đã đồng ý)
  →  duyệt xong: kiểm tra lại trên phân bổ đã duyệt, ghi vào project_members
```

### 8.1. Một đề xuất nghĩa là gì

**"Từ ngày A đến ngày B, An dành X% cho dự án."** Duyệt xong, phân bổ của An ở dự án trong khoảng đó bằng đúng X%; ngoài
khoảng giữ nguyên. Cùng một cách cho thêm người, gia hạn và đổi % theo giai đoạn.

| Trước | Đề xuất | Sau khi duyệt |
|---|---|---|
| An chưa ở dự án | 50% từ 01/12, không ngày kết thúc | 50% từ 01/12 |
| An 50% từ 01/10, không ngày kết thúc | 100% từ 01/12 đến 31/12 | 50% 01/10–30/11 · 100% 01/12–31/12 · 50% từ 01/01 |
| An 50% tới 31/12 | 50% từ 01/01 đến 31/03 | 50% tới 31/12 · 50% 01/01–31/03 (gia hạn) |
| Dũng là người quan sát | 30% từ 05/12 | Quan sát tới 04/12, thành viên 30% từ 05/12 |

- **Kết thúc sớm không cần duyệt**, vì chỉ trả lại thời gian: PM, trưởng phòng chủ quản, giám đốc, Admin làm trực tiếp. Có
  ngày cuối thì giữ tới ngày đó; không có thì rời ngay (hôm nay mất quyền, việc đang mở về "chưa giao"). Đề xuất đang chờ của
  người đó ở dự án cho sau ngày cuối bị rút. Ghi audit `ALLOCATION_ENDED`.
- Danh sách người tham gia hiện mọi giai đoạn chưa kết thúc, nên một người có thể có nhiều dòng (50% tới 30/11, 100% từ 01/12).

### 8.2. Ai tạo, ai duyệt

| Người tạo | Người được phân bổ | Phía nhân sự | Phía dự án |
|---|---|---|---|
| PM Lan | An | Trưởng phòng của An (Chi) | Đã đồng ý (Lan tạo) |
| Trưởng phòng Chi | An (người trong phòng) | Đã đồng ý (Chi tạo) | PM Lan |
| Chi, đồng thời là PM | An | **Duyệt ngay**: Chi giữ cả hai ghế | |
| Chi | Chính Chi | **Giám đốc** (không tự duyệt cho mình) | PM |
| Trưởng phòng chủ quản, giám đốc, Admin | Bất kỳ ai | Trưởng phòng của người đó | PM |
| Nhân viên, trưởng team, HR | | Không được tạo | |

- **Phía nhân sự:** trưởng phòng của người được phân bổ; trưởng phòng vắng dài (`ON_LEAVE`, `ONBOARDING`) thì cấp trên. Người đó
  là trưởng phòng, hoặc phòng trống trưởng: giám đốc. Công ty chưa có giám đốc: thêm bước HR văn phòng sau bước chính. Trưởng
  team không duyệt (không điều người giữa các team), chỉ theo dõi.
- **Phía dự án:** PM; PM không `ACTIVE` (vắng dài) thì trưởng phòng chủ quản, rồi giám đốc.
- **Theo dõi** (xem được đơn, nhận thông báo 1.7, không duyệt): người được phân bổ và quản lý trực tiếp của họ (trưởng team).
- Duyệt, từ chối, rút ở trang **Phê duyệt** (`/api/approvals`, loại `ALLOCATION`); module tự tính ghế và truyền `SPECIFIC`.
  **Bẫy đã tránh:** `departmentHeadOf` có thể trả về chính người được phân bổ. Nếu truyền thẳng làm ghế và người đó cũng là
  người tạo (trưởng phòng tự phân bổ mình) thì ghế phía nhân sự được ghi "đồng ý sẵn", tức tự duyệt. Vì vậy ghế phía nhân sự
  luôn là người khác (giám đốc khi người đó là trưởng phòng).

### 8.3. Trần 100%

Tính theo **từng ngày, từ hôm nay trở đi**. Mỗi dự án góp `max(% đã duyệt, % đề xuất đang chờ)` cho ngày đó: đề xuất đang chờ
**tạm giữ** chỗ, như phép tạm giữ. Phần của chính dự án đang đề xuất không tính, vì sẽ được thay.

| Tình huống | Kết quả |
|---|---|
| An đã 60% ở HRM, Lan xin 50% ở CRM | Chặn: 110% |
| An 60% ở HRM, đề xuất 40% ở CRM đang chờ, Dũng xin 5% ở ERP | Chặn: 105% (đề xuất đang chờ tạm giữ 40%) |
| Đề xuất 40% ở CRM bị rút | Dũng xin lại 40% được |

- **Lúc tạo:** tính cả đề xuất đang chờ. **Lúc duyệt:** tính lại trên phân bổ đã duyệt; vượt thì người duyệt nhận
  `ALLOCATION_OVER_LIMIT`, quyết định quay lại, đề xuất vẫn chờ (người duyệt từ chối nếu không còn hợp lý).
- **Gán PM, đổi % của PM** cũng kiểm tra (gán PM là một phân bổ).
- Dòng PM không có ngày kết thúc chỉ tính tới ngày kết thúc dự kiến của dự án. Dự án đã đóng không tính.
- Quá khứ không kiểm tra: dự án nhập lùi ngày không bị chặn bởi dữ liệu cũ.
- **Đồng thời:** khóa theo người (`pg_advisory_xact_lock`), nên hai đề xuất cho cùng một người chạy lần lượt. Thứ tự khóa:
  **đơn duyệt → dòng dự án → người**. Lúc duyệt, bộ máy duyệt khóa đơn trước rồi handler mới khóa dự án; nên đổi PM, đóng
  dự án, kết thúc sớm cũng rút đơn đang chờ **trước** khi khóa dự án, để hai thao tác cùng lúc không chờ nhau vòng tròn.
- Ngưỡng đọc từ khóa chính sách **`project.allocation_max_percent`** (mặc định 100 theo `docs/06` C5 "một người không vượt
  quá 100%"; cho phép 100–200; toàn công ty, không ghi đè theo văn phòng vì một người làm cho dự án của nhiều văn phòng).

### 8.4. Kiểm tra khác

| Luật | Mã lỗi |
|---|---|
| % là bội của 5, từ 5 đến 100 | `PROJECT_ALLOCATION_PERCENT_INVALID` |
| Từ ngày ≥ hôm nay, ≥ ngày bắt đầu dự án, ≥ ngày vào làm. Dự án có ngày kết thúc thì phải có đến ngày, không quá ngày đó | `ALLOCATION_DATES_INVALID` |
| Người được phân bổ không nghỉ việc, không nghỉ dài hạn | `PROJECT_EMPLOYEE_NOT_ACTIVE` |
| Người đó không là PM của dự án trong khoảng đó (đổi % PM ở API đổi PM) | `ALLOCATION_EMPLOYEE_IS_PM` |
| Mỗi người không có hai đề xuất đang chờ chồng ngày trong một dự án | `ALLOCATION_REQUEST_PENDING` |
| Lúc duyệt: dự án đã đóng, khoảng ngày không còn nằm trong dự án, người đã nghỉ việc | `ALLOCATION_NO_LONGER_VALID` |

Đề xuất nhiều người một lần: mỗi người một yêu cầu duyệt riêng; một người không hợp lệ thì **không ai được gửi**.

### 8.5. Tự rút đề xuất đang chờ

| Khi | Đề xuất bị rút |
|---|---|
| Đổi PM | Mọi đề xuất đang chờ của dự án; người tạo gửi lại để PM mới quyết định |
| Đóng dự án | Mọi đề xuất đang chờ của dự án |
| Nhân viên nghỉ việc | Mọi đề xuất về người đó |
| Kết thúc sớm | Đề xuất của người đó ở dự án, cho sau ngày cuối |

Rút đi qua `ApprovalService.withdrawByModule`, nên dòng thời gian của đơn ghi lý do và người tạo được báo (1.7).

### 8.6. API

| Method | Path | Ai | Ghi chú |
|---|---|---|---|
| POST | `/api/projects/{id}/allocation-requests` | `MANAGE_MEMBERS`, hoặc trưởng phòng của người được đề xuất | `{employeeIds, percent, fromDate, toDate, note}`, 201. Bên tạo giữ mọi ghế thì trả `APPROVED` ngay |
| GET | `/api/projects/{id}/allocation-requests?status=` | `VIEW_ALLOCATION` | Mới nhất trước, có `approvalRequestId` để mở đơn |
| GET | `/api/projects/{id}/allocation-availability?employeeId=&from=&to=` | Như người tạo | % còn trống theo đoạn ngày, không tính dự án này |
| GET | `/api/projects/{id}/member-candidates?sourceTeamId=&sourceProjectId=&from=&to=` | `MANAGE_MEMBERS` | Có `from` thì kèm `freePercent` của từng người |
| POST | `/api/projects/{id}/members/{employeeId}/end` | `MANAGE_MEMBERS` | `{lastDay}` hoặc không có body (rời ngay) |
| GET | `/api/allocations?employeeId=&from=&to=` | Chính người đó, cấp trên trên sơ đồ, giám đốc, `allocation:read` theo phạm vi dữ liệu (HR văn phòng: văn phòng mình), `project:manage` | Lịch phân bổ trên mọi dự án (đã duyệt + đang chờ) và tổng theo đoạn ngày. Mặc định 180 ngày tới. Dòng đang chờ có `requestId` và `approvalRequestId` (mở đơn) |
| GET | `/api/allocations/people?keyword=` | `project:read` | Ô chọn người của trang `/allocations`: người mình mở được lịch, không gồm chính mình, chỉ cột danh bạ. `reach`: `SELF` (không ai), `SCOPED` (cấp dưới, văn phòng của HR văn phòng; tối đa 50, `keyword` để lọc), `ALL` (tìm cả công ty, `keyword` ≥ 2 ký tự, tối đa 10) |

Đã bỏ (thay bằng đề xuất): `POST /api/projects/{id}/members`, `PUT` và `DELETE /api/projects/{id}/members/{employeeId}`.

Ai xem được tổng % còn trống của một người: người được tạo đề xuất cho người đó (để chọn người). Chi tiết từng dự án của người
đó chỉ có ở lịch phân bổ, cho chính họ, cấp trên và HR: PM không xem được % của người ở dự án khác.

Luật "ai mở được lịch của ai" nằm một chỗ, `AllocationViewerScope`, dùng chung cho lịch và ô chọn người. Trưởng team
(kể cả role Employee) xem được team mình vì họ duyệt nghỉ phép, chuyển team của thành viên và theo dõi đơn phân bổ của họ.

### 8.7. Năng lực sprint theo % phân bổ

Năng lực sprint (`/api/sprints/{id}/capacity`) chỉ tính phần thời gian dành cho dự án: phút làm được mỗi ngày nhân % phân bổ
ngày đó (`CapacityCalculator.projectShare`). An 50% góp nửa số giờ. Lưới năng lực theo tuần (`/capacity`) vẫn tính theo người
(năng lực cả ngày so với tải trên mọi dự án), cột % hiện bên cạnh.

### 8.8. Chưa làm

- Gán PM vẫn trực tiếp: chưa có bước trưởng phòng của PM đồng ý (PM khác phòng) hay giám đốc duyệt (trưởng phòng tự làm PM).
- ~~Trang `/allocations`~~ đã làm (frontend, 12/11). Trưởng phòng đưa người vào dự án khác hiện chỉ có API.
- ~~% phân bổ trong trang dự án chưa theo phạm vi dữ liệu~~ đã làm cùng 3.6 (mục 3).
- ~~Thông báo (1.7)~~ đã nối (`modules/notification/README.md`): kết thúc phân bổ, đổi PM; phân bổ bắt đầu / đổi mức
  báo qua `APPROVAL_COMPLETED` cho người theo dõi.
- ~~`AllocationQueryService` tính dòng PM khác trần~~ đã căn theo 8.3 cùng 3.6 (`AllocationLimit.countedEnd` dùng chung).
