# Module `project` — Dự án, thành viên, việc

Module này trả lời hai câu: **công ty có dự án nào, ai chịu trách nhiệm** và **ai đang tham gia dự án nào, với vai trò gì**.
Chủ sở hữu: Quang (việc 3.1 + 3.2).

> **Trạng thái (06/11/2026): bản thật**, frontend ở `/projects`. Luật lấy từ đề xuất
> `docs/de-xuat/du-an-task-worklog-gop-y.md` trên nhánh `feature/project-tasks-worklog` (**đang chờ
> Trường review**, kết quả review có thể đổi bảng quyền ở mục 3). Đặc tả gốc: `docs/06` C4.
>
> Chưa làm: đề xuất phân bổ có duyệt (3.4), `worklogApproversOf`. Phần việc, sprint, năng lực ở [mục 7](#7-việc-sprint-năng-lực).

```
Trưởng phòng tạo dự án, chỉ định PM  →  PM sửa thông tin, thêm người quan sát  →  Phân bổ được duyệt (3.4): có thành viên
                                                                                  →  Trưởng phòng đóng dự án
```

---

## 1. Cấu trúc thư mục

```
project/
├── constant/ProjectConstants   mẫu mã dự án, luật % phân bổ
├── controller/ProjectController
├── dto/                        ProjectSummary, AllocationView: DTO của service public
├── dto/request, dto/response
├── entity/                     Project, ProjectMember
├── enums/                      ProjectType, ProjectStatus, ProjectRole, ProjectAction
├── event/                      ProjectDetailsChangedEvent, ProjectManagerChangedEvent: dành cho thông báo 1.7
├── repository/
└── service/
    ├── ProjectQueryService, AllocationQueryService, ProjectAccessService   service public (mục 4)
    ├── ProjectPermissionTable  bảng quyền, chỗ duy nhất (mục 3)
    ├── ProjectReadService      đọc cho API
    ├── ProjectService          tạo, sửa, đổi PM, đóng
    ├── ProjectMemberService    danh sách người tham gia, người quan sát
    └── ProjectResponses        dựng response theo lô
```

Migration: `V20261106_2__create_project_tables.sql`.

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

| Hành động | PM | Thành viên | Quan sát | Trưởng phòng chủ quản, giám đốc | HR | Admin (`project:manage`) |
|---|---|---|---|---|---|---|
| Xem thông tin chung, tên và vai trò người tham gia | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| Xem % phân bổ của mọi người | ✓ | – | – | ✓ | ✓ | ✓ |
| Xem mô tả dự án và task | ✓ | ✓ | ✓ | ✓ | – | ✓ |
| Sửa tên, mô tả, thời gian | ✓ | – | – | ✓ | – | ✓ |
| Thêm, bớt người quan sát | ✓ | – | – | ✓ | – | ✓ |
| Đổi PM, phòng và văn phòng chủ quản, loại, tính phí | – | – | – | ✓ | – | ✓ |
| Đóng dự án | – | – | – | ✓ | – | ✓ |

Mọi nhân viên xem được thông tin chung và người tham gia (giống danh bạ tổ chức), gồm cả cờ tính phí. Mô tả dự án là chữ tự
do, có thể chứa thông tin khách hàng, nên API trả `null` cho người không được xem. Ngoài bảng: một người luôn xem được % của
chính mình, và **trưởng phòng của một người** xem được % của người đó dù khác phòng chủ quản, vì đó là người duyệt phân bổ.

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
- **Đóng dự án:** chỉ đọc từ đó, mọi người rời trong hôm nay, không mở lại được. Điều kiện "không còn task đang làm, không còn
  tuần chờ duyệt" thêm khi có task và worklog.
- **Đồng thời:** mọi thao tác ghi khóa dòng dự án. API sửa nhận `version`, lệch thì `STALE_VERSION` (409).

Chưa xử lý, chờ 3.4: giới hạn 100%, PM khác phòng cần trưởng phòng của PM đồng ý, trưởng phòng tự làm PM cần giám đốc duyệt,
PM vắng dài. Ngừng dùng phòng ban còn dự án đang chạy chưa bị chặn.

---

## 4. Service public

```java
// ProjectQueryService
Optional<ProjectSummary> find(UUID projectId);
Optional<UUID> projectManagerOn(UUID projectId, LocalDate day);
Set<UUID> activeProjectManagersOf(UUID employeeId, LocalDate from, LocalDate to); // người theo dõi đơn nghỉ

// ProjectAccessService
Optional<ProjectRole> roleOf(UUID projectId, UUID employeeId, LocalDate day);
boolean can(UUID projectId, ProjectAction action);      // người đang đăng nhập
void require(UUID projectId, ProjectAction action);     // PROJECT_NOT_FOUND, PROJECT_ACTION_FORBIDDEN

// AllocationQueryService: PM + thành viên của dự án còn chạy, người quan sát không tính
List<AllocationView> allocationsOf(UUID employeeId, LocalDate from, LocalDate to);
int allocatedPercentOn(UUID employeeId, LocalDate day);
```

Id là `employees.id`. Module `leave` sẽ gọi `activeProjectManagersOf`, trong khi màn năng lực của `project` đọc `leave`: khi
làm phần đó, `leave` khai báo SPI để hỏi PM, `project` implement, cùng cách `leave/spi/EmployeeScheduleProvider`.

---

## 5. API

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/api/projects?q=&status=&type=&departmentId=&officeId=&mine=&page=&size=&sort=` | `project:read` | Mặc định sắp theo mã |
| GET | `/api/projects/create-scope` | `project:read` | `{allDepartments, departmentIds}` |
| GET | `/api/projects/{id}`, `/api/projects/by-code/{code}` | `project:read` | Có `myRole`, `can`, `version` |
| POST | `/api/projects` | Trưởng phòng phòng mình, giám đốc, Admin `project:manage` | Tạo kèm PM |
| PUT | `/api/projects/{id}` | `EDIT_DETAILS` | Tên, mô tả, thời gian, `version` |
| PUT | `/api/projects/{id}/settings` | `MANAGE_SETTINGS` | Loại, tính phí, phòng, văn phòng, `version` |
| PUT | `/api/projects/{id}/pm` | `MANAGE_SETTINGS` | Đổi PM hoặc đổi % của PM |
| POST | `/api/projects/{id}/close` | `CLOSE` | |
| GET | `/api/projects/{id}/members?date=` | `project:read` | Không có `date`: người chưa rời dự án |
| POST | `/api/projects/{id}/observers` | `MANAGE_OBSERVERS` | `{employeeId}` |
| DELETE | `/api/projects/{id}/observers/{employeeId}` | `MANAGE_OBSERVERS` | 204 |

Khác `du-an-task-worklog-giao-dien-api.md`: dùng `PUT` tách theo người có quyền thay cho một `PATCH /api/projects/{id}`, để
mỗi API ứng với một ô trong bảng quyền và theo đúng kiểu API của module `organization`.

---

## 6. Dữ liệu mẫu

`scripts/dev/demo-projects.sql` (chạy sau `demo-org-chart.sql`): 10 dự án đủ các trạng thái, đầu file ghi xem bằng tài khoản nào và
lệnh xóa. Dòng `MEMBER` ghi thẳng bằng SQL vì 3.4 chưa có. Dự án có ngày kết thúc thì `MEMBER` phải có `to_date` trong khoảng đó.

---

## 7. Việc, sprint, năng lực

Đặc tả đầy đủ: `docs/de-xuat/dieu-phoi-cong-viec.md`. Migration: `V20261107_1__create_work_item_tables.sql`. Bảng `work_items` ứng
với entity `Task` và API `/api/tasks`.

| Lớp | Việc |
|---|---|
| `ProjectWorkAccess` | Luật theo từng việc, chặn ghi khi dự án đã đóng; bảng quyền vẫn ở `ProjectPermissionTable` |
| `ProjectStaffingService` | Thêm, bớt thành viên từ team tổ chức hoặc dự án cũ. **Tạm, thay bằng 3.4** |
| `TaskService`, `TaskActivityService`, `TaskEventRecorder` | Việc, chuyển trạng thái, bình luận, liên kết, lịch sử |
| `SprintService` | Sprint, backlog, công tắc `sprint_enabled` |
| `CapacityCalculator`, `CapacityService` | Công thức thuần, có unit test, và phần đọc lịch, đơn nghỉ |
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
