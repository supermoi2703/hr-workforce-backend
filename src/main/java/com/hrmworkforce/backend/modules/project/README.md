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
├── constant/ProjectConstants   mẫu mã dự án (luật % cũ chỉ còn cho dữ liệu trước workload bước 3)
├── controller/ProjectController, AllocationController (3.4)
├── dto/                        ProjectSummary, AllocationView: DTO của service public; AllocationDtos (3.4)
├── dto/request, dto/response
├── entity/                     Project, ProjectMember, AllocationRequest (3.4)
├── enums/                      ProjectType, ProjectStatus, ProjectRole, ProjectAction, AllocationRequestStatus
├── event/                      ProjectDetailsChangedEvent, ProjectManagerChangedEvent, AllocationChangedEvent: cho 1.7; TaskBoardChangedEvent: cho realtime
├── realtime/                   ProjectBoardPushListener, ProjectBoardSubscriptionGuard: kênh WebSocket của bảng việc (mục 7.8)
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
    ├── AllocationLock          khóa theo người khi tạo, duyệt đề xuất
    ├── WorkloadCalculator, WorkloadService, WorkloadViews, AvailabilityReader  tải theo task, ba vùng (mục 7.2)
    └── TaskAssignPreviewService  xem trước tải khi giao việc
ai/                             trợ lý phân bổ AI (mục 7.6): CatalogIndex, TaskProfileService, AllocationAiProperties,
                                AllocationAiRateLimiter; controller/AllocationAiController
```

Migration: `V20261106_2__create_project_tables.sql`, `V20261108_2__create_allocation_requests.sql` (3.4).

---

## 2. Bảng

- **`projects`**: mã (2–10 ký tự, không đổi, dùng làm tiền tố mã task), tên, mô tả, loại, tính phí, **phòng chủ quản**
  (quyền), **văn phòng chủ quản** (báo cáo), thời gian, trạng thái, người chỉ định PM.
- **`project_members`**: một dòng là một khoảng thời gian một người giữ một vai trò. `to_date` null = chưa có ngày kết thúc.

**PM không có cột trong `projects`**: PM là một dòng `role = 'PM'`, vì vai trò có hiệu lực theo ngày và phải giữ được lịch sử
"ai làm PM ngày nào". Index bảo đảm mỗi dự án có một PM đang giữ, mỗi người có một dòng đang mở trong một dự án.

| Vai trò | Có tải tính từ task | Vào dự án bằng cách nào |
|---|---|---|
| `PM` | Có | Trưởng phòng / giám đốc chỉ định |
| `MEMBER` | Có | Đề xuất phân bổ được duyệt (3.4) |
| `OBSERVER` | Không (không được giao task) | PM hoặc trưởng phòng chủ quản thêm trực tiếp |

---

## 3. Luật

Ba trục quyền (C5, C14): **permission** quyết định vào được khu dự án (`project:read`, mọi role); **sơ đồ tổ chức** cho trưởng
phòng và giám đốc; **vai trò trong dự án** cho PM, thành viên, quan sát. `ProjectAccessService` gộp lại thành tư cách
(`ProjectActor`), `ProjectPermissionTable` là bảng duy nhất, `ProjectPermissionTableTest` chạy qua mọi ô.

| Hành động | PM | Thành viên | Quan sát | Trưởng phòng chủ quản, giám đốc | HR toàn công ty | Admin (`project:manage`) |
|---|---|---|---|---|---|---|
| Xem thông tin chung, tên và vai trò người tham gia | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| Xem tải (giờ ở dự án, vùng) của mọi người | ✓ | – | – | ✓ | ✓ | ✓ |
| Xem mô tả dự án và task | ✓ | ✓ | ✓ | ✓ | – | ✓ |
| Sửa tên, mô tả, thời gian | ✓ | – | – | ✓ | – | ✓ |
| Thêm, bớt người quan sát | ✓ | – | – | ✓ | – | ✓ |
| Đổi PM, phòng và văn phòng chủ quản, loại, tính phí | – | – | – | ✓ | – | ✓ |
| Đóng dự án | – | – | – | ✓ | – | ✓ |

Mọi nhân viên xem được thông tin chung và người tham gia, gồm cả cờ tính phí. Mô tả dự án là chữ tự
do, có thể chứa thông tin khách hàng, nên API trả `null` cho người không được xem. Ngoài bảng: một người luôn xem được tải của
chính mình, và **trưởng phòng của một người** xem được tải của người đó dù khác phòng chủ quản, vì đó là người duyệt phân bổ.
Ở danh sách người tham gia, ai xem được lịch phân bổ của một người (`AllocationViewerScope`, mục 8.6: cấp trên trên sơ đồ, HR
văn phòng với người văn phòng mình) cũng thấy tải của người đó.

Cột HR là tư cách `ALLOCATION_READER`: chỉ gán khi `allocation:read` có phạm vi **cả công ty** (`HR_COMPANY`, Admin). HR văn
phòng không có tư cách này, nên không mở màn năng lực, năng lực sprint, đơn phân bổ, tổng quan dự án (các màn hiện tải của cả
đội, có thể có người văn phòng khác); họ xem tải người văn phòng mình qua danh sách người tham gia và lịch `/allocations`.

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

PM không kèm % (từ workload bước 3): tải của PM cũng tính từ task (mục 7.2). Chưa làm: PM khác phòng cần trưởng phòng của PM
đồng ý, trưởng phòng tự làm PM cần giám đốc duyệt (gán PM vẫn làm trực tiếp). Ngừng dùng phòng ban còn dự án đang chạy chưa bị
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
Set<UUID> allowedAmong(Collection<Project> projects, ProjectAction... actions); // cả trang danh sách, số truy vấn cố định

// AllocationQueryService: % TÍNH RA từ task (mục 7.2): mỗi (người, dự án, tuần) một dòng, % = giờ task của dự án trong
// tuần ÷ năng lực tuần. Dự án đang tham gia (PM, thành viên) luôn có dòng, kể cả 0%; người quan sát không tính. Dòng không
// có ngày kết thúc chỉ tới ngày kết thúc dự kiến của dự án
List<AllocationView> allocationsOf(UUID employeeId, LocalDate from, LocalDate to);
List<AllocationView> allocationsOf(Collection<UUID> employeeIds, LocalDate from, LocalDate to); // đọc theo lô
List<AllocationView> allocationsOf(Map<UUID, PersonWorkload> workloads, LocalDate from, LocalDate to); // tải đã tính sẵn
int allocatedPercentOn(UUID employeeId, LocalDate day);                             // tổng % của tuần chứa ngày đó
int allocationLimitPercent();                                                       // luôn 100 (đủ việc)

// CapacityService (class public): năng lực theo ngày, không kiểm tra quyền (dashboard 3.6). Tải: WorkloadService
Map<UUID, PersonDays> availability(Collection<EmployeeSummary> employees, LocalDate from, LocalDate to);

// WorkloadService (class public): tải theo task rải theo ngày và vùng xanh / vàng / đỏ, không kiểm tra quyền (mục 7.2)
Map<UUID, PersonWorkload> workload(Collection<EmployeeSummary> people, LocalDate from, LocalDate to);
LoadAssessment preview(EmployeeSummary person, LoadItem extra, LocalDate from, LocalDate to);   // nếu giao thêm một việc
Thresholds thresholds();                                                            // ngưỡng đang áp dụng

// AllocationScopeQuery: người đang đăng nhập xem được tải của ai (cùng luật lịch /allocations, mục 8.6)
Optional<Set<UUID>> viewableEmployees();                                            // rỗng = mọi người
boolean canView(UUID employeeId);
```

