# Góp ý và đề xuất: phạm vi dự án, task, phân quyền và OT

> Người viết: Quang · 06/11/2026 · Viết cho: Trường review, Cường xem phần liên quan bộ máy duyệt.
> Đọc sau ba file: [`du-an-task-worklog.md`](du-an-task-worklog.md) (nghiên cứu),
> [`du-an-task-worklog-thiet-ke.md`](du-an-task-worklog-thiet-ke.md) (thiết kế),
> [`du-an-task-worklog-giao-dien-api.md`](du-an-task-worklog-giao-dien-api.md) (màn hình, API).
> Trạng thái: **đề xuất để review, chưa chốt, chưa code.** Đối chiếu với `main` tại `c20737a` (06/11/2026).
>
> Cách dùng: đọc mục 1 trước, ghi ý kiến vào cột "Trả lời" hoặc sửa thẳng file này. Nguồn tham khảo bên ngoài ở mục 9.
> Chốt xong thì cập nhật các tài liệu ở mục 7.

Nhân vật ví dụ giữ như các file trên: **An** (team Backend, Phòng PTPM), **Bình** (trưởng team Backend), **Chi** (trưởng
phòng PTPM), **Lan** (PM dự án).

## 1. Tóm tắt và các câu cần trả lời

Phần lớn thiết kế hiện tại giữ nguyên (ý kiến từng quyết định ở mục 8). Các điểm dưới đây là phần cần thống nhất.

| # | Nội dung | Đề xuất | Chi tiết | Ai quyết | Trả lời |
|---|---|---|---|---|---|
| 1 | Phạm vi | Làm **mức A+**: mức A thêm task cụ thể tối giản và màn tổng quan dự án | Mục 2 | Trường, Quang | Trường: hướng tới mức B, giữ Board, Sprint, log giờ, năng lực |
| 2 | OT | Giữ **đơn OT chung**, dự án là trường không bắt buộc. Tiền tính theo đơn đã duyệt và chấm công, không theo worklog | Mục 5 | Trường; Cường xem phần duyệt | Trường: chưa chốt, đang đọc mục 5 |
| 3 | Trần giờ | Thêm trần theo ngày vào `payroll.md`; đổi mức 16 giờ/ngày trong thiết kế worklog thành 12 giờ | Mục 5.2 | Trường | Trường: chốt cùng OT |
| 4 | Ai tạo dự án | Trưởng phòng tạo cho phòng mình, giám đốc tạo cho mọi phòng. HR không tạo, Admin chỉ gỡ rối | Mục 3.1 | Cả nhóm | Trường: đồng ý |
| 5 | PM sửa dự án | PM tự sửa thông tin vận hành, không cần duyệt, có lưu lịch sử. Bốn việc còn lại thuộc cấp trên | Mục 3.2 | Cả nhóm | Trường: đồng ý |
| 6 | Ai xem gì | Mọi nhân viên xem thông tin chung và người tham gia. Task chỉ dành cho người trong dự án, trưởng phòng chủ quản, giám đốc | Mục 3.3 | Cả nhóm | Trường: đồng ý |
| 7 | Dữ liệu, phụ thuộc | Thống nhất cách lưu PM, thành viên, phân bổ; tránh `project` và `leave` gọi ngược nhau | Mục 4 | Quang, Trường | Trường: đồng ý |
| 8 | Chia việc | Quang làm `work_items`; Trường làm worklog và đơn OT | Mục 6 | Quang, Trường | Trường: Quang phụ trách chính, Trường hỗ trợ |
| 9 | Cách làm nhánh | Nhánh này chỉ giữ tài liệu; code làm PR nhỏ vào `main` | Mục 6 | Quang, Trường | Trường: đồng ý từ sau; lần này ghép ở nhánh chung để thống nhất |

## 2. Phạm vi: đề xuất mức A+

### 2.1. Vì sao cần thêm một mức

Mức A chỉ có task chung (họp, đào tạo, hỗ trợ). Với mức này hệ thống trả lời được "đội đã dùng bao nhiêu giờ cho dự án"
nhưng chưa trả lời được "việc đến đâu rồi, ai đang trễ". PM và trưởng phòng mở dự án sẽ chưa có gì để theo dõi tiến độ.

Mức B trả lời được, nhưng gồm nhiều phần chưa cần cho việc theo dõi, trong khi Quang còn 3.4, 1.7, 3.6 trước M5. Đề xuất
thêm một mức giữa, chỉ lấy phần của mức B phục vụ theo dõi dự án và task.

| Hạng mục | Mức A | **Mức A+** | Mức B |
|---|---|---|---|
| Dự án, thành viên, phân bổ | Có | **Có** | Có |
| Task chung để gắn worklog | Có | **Có** | Có |
| Worklog, nộp tuần, PM duyệt | Có | **Có** | Có |
| Task cụ thể: người làm, ước lượng, hạn, ưu tiên, trạng thái cố định | Không | **Có** | Có |
| Danh sách task: lọc, đổi trạng thái, giao người | Không | **Có** | Có |
| Việc của tôi (S8, phần task) | Không | **Có** | Có |
| Tổng quan dự án có biểu đồ (S3 rút gọn) | Không | **Có** | Có |
| Board kéo thả (S5) | Không | Xem lại ở mốc 22/11 | Có |
| Việc con, liên kết "chặn", bình luận, kỹ năng trên task | Không | Không | Có |
| Lưới năng lực theo tuần (S12) | Không | Không | Có |

