# Đề xuất: dự án, task và worklog (hướng "Jira gọn" trong hệ thống)

> **Bản thống nhất từ 07/11/2026 là [`dieu-phoi-cong-viec.md`](dieu-phoi-cong-viec.md).** File này giữ lại phần nghiên cứu và phần sau demo.

> Viết cho: Trường và Quang, trước khi code nhánh `feature/project-tasks-worklog`.
> Trạng thái: **nghiên cứu, chưa code** (03/11/2026). Phần **phân tích giao diện, phân quyền và ảnh hưởng tới hệ
> thống hiện tại** ở [`du-an-task-worklog-thiet-ke.md`](du-an-task-worklog-thiet-ke.md); danh sách quyết định cần chốt
> đầy đủ ở mục 8 của file đó (thay cho mục 10 dưới đây).
> Luồng màn hình theo vai trò, phác thảo từng màn và thiết kế API: [`du-an-task-worklog-giao-dien-api.md`](du-an-task-worklog-giao-dien-api.md).
> Liên quan: `00` mục 3.2, `04` (3.1, 3.2, 3.4, 3.6, AI-3, 3.3+3.5), `06` B4, C4–C8,
> `research_notes/Luồng nghiệp vụ HRM tham khảo/ncc_erp.md` mục 2, 5.

## 1. Tóm tắt

- **Không làm lại Jira.** Jira mạnh ở luồng làm việc của đội phần mềm (board, sprint, workflow tùy biến, JQL,
  automation, tích hợp Git). Làm lại phần này tốn nhiều công mà không phải điểm mạnh của đồ án HRM.
- **Làm phần Jira yếu hoặc phải trả tiền**, và phần đó nối thẳng vào nhân sự:
  1. **Worklog có duyệt, khóa theo kỳ**, đi vào OT, lương, KPI. Jira chỉ có ô "time spent", không duyệt, không khóa
     (phải mua thêm Tempo).
  2. **Năng lực thật của từng người** = giờ làm theo lịch − ngày nghỉ đã duyệt − phân bổ ở dự án khác. Jira
     Plans tính capacity theo đội, theo story point, và chỉ có ở gói Premium.
  3. **Phân bổ % theo dự án có duyệt** (C5) và **cảnh báo quá tải** từ dữ liệu thật.
  4. **Chỉ số cho AI gợi ý phân bổ** (AI-3): dùng được vì có cả kỹ năng, lịch nghỉ, chấm công, worklog trong một
     hệ thống.
- **Task chỉ ở mức đủ** để gắn worklog và đo tiến độ: task có người làm, ước lượng, trạng thái cố định, hạn chót.
  Không làm sprint, board kéo thả nhiều cột tùy biến, workflow tùy biến hay JQL.