Id là `employees.id`. Module `leave` sẽ gọi `activeProjectManagersOf`, trong khi màn năng lực của `project` đọc `leave`: khi
làm phần đó, `leave` khai báo SPI để hỏi PM, `project` implement, cùng cách `leave/spi/EmployeeScheduleProvider`.

---

## 5. API

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/api/projects?q=&status=&stage=&type=&departmentId=&officeId=&mine=&page=&size=&sort=` | `project:read` | Mặc định sắp theo mã. `stage` = tình trạng theo ngày, khớp nhãn trên giao diện, 5 giá trị không chồng nhau: `NOT_STARTED` (bắt đầu sau hôm nay), `RUNNING`, `ENDING_SOON` (kết thúc trong 0–14 ngày, `ProjectConstants.ENDING_SOON_DAYS`), `OVERDUE` (qua ngày kết thúc mà chưa đóng), `CLOSED`; `status` giữ cho ô chọn dự án nguồn. Mỗi dòng có `taskSummary {total, done, overdue}` đếm như tab Tổng quan (bỏ việc huỷ, việc chung; trễ = còn mở, hạn trước hôm nay); `null` nếu người xem không có `VIEW_TASK_CONTENT` hay `VIEW_ALLOCATION` của dự án. Một truy vấn quyền (`ProjectAccessService.allowedAmong`) và một truy vấn đếm cho cả trang |
| GET | `/api/projects/create-scope` | `project:read` | `{allDepartments, departmentIds}` |
| GET | `/api/projects/people?keyword=` | `project:manage`, giám đốc, trưởng phòng hoặc đang là PM (khác thì 403) | Ô chọn người (PM, quan sát, đề xuất phân bổ): tìm cả công ty, `keyword` ≥ 2 ký tự (thiếu thì 400), tối đa 10 người, chỉ cột danh bạ `{id, employeeCode, fullName, position, department}`. Không dùng `/api/org-chart/members` vì cây tổ chức chỉ cho thấy phòng mình |
| GET | `/api/projects/{id}`, `/api/projects/by-code/{code}` | `project:read` | Có `myRole`, `can`, `version` |
| POST | `/api/projects` | Trưởng phòng phòng mình, giám đốc, Admin `project:manage` | Tạo kèm PM |
| PUT | `/api/projects/{id}` | `EDIT_DETAILS` | Tên, mô tả, thời gian, `version` |
| PUT | `/api/projects/{id}/settings` | `MANAGE_SETTINGS` | Loại, tính phí, phòng, văn phòng, `version` |
| PUT | `/api/projects/{id}/pm` | `MANAGE_SETTINGS` | Đổi PM (`allocationPercent` nếu có thì bỏ qua) |
| POST | `/api/projects/{id}/close` | `CLOSE` | |
| GET | `/api/projects/{id}/members?date=` | `project:read` | Không có `date`: mọi giai đoạn chưa kết thúc, một người có thể có nhiều dòng. `skills` (kỹ năng đang dùng, mức hiệu lực, `confirmed`, mức cao trước) chỉ điền cho người có `EDIT_ANY_TASK` (PM, trưởng phòng chủ quản, giám đốc, Admin) và chỉ ở dòng PM / thành viên; dòng người quan sát và người xem khác nhận `null`: PM role Employee không có `skill:read` nhưng cần biết kỹ năng thành viên để giao việc |
| POST | `/api/projects/{id}/observers` | `MANAGE_OBSERVERS` | `{employeeId}` |
| DELETE | `/api/projects/{id}/observers/{employeeId}` | `MANAGE_OBSERVERS` | 204 |

Thành viên có phân bổ vào và ra bằng API ở [mục 8.6](#86-api).

**Ảnh đại diện.** Mọi người trong response của module (PM ở danh sách / chi tiết, thành viên, ô chọn người, người làm
trên board / Gantt / tải đội, bình luận, hoạt động, file đính kèm, năng lực, gợi ý người, đề xuất phân bổ) có
`avatarUrl`: link xem ảnh hồ sơ, hạn khoảng 10 phút; `null` = chưa có ảnh (hoặc kho file tắt), giao diện hiện chữ cái
đầu. Link lấy bằng `EmployeeAvatarService.urlsOf` (module `employee`), **một lần cho mỗi response** (`ProjectPeople.of`,
`ProjectPeople.persons`), và chỉ cho người được trả về: gợi ý người và tải đội ký sau khi cắt danh sách. Service đó
không kiểm quyền; ở đây mọi người được ký đều đã hiện tên cho người xem.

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
| `ProjectStaffingService` | Chọn người từ team tổ chức hoặc dự án cũ (kèm tải tính từ task) để đề xuất phân bổ; dọn việc khi người rời dự án |
| `TaskService`, `TaskActivityService`, `TaskEventRecorder` | Việc, chuyển trạng thái, bình luận, liên kết, lịch sử |
| `SprintService` | Sprint, backlog, công tắc `sprint_enabled` |
| `CapacityCalculator`, `CapacityService` | Công thức năng lực, rủi ro; lưới năng lực theo tuần và năng lực sprint, tải lấy từ `WorkloadService` (mục 7.2, 8.7) |
| `WorkCategoryService`, `TaskSchedule` | Danh mục nhóm công việc; khoảng ngày hiệu lực của việc (mục 7.1) |
| `WorkloadCalculator`, `WorkloadService` | Tải theo task rải theo ngày, ba vùng (mục 7.2) |
| `ProjectInsightService` | Tổng quan, rủi ro, metric. Metric (chỉ số giao việc) tính trong 12 tuần gần nhất tính cả tuần này (`from` trong kết quả): chỉ đọc việc xong trong cửa sổ; số lần đổi người và giờ trung bình ở mỗi trạng thái do DB đếm / tính (`TaskEventRepository`), không tải hết lịch sử của dự án |
| `AssigneeSuggestionService`, `SuggestionRanker` | Gợi ý người cho một việc: trong và ngoài dự án, xếp theo vùng tải, có lý do (mục 7.3) |
| `MyWorkService` | Việc của tôi trên mọi dự án |
| `TaskQueryService` | Service public cho module `worklog` và `overtime` (`requireOvertimeTask`: việc giao cho người đó, đang mở, là việc lá, người đó là thành viên không phải OBSERVER vào ngày làm thêm, dự án đang chạy; `overtimeTasksOf`: các việc như vậy của một người) |
| `ProjectStaffListener` | Nhân viên nghỉ việc, đổi PM: đưa việc đang mở về "chưa giao" |

- Mọi thay đổi trên việc phải đi qua `TaskEventRecorder`, vì `work_item_history` là nguồn của metric.
- Không có bảng đội dự án: xem lý do ở đặc tả mục 2.
- Việc chung (`is_common`) không nằm trên Board, không tính vào tiến độ và không chặn đóng dự án.
- Chỉ xoá được việc mới tạo; việc khác dùng `CANCELLED` để giữ lịch sử cho metric.
- **Giao việc:** người không có `EDIT_ANY_TASK` (thành viên tạo việc, sửa việc mình tạo hoặc được giao) chỉ được để
  trống hoặc giao cho **chính mình**, ở cả tạo, sửa và "Giao lại" (`TASK_ASSIGN_OTHERS_FORBIDDEN` 403). Người làm không
  đổi thì không kiểm, nên thành viên vẫn sửa được việc PM đã giao cho người khác. Giao cho người khác là việc của PM,
  trưởng phòng chủ quản, giám đốc, Admin (09/12).
- Đóng dự án: hết việc đang mở, sprint đang chạy tự đóng.
- Dữ liệu mẫu: `scripts/dev/demo-work-items.sql`, chạy sau `demo-projects.sql`. Tài khoản giám đốc, trưởng phòng để thử tạo dự án: `scripts/dev/demo-project-accounts.sql`.

### 7.1. Nhóm công việc, ngày bắt đầu, mức kỹ năng (workload bước 1)

Bước đầu của việc chuyển phân bổ sang workload theo task. Đề xuất đã chốt:
`docs/de-xuat/goi-y-nhan-su-theo-task.md` (mục 8, 9). Migration
`V20261123_1__create_work_categories.sql`. Bước này **chưa đổi** cách tính tải, % hay trần 100% (bước 2 + 3).

- **Nhóm công việc** (`work_categories`): mẫu việc dùng chung cả công ty, khác `TaskType` (STORY/TASK/BUG). 10 nhóm ban đầu
  theo 3 giai đoạn (phân tích & thiết kế, lập trình, kiểm thử & vận hành; từ `V20261207_2` thêm giai đoạn thứ tư **quản lý
  & hỗ trợ** cho họp, quản lý dự án, hỗ trợ người dùng, đào tạo, chưa có nhóm mẫu), mỗi nhóm có giờ mặc định cho "một đơn vị việc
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
- **Xoá chỉ nhóm chưa việc nào dùng** (tạo nhầm, gõ sai): đếm mọi việc kể cả đã xong / huỷ, vì xoá thì việc cũ mất thông
  tin. Đang dùng thì `WORK_CATEGORY_IN_USE` (409), phải ngừng dùng. Response có `taskCount` để giao diện biết trước.
- **Ai quản lý**: `work-category:manage` cho ADMIN và MANAGER (`V20261207_1`): nhóm là chuẩn ước lượng chung cả công ty,
  người hiểu "một API mất bao lâu" là quản lý / trưởng phòng, không phải Admin. Không cấp theo PM từng dự án (sửa nhóm ảnh
  hưởng mọi dự án); PM vẫn sửa giờ, kỹ năng trên từng việc. Admin gán thêm cho role khác ở `/admin/roles`.
- **Một việc một nhóm** (nhóm điền sẵn số giờ, hai nhóm thì không rõ cộng hay lấy lớn hơn). Việc lớn nhiều phần thì chia việc
  con, mỗi việc con một nhóm; việc cha có việc con không tính tải (mục 7.2). Trợ lý AI cũng chọn đúng một nhóm (mục 7.6).

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/api/work-categories?includeInactive=` | Đã đăng nhập | Sắp theo `sort_order` (đã theo giai đoạn), kèm kỹ năng và mức, `taskCount` |
| GET | `/api/work-categories/{id}` | Đã đăng nhập | |
| POST | `/api/work-categories` | `work-category:manage` (ADMIN, MANAGER) | Mã viết HOA, trùng thì 409 |
| PUT | `/api/work-categories/{id}` | `work-category:manage` | Thay toàn bộ, kể cả danh sách kỹ năng |
| POST | `/api/work-categories/{id}/deactivate`, `/activate` | `work-category:manage` | Audit `WORK_CATEGORY_CREATED`, `WORK_CATEGORY_UPDATED` |
| DELETE | `/api/work-categories/{id}` | `work-category:manage` | Chỉ khi `taskCount` = 0, không thì 409 `WORK_CATEGORY_IN_USE`. Audit `WORK_CATEGORY_DELETED` |