Ước lượng thô phần thêm so với mức A: 3–4 ngày của Quang. Task và tổng quan không cần worklog, nên hai người không chờ nhau.
Cảnh báo quá tải vẫn làm trong dashboard 3.6 như `04` đã ghi.

### 2.2. Các công cụ thực tế hiển thị gì

| Công cụ | Màn hình | Hiển thị |
|---|---|---|
| [Jira](https://support.atlassian.com/jira-software-cloud/docs/what-is-the-summary-view/) | Summary | Số việc xong, cập nhật, tạo trong 7 ngày; việc hết hạn trong 7 ngày; trạng thái; ưu tiên; tải từng người; hoạt động gần đây |
| [Microsoft Planner](https://support.microsoft.com/en-us/office/view-charts-of-your-plan-s-progress-7fee6495-d9c3-489a-8ae4-345804d2035c) | Charts | Trạng thái (chưa làm, đang làm, trễ, xong); theo nhóm việc; theo ưu tiên; theo thành viên, việc trễ tô đỏ |
| [Asana](https://asana.com/resources/dashboards) | Dashboard | Xong, chưa xong, quá hạn; theo section; phân bổ theo người; burn-up |
| [Linear](https://linear.app/docs/project-graph) | Project graph | Đường phạm vi, đã bắt đầu, đã xong theo tuần; không có ước lượng thì mỗi việc tính một điểm |
| [Odoo](https://www.odoo.com/documentation/17.0/applications/services/project/project_dashboard.html) | Dashboard | Số việc xong trên tổng số, % hoàn thành, giờ timesheet, cột mốc, burndown |

Các công cụ này đều trả lời bốn câu: việc đang ở trạng thái nào, việc nào trễ, ai đang giữ bao nhiêu việc, tiến độ theo thời
gian ra sao. Mức A+ làm đúng bốn câu đó, không thêm cấu hình biểu đồ.

### 2.3. Màn tổng quan dự án (bản rút gọn của S3)

```
 HRM · Hệ thống nhân sự   Nội bộ · Phòng PTPM · PM Lan · 01/09–31/12/2026
 [Tổng quan] [Task] [Thành viên]
 ┌ Tiến độ ──────────────┐ ┌ Task theo trạng thái ─────┐ ┌ Cần chú ý ──────────────────┐
 │ ▓▓▓▓▓▓░░░░ 62%        │ │ Chưa làm    12  ▓▓▓▓░░░░  │ │ 3 task trễ hạn              │
 │ 31/50 task đã xong    │ │ Đang làm     5  ▓▓░░░░░░  │ │ 5 task hết hạn trong 7 ngày │
 │ Ước lượng 420 h       │ │ Chờ review   2  ▓░░░░░░░  │ │ 2 task chưa có người làm    │
 │                       │ │ Xong        31  ▓▓▓▓▓▓▓▓  │ │                             │
 └───────────────────────┘ └───────────────────────────┘ └─────────────────────────────┘
 ┌ Theo người ────────────────────────────┐ ┌ Tiến độ theo tuần ───────────────────────┐
 │ An    Đang làm 2 · Trễ 1 · Còn 14 h    │ │ 50 ┤            ───── tổng số task       │
 │ Bình  Đang làm 3 · Trễ 0 · Còn 22 h    │ │ 31 ┤      ╱──── đã xong                  │
 │ Chưa giao người: 2 task                │ │  0 ┼────────────────▶ tuần               │
 └────────────────────────────────────────┘ └──────────────────────────────────────────┘
```

| Khối | Cách tính | Ghi chú |
|---|---|---|
| Tiến độ | Task `DONE` / tổng task, không tính `CANCELLED` và task chung | Không phụ thuộc ước lượng, nên task thiếu ước lượng vẫn tính được |
| Theo trạng thái | Đếm theo `status` | Dạng cột ngang hoặc vòng tròn |
| Cần chú ý | Trễ hạn: `due_date` đã qua và chưa xong; sắp hạn: trong 7 ngày; chưa có `assignee_id` | Bấm vào mở danh sách đã lọc |
| Theo người | Theo `assignee_id`: số task đang làm, số task trễ, tổng ước lượng của task chưa xong | Giúp thấy ai đang giữ nhiều việc |
| Tiến độ theo tuần | Cộng dồn số task tạo (`created_at`) và số task xong (`completed_at`) theo tuần | Burn-up, không cần bảng lịch sử. Mở lại task thì xóa `completed_at` |

- Tất cả tính từ `work_items`. Khi có worklog, thêm "đã log so với ước lượng": frontend ghép API của `worklog` như S3, giữ
  đúng hướng `project` không đọc `worklog`.
- Khác dashboard 3.6: 3.6 nhìn toàn công ty (utilization, bench, billable), màn này chỉ nhìn một dự án.
- Trễ thì cắt theo thứ tự: tiến độ theo tuần, khối theo người, Việc của tôi. Không cắt 3.4, 1.7, 3.6.

### 2.4. Dữ liệu và API

- `work_items` theo mục 9 file nghiên cứu, thêm `completed_at`, `version`. Chưa làm `parent_id`, `remaining_minutes` và các
  bảng `work_item_links`, `work_item_skills`, `work_item_comments`, `work_item_history`; lên mức B thì thêm bằng migration mới.
- Không thêm API mới. Dùng lại trong `giao-dien-api` mục 3: `GET|POST /api/projects/{id}/tasks`, `PATCH /api/tasks/{id}`,
  `POST /api/tasks/{id}/transitions`, `GET /api/my-work`, `GET /api/projects/{id}/overview`. Trạng thái và bước chuyển giữ
  như mục 3.3 của file đó.

## 3. Phân quyền dự án

### 3.1. Ai tạo dự án

Tài liệu đang có ba cách ghi: `06` C4 là HR/Admin; `thiet-ke.md` mục 3.2 là HR, Admin và trưởng phòng, giám đốc;
`to-chuc-va-luat-duyet.md` mục 4 là trưởng phòng hoặc giám đốc.

**Đề xuất:**

- Trưởng phòng tạo dự án cho phòng mình, giám đốc tạo cho mọi phòng, đều lưu người chỉ định PM.
- HR không tạo dự án, chỉ xem thông tin chung và số liệu tổng hợp.
- `project:manage` chỉ gán ADMIN, dùng để gỡ rối, ví dụ phòng trống trưởng và giám đốc vắng. Không phải luồng hằng ngày.

Lý do: tạo dự án là quyết định giao việc và chọn người chịu trách nhiệm, thuộc về người có thẩm quyền với đơn vị. Cách này
khớp quy tắc C14 (quyền với đơn vị của mình theo sơ đồ tổ chức). Ở Jira, quyền tạo dự án là
[quyền quản trị công cụ](https://support.atlassian.com/jira-cloud-administration/docs/what-are-global-permissions-and-what-do-they-do/)
(`Administer Jira`, `Create team-managed spaces`), không gắn với bộ phận nhân sự.

### 3.2. PM được sửa gì, có cần duyệt không

`04` ghi kết quả của 3.1+3.2 là "PM sửa được dự án của mình"; bảng `thiet-ke.md` mục 3.3 chưa cho PM sửa thông tin dự án.

| Thay đổi | Ai làm | Cần duyệt? |
|---|---|---|
| Tên, mô tả, ngày bắt đầu, ngày kết thúc dự kiến | PM | Không. Lưu lịch sử, báo trưởng phòng chủ quản |
| Đổi PM, đổi phòng chủ quản, đổi loại dự án, đổi tính phí | Trưởng phòng chủ quản, giám đốc | Không, người có thẩm quyền làm trực tiếp. Lưu lịch sử |
| Đóng dự án | Trưởng phòng chủ quản, giám đốc | Không. Điều kiện như `giao-dien-api` mục 3.2 |

Hai luật về thời gian:

- Kéo dài dự án **không** tự kéo dài phân bổ. Muốn giữ người thì đề xuất gia hạn theo `06` C5.
- Rút ngắn dự án mà còn phân bổ vượt ngày mới thì chặn và liệt kê, PM kết thúc sớm các phân bổ đó trước.

Lý do không cần duyệt: [Jira](https://support.atlassian.com/jira-software-cloud/docs/next-gen-permissions/) cho Administrator
của dự án sửa thông tin và tài liệu không nhắc bước duyệt. Trong quản lý dự án bài bản,
[đổi mốc đã cam kết thường qua kiểm soát thay đổi](https://pmstudycircle.com/schedule-baseline/), ngưỡng do từng công ty
đặt. Hệ thống này chưa quản lý hợp đồng hay ngân sách, nguồn lực duy nhất nó quản lý là thời gian nhân viên, và phần đó đã
đi qua duyệt phân bổ.

### 3.3. Ai xem được gì

`thiet-ke.md` mục 3.3 có cột "Trưởng phòng chủ quản, giám đốc", còn người duyệt phân bổ là trưởng phòng **của nhân viên**
(`approval.md` 2.2). Hai người này có thể khác nhau. Ví dụ dự án thuộc Phòng Kinh doanh, Lan xin An 50%: Chi là trưởng phòng
của An nên phải duyệt, nhưng Chi không thuộc dự án, theo mục 3.4 của thiết kế sẽ nhận 404 khi mở dự án.

**Đề xuất tách hai mức xem** (`giao-dien-api` đã có `VIEW` và `VIEW_TASK_CONTENT`):

| Dữ liệu | Mọi nhân viên | PM, thành viên, quan sát | Trưởng phòng chủ quản, giám đốc | HR |
|---|---|---|---|---|
| Mã, tên, loại, phòng, PM, thời gian, trạng thái | Có | Có | Có | Có |
| Tên và vai trò người tham gia | Có | Có | Có | Có |
| % phân bổ | Của mình | PM: có. Khác: của mình | Có; trưởng phòng của nhân viên cũng xem được | Có |
| Task và nội dung task | Không | Có | Có | Không |

Admin xem được cả task để xử lý sự cố. Các trường hợp biên 1 và 6 ở mục 3.6 của thiết kế giữ nguyên.

Cách này **không giống hẳn** công cụ quản lý dự án. Các công cụ dùng một công tắc cho cả dự án lẫn task:

| Công cụ | Cách làm |
|---|---|
| [Jira](https://support.atlassian.com/jira-software-cloud/docs/manage-how-people-access-your-team-managed-project) | Mỗi dự án chọn Open, Limited (ai cũng xem và bình luận được) hoặc Private (người ngoài không thấy dự án). Dự án kiểu công ty [mặc định mọi người đăng nhập đều xem được](https://confluence.atlassian.com/jirasoftwarecloud/how-can-i-restrict-users-access-to-a-specific-project-on-my-jira-site-1384126342.html) |
| [Asana](https://www2.asana.com/guide/help/permissions/project-permissions) | Riêng tư cho thành viên, hoặc chia sẻ toàn tổ chức |
| [Odoo](https://www.odoo.com/documentation/19.0/applications/services/project/project_management.html) | Chỉ người được mời, hoặc mọi nhân viên nội bộ xem dự án và tất cả task. Mặc định là mở |

Vẫn đề xuất tách vì đây là hệ thống nhân sự: danh sách dự án giống danh bạ (sơ đồ tổ chức cũng cho mọi người xem), còn task
có thể chứa thông tin khách hàng. Nếu sau này cần giấu cả tên dự án thì thêm công tắc "dự án riêng tư".

### 3.4. Người quan sát

Quan sát không phải PM. Đây là người cần theo dõi dự án nhưng không làm việc trong dự án, ví dụ nhân viên kinh doanh phụ
trách khách hàng, hoặc trưởng nhóm từ team khác cố vấn. `06` C4 đã có vai trò này. Thực tế có
[Observer của Trello](https://support.atlassian.com/trello/docs/changing-permissions-on-a-board/) (chỉ đọc, bình luận nếu
bảng cho phép), [Viewer của Jira](https://support.atlassian.com/jira-software-cloud/docs/next-gen-permissions/) (xem và bình
luận), [Commenter, Viewer của Asana](https://www2.asana.com/guide/help/permissions/project-permissions).

| | PM | Thành viên | Quan sát |
|---|---|---|---|
| Có % phân bổ | Có | Có | Không |
| Vào dự án bằng cách nào | Cấp trên chỉ định | Phân bổ được duyệt | PM hoặc trưởng phòng chủ quản thêm trực tiếp |
| Làm việc, log giờ | Có | Có | Không |
| Xem task | Có | Có | Có |

Đề xuất giữ ở dạng tối giản: chỉ xem, thêm hoặc bớt trực tiếp, không tính vào 100%.

## 4. Các điểm cần thống nhất trong thiết kế

| # | Hiện tại | Đề xuất |
|---|---|---|
| 1 | PM lưu ở `projects.pm_employee_id` (nghiên cứu mục 9) và `project_members` | Lấy `project_members` làm nguồn chính vì vai trò tính theo ngày; bỏ cột PM trong `projects` |
| 2 | Có cả `code` và `key_prefix` | Chỉ giữ `code`, S2 đã ghi mã dùng làm tiền tố task |
| 3 | Bản nháp có `office_id`, thiết kế thêm `owner_department_id`; S2 và JSON mẫu chưa có văn phòng, trong khi `04` và `06` C4 yêu cầu văn phòng chủ quản | Giữ cả hai: phòng dùng cho quyền, văn phòng dùng cho báo cáo. Thêm văn phòng vào S2 và API |
| 4 | `project_members` và `project_allocations` đều có người và khoảng ngày | `project_allocations` giữ đề xuất và %; duyệt xong mới sinh dòng `project_members` có `allocation_id`. Kết thúc sớm thì sửa cả hai trong một transaction, chỉ một service được ghi |
| 5 | Gán PM cũng là phân bổ (`to-chuc-va-luat-duyet.md` mục 4), nhưng 3.4 làm sau 3.1 | Ở 3.1 ghi PM kèm %, từ ngày, đến ngày. Đến 3.4 mới tính vào trần 100% và xử lý PM khác phòng |
| 6 | `04` hứa `AllocationQueryService`, đề xuất dùng `ProjectQueryService` | Giữ cả hai: `ProjectQueryService` trả dự án, thành viên, PM; `AllocationQueryService` trả % phân bổ. Cập nhật `04` mục 4.2 |
| 7 | `project` đọc `leave` cho S3, S7, S12; `leave` đọc `project` để lấy PM làm người theo dõi | `leave` khai báo SPI để hỏi PM, `project` implement, cùng cách `leave/spi/EmployeeScheduleProvider` ở #27. `docs/01` gợi ý Spring event, nhưng đây là truy vấn đồng bộ nên SPI hợp hơn |
| 8 | `thiet-ke.md` và `giao-dien-api` khác nhau ở vài đường dẫn và mã lỗi, ví dụ `PROJECT_NOT_MEMBER_ON_DAY` (mục 3.6) và `WORKLOG_NOT_MEMBER_ON_DAY` (mục 3.6 của API) | Lấy `giao-dien-api` làm chuẩn |
| 9 | Ví dụ dùng tuần 03/11–09/11/2026, nhưng 03/11/2026 là thứ Ba, tuần bắt đầu ngày 02/11 | Sửa ví dụ; `week_start` có CHECK phải là thứ Hai |

## 5. OT

### 5.1. Tóm tắt

Thiết kế hiện tại (`thiet-ke.md` mục 5.2): PM lập kế hoạch OT theo dự án, nhân viên log OT trong worklog, PM duyệt, lương lấy
OT đã duyệt; bỏ đơn OT ở `06` B2.

Đề xuất: **giữ đơn OT** như `06` B2 và `payroll.md` mục 5 đang ghi, làm thành đơn chung cho mọi nhân viên, dự án là trường
không bắt buộc. PM vẫn tạo được đơn cho thành viên dự án. Worklog vẫn ghi được giờ OT để theo dõi dự án, nhưng không phải
nguồn tính tiền.

### 5.2. Luật cần tuân theo

| Yêu cầu | Nội dung | Ảnh hưởng tới hệ thống |
|---|---|---|
| Đồng ý | Nhân viên đồng ý về thời gian, địa điểm, công việc làm thêm | Đơn có đủ ba nội dung này, lưu lần đồng ý |
| Ngày làm việc | Làm thêm không quá 50% giờ thường trong ngày: 4 giờ với ngày 8 giờ | Chặn khi gửi |
| Ngày nghỉ, lễ, Tết | Không quá 12 giờ một ngày | Chặn khi gửi |
| Tháng | Không quá 40 giờ | Chặn khi gửi |
| Năm | Không quá 200 giờ, một số ngành nghề tới 300 giờ | Chặn khi gửi; đặt trong `PolicySettings` |

Nguồn: [Bộ Tư pháp](https://htpldn.moj.gov.vn/Pages/chi-tiet-tin.aspx?ItemID=207&l=Tuvanphapluat) (30/05/2025),
[hướng dẫn của Sở Nội vụ Hà Nội](https://lsvn.vn/huong-dan-thuc-hien-quy-dinh-ve-to-chuc-lam-them-gio-a163857.html)
(10/2025), [bài cập nhật 2026](https://luatdn.com/tin-tuc/gioi-han-gio-lam-them-2026/). Mức 60 giờ/tháng của Nghị quyết
17/2022 [đã hết hiệu lực](https://daibieunhandan.vn/quy-dinh-lam-them-gio-theo-bo-luat-lao-dong-moi-nhat-10302983.html).

Cần chỉnh theo bảng trên: `payroll.md` mục 5 chưa có trần theo ngày; `thiet-ke.md` mục 5.1 đang ghi "tổng mọi loại ≤ 16 giờ".

### 5.3. Các hệ thống làm thế nào

| Hệ thống | Cách làm | Gắn dự án |
|---|---|---|
| [MISA AMIS](https://amis.misa.vn/159295/tu-dong-nhac-nho-khi-so-gio-lam-them-cua-nhan-vien-den-muc-toi-da-theo-quy-dinh-cua-bo-luat-lao-dong/) | Nhân viên lập đơn, quản lý duyệt, tự cảnh báo khi gần trần 40/200 giờ | Không thấy nhắc |
| [Viindoo](https://viindoo.com/documentation/14.0/vi/applications/human-resources/overtime/make-overtime-approval-requests.html) | Nhân viên tự tạo, quản lý tạo cho cấp dưới, hoặc [đăng ký hàng loạt theo kế hoạch](https://viindoo.com/documentation/14.0/vi/applications/human-resources/overtime/make-overtime-plans.html); duyệt nhiều cấp; có giờ kế hoạch và giờ thực tế | Trường tùy chọn, chỉ hiện khi cài ứng dụng Dự án |
| [Zoho People](https://help.zoho.com/portal/en/kb/people/administrator-guide/attendance-management/settings/articles/overtime-policy-zoho-people-attendance-service) | Lấy giờ từ chấm công; đăng ký trước hoặc khai sau; [quản lý nộp hộ được, giờ duyệt không vượt giờ đã ghi](https://help.zoho.com/portal/en/kb/people/administrator-guide/attendance-management/user-service/articles/submit-overtime-for-approval) | Không thấy nhắc |
| [Odoo](https://www.odoo.com/documentation/19.0/applications/hr/attendances/management.html) | Tính từ chấm công, phải được quản lý duyệt, duyệt được một phần | Không thấy nhắc |
| [BrioHR](https://support.briohr.com/knowledge/enable-manager-pre-approved-overtime-setting-as-hr-admin) | HR hoặc quản lý gán OT trước; OT không có duyệt trước bị loại | Không thấy nhắc |
| [Aanya HR](https://help.aanyahr.com/doc/pre-approve-overtime-in-hris) | OT duyệt trước vẫn đối chiếu chấm công, tính theo mức thấp hơn | Không thấy nhắc |
| [NCC](https://github.com/ncc-erp/ncc-erp-timesheet) | `OverTimeSetting` gồm dự án, ngày, ghi chú, hệ số; OT là dòng timesheet loại `OverTime` đã duyệt | Bắt buộc |

Sáu hệ thống đầu lấy OT từ đơn hoặc chấm công, và trong các trang đã đọc không hệ thống nào bắt buộc gắn dự án.
[EasyHRM](https://easyhrm.vn/tin-tuc/quan-ly-tang-ca-nhan-vien/) mô tả quy trình tương tự: đăng ký, xác nhận đồng ý, kiểm tra
trần và duyệt, đối chiếu chấm công, chuyển lương. NCC gắn OT với dự án và lấy nhật ký công việc làm nguồn ngày công; hệ thống
này lấy chấm công làm nguồn (`06` D6), nên cách của NCC không chuyển sang nguyên vẹn được. Thiết kế hiện tại đã chặt hơn NCC
nhờ thêm người và số giờ tối đa.

### 5.4. So sánh hai hướng

| Tình huống | OT qua kế hoạch và worklog | Đơn OT chung |
|---|---|---|
| Kế toán ở lại chốt sổ, không thuộc dự án | Cần đưa vào một dự án nội bộ, có phân bổ và log worklog | Tạo đơn như bình thường |
| Lan cần An làm thứ Bảy | Lan lập kế hoạch, An log, Lan duyệt | Lan tạo đơn, An đồng ý, Bình duyệt, Lan được báo |
| An không muốn làm | Chưa có bước từ chối | An bấm từ chối |
| Giờ được trả | Theo số nhập tay; lệch chấm công thì cảnh báo | Không vượt giờ duyệt, không vượt giờ chấm công |
| Worklog bị cắt theo `04` mục 6 | Lương không còn nguồn OT, phải quay về đơn OT (`06` D2) | Không ảnh hưởng |
| Việc phải làm | Bảng kế hoạch OT, chặn trần trong worklog, sửa `payroll.md` | Thêm một loại đơn; `payroll.md` chỉ bổ sung trần ngày |

Trong dữ liệu mẫu local, 19/39 người không thuộc phòng phần mềm, nên trường hợp đầu không hiếm. Hướng kế hoạch có ưu điểm là
PM chủ động và OT gắn thẳng dự án; đơn chung giữ cả hai ý này qua trường dự án và việc PM tạo đơn hộ.

### 5.5. Luồng đề xuất

```mermaid
flowchart LR
    A[Tạo đơn OT] --> B{Nhân viên tự tạo?}
    B -->|Không| C[Nhân viên đồng ý hoặc từ chối]
    B -->|Có| D[Kiểm tra trần giờ]
    C -->|Đồng ý| D
    D --> E[Quản lý trực tiếp duyệt]
    E --> F[Làm việc, chấm công]
    F --> G[Tính giờ được trả]
    G --> H[Chốt công, lương]
```

1. **Tạo đơn.** Nhân viên tự tạo, quản lý tạo cho cấp dưới, hoặc PM tạo cho thành viên dự án mình. Đơn gồm ngày, giờ bắt đầu,
   giờ kết thúc, địa điểm, công việc, dự án (không bắt buộc).
2. **Đồng ý.** Người khác tạo thì nhân viên bấm đồng ý hoặc từ chối, hệ thống lưu ai và lúc nào. Tự tạo thì coi như đã đồng ý.
3. **Kiểm tra trần.** Cộng cả đơn đang chờ, giống cách tạm giữ phép. Vượt trần thì chặn khi gửi như `payroll.md` mục 5, gần
   trần thì cảnh báo.
4. **Duyệt.** Quản lý trực tiếp của nhân viên duyệt. Đơn có dự án thì PM là người theo dõi (`approval.md` 2.3).
5. **Tính giờ được trả.** Không vượt giờ đã duyệt và không vượt giờ có trong chấm công. Hệ số theo loại ngày từ lịch văn phòng,
   người dùng không chọn.
6. **Việc khẩn.** Cho tạo đơn sau khi làm, trong số ngày theo tham số, vẫn phải có chấm công.

Dòng OT trong worklog, nếu giữ, chỉ để biết giờ của dự án. Lệch với đơn đã duyệt thì cảnh báo PM.

### 5.6. Đã kiểm tra trong code (`main` tại `c20737a`)

- `ApprovalType` chưa có loại OT. Cần thêm loại và handler, cùng cách đơn WFH ở #27.
- `SubmitApproval.subjectEmployeeId` đã có: Lan tạo đơn cho An thì `DIRECT_MANAGER` tính theo An, tức là Bình.
- Người được đề xuất không duyệt đơn về chính mình (README `approval` mục 3), nên bước đồng ý nằm **trước** khi gửi duyệt,
  không phải một bước trong bộ máy duyệt.
- Bình tạo đơn hộ An thì Bình vừa là người tạo vừa là người duyệt, theo luật không tự duyệt thì đơn đẩy lên cấp trên.
  Cần Cường xác nhận cách xử lý này.
- `TimesheetCalculator` vẫn tính số phút làm cho ngày `OFF` và `HOLIDAY`; `OfficeCalendarService.isHoliday` đã ghi dùng cho
  hệ số OT. Chưa chạy thử chấm công vào ngày nghỉ.

### 5.7. Câu hỏi còn mở

| # | Câu hỏi | Gợi ý |
|---|---|---|
| 1 | Người duyệt là quản lý trực tiếp hay trưởng phòng | Quản lý trực tiếp, giống đơn nghỉ; đổi được bằng quy tắc duyệt |
| 2 | OT làm từ xa, không có chấm công ở văn phòng | Chấm công web như ngày WFH |
| 3 | Quên chấm công ngày OT | Dùng giải trình công ở `06` B2 |
| 4 | Số ngày được tạo đơn muộn | Tham số, ví dụ 3 ngày |
| 5 | Đăng ký hàng loạt | Để sau; khi làm thì sinh nhiều đơn như Viindoo |
| 6 | OT ban đêm | `payroll.md` chưa có; [thực tế có phân loại riêng](https://easyhrm.vn/tin-tuc/quan-ly-tang-ca-nhan-vien/). Trường quyết có làm không |

## 6. Chia việc và thứ tự

| Phần | Người làm |
|---|---|
| Dự án, thành viên, phân bổ, `ProjectAccessService`, `ProjectQueryService` | Quang |
| `work_items` (task chung và task cụ thể), tổng quan dự án, Việc của tôi | Quang. Mục 11 file nghiên cứu ghi Trường, mục 8 `thiet-ke.md` ghi Quang; đề xuất theo mục 8 |
| Worklog, nộp tuần, duyệt tuần, đối chiếu chấm công | Trường |
| Đơn OT và phần sang lương | Trường |

| Thời gian (dự kiến) | Quang | Trường |
|---|---|---|
| Đến 08/11 | Demo; thống nhất tài liệu này | Review tài liệu này |
| 09–15/11 | 3.1+3.2 (trễ so với hạn 08/11), trang `/projects`, 3.4, bảng `work_items` có task chung | Đơn OT |
| 16–22/11 | Task cụ thể, tổng quan dự án, Việc của tôi, 1.7 | Worklog, 2.6 |
| **22/11** | Kiểm tra tiến độ: có làm board và phần còn lại của mức B không | Như bên trái |
| 23–29/11 | 3.6; board nếu còn thời gian | 2.7+2.8, 2.9 |

Đơn OT nên làm trước worklog vì lương cần nó và worklog có thể bị cắt. Trường chỉnh cột của mình theo lịch thực tế.

**Cách làm nhánh:** theo `docs/02`, nhánh tách từ `main` và PR vào `main`. Đề xuất nhánh này chỉ giữ tài liệu, thống nhất xong
thì PR vào `main`. Code làm ở `quangnn/feature/project`, `truongnd/feature/worklog`, PR nhỏ vào `main`, không dùng nhánh tích
hợp như `thiet-ke.md` mục 7 đề xuất. Migration mỗi người đặt ngày khác nhau, giữ như mục 7.

## 7. Tài liệu cần cập nhật khi chốt

| Tài liệu | Cần sửa |
|---|---|
| `00` mục Task/worklog | Ghi mức đã chốt |
| `04` | Bỏ worklog khỏi "Không làm"; thêm mã việc cho task, worklog, đơn OT; mục 4.2 thêm `ProjectQueryService` |
| `06` B2 | Đơn OT là nguồn chính, bỏ "(nếu chưa làm B4)" |
| `06` B4 | Sửa "Ngoài phạm vi" theo mức đã chốt; OT không lấy từ worklog |
| `06` C4 | Người tạo dự án; `project_tasks` đổi thành `work_items` |
| `06` D2, D6 | Sửa phần nhật ký dùng cho OT |
| `payroll.md` mục 5 | Thêm trần theo ngày |
| `thiet-ke.md`, `giao-dien-api` | Mục 2 (dòng đơn OT, lương), 3.2, 3.3, 5.1, 5.2; S2, S3, S10 |

## 8. Ý kiến về các quyết định trong mục 8 của `thiet-ke.md`

| # | Câu hỏi | Ý kiến |
|---|---|---|
| 1 | Mở phạm vi tới mức B | Làm mức A+ (mục 2); mức B xem lại ở mốc 22/11; mức C chỉ khi dư thời gian |
| 2 | Bảng quyền cố định | Đồng ý |
| 3 | HR không đọc nội dung việc | Đồng ý |
| 4 | Không ai sửa giờ người khác | Đồng ý |
| 5 | Duyệt worklog ở module riêng, mở khóa qua `ApprovalService` | Đồng ý; Cường xác nhận phần mở khóa |
| 6 | OT qua kế hoạch và worklog | Đề xuất khác (mục 5) |
| 7 | Tự nộp tuần | Đồng ý, không tự duyệt |
| 8 | Thành viên = phân bổ đã duyệt + quan sát | Đồng ý, thêm dòng PM (mục 4 điểm 5) |
| 9 | Không có co-PM | Đồng ý |
| 10 | Chia việc | Đồng ý; thêm đơn OT cho Trường (mục 6) |

## 9. Nguồn tham khảo

Truy cập ngày 06/11/2026.

**Luật lao động:**
[Bộ Tư pháp](https://htpldn.moj.gov.vn/Pages/chi-tiet-tin.aspx?ItemID=207&l=Tuvanphapluat),
[Sở Nội vụ Hà Nội qua LSVN](https://lsvn.vn/huong-dan-thuc-hien-quy-dinh-ve-to-chuc-lam-them-gio-a163857.html),
[Đại biểu Nhân dân](https://daibieunhandan.vn/quy-dinh-lam-them-gio-theo-bo-luat-lao-dong-moi-nhat-10302983.html),
[luatdn.com](https://luatdn.com/tin-tuc/gioi-han-gio-lam-them-2026/),
[EasyHRM](https://easyhrm.vn/tin-tuc/quy-dinh-ve-lam-them-gio-2026/).

**OT trong phần mềm:**
[MISA AMIS](https://amis.misa.vn/159295/tu-dong-nhac-nho-khi-so-gio-lam-them-cua-nhan-vien-den-muc-toi-da-theo-quy-dinh-cua-bo-luat-lao-dong/),
[Viindoo: đề nghị](https://viindoo.com/documentation/14.0/vi/applications/human-resources/overtime/make-overtime-approval-requests.html),
[Viindoo: kế hoạch](https://viindoo.com/documentation/14.0/vi/applications/human-resources/overtime/make-overtime-plans.html),
[Zoho People: chính sách](https://help.zoho.com/portal/en/kb/people/administrator-guide/attendance-management/settings/articles/overtime-policy-zoho-people-attendance-service),
[Zoho People: nộp và duyệt](https://help.zoho.com/portal/en/kb/people/administrator-guide/attendance-management/user-service/articles/submit-overtime-for-approval),
[Odoo](https://www.odoo.com/documentation/19.0/applications/hr/attendances/management.html),
[BrioHR](https://support.briohr.com/knowledge/enable-manager-pre-approved-overtime-setting-as-hr-admin),
[Aanya HR](https://help.aanyahr.com/doc/pre-approve-overtime-in-hris),
[EasyHRM: quy trình](https://easyhrm.vn/tin-tuc/quan-ly-tang-ca-nhan-vien/),
[mã nguồn NCC](https://github.com/ncc-erp/ncc-erp-timesheet) (`Timesheet.Core/Entities/OverTimeSetting.cs`,
`Timesheet.Application/APIs/OverTimeHours/OverTimeHourAppService.cs`).

**Quyền và vai trò trong dự án:**
[Jira: quyền toàn cục](https://support.atlassian.com/jira-cloud-administration/docs/what-are-global-permissions-and-what-do-they-do/),
[Jira: vai trò](https://support.atlassian.com/jira-software-cloud/docs/next-gen-permissions/),
[Jira: mức truy cập](https://support.atlassian.com/jira-software-cloud/docs/manage-how-people-access-your-team-managed-project),
[Jira: Browse projects](https://confluence.atlassian.com/jirasoftwarecloud/how-can-i-restrict-users-access-to-a-specific-project-on-my-jira-site-1384126342.html),
[Asana](https://www2.asana.com/guide/help/permissions/project-permissions),
[Odoo](https://www.odoo.com/documentation/19.0/applications/services/project/project_management.html),
[Trello](https://support.atlassian.com/trello/docs/changing-permissions-on-a-board/),
[kiểm soát thay đổi lịch dự án](https://pmstudycircle.com/schedule-baseline/).

**Theo dõi tiến độ:**
[Jira Summary](https://support.atlassian.com/jira-software-cloud/docs/what-is-the-summary-view/) (bản mới đang beta),
[Microsoft Planner](https://support.microsoft.com/en-us/office/view-charts-of-your-plan-s-progress-7fee6495-d9c3-489a-8ae4-345804d2035c),
[Asana](https://asana.com/resources/dashboards) (bài 2020),
[Linear](https://linear.app/docs/project-graph),
[Odoo 17](https://www.odoo.com/documentation/17.0/applications/services/project/project_dashboard.html).

**Giới hạn của phần tham khảo:**

- Phần luật lấy từ trang của cơ quan nhà nước và trang tổng hợp, chưa đọc được toàn văn Bộ luật Lao động và Nghị định
  145/2020. Cần đối chiếu văn bản gốc trước khi ghi vào chính sách.
- Trang Asana về quyền và trang kiểm soát thay đổi chỉ đọc qua đoạn trích của công cụ tìm kiếm.
- "Không thấy nhắc" nghĩa là trang đã đọc không đề cập, không khẳng định hệ thống đó không có.
- Không tìm được tài liệu công khai về OT của Base và 1Office.
- Với NCC mới đọc phần cấu hình và tính OT, chưa kiểm tra họ có chặn log OT khi thiếu cấu hình hay không.
