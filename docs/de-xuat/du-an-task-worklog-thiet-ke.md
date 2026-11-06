# Phân tích thiết kế: dự án, task, worklog trong hệ thống hiện tại

> **Bản thống nhất từ 07/11/2026 là [`dieu-phoi-cong-viec.md`](dieu-phoi-cong-viec.md).** File này giữ lại phần nghiên cứu và phần sau demo.

> Viết cho: Trường và Quang. Đọc sau [`du-an-task-worklog.md`](du-an-task-worklog.md) (phần nghiên cứu Jira, NCC).
> Trạng thái: **phân tích, chưa code** (03/11/2026). Căn cứ vào code `main` tại `040bdb9`.
> File này trả lời ba câu: **màn hình** nên thế nào, **phân quyền** gắn vào mô hình hiện có ra sao, và hệ thống
> hiện tại **phải đổi gì**. Các quyết định cần chốt gom ở [mục 8](#8-quyết-định-cần-chốt).

## 0. Ba nhận định dẫn tới thiết kế

1. **Dữ liệu dự án có trục quyền thứ ba.** Hệ thống đang có hai trục:
   - **Quyền chung** theo role (`permissions`, `@PreAuthorize("hasAuthority('...')")`).
   - **Phạm vi dữ liệu** theo người sở hữu bản ghi (`DataScopeService`: SELF / TEAM / OFFICE / ALL, tính theo sơ đồ
     tổ chức).

   Dự án cắt ngang sơ đồ tổ chức: An (team A, phòng PTPM) làm cho dự án do Lan (phòng khác) làm PM. Lan không phải
   cấp trên của An nhưng phải xem và duyệt giờ của An **trên dự án của Lan**, và chỉ dự án đó. `DataScopeService`
   không diễn tả được điều này. Jira giải bằng *permission scheme + project role*. Ta cần một bản cố định của ý tưởng
   đó (mục 3).
2. **Worklog vừa là dữ liệu dự án vừa là dữ liệu nhân sự.** Cùng một dòng "An, 05/11, 3 giờ, task HRM-12":
   - PM cần nội dung (việc gì, bao lâu) để quản lý tiến độ.
   - Quản lý trực tiếp và HR cần **số giờ** (đối chiếu chấm công, OT, lương, mức sử dụng), không cần nội dung việc của
     dự án khách hàng.

   Vì vậy quyền **xem nội dung việc** và quyền **xem số giờ** phải tách.
3. **Worklog OT là tiền.** `payroll.md` mục 5: chỉ tính OT **có đơn đã duyệt**, hệ số theo loại ngày, trần 40 giờ /
   tháng, 200 giờ / năm (BLLĐ 2019 Điều 107). Worklog OT phải tôn trọng các luật này, không thể chỉ là ô "giờ" như
   Jira (mục 5.2).

## 1. Giao diện

### 1.1. Jira và Tempo có những kiểu màn hình nào, ta lấy gì

| Màn của Jira / Tempo | Bản chất | Lấy cho hệ thống? |
|---|---|---|
| **Your work** (việc của tôi trên mọi dự án) | Danh sách cá nhân: việc được giao, gần hạn, vừa xem | **Lấy**: "Việc của tôi", điểm vào hằng ngày của nhân viên |
| **List** (bảng như spreadsheet) | Lọc, sắp xếp, sửa nhanh từng ô | **Lấy làm màn chính** của dự án: quen với người dùng HRM, dễ làm, dễ test |
| **Board** (Kanban theo trạng thái) | Kéo thẻ qua cột | **Lấy bản tối giản**: 4 cột cố định, chỉ để nhìn và kéo trạng thái |
| **Backlog + Sprint** | Lên kế hoạch theo vòng lặp | **Không** (để mức C) |
| **Timeline** (Gantt 1 dự án) | Thanh theo ngày bắt đầu / hạn, phụ thuộc | **Chỉ xem**, không kéo thả (mức C) |
| **Calendar** | Việc theo hạn trên lịch tháng | **Không riêng**: hạn của việc hiện trong lịch tháng của nhân viên đã có (`/timesheets`) |
| **Issue view** (panel chi tiết bên phải) | Mọi thứ của một việc: mô tả, trạng thái, người làm, ước lượng, bình luận, worklog | **Lấy**: panel bên phải, mở từ List / Board / Việc của tôi |
| **Summary** | Tổng quan dự án | **Lấy**: tab "Tổng quan" có số liệu nhân sự mà Jira không có |
| **Tempo – My timesheet** (lưới tuần: hàng = việc, cột = ngày) | Log giờ nhanh cả tuần, nộp theo kỳ | **Lấy, và làm tốt hơn**: thêm hàng "giờ có mặt" từ chấm công và ngày nghỉ |
| **Tempo – Approvals** (người × kỳ, trạng thái) | Duyệt hàng loạt theo kỳ | **Lấy** cho PM |
| **Plans – Capacity** | Năng lực đội theo sprint, story point | **Thay bằng** lưới năng lực từng người theo tuần, tính bằng giờ |

Nguyên tắc: **danh sách trước, board sau**. Người dùng chính của hệ thống là nhân viên, PM, HR (log giờ, duyệt,
xem tải), không phải đội phần mềm quản lý vòng lặp. Board chỉ là một cách xem khác của cùng dữ liệu.

### 1.2. Bản đồ màn hình

| Màn | Đường dẫn | Ai | Nhóm menu (chủ sở hữu) |
|---|---|---|---|
| Danh sách dự án | `/projects` | Mọi người (thấy dự án mình được xem) | Tổ chức (Quang) — mục đã có |
| Chi tiết dự án: tab Tổng quan · Việc (List) · Board · Thành viên & phân bổ · Giờ · Cài đặt | `/projects/{code}` | Theo vai trò trong dự án | Quang |
| Panel chi tiết việc | `/projects/{code}?task=HRM-12` | Thành viên, PM | Quang |
| Việc của tôi | `/my-work` | Mọi nhân viên | Quang (mục mới) |
| Worklog tuần của tôi | `/worklogs` | Mọi nhân viên | Công & Lương (Trường) — mục mới |
| Duyệt worklog | `/worklogs/approvals` | PM (và người duyệt thay) | Trường |
| Năng lực & tải | `/allocations` (tab mới) | Quản lý, PM, HR | Quang — mục đã có |
| Báo cáo giờ (người × dự án × kỳ) | `/reports/hours` hoặc trong dashboard | Quản lý, HR | Quang (3.6) |

Trang `/approvals` (Cường) vẫn là hộp việc chung. Duyệt worklog **không** đưa vào đó (mỗi tuần một PM có thể phải
duyệt hàng chục người: cần màn dạng lưới, xem mục 4.3). Riêng yêu cầu **mở khóa** worklog thì đi qua hộp việc chung.

### 1.3. Ba màn quan trọng (phác thảo)

**(a) Worklog tuần của tôi** — điểm khác biệt chính so với Jira và Tempo:

```
 Tuần 03/11 – 09/11/2026                    [< Tuần trước]  [Tuần sau >]      Trạng thái: Nháp
 ┌────────────────────────────┬──────┬──────┬──────┬──────┬──────┬─────┬─────┬───────┐
 │ Dự án · Việc               │ T2 3 │ T3 4 │ T4 5 │ T5 6 │ T6 7 │ T7 8│ CN 9│ Tổng  │
 ├────────────────────────────┼──────┼──────┼──────┼──────┼──────┼─────┼─────┼───────┤
 │ HRM · HRM-12 Sửa đăng nhập  │ 4:00 │ 2:00 │      │ NGHỈ │      │     │     │  6:00 │
 │ HRM · Họp dự án (việc chung)│ 1:00 │      │ 1:00 │ PHÉP │ 1:00 │     │     │  3:00 │
 │ ODC-X · X-7 Báo cáo         │ 3:00 │ 6:00 │ 7:00 │      │ 5:00 │     │     │ 21:00 │
 │ + Thêm dòng                │      │      │      │      │      │     │     │       │
 ├────────────────────────────┼──────┼──────┼──────┼──────┼──────┼─────┼─────┼───────┤
 │ Đã log                     │ 8:00 │ 8:00 │ 8:00 │  —   │ 6:00 │     │     │ 30:00 │
 │ Có mặt (chấm công)         │ 8:05 │ 8:00 │ 7:40 │  —   │ 8:00 │     │     │       │
 │                            │      │      │  ⚠   │      │  ⚠   │     │     │       │
 └────────────────────────────┴──────┴──────┴──────┴──────┴──────┴─────┴─────┴───────┘
 ⚠ T4: log nhiều hơn giờ có mặt 20 phút · T6: log ít hơn giờ có mặt 2 giờ        [Nộp tuần cho PM]
```

- Hai hàng cuối lấy từ bảng công (`TimesheetQueryService`) và đơn nghỉ (`LeaveQueryService`): ngày nghỉ cả ngày bị
  khóa ô giờ thường. Cảnh báo, **không chặn**.
- Một tuần có thể có nhiều dự án; **mỗi dự án nộp và duyệt riêng** (mỗi PM chỉ duyệt phần của mình).
- Dòng OT tách riêng, chỉ hiện khi có kế hoạch OT đã duyệt cho ngày đó (mục 5.2).

**(b) Chi tiết dự án — tab Tổng quan**: thứ Jira Summary không có.

```
 HRM · Hệ thống nhân sự        PM: Lan      Loại: Nội bộ      01/09 – 31/12/2026      [Tiến độ 62%]
 ┌ Tiến độ ─────────────────────┐ ┌ Đội (tuần này) ─────────────────────────────────────────┐
 │ Ước lượng 420 h · Đã log 310 h│ │ An     50%  ▓▓▓▓▓░░░░░  log 18/20 h   Nghỉ T5            │
 │ Còn lại 140 h · Trễ hạn: 3 việc│ │ Bình  100%  ▓▓▓▓▓▓▓▓▓▓  log 41/40 h   ⚠ quá tải 2 tuần    │
 │ Sai số ước lượng: +12%       │ │ Chi    25%  ▓▓░░░░░░░░  log 4/10 h                       │
 └──────────────────────────────┘ └──────────────────────────────────────────────────────────┘
 ┌ Sắp tới ───────────────────────────────────────────────────────────────────────────────┐
 │ 2 người nghỉ phép tuần sau · 5 việc hết hạn trong 7 ngày · Phân bổ của Chi hết hạn 15/11 │
 └────────────────────────────────────────────────────────────────────────────────────────┘
```

**(c) Duyệt worklog (PM)** — học Tempo Approvals:

```
 Dự án HRM · Tuần 03/11 – 09/11                         [Duyệt các dòng đã chọn]  [Trả lại…]
 ☐ Người    Trạng thái   Log    Phân bổ   Có mặt   Cảnh báo
 ☐ An       Đã nộp       30:00   20:00   31:45    log > phân bổ 50%
 ☐ Bình     Đã nộp       41:00   40:00   40:10    OT 1:00 chưa có kế hoạch
 ☐ Chi      Chưa nộp      4:00   10:00     —      [Nhắc]
 ▸ bấm một dòng: chi tiết từng ngày, từng việc
```

### 1.4. Frontend: cấu trúc và tái sử dụng

- **Hai feature**: `src/features/projects` (Quang: dự án, việc, board, việc của tôi, năng lực) và
  `src/features/worklog` (Trường: worklog tuần, duyệt). Theo `AGENTS.md`, feature không import lẫn nhau.
- **Ghép ở tầng route.** Ví dụ trang Worklog cần danh sách việc của tôi (từ `projects`) để thêm dòng: gọi API
  `/api/my-work` trong `features/worklog/api.ts` của chính nó, không import hook của `projects`.
- **Đưa lên `components/shared`** (Quang sở hữu, nên Quang làm hoặc duyệt) các khung dùng chung:
  - Lưới người × ngày / tuần: đang có bản riêng ở `features/timesheet/components/team-calendar.tsx`. Năng lực, duyệt
    worklog, lịch đội đều dùng.
  - Panel bên phải (sheet) cho chi tiết bản ghi.
  - Bộ chọn tuần.
- **Nút hiện theo quyền trong dự án**: `useCurrentUser` chỉ biết role / permission toàn hệ thống. API chi tiết dự án
  trả thêm `myRole` và `can` (mục 3.4). Giao diện chỉ đọc `can`, **không chép bảng quyền sang frontend**.

## 2. Hệ thống hiện tại phải đổi gì

| Phần hiện có | Thay đổi | Ai | Mức ảnh hưởng |
|---|---|---|---|
| `00` mục 1, 3.2; `04`; `06` B4, C4, C5 | Ghi lại phạm vi đã chốt (mức A / B), mã việc mới, người làm | Trường | Tài liệu |
| `PermissionCodes` + migration | Thêm `project:read`, `project:manage`, `worklog:log`, `worklog:read` (mục 3.2) | Mỗi người thêm của mình | Thấp. `RolePermissionSeedTest` phải cập nhật |
| `DataScopeService` (Cường, 1.2) | **Không đổi interface.** Trục dự án nằm ở service mới `ProjectAccessService`. Bản thật của 1.2 (TEAM theo `subordinatesOf`) làm trục tổ chức của worklog đúng hơn | — | Không |
| `ApprovalService` (Cường) | Phân bổ (3.4) cần C10 `subjectEmployeeId` (đã đề xuất). Mở khóa worklog là loại mới `WORKLOG_UNLOCK` với bước `SPECIFIC` (PM) | Cường duyệt thay đổi enum | Thấp |
| `LeaveRequestService` (Trường, vừa merge) | Truyền **PM các dự án đang tham gia** làm người theo dõi đơn nghỉ (`approval.md` 2.3 đã định). Cần `ProjectQueryService.activeProjectManagersOf(employeeId, from, to)` | Trường | Thấp, sau khi có module dự án |
| `ShiftChangeService` | Tương tự: PM là người theo dõi (`flexible-hours.md` mục 4) | Trường | Thấp |
| `TimesheetService` | Cung cấp `TimesheetQueryService` (đã hứa trong `04`): giờ có mặt theo người / ngày cho đối chiếu. Worklog **đọc** bảng công; bảng công **không** đọc worklog | Trường | Trung bình |
| Đơn từ B2 | **Bỏ đơn OT riêng**: OT đi qua kế hoạch OT của dự án + worklog OT (mục 5.2). Còn lại WFH, giải trình | Trường | Giảm việc |
| Lương B6–B8, `payroll.md` mục 5 | "Đơn OT đã duyệt" đổi thành "giờ OT trong worklog đã duyệt, có kế hoạch OT". Hệ số theo loại ngày lấy từ lịch văn phòng | Trường | Sửa chính sách |
| Chốt công 2.6 | Khóa tháng của bảng công **đồng thời** khóa worklog OT của tháng đó (dùng chung khái niệm kỳ) | Trường | Thiết kế chung |
| Dashboard 3.6, AI-3 | Có nguồn "thực tế" (`WorklogQueryService`) để so với phân bổ | Quang | Tăng giá trị |
| KPI 3.3+3.5 | Gợi ý chỉ tiêu định lượng từ việc / worklog (chỉ gợi ý) | Quang | Thấp |
| Thông báo 1.7 | Sự kiện mới: được giao việc, sắp hết hạn, nhắc nộp worklog, worklog bị trả lại | Quang | Thấp |
| Frontend nav (`navigation.ts`) | Thêm "Việc của tôi" (nhóm Tổ chức), "Worklog", "Duyệt worklog" (nhóm Công & Lương) | Hai người, mỗi người nhóm mình | Thấp |
| Seed 0.5 | Dự án, việc, worklog 3 tháng cho ~1.000 người (khoảng 130 nghìn dòng worklog) | Trường + Quang | Trung bình |

**Hướng phụ thuộc giữa module** (mũi tên = "đọc từ", không được vòng):

| Module | Đọc từ |
|---|---|
| `project` | `organization` (trưởng phòng, giám đốc), `employee`, `approval` (phân bổ có duyệt) |
| `worklog` | `project` (thành viên, quyền, người duyệt), `timesheet` (giờ có mặt), `leave` (ngày nghỉ), `calendar` (loại ngày cho OT) |
| `leave` | `project` (PM làm người theo dõi đơn), `calendar`, `approval` (đã có) |
| `timesheet` | `leave`, `attendance`, `calendar` (đã có) |

- `project` không đọc `worklog`. Số liệu "đã log" ở tab Tổng quan do API của `worklog` cung cấp, frontend ghép.
- `timesheet` không đọc `worklog`. Đối chiếu nằm ở `worklog`.

## 3. Phân quyền

### 3.1. Ba trục

| Trục | Trả lời câu | Cơ chế | Có sẵn? |
|---|---|---|---|
| **Quyền chung** | Người này có được dùng chức năng không | Role → permission, `@PreAuthorize` | Có |
| **Tổ chức** | Người này được xem dữ liệu **nhân sự** của ai | `DataScopeService` (SELF / TEAM / OFFICE / ALL) | Có (giả lập, bản thật ở 1.2) |
| **Dự án** | Người này làm gì được **trên dự án X** | `ProjectAccessService` (mới): vai trò trong dự án × bảng quyền cố định | **Chưa** |

Quyết định C5 giữ nguyên: **PM không phải role hệ thống**. PM, thành viên, quan sát là **vai trò trong dự án**, suy ra
từ dữ liệu (`project_members`), có hiệu lực theo ngày.

### 3.2. Quyền chung mới

| Permission | Gán cho | Ý nghĩa |
|---|---|---|
| `project:read` | Mọi role | Được vào khu dự án. Thấy dự án **nào** do trục dự án quyết định |
| `project:manage` | HR, ADMIN | Tạo dự án, đổi PM, đóng dự án ở mọi phòng. Trưởng phòng / giám đốc làm được việc này với dự án **của phòng mình** nhờ suy ra từ tổ chức, không cần permission |
| `worklog:log` | Mọi role có hồ sơ | Ghi worklog của chính mình (còn phải là thành viên dự án vào ngày đó) |
| `worklog:read` | EMPLOYEE (SELF), MANAGER (TEAM), HR (OFFICE / ALL theo C11) | Xem **số giờ** của người khác theo trục tổ chức (đối chiếu chấm công, OT, lương). Không mở nội dung việc |

Không có `worklog:approve` chung: người duyệt luôn là PM của **dự án đó** (trục dự án).

### 3.3. Bảng quyền trong dự án (cố định trong code, giống *default permission scheme* của Jira)

| Hành động | PM | Thành viên | Quan sát | Trưởng phòng chủ quản, giám đốc | HR | ADMIN |
|---|---|---|---|---|---|---|
| Xem dự án, danh sách việc, nội dung việc | ✓ | ✓ | ✓ | ✓ | Chỉ thông tin chung, thành viên, tổng giờ | ✓ |
| Tạo việc | ✓ | ✓ | – | – | – | – |
| Sửa việc, giao người, đổi hạn, ước lượng | ✓ | Việc mình tạo hoặc được giao | – | – | – | – |
| Đổi trạng thái | ✓ | Việc được giao | – | – | – | – |
| Xóa việc | ✓ (chỉ khi chưa có worklog; có rồi thì `CANCELLED`) | – | – | – | – | – |
| Bình luận | ✓ | ✓ | ✓ | ✓ | – | – |
| Log giờ vào dự án | ✓ | ✓ (trong khoảng là thành viên) | – | – | – | – |
| Sửa / xóa worklog của mình | Khi còn nháp hoặc bị trả lại | như PM | – | – | – | – |
| Sửa worklog của người khác | **Không ai** (chỉ trả lại để người đó sửa) | | | | | |
| Duyệt / trả lại worklog tuần | ✓ (không tự duyệt phần của mình, mục 3.5) | – | – | Người duyệt thay khi PM vắng hoặc PM tự log | – | – |
| Đề xuất phân bổ người vào dự án | ✓ | – | – | ✓ (người trong phòng) | – | – |
| Thêm / bớt quan sát | ✓ | – | – | ✓ | – | – |
| Sửa thông tin dự án, đổi PM, đóng dự án | – | – | – | ✓ (dự án của phòng) | ✓ `project:manage` | ✓ |
| Báo cáo giờ của dự án (chi tiết) | ✓ | Của mình | – | ✓ | Tổng hợp | ✓ |

Khác Jira có chủ ý:
- **Không ai sửa giờ của người khác.** Jira mặc định cho quản trị dự án "Edit all worklogs". Ở đây giờ đi vào lương,
  sửa hộ dễ thành gian lận và tranh chấp. Đường đúng: trả lại → người đó sửa → nộp lại; mọi lần mở khóa có lưu vết.
- **HR không đọc nội dung việc** của dự án mình không tham gia: nguyên tắc "cần mới biết" (dự án khách hàng).
- **Bảng quyền không cấu hình được** (Jira Free cũng không cho chỉnh). Cấu hình theo dự án là phần tốn công mà ít giá
  trị nhất (mục 5.2 của file nghiên cứu).

### 3.4. Cách cài đặt

```java
// module project — service public cho module khác (worklog, leave, dashboard, AI)
public interface ProjectAccessService {
    Optional<ProjectRole> roleOf(UUID projectId, UUID employeeId, LocalDate day); // PM / MEMBER / OBSERVER
    boolean can(UUID projectId, ProjectAction action);                            // người đang đăng nhập
    void require(UUID projectId, ProjectAction action);                           // 404 nếu không được xem, 403 nếu xem được mà không được làm
    Set<UUID> visibleProjectIds();                                                // cho màn danh sách
}
```

- `ProjectAction` là enum (`VIEW`, `CREATE_TASK`, `EDIT_ANY_TASK`, `LOG_WORK`, `APPROVE_WORKLOG`, ...). Bảng ở mục
  3.3 là **một chỗ duy nhất** trong code (một `Map<ProjectAction, Set<ProjectRole>>` + vài luật đặc biệt), có test
  dạng bảng chạy qua mọi ô.
- **404 thay vì 403** khi không được xem dự án: cùng cách bộ máy duyệt đang làm (`APPROVAL_NOT_FOUND`), không lộ dự án
  tồn tại.
- API chi tiết dự án / việc trả kèm:

  ```json
  "myRole": "MEMBER",
  "can": { "createTask": true, "editTask": false, "logWork": true, "approveWorklog": false, "manageMembers": false }
  ```

- **Hiệu lực theo ngày**: vai trò lấy theo ngày của hành động. An rời dự án 30/11 thì từ 01/12 không log được vào dự án,
  nhưng vẫn xem và sửa (nếu bị trả lại) worklog tháng 11 của mình.

### 3.5. Không tự duyệt

PM cũng log giờ vào dự án của mình. Theo `approval.md` mục 3, không ai tự duyệt. Người duyệt phần giờ của PM:

1. **Người chỉ định PM** (lưu khi gán PM, đề xuất ở `to-chuc-va-luat-duyet.md` mục 4).
2. Không có thì **trưởng phòng chủ quản** của dự án (`departmentHeadOf(PM)`, bỏ qua người vắng dài).
3. Không có thì giám đốc, rồi HR văn phòng của PM.

Cùng chuỗi đó dùng khi **PM vắng dài**: worklog tuần của cả đội chuyển cho người duyệt thay. Nên tách hàm
`worklogApproversOf(projectId, employeeId)` trong module `project` để `worklog` gọi.

### 3.6. Trường hợp biên cần test

| # | Tình huống | Kết quả mong đợi |
|---|---|---|
| 1 | Lan là trưởng team của An nhưng không ở dự án Y; Lan mở việc của An ở dự án Y | 404 với nội dung việc ở Y. Lan vẫn xem được **tổng giờ theo ngày** của An (`worklog:read`, phạm vi TEAM) |
| 2 | An rời dự án 30/11, log giờ ngày 02/12 | `PROJECT_NOT_MEMBER_ON_DAY` |
| 3 | An bị trả lại worklog tháng 11 sau khi rời dự án | Vẫn sửa và nộp lại được |
| 4 | PM duyệt tuần có phần giờ của chính PM | Phần của PM chuyển cho người duyệt thay; phần của người khác PM duyệt bình thường |
| 5 | Quan sát cố log giờ | 403 |
| 6 | HR mở chi tiết việc của dự án khách hàng | 404 với nội dung việc; báo cáo tổng giờ vẫn xem được |
| 7 | Admin không có hồ sơ nhân viên | Xem mọi dự án, không log được giờ |
| 8 | Hai PM cùng duyệt một tuần (co-PM, nếu cho) | Một lần duyệt, người sau nhận "đã xử lý" |

## 4. Luồng nghiệp vụ chính

### 4.1. Từ dự án tới giờ đã duyệt

```mermaid
flowchart LR
    A[Trưởng phòng tạo dự án, gán PM] --> B[PM đề xuất phân bổ người, %]
    B -->|trưởng phòng của người đó duyệt| C[Thành viên trong khoảng ngày]
    C --> D[PM / thành viên tạo việc, ước lượng giờ]
    D --> E[Thành viên log giờ hằng ngày]
    E --> F[Nộp tuần theo từng dự án]
    F -->|PM duyệt| G[Đã duyệt: khóa]
    F -->|PM trả lại, có lý do| E
    G --> H[Dashboard, AI-3, KPI gợi ý]
    G -->|chỉ OT| I[Lương tháng]
```

### 4.2. Trạng thái worklog tuần (theo dự án)

| Trạng thái | Ai đổi | Sửa được dòng? |
|---|---|---|
| `DRAFT` (chưa nộp) | Nhân viên log | Có |
| `SUBMITTED` | Nhân viên nộp; hệ thống tự nộp sau `worklog.auto_submit_days` ngày (tham số) | Không. Muốn sửa: nhờ PM trả lại |
| `REJECTED` | PM trả lại, bắt buộc lý do | Có, rồi nộp lại |
| `APPROVED` | PM | Không. Muốn sửa: xin mở khóa (`WORKLOG_UNLOCK` qua bộ máy duyệt), có lưu vết |
| Khóa tháng | Khi HR chốt công tháng (2.6) | Không, kể cả mở khóa; chênh lệch sang kỳ sau |

Tự nộp thay vì tự duyệt: tránh việc PM "quên" làm hỏng số liệu, nhưng không bỏ bước người có trách nhiệm xác nhận.

### 4.3. Vì sao duyệt worklog không đi qua `ApprovalService`

- Số lượng: 1.000 người × số dự án × mỗi tuần. Mỗi lần nộp là một yêu cầu duyệt thì hộp việc chung bị ngập.
- PM cần duyệt **hàng loạt** trên một lưới (mục 1.3c), so với phân bổ và chấm công. Bộ máy chung làm từng yêu cầu.
- Luật đơn giản (một bước, người duyệt cố định là PM): không cần bước, đẩy lên cấp trên.
- Vẫn dùng bộ máy chung cho **mở khóa** (hiếm, cần lưu vết, có thể cần cấp trên).

## 5. Luật nghiệp vụ cần thiết kế cẩn thận

### 5.1. Giờ thường

| Luật | Đề xuất | Tham số |
|---|---|---|
| Đơn vị | Phút, bước 15 phút; ô nhập dạng `1:30` hoặc `1.5` | `worklog.step_minutes` |
| Giới hạn ngày | Tổng giờ thường ≤ 8 giờ / ngày; tổng mọi loại ≤ 16 giờ | `worklog.max_normal_minutes_per_day` |
| Ngày được log | Ngày làm việc theo lịch văn phòng; không log ngày tương lai (trừ hôm nay) | `worklog.allow_future` = false |
| Ngày nghỉ cả ngày đã duyệt | Không log giờ thường. Nửa ngày: tối đa 4 giờ | — |
| Đối chiếu chấm công | Lệch quá ngưỡng thì cảnh báo cho cả nhân viên và PM, không chặn | `worklog.presence_mismatch_minutes` |
| Việc đã `DONE` | Log được trong 7 ngày sau khi xong; quá thì phải mở lại việc | `worklog.log_after_done_days` |
| Còn lại (remaining) | Tự trừ khi log (như Jira); người log sửa tay được | — |

### 5.2. OT (khác hẳn Jira)

BLLĐ 2019 Điều 107 yêu cầu làm thêm phải có sự đồng ý và có giới hạn. `payroll.md` hiện đòi "đơn đã duyệt". Đề xuất:

1. **Kế hoạch OT do PM tạo** cho dự án: ngày, người, số giờ tối đa, lý do (học `OverTimeSetting` của NCC). Đây là
   "đơn" theo nghĩa của `payroll.md`, có thể đi qua bộ máy duyệt (trưởng phòng duyệt) nếu cần.
2. Nhân viên log OT **chỉ vào ngày có kế hoạch**, không vượt số giờ kế hoạch.
3. Hệ thống kiểm tra trần **40 giờ / tháng, 200 giờ / năm** khi log (cộng mọi dự án) → chặn.
4. Hệ số (150% / 200% / 300%) tính theo **loại ngày** từ lịch văn phòng, không do người log chọn.
5. Đối chiếu chấm công: OT ngày thường phải nằm ngoài giờ làm (giờ ra ≥ giờ kết thúc + giờ OT); lệch thì cảnh báo PM.
6. Lương chỉ lấy OT **đã duyệt trong worklog** của tháng, trước khi khóa kỳ.

Hệ quả: bỏ "đơn OT" khỏi B2; sửa `payroll.md` mục 5 cho khớp.

### 5.3. Tính phí khách hàng

- Dự án có cờ `billable`; dòng worklog mặc định theo dự án, PM sửa được khi duyệt (giờ đào tạo, sửa lỗi bảo hành
  không tính phí).
- Chỉ dùng cho **báo cáo** (tỉ lệ giờ tính phí ở dashboard). Không làm hóa đơn.

### 5.4. Những chỗ dễ sai về dữ liệu

| Rủi ro | Phòng |
|---|---|
| Hai lần bấm lưu tạo dòng trùng | Khóa theo người (`pg_advisory_xact_lock`, cùng cách chấm công, đơn nghỉ) |
| PM đổi người làm việc sau khi đã có worklog | Worklog gắn **người log**, không gắn người được giao; đổi người giao không đụng worklog cũ |
| Xóa việc / đổi dự án của việc | Việc có worklog thì không xóa, không chuyển dự án; chỉ `CANCELLED` |
| Phân bổ bị rút ngắn sau khi đã log | Worklog đã duyệt giữ nguyên; worklog nháp ngoài khoảng mới bị đánh dấu để người log xử lý |
| Múi giờ | Ngày log là ngày theo văn phòng (như bảng công), lưu `LocalDate` |
| Dữ liệu lớn | Index `(employee_id, work_date)`, `(project_id, week_start)`; báo cáo tháng đọc bảng tổng hợp tuần nếu chậm |

## 6. Dữ liệu và API (bổ sung cho mục 9 file nghiên cứu)

Thêm so với bản nháp trước:

| Bảng | Thêm | Lý do |
|---|---|---|
| `projects` | `owner_department_id`, `appointed_by_employee_id`, `key_prefix` (vd `HRM`), `next_task_no` | Trưởng phòng chủ quản (quyền, duyệt thay); mã việc `HRM-12` |
| `project_members` | `source` (`ALLOCATION` / `OBSERVER` / `PM`), `allocation_id`, `from`, `to` | Thành viên sinh ra từ phân bổ đã duyệt; quan sát thêm tay |
| `work_item_comments` | `work_item_id`, `author_employee_id`, `body`, `created_at` | Bình luận |
| `overtime_plans` | `project_id`, `employee_id`, `work_date`, `max_minutes`, `reason`, `status`, `approval_request_id` | Mục 5.2 |
| `worklog_submissions` | thay `worklog_weeks`: `employee_id`, `project_id`, `week_start`, `status`, `auto_submitted`, `decided_by`, `comment` | Mục 4.2 |

API chính (bản tóm tắt; chi tiết theo từng màn, ví dụ JSON, mã lỗi ở
[`du-an-task-worklog-giao-dien-api.md`](du-an-task-worklog-giao-dien-api.md)):

| Method | Path | Module |
|---|---|---|
| GET / POST | `/api/projects`, `/api/projects/{code}` (+ `myRole`, `can`) | project |
| GET / POST / PATCH | `/api/projects/{code}/tasks`, `/api/tasks/{key}` | project |
| GET | `/api/my-work` (việc được giao, mọi dự án) | project |
| GET / PUT | `/api/worklogs/me?week=2026-11-03` (cả lưới một tuần), lưu theo ô | worklog |
| POST | `/api/worklogs/me/submissions` `{projectId, weekStart}` | worklog |
| GET | `/api/projects/{code}/worklog-submissions?week=` (lưới duyệt) | worklog |
| POST | `/api/worklog-submissions/approve` / `reject` (hàng loạt) | worklog |
| GET | `/api/worklogs/summary?from&to&groupBy=employee\|project` (theo trục tổ chức) | worklog |

Service public: `ProjectQueryService` (dự án, thành viên, PM theo ngày), `ProjectAccessService` (mục 3.4),
`WorklogQueryService` (giờ đã duyệt theo người / dự án / kỳ, OT của tháng).

## 7. Rủi ro và cách làm chung một nhánh

| Rủi ro | Cách giảm |
|---|---|
| Phạm vi phình ra (dễ bị cuốn theo Jira) | Giữ danh sách "không làm" (mục 5.2 file nghiên cứu); mọi tính năng thêm phải trả lời "phục vụ lương, chấm công, phân bổ hay KPI?" |
| Hạn: M5 29/11, còn khoảng 3,5 tuần, song song lương (Trường) và dashboard, AI-3 (Quang) | Làm mức A trước (worklog với việc chung), mức B sau; cắt theo `04` mục 6 |
| Hai người sửa cùng file (`ErrorCode`, `PermissionCodes`, migration, nav, messages) | Mỗi người một khối trong file; migration đặt ngày khác nhau; nhánh con `quangnn/feature/project-core`, `truongnd/feature/worklog` PR vào `feature/project-tasks-worklog`, rồi nhánh này PR vào `main` theo từng mốc |
| Seed lớn làm chậm test | Seed chỉ ở profile `dev`; test tạo dữ liệu nhỏ riêng |
| Worklog nhập tay nên số liệu cho AI kém | AI-3 ghi rõ chỉ số nào dùng; tỉ lệ nộp đúng hạn là một chỉ số chất lượng dữ liệu |
| Dùng worklog để soi người (đếm giờ thành KPI) | Ghi rõ trong chính sách: số giờ log không phải KPI; chỉ dùng tỉ lệ đúng hạn, sai số ước lượng làm gợi ý |

## 8. Quyết định cần chốt

Bổ sung và thay mục 10 của file nghiên cứu.

| # | Câu hỏi | Đề xuất | Ai quyết |
|---|---|---|---|
| 1 | Mở phạm vi tới mức B? | Có; mức A trước, B sau, C chỉ khi dư | Trường (trưởng nhóm), báo Cường |
| 2 | Trục quyền dự án: bảng cố định (mục 3.3) hay cấu hình theo dự án | Cố định | Quang + Trường |
| 3 | HR có đọc nội dung việc của dự án không tham gia | Không; chỉ thông tin chung và tổng giờ | Cả nhóm |
| 4 | Ai sửa được giờ của người khác | Không ai; chỉ trả lại hoặc mở khóa có lưu vết | Cả nhóm |
| 5 | Duyệt worklog ở module riêng hay qua `ApprovalService` | Module riêng; mở khóa qua `ApprovalService` | Cường đồng ý |
| 6 | OT: kế hoạch OT + worklog OT thay đơn OT | Đồng ý; sửa `payroll.md` | Trường |
| 7 | Tự nộp tuần sau N ngày | Có, N = 2 ngày sau Chủ nhật; không tự duyệt | Trường |
| 8 | Thành viên dự án = phân bổ đã duyệt (+ quan sát thêm tay) | Đồng ý; không có "thành viên không phân bổ" trừ quan sát | Quang |
| 9 | Co-PM / phó PM | Không ở mức B; một PM + người duyệt thay | Quang |
| 10 | Chia việc | Quang: `project` (dự án, thành viên, phân bổ, việc, board, việc của tôi, năng lực). Trường: `worklog` (lưới tuần, nộp, duyệt, OT, đối chiếu, sang lương). Khung lưới dùng chung: Quang đưa lên `components/shared` | Cả hai |

## Nguồn bổ sung

- [Default Jira project permissions — Atlassian Community](https://community.atlassian.com/t5/Jira-articles/Default-Jira-Project-Permissions/ba-p/1651847) (Work on issues, Edit own / all worklogs)
- [Managing project permissions — Atlassian Documentation](https://confluence.atlassian.com/display/Jira/Managing+Project+Permissions)
- [What are team-managed and company-managed spaces — Atlassian Support](https://support.atlassian.com/jira-work-management/docs/what-are-team-managed-and-company-managed-projects)
- [Timesheet approvals — Tempo Help Center](https://help.tempo.io/timesheets/latest/timesheet-approvals) (trạng thái Ready to submit, Waiting for approval, Approved, Rejected, Open)
- [Jira views and reporting methods — Atlassian Community](https://community.atlassian.com/t5/Jira-articles/Jira-Views-and-Reporting-Methods/ba-p/2777079)
- [View the summary, calendar and timeline — Atlassian Support](https://support.atlassian.com/jira-work-management/docs/view-the-summary-calendar-and-timeline-for-your-overview)
- Code hiện có: `modules/datascope/README.md`, `modules/approval/README.md`, `docs/policies/approval.md`, `payroll.md`,
  `docs/de-xuat/to-chuc-va-luat-duyet.md` mục 4