Giao diện: trang `/work-categories` (frontend, menu Tổ chức & Workforce, hiện khi có quyền).

### 7.2. Tính tải theo task (workload bước 2)

> **Đã nối (bước 3, migration `V20261125_1`):** % phân bổ nhập tay, trần 100% bỏ; dashboard, lưới năng lực, năng lực
> sprint, lịch `/allocations`, ứng viên, danh sách thành viên đều đọc nguồn này (mục 8). Đề xuất:
> `docs/de-xuat/goi-y-nhan-su-theo-task.md` mục 3, 5.1. Migration tham số: `V20261124_1__add_workload_policies.sql`. Test:
> `WorkloadCalculatorTest`, `WorkloadServiceIntegrationTest`.

| Lớp | Việc |
|---|---|
| `WorkloadCalculator` | Hàm thuần: rải phần còn lại của từng việc theo ngày (`spread`), xếp vùng (`assess`) |
| `WorkloadService` (public) | Đọc lịch, nghỉ, việc, sprint, chính sách một lần cho nhiều người; `workload`, `preview`, `thresholds` |
| `CapacityCalculator.personDays(..., dayMinutes, extra)`, `AvailabilityReader` | Năng lực theo ngày với giờ làm task/ngày và phút cộng thêm, đọc lịch, nghỉ và OT đã duyệt theo lô |
| `spi/CapacityExtraSource` | SPI phút cộng thêm theo ngày. Module `overtime` cài (`OvertimeCapacitySource`): phiếu `ACTIVE` theo khung đăng ký, `SETTLED` theo giờ thật. Không có bản cài đặt thì chỉ có giờ chuẩn |
| `WorkloadViews` | Đổi tải sang `LoadSummary` (vùng, tuần nặng nhất, từng tuần) và "% theo dự án theo tuần" cho `AllocationQueryService` |
| `TaskAssignPreviewService` | Xem trước tải khi giao việc (`POST /api/projects/{id}/tasks/assign-preview`), không chặn |

**Năng lực một ngày** = giờ làm task mỗi ngày (`project.workload_task_hours_per_day`, mặc định 8) × phần ngày đi làm (nghỉ
nửa ngày còn một nửa, nghỉ cả ngày, lễ: 0) + phút OT đã duyệt của ngày đó (`CapacityExtraSource`, `docs/de-xuat/ot-kpi.md`
mục 1.6). **Ngày nghỉ tuần / lễ có OT cũng có năng lực** bằng đúng số phút OT, nên việc được rải vào ngày đó.
`PersonDays.workingDays` chỉ gồm ngày làm việc của văn phòng (dashboard đếm ngày đi làm từ đây, không từ các ngày có năng
lực); `PersonDays.extraMinutes` giữ riêng phần OT. Người nghỉ dài hạn không được cộng OT.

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
| Tháng: giờ làm thêm = OT đã duyệt trong tháng + phần tải vẫn vượt năng lực (đã gồm OT) của các tuần | | | > `payroll.ot_monthly_hour_cap` (40 giờ, `MONTH_OVERTIME`), khóa dùng chung với lương và phiếu OT |