- **Phương án dự phòng**: không tự làm task mà **kéo worklog từ Jira** qua REST API. Xem [mục 7](#7-phương-án-tích-hợp-jira-thật).

## 2. Jira có những gì

Bản đồ tính năng của Jira Cloud (Jira Software), gom theo nhóm. Cột cuối là gợi ý cho đồ án.

| Nhóm | Tính năng chính | Đưa vào hệ thống? |
|---|---|---|
| **Công việc** | Loại công việc (Epic, Story, Task, Bug, Sub-task), cha–con, trường tùy biến, nhãn, component, liên kết "chặn / bị chặn / trùng", đính kèm, bình luận, @nhắc tên, người theo dõi | **Một phần:** task 2 cấp (task, việc con), liên kết "chặn" để làm phụ thuộc, bình luận. Không có trường tùy biến |
| **Luồng trạng thái** | Workflow tùy biến theo dự án: trạng thái, bước chuyển, điều kiện, kiểm tra, hành động sau chuyển | **Không tùy biến:** cố định `TODO → IN_PROGRESS → IN_REVIEW → DONE` (+ `CANCELLED`) |
| **Board** | Scrum (backlog, sprint, mục tiêu sprint), Kanban (giới hạn WIP), lọc nhanh, swimlane | **Tối giản:** một board Kanban 4 cột theo trạng thái cố định. Sprint: không (hoặc để mở rộng) |
| **Ước lượng** | Story point; thời gian: ước lượng ban đầu, đã làm, còn lại | **Có, theo giờ** (không dùng story point): nối được với giờ làm, lương, năng lực |
| **Time tracking** | Ghi worklog trên từng việc (thời điểm, thời lượng, ghi chú), báo cáo thời gian | **Có và làm sâu hơn Jira:** duyệt, khóa kỳ, OT, tính phí (mục 4) |
| **Lập kế hoạch** | Timeline (lộ trình) 1 dự án; **Plans** (Advanced Roadmaps): nhiều dự án, phụ thuộc, capacity đội, kịch bản | **Một phần:** timeline theo hạn chót + phụ thuộc "chặn"; **năng lực từng người** (mục 6) thay cho capacity đội |
| **Phát hành** | Version / release, release notes, Git/CI deploy | **Không** |
| **Báo cáo** | Burndown, burnup, velocity, sprint report, cumulative flow, control chart, time tracking report, dashboard + gadget | **Một phần:** tiến độ dự án (ước lượng vs thực tế), giờ theo người / dự án / task, mức sử dụng, chậm hạn |
| **Tìm kiếm** | JQL, bộ lọc lưu, đăng ký email | **Không** (bộ lọc cố định trên màn hình) |
| **Tự động hóa** | Rule: khi X thì Y (chuyển trạng thái, gán người, gửi tin) | **Không**, chỉ vài luật cứng (nhắc log giờ, cảnh báo quá tải) |
| **Phân quyền** | Permission scheme, vai trò theo dự án, bảo mật theo việc, quyền theo nhóm | **Có, theo vai trò trong dự án** (PM / thành viên / quan sát) + phạm vi dữ liệu sẵn có |
| **Thông báo, tích hợp** | Email, Slack / Teams, Git (Bitbucket, GitHub), Confluence | Thông báo trong hệ thống (1.7 của Quang); không tích hợp Git |
| **AI** | Rovo, Atlassian Intelligence: tóm tắt, viết mô tả, tìm kiếm ngôn ngữ tự nhiên | **Khác hướng:** AI của mình gợi ý phân bổ và cảnh báo rủi ro dựa trên dữ liệu nhân sự (mục 8) |
| **Marketplace** | Tempo Timesheets / Planner, BigPicture (Gantt), capacity app... | Là bằng chứng các nhu cầu ở mục 4 phải mua thêm |

## 3. Bản Free bị giới hạn gì

Số liệu từ trang so sánh chính thức của Atlassian ([Explore Jira Cloud plans][plans]), đọc ngày 03/11/2026.

| | Free | Standard | Premium |
|---|---|---|---|
| Số người | Tối đa **10** | Tới 100.000 | Tới 100.000 |
| Lưu trữ file | **2 GB** | 250 GB | Không giới hạn |
| Tự động hóa | **150 bước** cho cả gói | 400 bước / người / tháng | 750 bước / người / tháng |
| Roadmap | Cơ bản (1 dự án) | Cơ bản | **Nâng cao (Plans)** |
| Phân quyền, vai trò | **Bị giới hạn** | Phân quyền nâng cao, vai trò | như Standard |
| Nhật ký thay đổi (audit log) | **Không** | Có | Có |
| SLA uptime | Không | Không | 99,9% |
| Hỗ trợ | Cộng đồng | Giờ hành chính | 24/7 |

Những điểm bị khóa có ảnh hưởng thật với một công ty như NCC:

- **Quá 10 người** là phải trả tiền. Công ty ~1.000 người không dùng được Free.
- **Không phân quyền được**: ở Free, mọi người có quyền vào Jira đều tương đương quản trị của mọi dự án
  ([Atlassian Community][free-perm]). Không giấu được dự án của khách hàng này với người dự án khác.
- **Plans (nhiều dự án, phụ thuộc chéo, capacity đội) chỉ có ở Premium** ([capacity & velocity][capacity]).
  Capacity tính theo đội và theo story point, không biết ai nghỉ phép ngày nào nếu không khai tay.
- **Worklog không có duyệt, không khóa kỳ, không có giá tính phí**: phải mua Tempo, khoảng 10 USD / người / tháng
  trên giá Jira ([ClickUp review][tt-review]). Worklog của Jira là nhập tay, đúng sai tùy kỷ luật đội
  ([Atlassian Community][tt-guide]).
- **Không có nhật ký thay đổi** ở Free: không biết ai sửa giờ của ai.

## 4. Hiện trạng ở NCC (tool Timesheet) và chỗ hở

Theo mã nguồn `ncc-erp-timesheet` và `ncc-erp-project` (`ncc_erp.md` mục 2, 5):

- **Timesheet chỉ có "dự án × loại việc"**: `MyTimesheet` gắn với `ProjectTask` = dự án + task **chung**
  (`Task { Name, TaskType: CommonTask / OrtherTask }`, `ProjectTask.Billable`). Không có việc cụ thể kiểu
  "PROJ-123 sửa lỗi đăng nhập".
- Luồng: nhân viên log phút theo ngày (`Normal` / `OverTime`, `IsCharged`) → **nộp theo tuần** → **PM dự án
  duyệt / từ chối** → **khóa theo tuần, tháng** → mở khóa phải xin và **bị phạt tiền** → giờ đã duyệt sang lương.
- Tool Project có phân bổ % (`ProjectUser.AllocatePercentage`), yêu cầu nguồn lực, báo cáo tuần của PM
  (`PMReport`: tổng giờ thường, OT, sức khỏe dự án).
- **Việc chi tiết vẫn nằm trên Jira.** Hệ quả:
  - Nhập hai lần: log giờ trên Jira (nếu có) và log lại trên Timesheet.
  - Không nối được ước lượng của việc với giờ thật: biết "tuần này A làm 40 giờ cho dự án X" nhưng không biết làm
    việc gì, có vượt ước lượng không.
  - Phân bổ % (kế hoạch) và giờ log (thực tế) nằm ở hai tool; quá tải chỉ thấy khi PM tự cộng.

Đồ án **không phạt tiền** khi mở khóa (BLLĐ 2019 Điều 127, cùng lý do không phạt đi muộn).

## 5. Đề xuất phạm vi: ba mức

| Mức | Gồm | Ước lượng | Khi nào chọn |
|---|---|---|---|
| **A. Tối thiểu** (đúng `06` B4) | Dự án + thành viên (C4), task **chung** của dự án (như NCC), worklog theo ngày, nộp tuần, PM duyệt, khóa kỳ, OT có duyệt sang lương | 4–5 ngày | Nếu trễ hạn: vẫn đủ cho lương, dashboard |
| **B. Đề xuất** | A + **việc cụ thể** (task 2 cấp, người làm, ước lượng giờ, hạn, trạng thái cố định, phụ thuộc "chặn"), board Kanban 4 cột, tiến độ "ước lượng vs thực tế", **năng lực từng người**, cảnh báo quá tải | +5–6 ngày | Mặc định nếu hai người cùng làm |
| **C. Mở rộng** | B + sprint đơn giản, Gantt theo hạn và phụ thuộc, nhập worklog từ Jira (mục 7), báo cáo tính phí cho khách | +4–6 ngày | Chỉ khi B xong trước M5 |

### 5.1. Nên đưa vào (mức B)

| # | Tính năng | Vì sao |
|---|---|---|
| 1 | Dự án: mã, tên, loại (theo giờ / trọn gói / ODC / sản phẩm / đào tạo / nội bộ), có tính phí không, PM, thời gian | Đã có trong `06` C4 |
| 2 | Thành viên và vai trò trong dự án (PM, thành viên, quan sát) | Phân quyền theo dự án mà Jira Free không có |
| 3 | Phân bổ % theo khoảng thời gian, có duyệt, chặn vượt 100% | `06` C5, là "kế hoạch" để so với worklog |
| 4 | Task: tiêu đề, mô tả, cha (1 cấp con), người làm, **ước lượng giờ**, hạn, ưu tiên, trạng thái cố định, liên kết "chặn" | Đủ để worklog có chỗ gắn và đo tiến độ |
| 5 | Board Kanban 4 cột (chỉ PM và người làm được kéo) | Màn hình demo dễ hiểu; không cần cấu hình |
| 6 | Worklog: ngày, giờ, task (hoặc task chung), loại (thường / OT), tính phí, ghi chú | Nguồn "thực tế" cho mọi chỉ số |
| 7 | Nộp tuần → PM duyệt / trả lại (lý do) → khóa kỳ; sửa sau khóa phải xin mở, có lý do và lưu vết | Học NCC, bỏ phạt tiền |
| 8 | Đối chiếu worklog với giờ có mặt (bảng công): cảnh báo, **không chặn** | `06` B4 đã nêu |
| 9 | Năng lực từng người, mức sử dụng, cảnh báo quá tải, người chưa có dự án | Điểm khác biệt chính so với Jira |
| 10 | Nhắc log giờ (cuối ngày / cuối tuần chưa nộp) | Thay automation của Jira bằng một luật cứng |

### 5.2. Khó đưa vào hoặc không nên làm

| Tính năng Jira | Lý do bỏ |
|---|---|
| Workflow tùy biến, trường tùy biến, loại việc tùy biến | Cần bộ máy cấu hình + giao diện động: tốn công, khó test, ít giá trị cho HRM |
| JQL, bộ lọc lưu | Viết parser ngôn ngữ truy vấn; bộ lọc cố định là đủ |
| Automation tùy biến | Rủi ro bảo mật và vòng lặp; dùng vài luật cứng |
| Sprint đầy đủ (velocity, burndown theo point, mang việc sang sprint sau) | Gắn với Scrum của đội phần mềm; không phục vụ lương / KPI. Để mức C |
| Story point | Không quy đổi được sang giờ, lương, năng lực; dùng giờ |
| Release / version, tích hợp Git / CI | Ngoài miền nhân sự |
| Board kéo thả nhiều đội, swimlane, WIP | Chi phí giao diện cao, ít điểm khi bảo vệ |
| Gantt kéo thả có tự dời lịch theo phụ thuộc | Thuật toán lịch + giao diện phức tạp; chỉ hiển thị timeline tĩnh ở mức C |
| Đính kèm file trên task | Có module file sẵn nhưng phát sinh quyền xem; để sau |

## 6. Nối với các phần khác của hệ thống

| Phần | Worklog / task ảnh hưởng thế nào | Luật đề xuất |
|---|---|---|
| **Chấm công, bảng công** (B5, Trường) | Không thay chấm công. Dùng để **đối chiếu**: tổng giờ log ngày ≈ giờ có mặt | Lệch quá ngưỡng (tham số) thì cảnh báo cho nhân viên và PM. Ngày nghỉ cả ngày đã duyệt **không cho log** giờ thường |
| **Lương** (B6–B8, Trường) | **OT** lấy từ worklog loại OT **đã duyệt** (thay vì đơn OT riêng) | Giờ thường **không** quyết định lương tháng (lương theo công). Chỉ OT đã duyệt và trước khi khóa kỳ lương mới vào lương |
| **Nghỉ phép** (B2, B3) | Năng lực = giờ theo lịch − nghỉ đã duyệt | `LeaveQueryService.approvedLeaveDays` đã có |
| **Phân bổ** (C5, Quang) | Kế hoạch (% phân bổ) vs thực tế (giờ log) | Mức sử dụng = giờ log / giờ năng lực; lệch phân bổ > ngưỡng thì cảnh báo PM |
| **Dashboard** (C6, Quang) | Utilization, bench, tỉ lệ giờ tính phí, quá tải, việc trễ hạn | Tính bằng luật, không dùng AI (`04` mục 5.3) |
| **KPI** (C7, Quang) | Gợi ý chỉ tiêu định lượng: đúng hạn, sai số ước lượng, tỉ lệ nộp worklog đúng hạn | **Chỉ là gợi ý cho người chấm**, không tự cộng vào điểm; không dùng số giờ log làm KPI (khuyến khích log khống) |
| **Duyệt** (A3, Cường) | Nộp worklog tuần có thể đi qua `ApprovalService` (loại mới `WORKLOG_WEEK`, người duyệt `SPECIFIC` = PM dự án) | Hoặc duyệt trực tiếp trong module (như NCC) nếu số lượng lớn; cần chốt (mục 10) |
| **Kỹ năng** (3.9, Quang) | Gắn kỹ năng cần cho task / dự án | Đầu vào AI-3 |

### 6.1. Năng lực từng người (thứ Jira Free không có)

```
giờ_năng_lực(người, tuần) = Σ ngày làm việc theo lịch văn phòng × 8 giờ
                            − giờ nghỉ đã duyệt (cả ngày 8, nửa ngày 4)
giờ_đã_cam_kết(người, tuần) = Σ_dự án (% phân bổ × giờ_năng_lực)          (kế hoạch, C5)
giờ_còn_trống(người, tuần)  = giờ_năng_lực − Σ ước lượng còn lại của task đang làm có hạn trong tuần
mức_sử_dụng(người, kỳ)      = giờ log đã duyệt / giờ_năng_lực                (thực tế)
```

Nguồn: lịch văn phòng (`OfficeCalendarService`), nghỉ phép (`LeaveQueryService`), phân bổ, task, worklog.
Tất cả đã hoặc sắp có trong hệ thống; đây là chỗ một hệ thống HRM làm tốt hơn Jira.

## 7. Phương án tích hợp Jira thật

Nếu công ty vẫn giữ Jira cho việc chi tiết (như NCC hiện tại):

- **Kéo dữ liệu, không ghi ngược.** Jira Cloud có REST API cho tìm việc (JQL) và worklog của việc; định kỳ kéo
  worklog đã thay đổi về, ghép người theo email công việc, ghép dự án theo mã.
- Worklog kéo về vào trạng thái **nháp**; nhân viên vẫn nộp tuần và PM vẫn duyệt trong hệ thống (Jira không có
  bước duyệt).
- **Rủi ro:** cần token API của công ty; bản Free giới hạn 10 người nên demo được nhưng không đại diện thật;
  ghép người / dự án sai; dữ liệu Jira sửa sau khi đã khóa kỳ. Chi tiết endpoint và giới hạn gọi API **cần kiểm
  chứng** trước khi hứa.
- Đề xuất: chỉ làm ở mức C, sau khi mức B chạy.

## 8. Chỉ số cho AI điều phối nhân sự (AI-3)

Nguyên tắc giữ nguyên (`00` mục 8, `04` mục 5.3): AI **xếp hạng và giải thích**, không tự tạo phân bổ.

| Chỉ số | Cách tính | Dùng để |
|---|---|---|
| Giờ còn trống trong khoảng cần | mục 6.1, theo tuần | Lọc người không đủ thời gian |
| Độ khớp kỹ năng | kỹ năng cần của dự án / task vs kỹ năng đã khai và đã xác nhận (3.9) | Điểm chính |
| Kinh nghiệm thực tế với kỹ năng | tổng giờ log đã duyệt trên task có gắn kỹ năng đó, 6–12 tháng gần nhất | Phân biệt "khai có" với "đã làm" |
| Tỉ lệ đúng hạn | task xong trước hạn / task có hạn | Tham khảo, trọng số thấp |
| Sai số ước lượng | (giờ thực tế − ước lượng) / ước lượng, theo người hoặc loại việc | PM chỉnh ước lượng; **không** dùng để chấm điểm người |
| Mức sử dụng gần đây | mục 6.1, 4–8 tuần | Tránh dồn việc vào người đã quá tải |
| Số dự án đang tham gia | đếm phân bổ đang hiệu lực | Hạn chế chuyển ngữ cảnh |
| Ngày nghỉ sắp tới | `LeaveQueryService` | Cảnh báo "người này nghỉ 3 ngày trong tuần đầu" |

Rủi ro: worklog nhập tay nên có thể sai; tỉ lệ đúng hạn phụ thuộc người đặt hạn. AI phải ghi rõ chỉ số nào làm
nên xếp hạng để PM tự đánh giá.

## 9. Mô hình dữ liệu nháp (mức B)

Chỉ để hai người thống nhất trước khi viết migration. Tên bảng theo quy ước hiện có.

| Bảng | Cột chính | Ghi chú |
|---|---|---|
| `projects` | `code` (UK), `name`, `type`, `billable`, `office_id`, `pm_employee_id`, `start_date`, `end_date`, `status` | C4 |
| `project_members` | `project_id`, `employee_id`, `role` (PM / MEMBER / OBSERVER), `from`, `to` | Ai được log, ai được duyệt |
| `project_allocations` | `project_id`, `employee_id`, `percent`, `from`, `to`, `approval_request_id`, `status` | C5, chặn tổng > 100% |
| `work_items` | `project_id`, `key` (vd `HRM-12`), `parent_id`, `title`, `description`, `assignee_id`, `status`, `priority`, `estimate_minutes`, `remaining_minutes`, `due_date`, `is_common` | `is_common = true`: task chung kiểu NCC (họp, đào tạo) |
| `work_item_links` | `from_id`, `to_id`, `type` (BLOCKS) | Phụ thuộc |
| `work_item_skills` | `work_item_id` hoặc `project_id`, `skill_id` | Cho AI-3 |
| `worklogs` | `employee_id`, `project_id`, `work_item_id`, `work_date`, `minutes`, `kind` (NORMAL / OVERTIME), `billable`, `note`, `status` (DRAFT / SUBMITTED / APPROVED / REJECTED), `week_start` | Unique mềm: không quá 24 giờ / ngày |
| `worklog_weeks` | `employee_id`, `project_id`, `week_start`, `status`, `submitted_at`, `decided_by`, `decided_at`, `comment` | Một lần nộp / duyệt cho cả tuần của một dự án |
| `worklog_unlocks` | `employee_id`, `from`, `to`, `reason`, `approved_by` | Sửa sau khi khóa |

Tham số (`policy_settings`): `worklog.lock_after_days`, `worklog.max_minutes_per_day`,
`worklog.presence_mismatch_minutes`, `worklog.reminder_time`.

## 10. Điểm cần chốt

| # | Điểm | Đề xuất |
|---|---|---|
| 1 | `00` và `04` đang ghi "không làm Jira", "task/worklog ở mức đủ". Có mở phạm vi tới mức B không | Có, nhưng **không** làm sprint, workflow tùy biến, JQL (mục 5.2). Sửa `00` mục 3.2, `04` thêm mã việc |
| 2 | Ai làm phần nào | Quang: dự án, thành viên, phân bổ, task, board, dashboard (C4, C5, C6). Trường: worklog, nộp / duyệt / khóa, đối chiếu chấm công, OT sang lương (B4). AI-3: Quang, dùng chỉ số mục 8 |
| 3 | Duyệt worklog tuần qua `ApprovalService` hay duyệt ngay trong module | Trong module (PM duyệt hàng loạt nhiều người / tuần); chỉ "mở khóa" đi qua `ApprovalService` |
| 4 | Đơn OT riêng (B2) hay OT lấy từ worklog | Lấy từ worklog OT đã duyệt; bỏ đơn OT riêng |
| 5 | Ngày nghỉ cả ngày có cho log giờ không | Không cho log giờ thường; OT thì cho (có duyệt) |
| 6 | Có làm tích hợp Jira thật (mục 7) | Chỉ ở mức C, sau M5 |
| 7 | Hạn | Mức A trước M4 (15/11) là không kịp; mục tiêu mức B trước M5 (29/11), cắt về mức A nếu trễ (`04` mục 6) |

## 11. Thứ tự làm gợi ý (nhánh `feature/project-tasks-worklog`)

1. Chốt mục 10 (họp 30 phút), sửa `00`, `04`, `06` B4 / C4 cho khớp.
2. Migration + entity: `projects`, `project_members`, `project_allocations` (Quang) và `work_items`, `worklogs`,
   `worklog_weeks` (Trường), cùng một PR nếu làm chung nhánh.
3. Service public: `ProjectQueryService` (ai là PM, thành viên), `WorklogQueryService` (giờ đã duyệt theo người /
   dự án / kỳ) để dashboard, lương, AI dùng.
4. API + màn hình: dự án, board, worklog tuần, duyệt tuần; sau đó năng lực và cảnh báo.
5. Seed: dự án, task, worklog 3 tháng cho 1.000 người (đi cùng seed 0.5).

## Nguồn

- [Explore Jira Cloud plans — Atlassian Support][plans] (bảng so sánh Free / Standard / Premium / Enterprise)
- [Why can't I change the user permissions in my Free account — Atlassian Community][free-perm]
- [What are capacity and velocity in your plan — Atlassian Support][capacity]
- [Jira time estimates and time tracking — Atlassian Community][tt-guide]
- [Logging work on issues — Atlassian Documentation](https://confluence.atlassian.com/jirasoftware/logging-work-on-issues-1688902964.html)
- [Jira Time Tracking Review — ClickUp][tt-review] (bên thứ ba, có tính quảng cáo)
- [Jira Premium — Atlassian](https://www.atlassian.com/software/jira/premium)
- [Jira Free plan limits — ONES](https://ones.com/blog/ones-solutions/jira-free-pricing-what-you-get-and-key-limitations/) (bên thứ ba, đối thủ của Jira; chỉ dùng để đối chiếu)
- Mã nguồn NCC: `research_notes/Luồng nghiệp vụ HRM tham khảo/ncc_erp.md` mục 2, 5

[plans]: https://support.atlassian.com/jira-cloud-administration/docs/explore-jira-cloud-plans/
[free-perm]: https://community.atlassian.com/t5/Jira-articles/Why-Can-t-I-Change-the-User-Permissions-in-my-Free-Account/ba-p/2873718
[capacity]: https://support.atlassian.com/jira-software-cloud/docs/what-are-capacity-and-velocity-in-advanced-roadmaps
[tt-guide]: https://community.atlassian.com/forums/Jira-Cloud-Admins-articles/Jira-Time-estimates-and-time-tracking/ba-p/1691681
[tt-review]: https://clickup.com/learn/topic/project-management/tools/jira/time-tracking/