- Hai mốc ngày và tháng theo Bộ luật Lao động 2019 Điều 107 (OT tối đa 12 giờ/ngày tính cả giờ thường, 40 giờ/tháng).
- Một tuần thuộc tháng chứa thứ Năm của tuần đó (quy ước tuần ISO). Luật tháng xét đủ các tuần của những tháng giao với
  khoảng, kể cả tuần nằm ngoài khoảng. Phần OT đã duyệt thì tính theo ngày của phiếu (`work_date`), giống lương.
- Khóa riêng `project.workload_month_overtime_max_hours` đã bỏ (migration `V20261129_1`).
- Phần quá hạn vẫn tính vào tuần nhưng không xét mốc ngày, để một việc trễ không làm người làm đỏ oan.
- Kết quả: vùng, lý do, các tuần (năng lực, tải, phần quá hạn, %, vùng), tuần nặng nhất, ngày đầu tiên quá trần, phút
  làm thêm theo tháng (OT đã duyệt + phần vượt).

**Xem trước khi giao** (`WorkloadService.preview`, API `POST /api/projects/{id}/tasks/assign-preview` với giá trị đang có
trên form: `{taskId?, employeeId, estimateMinutes?, startDate?, dueDate?, sprintId?}`, quyền `CREATE_TASK`): vùng của một
người nếu nhận việc này; việc đã có trong tải của người đó thì thay phần cũ. **Server không chặn**: giao diện hiện cảnh báo
khi vàng ("cần thỏa thuận"), hỏi xác nhận khi đỏ. Việc chưa có hạn (không trong sprint) trả `scheduled = false`. Bước 4 (gợi
ý người) dùng cùng hàm.

### 7.3. Gợi ý người cho một việc (workload bước 4)

`GET /api/tasks/{id}/assignee-suggestions?scope=&officeId=&outsideLimit=&skills=&from=&to=`, quyền `EDIT_ANY_TASK` (PM, trưởng phòng sở
hữu, giám đốc, Admin). Thay gợi ý giao lại cũ (3.12). **Chỉ gợi ý, không tự giao.** Thiết kế:
`docs/de-xuat/goi-y-nhan-su-theo-task.md` mục 5.

**Ứng viên:**

| Nhóm | Lấy từ | Ghi chú |
|---|---|---|
| Trong dự án (`members`) | PM và thành viên đang làm (`ProjectWorkAccess.workers`), trừ người đang làm việc, người nghỉ dài hạn | Giao được ngay |
| Ngoài dự án (`outside`) | `SkillQueryService.employeesMatching` (có mọi kỹ năng yêu cầu, mức nào cũng được), trừ thành viên, người nghỉ dài hạn; lọc `officeId` nếu có | Chỉ khi `scope = ALL` (mặc định) **và** việc có kỹ năng yêu cầu; không có thì `outsideNeedsSkills = true`. Trả `outsideLimit` người đầu (mặc định 10, tối đa 50) và `outsideTotal`. Phải đề xuất vào dự án (mục 8) trước khi giao |

**Khoảng xét:** việc có hạn hiệu lực (`TaskSchedule`) và còn giờ thì từ max(hôm nay, ngày bắt đầu) tới hạn, và tải đã cộng
việc này (`WorkloadService.previewAll`; người đang làm việc này thì thay phần cũ). Thiếu hạn (`scheduled = false`) hoặc
thiếu giờ (`missingEstimate = true`) thì xét tải hiện tại trong 14 ngày tới, không cộng việc.

**Điều kiện thêm (trợ lý phân bổ AI, mục 7.6):**
- `skills=<skillId>:<mức>,…` (tối đa 10; sai dạng → 400 `VALIDATION_ERROR`) gộp với kỹ năng của việc, trùng thì lấy
  mức cao hơn.
- `from` / `to` thay khoảng xét: không trước hôm nay, tối đa 90 ngày; việc vẫn được cộng vào tải như trên.
- Không truyền thì như cũ.

Trong code là `SuggestionCriteria.with(...)`. Thêm `suggestForWork(projectId, WorkSpec, criteria)`: gợi ý cho **việc chưa
tạo** (kỹ năng, số phút, ngày). Việc ảo được cộng vào tải từng người để xem trước, mang mã ngẫu nhiên nên không thay việc
có sẵn và không lưu gì.

**Lọc, xếp, lý do** (hàm thuần `SuggestionRanker`, test `SuggestionRankerTest`):
- Loại: thiếu hẳn một kỹ năng yêu cầu (đếm ở `excluded.missingSkill`); vùng đỏ (đếm ở `excluded.overloadedTotal`, tối đa
  10 người nhẹ nhất ở `excluded.overloaded` để PM xem vì sao).
- Xếp: vùng (xanh trước vàng) → số kỹ năng dưới mức tối thiểu (ít trước) → số kỹ năng mới tự khai (ít trước) → tổng mức
  kỹ năng yêu cầu (cao trước) → tuần nặng nhất (nhẹ trước) → không nghỉ đúng ngày hạn → tên.
- Lý do (`SuggestionReasonCode`, giao diện dịch, lấy tối đa 3 ý theo thứ tự trả về): `SKILLS_MATCH` hoặc
  `BELOW_MIN_LEVEL`, `SKILL_UNCONFIRMED`, `LEAVE_ON_DUE`, `ENDS_BEFORE_START`, `LEAVE_IN_RANGE` (`amount` = số ngày),
  `UNSCHEDULED_WORK` (`amount` = phút), `NOT_MEMBER`. Tuần nặng nhất đọc ở `load.peakWeek`.
- `ENDS_BEFORE_START`: việc đang làm kết thúc trong [hôm nay, ngày bắt đầu xét), lấy việc kết thúc muộn nhất. Việc cùng dự
  án kèm `taskKey`; **việc ở dự án khác chỉ có ngày**, không nêu tên dự án hay việc (giữ luật xem ở mục 8.6).

### 7.4. Mốc của việc cho KPI (bước K0)

Đặc tả: `docs/de-xuat/ot-kpi.md` mục 2.6, phiếu `docs/agent/tasks/kpi.md`. Migration `V20261127_1` (cột), `V20261127_2`
(dựng mốc từ lịch sử cho việc đã có).

| Khi nào | Mốc (`baseline_estimate_minutes`, `baseline_due_date`, `baseline_set_at`) | Lịch sử |
|---|---|---|
| Lần đầu sang `IN_PROGRESS` (chưa có mốc) | Chụp ước lượng và hạn hiện tại | `BASELINE_SET` |
| Đổi người làm khi đã có mốc | Chụp lại cho người mới (bỏ giao thì giữ) | `BASELINE_SET`, `note = reassigned` |
| PM sửa: `PUT /api/tasks/{id}/baseline` `{estimateMinutes?, dueDate?, reason}` | Trường null giữ nguyên | `BASELINE_CHANGED`, `note` = lý do |
| Sửa ước lượng / hạn thường, đổi trạng thái sau đó | Không đổi | |

- Chỉ PM của dự án vào hôm nay sửa được mốc (`TASK_BASELINE_FORBIDDEN` 403), lý do bắt buộc
  (`TASK_BASELINE_REASON_REQUIRED` 400). Chi tiết việc có `baseline {estimateMinutes, dueDate, setAt, canEdit}`.
- Giá trị mốc trong lịch sử: `"ước lượng|hạn"` (phần trống là không có). Nhập giờ còn lại bằng tay ghi `REMAINING_CHANGED`.
- `TaskQueryService.kpiTasksOf(employeeIds, month)`: việc lá, không phải việc chung, chưa huỷ, có hạn (mốc, không có thì
  hạn hiện tại). Mỗi việc tính đúng một tháng: tháng xong lần đầu (cho người làm lúc xong); tới hết tháng của hạn vẫn
  chưa xong thì tính trễ ở tháng của hạn (cho người đang giữ việc), không tính lại khi xong sau. Mở lại rồi xong lần nữa
  không tính lại. Ngày theo múi giờ văn phòng của dự án.


### 7.5. Gantt dự án (workload bước 5)

`GET /api/projects/{id}/timeline?from=&to=`, quyền `VIEW_TASK_CONTENT` (như tab Danh sách). `ProjectTimelineService`, chỉ xem.

| Luật | Giá trị |
|---|---|
| Khoảng mặc định | 10 tuần từ thứ Hai tuần trước. Dài nhất 26 tuần (`TIMELINE_RANGE_TOO_LONG`); `to < from` → `ALLOCATION_DATES_INVALID` |
| Việc được vẽ | Việc **lá** (không có việc con, giống tính tải), không `CANCELLED`, có hạn hiệu lực (`TaskSchedule`, ngày trống lấy theo sprint), khoảng ngày giao với [from, to]. Thêm việc còn mở đã quá hạn khi hôm nay nằm trong khoảng (để vẽ phần trễ). Việc chỉ có hạn: `start` = null, coi như một ngày |
| Chưa lên lịch | Việc lá còn mở không có hạn hiệu lực: chỉ đếm (`unscheduledCount`) |
| Quá nhiều | Quá 500 việc → `TIMELINE_TOO_MANY_TASKS` (nhờ thu hẹp khoảng) |
| Mỗi việc | mã, tên, trạng thái, người làm, mã việc cha, nhóm công việc + **giai đoạn** (`workPhase`, để tô màu), `start`/`end`, `startFromSprint`/`endFromSprint`, ước lượng, đã log, còn lại, `overdue` |
| Người | Thành viên đang ở dự án (PM, thành viên; không có người quan sát) + người làm của việc trong khoảng (đã rời thì `role` = null). `zone` lấy đúng như tab Thành viên (vùng chung 4 tuần tới, chỉ khi người xem được xem tải người đó); không trả giờ ở dự án khác |
| Sprint | Các sprint giao với khoảng, khi dự án bật sprint |

### 7.6. Trợ lý phân bổ AI (workload bước 6)

AI chỉ **đề xuất đầu vào** và **hiểu câu hỏi**; danh sách người, tải, lý do vẫn do luật ở 7.2–7.3 tính. Gói `ai/`, dùng
lại `ChatGateway` / `EmbeddingGateway` của module `ai` (README `ai` mục 6), không sửa module đó.

**Phần A: đoán nhóm công việc + kỹ năng từ chữ của việc.** `POST /api/projects/{projectId}/ai/task-profile`
`{title, description}`, quyền `CREATE_TASK` hoặc `EDIT_ANY_TASK` (người quan sát, người ngoài dự án: 403).

1. `CatalogIndex`: chỉ mục trong bộ nhớ của kỹ năng đang dùng (`SkillQueryService.activeSkills`) và nhóm công việc
   đang dùng; từ khoá (BM25, bỏ dấu) + vector (embedding, cosine) ghép bằng RRF. Danh mục đổi thì lập lại; embedding
   lỗi thì chỉ từ khoá (`KEYWORD_ONLY`), thử lại sau `index-retry-after-seconds`.
2. Lấy 12 kỹ năng gần nhất và mọi nhóm công việc. Không mục nào đạt cosine `min-text-cosine` (0,62) và không trùng từ
   nào với tên mục ("asdf qwe", "x") → trả rỗng `SEARCH_ONLY`, **không gọi LLM**. Còn lại đánh mã ngắn (`s1`, `c1`) rồi
   gửi LLM cùng tiêu đề + 2.000 ký tự đầu của mô tả. LLM trả `{categoryId, skills: [{id, minLevel}]}`.
3. Server bỏ mã không có trong danh sách đã gửi, bỏ trùng, kẹp mức 1–5, tối đa 6 kỹ năng → `source = AI`.
4. LLM lỗi / JSON hỏng → `source = SEARCH_ONLY`: nhóm gần nhất nếu đủ liên quan, tối đa 4 kỹ năng đủ liên quan (tên có
   đủ trong chữ, hoặc cosine ≥ `min-skill-cosine`), mức để trống. Không báo lỗi.
5. Kết quả `AI` giữ trong bộ nhớ theo (danh mục, tiêu đề, mô tả) 24 giờ, tối đa 200 mục: bấm lại không tốn hạn mức.

Giao diện điền nhóm (kèm giờ mặc định) rồi thay kỹ năng bằng gợi ý; PM sửa được. Server không tự ghi gì vào việc.

**Chung:**

| Luật | Giá trị |
|---|---|
| Bật / tắt | `app.ai.allocation-assistant.enabled` (mặc định `false`) **và** có khoá Gemini (`GEMINI_API_KEY`). Tắt → 503 `FEATURE_DISABLED`. `GET /api/allocation-assistant/status` → `{enabled, mode}` để giao diện ẩn nút |
| Giới hạn | Mặc định 5 lần / người / phút, 15 lần / phút cả hệ thống, chung cho mọi PM và cả phần A lẫn B (`rate-per-user-per-minute`, `rate-per-minute-total`) → 429 kèm `Retry-After`. Trúng bộ nhớ tạm không tính. Bộ đếm riêng, không dính hỏi đáp chính sách. Khoá trả phí: đặt 60 trở lên (xem `application.yaml.example`) |
| Gửi ra ngoài | Chữ của việc, tên / loại / mô tả của danh mục. **Không** gửi tên, kỹ năng, tải của nhân viên |
| Log | Nguồn, chế độ, số kỹ năng, token, thời gian. Không ghi chữ của việc |
| Cấu hình khác | `profile-cache-hours`, `profile-cache-size`, `skill-candidates`, `min-skill-cosine` (0,6), `min-category-cosine` (0,55), `min-skill-match-cosine` (0,7, cụm ngắn của phần B), `min-text-cosine` (0,62, chữ vô nghĩa): chỉnh theo bộ đánh giá và số đo cosine `docs/ai-eval/allocation-assistant.md` mục 2.5. Đổi mô hình embedding thì đo lại |

**Phần B: trợ lý hỏi bằng câu.** `POST /api/projects/{projectId}/ai/assistant` `{question, taskId?, history?}`.
- **Quyền:** `EDIT_ANY_TASK`, chỉ người điều phối dự án (PM, trưởng phòng sở hữu, giám đốc, Admin).
- **Câu hỏi:** 1–300 ký tự.
- **Ngữ cảnh:** `taskId` là việc đang mở (ngữ cảnh "việc này"). `history` là các lượt trước; chỉ `understood` của tối đa
  2 lượt cuối được gửi lại LLM, câu hỏi cũ thì không.

1. `AssistantIntentParser` dựng prompt gồm câu hỏi, hôm nay, thứ Hai tuần này, tên văn phòng đang dùng, mã việc đang mở
   và điều kiện các lượt trước. LLM **chỉ dịch** câu thành JSON
   `{intent, taskKey, workDescription, hours, skills[{name, minLevel}], headcount, scope, office, from, to}`.
2. Server kiểm JSON:
   - kiểu câu lạ → `UNSUPPORTED`;
   - mức kẹp 1–5, số người 1–10, số giờ 1–400;
   - ngày sai dạng thì bỏ (`DATE_IGNORED`); `to < from` thì đảo;
   - mã việc phải thuộc dự án (`TASK_NOT_FOUND`). Mã thiếu gạch nối theo mã dự án ("HRM16") được sửa thành "HRM-16";
     mã sai dạng khác → `TASK_NOT_FOUND`, **không** thay bằng việc đang mở;
   - kỹ năng đổi sang danh mục bằng `CatalogIndex.matchSkill`: khớp nguyên văn ("reactjs" = React), rồi mọi từ của cụm
     có trong tên ("Spring" = Spring Boot), rồi theo nghĩa với cosine ≥ `min-skill-match-cosine`; không khớp →
     `unmatchedSkills` + `SKILL_NOT_IN_CATALOG` (không đổi sang kỹ năng na ná: "COBOL" không thành Linux);
   - văn phòng: LLM trả tên như câu viết, server khớp tên không dấu (`OFFICE_NOT_FOUND`, bỏ điều kiện văn phòng).
3. Gọi lõi theo kiểu câu:

| Kiểu câu | Gọi | Trả |
|---|---|---|
| `FIND_PEOPLE`, có việc (mã hoặc việc đang mở) | `AssigneeSuggestionService.suggest` với kỹ năng, khoảng ngày, văn phòng, phạm vi đã hiểu | `kind = PEOPLE`, `people` như mục 7.3 |
| `FIND_PEOPLE`, chưa có việc | `suggestForWork`. Giờ mặc định 8; ngày mặc định 14 ngày từ hôm nay; khoảng nằm hẳn trong quá khứ thì dùng mặc định (`RANGE_CLAMPED`). Chỉ có mô tả (không nêu kỹ năng nào) thì chạy đúng quy trình phần A trên mô tả (`TaskProfileService.suggest`: **thêm một lượt LLM**, dùng chung bộ nhớ tạm, không tính thêm vào giới hạn của người hỏi); LLM không chọn kỹ năng nào mà có nhóm thì lấy kỹ năng mặc định của nhóm (như form việc); lấy tối đa 3 kỹ năng, **bỏ mức** (`SKILLS_FROM_DESCRIPTION`). Không có việc, kỹ năng hay mô tả → `CLARIFY` | `PEOPLE` (`understood.virtualWork = true`) |
| `TEAM_AVAILABILITY` | `AllocationTeamService.forProject`: người đang làm trong dự án, quyền `VIEW_ALLOCATION` (cùng luật tab Thành viên). Mặc định 4 tuần từ thứ Hai tuần này, tối đa 26 tuần | `TEAM`, `team` như `/api/allocations/team` |
| `PROJECT_RISK` | `ProjectTimelineService.timeline` + `RiskRules`. Mặc định 4 tuần từ hôm nay | `RISKS`: việc còn mở có `OVERDUE`, `ASSIGNEE_RED` / `ASSIGNEE_YELLOW` (vùng chung 4 tuần của người làm, **ước chừng**, chưa theo tuần của việc), `UNASSIGNED_STARTING` (chưa có người, bắt đầu trong 7 ngày). Nặng trước, tối đa 20 |
| `UNSUPPORTED` | Không gọi gì | `UNSUPPORTED` (câu về một người cụ thể, lương, dữ liệu cá nhân, ngoài phân bổ) |

Mọi câu trả lời có `understood` (giao diện hiện thành chip "Trợ lý đã hiểu") và `notes` (mã ghi chú).

Lỗi và giới hạn:
- LLM lỗi hoặc JSON hỏng → 503 `AI_SERVICE_UNAVAILABLE`. Phần B không có kết quả dự phòng; giao diện chỉ sang nút "Gợi ý
  người".
- Giới hạn tần suất dùng chung với phần A.
- **Gửi ra ngoài:** câu hỏi, ngày, tên văn phòng, điều kiện đã hiểu (tên kỹ năng, mã việc). Không gửi tên, tải hay lịch
  của nhân viên. Log chỉ ghi kiểu câu, token, thời gian.

### 7.7. File đính kèm của task (T2)

Bảng `work_item_attachments` nối task với `stored_files` (module `file`, loại `TASK_ATTACHMENT`), chép sẵn tên, loại,
dung lượng để hiện danh sách. Code: `TaskAttachmentService`, `TaskAttachmentController`.

| Ai | Xem / tải | Thêm / xóa |
|---|---|---|
| Người tạo task (người giao việc), còn trong dự án | Có | Có |
| PM / người có `EDIT_ANY_TASK` | Có | Có |
| Người được giao, thành viên khác, người quan sát | Có | Không (403) |
| Không xem được task | 404 như API task khác | 404 |

- Dự án đã đóng: chỉ xem (409 `PROJECT_CLOSED`). Tối đa **10 file / task**, **10 MB / file** (giới hạn kiểm ở bước xin URL).
- Chỉ gắn file `ACTIVE` đúng loại do chính người gọi tải lên (`TASK_ATTACHMENT_INVALID`); mỗi file gắn một lần.
- Xóa liên kết thì file bị `discard` (xóa trên kho, `DELETED`). Lịch sử ghi `ATTACHMENT_ADDED` / `ATTACHMENT_REMOVED`
  với tên file.
- Link xem ký 10 phút sau khi đã kiểm người xem, kèm tên file gốc; kho lỗi thì danh sách vẫn mở, `url = null`.

| Method | Đường dẫn | Kết quả |
|---|---|---|
| GET | `/api/tasks/{id}/attachments` | `{canManage, maxFiles, maxSizeBytes, items[]}` |
| POST | `/api/tasks/{id}/attachments` `{fileId}` | 201 file vừa gắn |
| DELETE | `/api/tasks/{id}/attachments/{attachmentId}` | 200 |

Test: `TaskAttachmentIntegrationTest` (kịch bản A-1..A-12 ở `tools/cards/T2-task-attachments.md`).

---

### 7.8. Realtime của bảng việc

- Kênh `/topic/projects/{projectId}/board`, nội dung `{"projectId": "<uuid>"}`. Chỉ là tín hiệu "có thay đổi": FE nhận thì tải lại bảng qua REST.
- `TaskEventRecorder.record` (mọi thay đổi việc đều qua đây) phát `TaskBoardChangedEvent`; `ProjectBoardPushListener` gom theo
  dự án trong một transaction và gửi **một lần sau commit** (rollback thì không gửi; lỗi gửi chỉ ghi log).
- `ProjectBoardSubscriptionGuard` chỉ cho subscribe người có `VIEW_TASK_CONTENT` (đúng quyền của `GET /api/projects/{id}/board`);
  UUID sai định dạng thì từ chối. Guard cài qua `StompSubscriptionGuard` của module notification.
- Giới hạn như kênh thông báo: broker trong bộ nhớ, một instance. Quyền chỉ kiểm lúc subscribe.
- FE (`use-project-live-updates.ts`): gộp tín hiệu trong 300 ms rồi chỉ tải lại query công việc của dự án đó; bỏ qua query đã mới
  hơn tín hiệu (người vừa kéo thẻ đã tự tải lại). Polling chỉ còn dự phòng: 60 giây khi đang nối, 15/30 giây khi mất kết nối.
- Đo trên staging 03/12/2026 (board 136 thẻ): người khác thấy thẻ đổi cột sau khoảng 2,4 giây; một tab để yên còn khoảng
  2 request mỗi phút thay vì khoảng 32 (polling 3 giây/5 giây cũ). Mỗi `GET /board` khoảng 50 KB, khoảng 20 truy vấn DB.

```mermaid
sequenceDiagram
    actor Lan as Lan (PM)
    actor An
    participant FE as FE (trình duyệt của An)
    participant P as project (REST)
    participant B as WebSocket broker
    FE->>B: SUBSCRIBE /topic/projects/{id}/board
    B->>P: An có VIEW_TASK_CONTENT?
    P-->>B: có, cho subscribe
    Lan->>P: POST /api/tasks/{id}/transitions (kèm version)
    P->>P: lưu việc + TaskEventRecorder
    P-->>Lan: 200
    P->>B: sau commit: {"projectId"}
    B-->>FE: tín hiệu
    FE->>P: GET /board, /overview (một lần, gộp 300 ms)
    P-->>FE: dữ liệu mới
    Note over FE: mất kết nối: tự tải lại 15/30 giây; nối lại: tải lại một lần
```

---

## 8. Phân bổ có duyệt (3.4)

Đặc tả: `docs/06` C5. Luật gốc: `docs/de-xuat/to-chuc-va-luat-duyet.md` mục 4. Migration: `V20261108_2`, bỏ %:
`V20261125_1`. Test: `AllocationIntegrationTest` (luồng, quyền).

> **Từ workload bước 3 (25/11/2026) không còn "% phân bổ" nhập tay và trần 100%.** Đề xuất phân bổ chỉ còn nghĩa là "vào
> dự án từ … tới …" (quyền làm việc trong dự án: được giao task, log giờ). Tải của một người tính từ giờ task rải theo ngày
> (mục 7.2) và xếp ba vùng xanh / vàng / đỏ. Cột `project_members.allocation_percent`, `allocation_requests.percent` giữ
> lại cho dữ liệu cũ, dòng mới để null, không ai đọc. Request vẫn nhận `percent`, `pmAllocationPercent`,
> `allocationPercent` để client cũ không lỗi, nhưng bỏ qua.

```
PM hoặc trưởng phòng đề xuất "An vào dự án từ … tới …"  (kèm tải của An lúc gửi trong phần tóm tắt của đơn)
  →  trưởng phòng của nhân viên + PM cùng duyệt (một bước, cần đủ; bên tạo coi như đã đồng ý)
  →  duyệt xong: ghi vào project_members (không có %)
```

### 8.1. Một đề xuất nghĩa là gì

**"Từ ngày A đến ngày B, An tham gia dự án."** Duyệt xong, An là thành viên của dự án trong khoảng đó; ngoài khoảng giữ
nguyên. Cùng một cách cho thêm người và gia hạn.

| Trước | Đề xuất | Sau khi duyệt |
|---|---|---|
| An chưa ở dự án | từ 01/12, không ngày kết thúc | Thành viên từ 01/12 |
| An thành viên tới 31/12 | 01/01 đến 31/03 | Thành viên tới 31/12 · 01/01–31/03 (gia hạn) |
| Dũng là người quan sát | từ 05/12 | Quan sát tới 04/12, thành viên từ 05/12 |

- **Tải hiện ở đâu thay cho %:** phần tóm tắt của đơn duyệt ghi tải của người được đề xuất trong khoảng ngày, chụp lúc gửi
  ("tuần nặng nhất 23/11: 32/40 giờ (xanh) · các tuần: 32 · 28 · 20"); số mới nhất ở lịch `/allocations`.
- **Kết thúc sớm không cần duyệt**, vì chỉ trả lại thời gian: PM, trưởng phòng chủ quản, giám đốc, Admin làm trực tiếp. Có
  ngày cuối thì giữ tới ngày đó; không có thì rời ngay (hôm nay mất quyền, việc đang mở về "chưa giao"). Đề xuất đang chờ của
  người đó ở dự án cho sau ngày cuối bị rút. Ghi audit `ALLOCATION_ENDED`, phát `AllocationChangedEvent` với `ended = true`.
- Danh sách người tham gia hiện mọi giai đoạn chưa kết thúc, nên một người có thể có nhiều dòng.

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

### 8.3. Không còn trần 100%: ba vùng khi giao task

Trước bước 3, tổng % của một người bị chặn ở 100% khi tạo, duyệt đề xuất và gán PM (`ALLOCATION_OVER_LIMIT`). Nay **vào dự
án không bị chặn theo tải**; tải được xét khi **giao task** (mục 7.2):

| Vùng | Khi giao task |
|---|---|
| 🟢 Xanh | Không hiện gì |
| 🟡 Vàng (tuần 100–125%) | Cảnh báo "cần thỏa thuận" (làm nhanh hơn hoặc OT) |
| 🔴 Đỏ (tuần > 125%, ngày > 12 giờ, tháng vượt > 40 giờ, hoặc không còn năng lực) | Cảnh báo, PM bấm xác nhận mới lưu |

Server không chặn: quyết định cuối là của PM. Gợi ý người (bước 4) không đưa người đỏ lên.

- **Đồng thời:** vẫn khóa theo người (`AllocationLock`, `pg_advisory_xact_lock`) khi tạo và duyệt đề xuất, để không lọt hai
  đề xuất chờ chồng ngày. Thứ tự khóa: **đơn duyệt → dòng dự án → người**. Lúc duyệt, bộ máy duyệt khóa đơn trước rồi handler
  mới khóa dự án; nên đổi PM, đóng dự án, kết thúc sớm cũng rút đơn đang chờ **trước** khi khóa dự án, để hai thao tác cùng
  lúc không chờ nhau vòng tròn.
- **Đơn % gửi trước bước 3** vẫn duyệt được, phần % bỏ qua.
- Khóa chính sách `project.allocation_max_percent` không còn được đọc (mô tả đã ghi "không còn dùng"); ngưỡng mới là các
  khóa `project.workload_*` (mục 7.2). `ErrorCode.ALLOCATION_OVER_LIMIT` giữ lại cho client cũ, không còn phát sinh.

### 8.4. Kiểm tra khác

| Luật | Mã lỗi |
|---|---|
| Từ ngày ≥ hôm nay, ≥ ngày bắt đầu dự án, ≥ ngày vào làm. Dự án có ngày kết thúc thì phải có đến ngày, không quá ngày đó | `ALLOCATION_DATES_INVALID` |
| Người được phân bổ không nghỉ việc, không nghỉ dài hạn | `PROJECT_EMPLOYEE_NOT_ACTIVE` |
| Người đó không là PM của dự án trong khoảng đó | `ALLOCATION_EMPLOYEE_IS_PM` |
| Mỗi người không có hai đề xuất đang chờ chồng ngày trong một dự án | `ALLOCATION_REQUEST_PENDING` |
| Không đề xuất người đã là thành viên trong **cả** khoảng xin (duyệt xong cũng không đổi gì, vì không còn %); trùng một phần là gia hạn, vẫn nhận; người quan sát vào làm vẫn nhận | `ALLOCATION_ALREADY_MEMBER` (409) |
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
| POST | `/api/projects/{id}/allocation-requests` | `MANAGE_MEMBERS`, hoặc trưởng phòng của người được đề xuất | `{employeeIds, fromDate, toDate, note}`, 201 (`percent` nếu có thì bỏ qua). Bên tạo giữ mọi ghế thì trả `APPROVED` ngay. 409 `ALLOCATION_ALREADY_MEMBER` khi một người trong lô đã là thành viên cả khoảng |
| GET | `/api/projects/{id}/allocation-requests?status=` | `VIEW_ALLOCATION` | Mới nhất trước, có `approvalRequestId` để mở đơn |
| GET | `/api/projects/{id}/allocation-availability?employeeId=&from=&to=` | Như người tạo | `load`: tải tính từ task trong khoảng (vùng, tuần nặng nhất, từng tuần); không có `to` thì 4 tuần |
| GET | `/api/projects/{id}/member-candidates?sourceTeamId=&sourceProjectId=&from=&to=` | `MANAGE_MEMBERS` | Có `from` thì kèm `load` (vùng, tuần nặng nhất, không kèm từng tuần) của từng người |
| POST | `/api/projects/{id}/members/{employeeId}/end` | `MANAGE_MEMBERS` | `{lastDay}` hoặc không có body (rời ngay) |
| GET | `/api/allocations?employeeId=&from=&to=` | Chính người đó, cấp trên trên sơ đồ, giám đốc, `allocation:read` theo phạm vi dữ liệu (HR văn phòng: văn phòng mình), `project:manage` | Lịch tham gia dự án trên mọi dự án (đã duyệt + đang chờ, không có %) và `load` theo tuần tính từ task. Mặc định 180 ngày tới. Dòng đang chờ có `requestId` và `approvalRequestId` (mở đơn). **Workload bước 5:** `projects[]` (việc đang mở có trong tải, theo dự án, kèm PM; dự án người xem không có `VIEW_TASK_CONTENT` chỉ có `hiddenTaskCount`, `hiddenMinutes`, `hiddenStart`, `hiddenEnd`, không có tên việc), `days[]` (năng lực, tải, OT, nghỉ từng ngày; chỉ khi khoảng ≤ 31 ngày), `load.weeks[].overtimeMinutes` |
| GET | `/api/allocations/people?keyword=` | `project:read` | Ô chọn người của trang `/allocations`: người mình mở được lịch, không gồm chính mình, chỉ cột danh bạ. `reach`: `SELF` (không ai), `SCOPED` (cấp dưới, văn phòng của HR văn phòng; tối đa 50, `keyword` để lọc), `ALL` (tìm cả công ty, `keyword` ≥ 2 ký tự, tối đa 10) |
| — | `AllocationTeamService.forProject(projectId, from, to)` (không có API riêng, trợ lý AI dùng) | `VIEW_ALLOCATION` của dự án | Cùng dạng `/api/allocations/team` cho người đang làm trong một dự án (PM, thành viên; không có người quan sát), mục 7.6 |
| GET | `/api/allocations/team?officeId=&departmentId=&teamId=&keyword=&from=&to=` | Như ô chọn người, trừ `reach` = `SELF` (403 `FORBIDDEN`) | Lịch tải cả nhóm (workload bước 5, `AllocationTeamService`): người mình xem được lịch, khớp bộ lọc, còn làm việc. Mỗi người: `teamId`, `teamName` (frontend gom các team có trong kết quả thành ô lọc team cho người xem có phạm vi giới hạn), vùng, tuần nặng nhất, từng tuần (`capacityMinutes`, `loadMinutes`, `percent`, `zone`, `overtimeMinutes`, `fullLeave`). Nặng nhất trước, tối đa 100 dòng, `total` + `counts` theo vùng. Khoảng như Gantt (mặc định 10 tuần, tối đa 26). Quá 300 người sau lọc → `ALLOCATION_TEAM_TOO_MANY` |

Đã bỏ (thay bằng đề xuất): `POST /api/projects/{id}/members`, `PUT` và `DELETE /api/projects/{id}/members/{employeeId}`.

Ai xem được tải của một người trong khoảng định đề xuất: người được tạo đề xuất cho người đó (để chọn người). Danh sách
thành viên dự án (`GET /api/projects/{id}/members`) hiện `projectMinutesPerWeek` (giờ ở dự án này, trung bình 4 tuần tới) và
`zone` (vùng chung 4 tuần tới) cho người được xem như trước đây được xem %: PM, trưởng phòng chủ quản, giám đốc, HR theo phạm
vi, chính người đó, cấp trên. Chi tiết từng dự án của người đó chỉ có ở lịch phân bổ, cho chính họ, cấp trên và HR.

Luật "ai mở được lịch của ai" nằm một chỗ, `AllocationViewerScope`, dùng chung cho lịch và ô chọn người. Trưởng team
(kể cả role Employee) xem được team mình vì họ duyệt nghỉ phép, chuyển team của thành viên và theo dõi đơn phân bổ của họ.

### 8.7. Năng lực sprint trừ tải ở dự án khác

Năng lực sprint (`/api/sprints/{id}/capacity`) = năng lực cả sprint của người đó **trừ giờ task ở các dự án khác** rải vào
khoảng sprint (không âm). Ví dụ An làm được 80 giờ trong sprint, đang có 30 giờ việc ở CRM thì còn 50 giờ cho dự án này. Lưới
năng lực theo tuần (`/capacity`) tính theo người: năng lực so với tải trên mọi dự án, kèm `zone` từng tuần; cờ
`OVERLOADED` (tuần không xanh), `ON_LEAVE`, `IDLE` (tải dưới 20%), `NOT_PLANNED` (tuần sau hạn xa nhất của các việc đã lên
lịch: chưa được xếp việc, không kết luận là rảnh); `unscheduledMinutes` là giờ việc chưa lên lịch.

### 8.8. Chưa làm

- Gán PM vẫn trực tiếp: chưa có bước trưởng phòng của PM đồng ý (PM khác phòng) hay giám đốc duyệt (trưởng phòng tự làm PM).
- ~~Trang `/allocations`~~ đã làm (frontend, 12/11). Trưởng phòng đưa người vào dự án khác hiện chỉ có API.
- ~~% phân bổ trong trang dự án chưa theo phạm vi dữ liệu~~ đã làm cùng 3.6 (mục 3).
- ~~Thông báo (1.7)~~ đã nối (`modules/notification/README.md`): kết thúc phân bổ, đổi PM; phân bổ bắt đầu / đổi mức
  báo qua `APPROVAL_COMPLETED` cho người theo dõi.
- ~~`AllocationQueryService` tính dòng PM khác trần~~ đã căn theo 8.3 cùng 3.6 (`AllocationLimit.countedEnd` dùng chung).
