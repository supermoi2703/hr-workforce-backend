# Luồng màn hình và thiết kế API: dự án, việc, worklog

> **Bản thống nhất từ 07/11/2026 là [`dieu-phoi-cong-viec.md`](dieu-phoi-cong-viec.md).** File này giữ lại phần nghiên cứu và phần sau demo.

> Viết cho: Trường và Quang. Đọc sau [`du-an-task-worklog.md`](du-an-task-worklog.md) (nghiên cứu) và
> [`du-an-task-worklog-thiet-ke.md`](du-an-task-worklog-thiet-ke.md) (phân quyền, ảnh hưởng hệ thống).
> Trạng thái: **nháp để bàn, chưa code** (03/11/2026). Phạm vi: mức B (mục 5 file nghiên cứu).
>
> Cách đọc: mục 1 là luồng theo từng vai trò; mục 2 là từng màn (phác thảo, thông tin cần hiện, lấy từ đâu, thao tác,
> API); mục 3 là API suy ra từ các màn; mục 4 là bảng màn × API để chia việc.

## 1. Luồng theo vai trò

Ký hiệu màn: **S1–S13** (mục 2). Màn đã có của hệ thống: **E1** lịch tháng `/timesheets`, **E2** nghỉ phép
`/leave`, **E3** hộp việc `/approvals` (Cường).

### 1.1. Nhân viên (An) — một tuần bình thường

| Bước | Màn | An làm gì | Hệ thống làm gì |
|---|---|---|---|
| 1 | S8 Việc của tôi | Mở đầu ngày, thấy việc được giao, việc gần hạn, giờ đã log tuần này | Gom việc của An trên mọi dự án |
| 2 | S6 Chi tiết việc | Chuyển việc sang "Đang làm", đọc bình luận | Ghi lịch sử trạng thái |
| 3 | S6 → hộp "Log giờ" | Cuối ngày log 3 giờ vào HRM-12, ghi chú | Trừ "còn lại" của việc; kiểm tra ngày, giới hạn 8 giờ / ngày, ngày nghỉ |
| 4 | S9 Worklog tuần | Thứ Sáu xem cả tuần, bổ sung ô trống, thấy cảnh báo lệch giờ có mặt | Ghép bảng công + đơn nghỉ vào lưới |
| 5 | S9 | Bấm "Nộp tuần" cho từng dự án | Chuyển `SUBMITTED`, báo PM |
| 6 | S9 | Nếu bị trả lại: đọc lý do, sửa ô, nộp lại | `REJECTED` → `DRAFT` khi sửa → `SUBMITTED` |
| 7 | E1 Lịch tháng | Bấm một ngày, thấy cả giờ có mặt và giờ đã log | Ghép ở trang, hai API |

### 1.2. PM (Lan) — quản lý dự án

| Bước | Màn | Lan làm gì |
|---|---|---|
| 1 | S3 Tổng quan dự án | Đầu tuần xem tiến độ, ai quá tải, ai sắp nghỉ, phân bổ sắp hết |
| 2 | S4 Danh sách việc | Tạo việc, ước lượng, giao người, đặt hạn; lọc việc trễ hạn |
| 3 | S5 Board | Họp đứng, kéo trạng thái |
| 4 | S10 Kế hoạch OT | Cần làm thêm thứ Bảy: tạo kế hoạch OT cho 2 người, tối đa 4 giờ |
| 5 | S11 Duyệt worklog | Thứ Hai duyệt tuần trước của cả đội; trả lại người log lệch, có lý do |
| 6 | S7 Thành viên & phân bổ | Thiếu người: đề xuất phân bổ (luồng 3.4 của Quang) |
| 7 | E3 Hộp việc | Nhận yêu cầu mở khóa worklog, đơn nghỉ của thành viên (là người theo dõi) |

### 1.3. Trưởng phòng / giám đốc

| Bước | Màn | Làm gì |
|---|---|---|
| 1 | S1 Danh sách dự án | Tạo dự án của phòng, chỉ định PM |
| 2 | S12 Năng lực & tải | Xem người trong phòng theo tuần: ai rảnh, ai quá tải; quyết định phân bổ |
| 3 | E3 Hộp việc | Duyệt đề xuất phân bổ (phía nhân sự), duyệt kế hoạch OT (nếu chốt cần duyệt) |
| 4 | S11 | Duyệt thay khi PM vắng, hoặc duyệt phần giờ của chính PM |

### 1.4. HR

| Bước | Màn | Làm gì |
|---|---|---|
| 1 | S13 Báo cáo giờ | Cuối tháng xem giờ theo người × dự án, OT đã duyệt, người chưa nộp |
| 2 | S13 → nhắc | Nhắc hàng loạt người chưa nộp tuần |
| 3 | Chốt công (2.6) | Chốt tháng: khóa luôn worklog OT của tháng; lương lấy OT đã duyệt |

### 1.5. Các luồng đi qua nhiều màn

```mermaid
sequenceDiagram
    actor An
    actor Lan as Lan (PM)
    participant W as worklog
    participant P as project
    participant T as timesheet / leave
    An->>W: lưu ô giờ (S6 / S9)
    W->>P: An có phải thành viên ngày đó? quyền LOG_WORK?
    W->>T: giờ có mặt, ngày nghỉ của An
    W-->>An: lưới tuần + cảnh báo
    An->>W: nộp tuần dự án HRM
    W-->>Lan: thông báo "An đã nộp"
    Lan->>W: trả lại (lý do) hoặc duyệt hàng loạt
    W-->>An: thông báo kết quả
    Note over W: duyệt xong: khóa. Sửa phải xin mở khóa (E3)
```

| Luồng | Điểm cần chú ý trên giao diện |
|---|---|
| Đơn nghỉ được duyệt sau khi đã log giờ ngày đó | S9 hiện ô có giờ trên ngày nghỉ màu đỏ, cảnh báo "ngày nghỉ cả ngày, xóa giờ thường"; tuần chưa nộp được cho tới khi sửa |
| Phân bổ hết hạn giữa tuần | S9 khóa ô từ ngày hết hạn của dự án đó, hiện "đã rời dự án từ 15/11" |
| Việc bị hủy sau khi đã log | Worklog giữ nguyên; S6 hiện "việc đã hủy, không log thêm" |
| PM log vào dự án của mình | S11 của Lan không có dòng của Lan; dòng đó nằm ở S11 của người duyệt thay |
| Tuần qua hai tháng (27/10–02/11) | Nộp một lần; khi tháng 10 đã chốt công, các ngày tháng 10 khóa riêng |

## 2. Từng màn

Mỗi màn: phác thảo, **thông tin cần hiện và lấy từ đâu**, thao tác (kèm quyền ở `thiet-ke.md` mục 3.3), trạng thái
đặc biệt, API (mục 3).

### S1. Danh sách dự án — `/projects`

```
 Dự án                                                            [+ Tạo dự án]  (nếu được phép)
 [Tìm mã, tên…]  [Trạng thái: Đang chạy ▾]  [Loại ▾]  [Phòng ▾]  [☑ Chỉ dự án của tôi]
 ┌──────┬────────────────────────┬────────────┬───────┬───────────┬──────────────┬─────────┬────────┐
 │ Mã   │ Tên                    │ Loại       │ PM    │ Thời gian │ Tiến độ      │ Đội     │ Vai trò│
 ├──────┼────────────────────────┼────────────┼───────┼───────────┼──────────────┼─────────┼────────┤
 │ HRM  │ Hệ thống nhân sự       │ Nội bộ     │ Lan   │ 09–12/2026│ ▓▓▓▓▓▓░░ 62% │ 6 người │ PM     │
 │ ODCX │ ODC khách X            │ ODC · phí  │ Minh  │ 2026–2027 │ —            │ 12 người│ Thành v│
 └──────┴────────────────────────┴────────────┴───────┴───────────┴──────────────┴─────────┴────────┘
```

| Thông tin | Nguồn |
|---|---|
| Mã, tên, loại, có tính phí, phòng chủ quản, PM, thời gian, trạng thái | `projects`, `employees` (tên PM) |
| Tiến độ = giờ đã log / (giờ đã log + giờ còn lại) của việc chưa hủy | `work_items` (còn lại) + `worklog` (đã log) |
| Số người đang trong dự án | `project_members` hiệu lực hôm nay |
| Vai trò của tôi | `ProjectAccessService.roleOf` |

- Chỉ hiện dự án tôi được xem (`visibleProjectIds`). Nút "Tạo dự án": `project:manage` hoặc là trưởng phòng / giám đốc.
- Rỗng: "Bạn chưa tham gia dự án nào".
- API: `GET /api/projects`, `POST /api/projects`.

### S2. Tạo / sửa dự án (hộp thoại)

| Trường | Ràng buộc |
|---|---|
| Mã (2–10 chữ in hoa, dùng làm tiền tố việc `HRM-12`) | Duy nhất, không đổi sau khi đã có việc |
| Tên, mô tả | |
| Loại: theo giờ / trọn gói / ODC / sản phẩm / đào tạo / nội bộ | `06` C4 |
| Tính phí khách hàng | Mặc định của dòng worklog |
| Phòng chủ quản | Trưởng phòng chỉ chọn được phòng mình |
| PM + % thời gian của PM + từ ngày / đến ngày | Gán PM cũng là một phân bổ (`to-chuc-va-luat-duyet.md` mục 4) |
| Ngày bắt đầu, ngày kết thúc dự kiến | |

API: `POST /api/projects`, `PATCH /api/projects/{id}`, `POST /api/projects/{id}/close`.

### S3. Dự án · Tổng quan — `/projects/{code}`

```
 HRM · Hệ thống nhân sự   Nội bộ · Phòng PTPM · PM Lan · 01/09–31/12/2026        [Sửa] [Đóng dự án]
 [Tổng quan] [Việc] [Board] [Thành viên & phân bổ] [Giờ] [OT]
 ┌ Tiến độ ───────────────┐ ┌ Việc ──────────────┐ ┌ Giờ tháng này ─────────────┐
 │ ▓▓▓▓▓▓░░░░ 62%          │ │ 18 chưa làm        │ │ Đã duyệt 310 h             │
 │ Ước lượng 420 h         │ │  9 đang làm        │ │ Chờ duyệt 42 h · Nháp 15 h │
 │ Sai số ước lượng +12%   │ │  3 trễ hạn  ⚠      │ │ Tính phí 0% (nội bộ)       │
 └────────────────────────┘ └────────────────────┘ └────────────────────────────┘
 ┌ Đội tuần này ─────────────────────────────────────────────────────────────────────────┐
 │ Người   Phân bổ  Năng lực tuần  Đã log  Việc đang làm  Ghi chú                          │
 │ An      50%      20 h           18 h    2              Nghỉ phép T5 (cả ngày)           │
 │ Bình   100%      40 h           41 h    5              ⚠ log > năng lực 2 tuần liền     │
 └───────────────────────────────────────────────────────────────────────────────────────┘
 ┌ Sắp tới (7 ngày) ───────────────────────────────────────────────────────────────────────┐
 │ 5 việc hết hạn · Phân bổ của Chi hết 15/11 · Tuần 27/10 còn 2 người chưa nộp            │
 └───────────────────────────────────────────────────────────────────────────────────────┘
```

| Khối | Thông tin | Nguồn (module) |
|---|---|---|
| Đầu trang | mã, tên, loại, phòng, PM, thời gian; nút theo `can` | project |
| Tiến độ | tổng ước lượng, đã log, còn lại, sai số | project (ước lượng, còn lại) + worklog (đã log) |
| Việc | đếm theo trạng thái, trễ hạn | project |
| Giờ tháng | đã duyệt / chờ / nháp, tỉ lệ tính phí | worklog |
| Đội tuần này | % phân bổ, năng lực tuần, đã log, số việc đang làm, nghỉ trong tuần | project (phân bổ, việc) + worklog + leave + calendar |
| Sắp tới | việc sắp hạn, phân bổ sắp hết, tuần chưa nộp | project + worklog |

- Ai xem: thành viên, quan sát, trưởng phòng chủ quản, HR (HR không thấy khối "Việc" chi tiết, chỉ số).
- API: `GET /api/projects/{id}` (đầu trang + `can`), `GET /api/projects/{id}/overview` (project), `GET
  /api/worklogs/summary?projectId=&from=&to=&groupBy=employee` (worklog). Frontend ghép hai nguồn.

### S4. Dự án · Việc (dạng danh sách) — tab "Việc"

```
 [+ Việc mới]  [Tìm…]  [Trạng thái: chưa xong ▾]  [Người làm ▾]  [Hạn: tuần này ▾]  [☐ Việc chung]
 ┌────────┬───────────────────────────┬──────────┬───────┬─────────┬────────┬────────┬──────────┐
 │ Mã     │ Tiêu đề                   │ Trạng thái│ Người │ Ưu tiên │ Ước    │ Còn    │ Hạn      │
 ├────────┼───────────────────────────┼──────────┼───────┼─────────┼────────┼────────┼──────────┤
 │ HRM-12 │ Sửa lỗi đăng nhập Google  │ Đang làm │ An    │ Cao     │ 8 h    │ 3 h    │ 07/11    │
 │  └ -13 │   Viết test               │ Chưa làm │ An    │ Vừa     │ 2 h    │ 2 h    │ 07/11    │
 │ HRM-15 │ Màn báo cáo ⛔ bị chặn bởi -12│ Chưa làm │ Bình  │ Vừa     │ 16 h   │ 16 h   │ 14/11 ⚠  │
 │ HRM-2  │ Họp dự án (việc chung)    │ —        │ —     │ —       │ —      │ —      │ —        │
 └────────┴───────────────────────────┴──────────┴───────┴─────────┴────────┴────────┴──────────┘
 Bấm một dòng → panel S6. Sửa nhanh trong ô: trạng thái, người làm, hạn (nếu có quyền).
```

| Thông tin | Nguồn |
|---|---|
| Mã, tiêu đề, cha / con, trạng thái, người làm, ưu tiên, ước lượng, còn lại, hạn, bị chặn bởi | `work_items`, `work_item_links` |
| Việc chung (họp, đào tạo): không trạng thái, không người làm, ai trong dự án cũng log được | `work_items.is_common` |

- Lọc mặc định: chưa xong. Phân trang 50. Sắp theo hạn.
- Sửa nhanh gửi `PATCH` kèm `version`; người khác sửa trước thì 409, giao diện tải lại dòng đó.
- API: `GET /api/projects/{id}/tasks`, `POST /api/projects/{id}/tasks`, `PATCH /api/tasks/{id}`.

### S5. Dự án · Board — tab "Board"

```
 ┌ Chưa làm (18) ──────┐ ┌ Đang làm (9) ───────┐ ┌ Chờ review (4) ─────┐ ┌ Xong (tuần này 7) ──┐
 │ HRM-15 Màn báo cáo  │ │ HRM-12 Sửa đăng nhập│ │ HRM-9 API nghỉ phép │ │ HRM-7 Seed dữ liệu  │
 │ Bình · 16 h · 14/11 │ │ An · còn 3 h · 07/11│ │ Chi · 0 h · 05/11   │ │ An                  │
 │ ⛔ bị chặn          │ │                     │ │                     │ │                     │
 └─────────────────────┘ └─────────────────────┘ └─────────────────────┘ └─────────────────────┘
```

- Cùng dữ liệu S4, frontend gom theo trạng thái. Cột "Xong" chỉ hiện việc xong trong 14 ngày.
- Kéo thẻ = `POST /api/tasks/{id}/transitions`. Không có quyền thì thẻ không kéo được.
- Kéo việc đang bị chặn sang "Đang làm": cho phép nhưng hỏi lại (cảnh báo, không chặn).

### S6. Panel chi tiết việc (mở bên phải từ S4, S5, S8)

```
 ┌──────────────────────────────────────────────── HRM-12 ─────────── [⤢] [✕] ┐
 │ Sửa lỗi đăng nhập Google                                                      │
 │ [Đang làm ▾]   Người làm: An ▾   Ưu tiên: Cao ▾   Hạn: 07/11/2026              │
 │ Ước lượng 8 h · Đã log 5 h · Còn lại 3 h (sửa)    ▓▓▓▓▓▓░░░                    │
 │ Cha: —   Việc con: HRM-13 Viết test   Chặn: HRM-15   Bị chặn bởi: —            │
 │ Kỹ năng: Java, Spring Security                                                 │
 │ ── Mô tả ──────────────────────────────────────────────────────────────────── │
 │ Người dùng đăng nhập bằng Google bị chuyển về trang lỗi khi…                   │
 │ ── Log giờ ──────────────────────────────────────────── [+ Log giờ] ───────── │
 │ 05/11 An 3:00 "Tìm nguyên nhân"  (Nháp)   ·  04/11 An 2:00  (Đã duyệt)         │
 │ ── Bình luận ──────────────────────────────────────────────────────────────── │
 │ Lan 04/11: Ưu tiên xong trước demo 15/11.                                      │
 │ [Viết bình luận…]                                                    [Gửi]     │
 │ ── Lịch sử ─────────────────────────────────────────────────────────────────── │
 │ 04/11 An đổi trạng thái Chưa làm → Đang làm                                    │
 └───────────────────────────────────────────────────────────────────────────────┘
 Hộp "Log giờ": Ngày [05/11] · Giờ [3:00] · Loại [Thường ▾ / OT nếu có kế hoạch] · Ghi chú · Còn lại sau log [0:00]
```

| Khối | Nguồn | Ghi chú |
|---|---|---|
| Thông tin việc, cha / con, liên kết, kỹ năng | project | |
| Log giờ của việc | worklog (`GET /api/worklogs?taskId=`) | Người khác chỉ thấy **số giờ và tên**, không thấy ghi chú riêng? → mục 5 câu 4 |
| Bình luận, lịch sử | project | Lịch sử lấy từ `audit_logs` hoặc bảng riêng (mục 5) |
| Nút | `can` của việc | Quan sát: chỉ đọc và bình luận |

API: `GET /api/tasks/{id}`, `PATCH /api/tasks/{id}`, `POST /api/tasks/{id}/transitions`,
`POST /api/tasks/{id}/comments`, `POST|DELETE /api/tasks/{id}/links`, `PUT /api/worklogs/me/entries` (log giờ).

### S7. Dự án · Thành viên & phân bổ — tab "Thành viên"

Phần của Quang (3.4). Chỉ ghi thông tin màn cần để khớp với worklog:

| Cột | Nguồn |
|---|---|
| Người, vai trò (PM / thành viên / quan sát), % phân bổ, từ – đến, trạng thái đề xuất | project (phân bổ) |
| Năng lực 4 tuần tới, đã cam kết ở dự án khác | capacity (mục 3.5) |
| Nghỉ sắp tới | leave |

Thao tác: đề xuất phân bổ (PM, trưởng phòng), kết thúc sớm, thêm / bớt quan sát. API: `/api/projects/{id}/members`,
`/api/allocations` (Quang).

### S8. Việc của tôi — `/my-work`

```
 Việc của tôi                                       Tuần này đã log 30:00 / năng lực 32:00 (nghỉ T5)
 ┌ Quá hạn (1) ─────────────────────────────────────────────────────────────────────────────┐
 │ ODCX-7  Báo cáo tháng   ODC khách X   Đang làm   còn 2 h   hạn 31/10 ⚠   [Log giờ]       │
 ├ Tuần này (3) ─────────────────────────────────────────────────────────────────────────────┤
 │ HRM-12  Sửa đăng nhập   HRM           Đang làm   còn 3 h   hạn 07/11      [Log giờ]       │
 │ HRM-13  Viết test       HRM           Chưa làm   còn 2 h   hạn 07/11      [Log giờ]       │
 ├ Sau (5) · Không hạn (2) ──────────────────────────────────────────────────────────────────┤
 └───────────────────────────────────────────────────────────────────────────────────────────┘
 ┌ Worklog cần làm ─────────────────────────────────────────────────────────────────────────┐
 │ Tuần 27/10 dự án HRM bị trả lại: "Thiếu giờ thứ Tư" → [Mở worklog tuần]                   │
 └───────────────────────────────────────────────────────────────────────────────────────────┘
```

| Thông tin | Nguồn |
|---|---|
| Việc được giao, chưa xong, gom theo hạn; tên dự án | project |
| Đã log tuần này / năng lực tuần | worklog + capacity |
| Tuần bị trả lại / chưa nộp | worklog |

API: `GET /api/my-work`, `GET /api/worklogs/me/status?weeks=4`.

### S9. Worklog tuần của tôi — `/worklogs`

Phác thảo ở `thiet-ke.md` mục 1.3a. Bổ sung chi tiết:

| Vùng | Thông tin | Nguồn |
|---|---|---|
| Đầu lưới (7 cột ngày) | ngày, thứ, loại ngày (làm việc / nghỉ tuần / lễ + tên lễ), buổi nghỉ đã duyệt | calendar + leave |
| Mỗi hàng | dự án, việc (mã, tiêu đề) hoặc việc chung, loại (thường / OT), có tính phí | worklog + project |
| Mỗi ô | phút, ghi chú, trạng thái (nháp / đã nộp / trả lại / đã duyệt), ô có bị khóa và vì sao | worklog |
| Hàng tổng | đã log theo ngày; **có mặt** theo ngày (vào–ra trừ nghỉ trưa) | worklog + timesheet |
| Cảnh báo | lệch giờ có mặt, quá 8 giờ thường, log vào ngày nghỉ, OT ngoài kế hoạch, ngoài khoảng thành viên | worklog |
| Chân lưới | trạng thái nộp theo từng dự án + lý do trả lại + nút nộp | worklog |
| Kế hoạch OT trong tuần | ngày, dự án, tối đa | worklog (OT) |

Hành vi:
- **Lưu theo lô**: sửa nhiều ô rồi bấm "Lưu" (hoặc tự lưu sau 2 giây không gõ). Gửi các ô thay đổi, nhận lại cả
  lưới (kèm cảnh báo mới).
- Ô khóa (đã nộp, đã duyệt, ngày nghỉ cả ngày, ngoài khoảng thành viên, tháng đã chốt) có chú thích vì sao.
- "+ Thêm dòng": chọn từ việc của tôi, việc chung của các dự án đang tham gia, hoặc tìm theo mã.
- "Sao chép tuần trước" (chỉ các hàng, không chép giờ).
- Nộp: chọn dự án (mặc định tất cả dự án có giờ nháp), hệ thống kiểm tra lại cảnh báo chặn.

API: `GET /api/worklogs/me/week`, `PUT /api/worklogs/me/entries`, `POST /api/worklog-submissions`.

### S10. Kế hoạch OT (PM) — tab "OT" của dự án

```
 [+ Kế hoạch OT]   Tháng 11/2026
 ┌──────────┬───────┬──────────┬──────────┬────────────┬────────────┬─────────────┐
 │ Ngày     │ Người │ Tối đa   │ Đã log   │ Loại ngày  │ Hệ số      │ Trạng thái  │
 ├──────────┼───────┼──────────┼──────────┼────────────┼────────────┼─────────────┤
 │ 08/11 T7 │ An    │ 4:00     │ 3:30     │ Nghỉ tuần  │ 200%       │ Đã duyệt    │
 │ 08/11 T7 │ Bình  │ 4:00     │ —        │ Nghỉ tuần  │ 200%       │ Đã duyệt    │
 └──────────┴───────┴──────────┴──────────┴────────────┴────────────┴─────────────┘
 Hộp tạo: Ngày · Người (thành viên) · Tối đa giờ · Lý do. Hiện ngay: OT tháng của người đó 12/40 h, năm 80/200 h.
```

| Thông tin | Nguồn |
|---|---|
| Loại ngày, hệ số | calendar + tham số lương (B6) |
| OT đã dùng trong tháng / năm của người (mọi dự án) | worklog |

API: `GET|POST /api/projects/{id}/overtime-plans`, `DELETE /api/overtime-plans/{id}` (khi chưa log).

### S11. Duyệt worklog (PM) — `/worklogs/approvals`

Phác thảo ở `thiet-ke.md` mục 1.3c. Bổ sung:

| Vùng | Thông tin | Nguồn |
|---|---|---|
| Bộ lọc | dự án tôi duyệt được (PM, người duyệt thay), tuần, trạng thái (mặc định "Đã nộp") | worklog + project |
| Mỗi dòng (người × dự án × tuần) | trạng thái, tổng thường / OT, % phân bổ quy ra giờ, giờ có mặt cả tuần, cờ cảnh báo, nộp lúc, tự nộp hay không | worklog + project + timesheet |
| Mở dòng | lưới ngày × việc của người đó (chỉ dự án này), ghi chú | worklog |
| Hàng loạt | chọn nhiều dòng → Duyệt; Trả lại phải có lý do (một lý do cho cả nhóm hoặc từng dòng) | |
| Chưa nộp | danh sách người có giờ nháp / chưa log mà đang là thành viên → nút Nhắc | worklog + project |

API: `GET /api/worklog-submissions`, `GET /api/worklog-submissions/{id}`, `POST /api/worklog-submissions/decisions`,
`POST /api/worklog-reminders`.

### S12. Năng lực & tải — tab trong `/allocations`

```
 Phạm vi: [Phòng PTPM ▾]   Từ tuần 03/11, 8 tuần   Hiện: [● % cam kết  ○ Giờ còn trống  ○ Đã log]
 ┌──────────┬────────┬────────┬────────┬────────┬────────┬───────────────┐
 │ Người    │ 03/11  │ 10/11  │ 17/11  │ 24/11  │ 01/12  │ Dự án          │
 ├──────────┼────────┼────────┼────────┼────────┼────────┼───────────────┤
 │ An       │  50% ▒ │  50% ▒ │  75% ▓ │  75% ▓ │   0% ░ │ HRM 50, X 25   │
 │ Bình     │ 100% █ │ 120% ■⚠│ 100% █ │ 100% █ │ 100% █ │ HRM 100, Y 20  │
 │ Chi      │  25% ░ │ nghỉ   │  25% ░ │  25% ░ │  25% ░ │ HRM 25         │
 └──────────┴────────┴────────┴────────┴────────┴────────┴───────────────┘
 Bấm ô → chi tiết tuần: năng lực (giờ lịch − nghỉ), cam kết theo dự án, ước lượng còn lại của việc có hạn trong tuần, đã log.
```

| Thông tin | Nguồn |
|---|---|
| Năng lực tuần | calendar (ngày làm việc) − leave (nghỉ đã duyệt) |
| Cam kết | project (phân bổ × năng lực) |
| Việc có hạn trong tuần | project (còn lại) |
| Đã log (tuần đã qua) | worklog |

Ai xem: trưởng phòng / giám đốc (phòng mình), PM (người trong dự án mình), HR (văn phòng). API: `GET /api/capacity`.

### S13. Báo cáo giờ — HR, quản lý

```
 Tháng [11/2026 ▾]  Văn phòng [HN ▾]  Nhóm theo [Người ▾ / Dự án]  [Chỉ OT]  [Chưa nộp]      [Xuất Excel]
 ┌──────────┬─────────┬────────┬─────────┬─────────┬──────────┬───────────┬──────────────┐
 │ Người    │ Có mặt  │ Đã log │ Đã duyệt│ OT duyệt│ Tính phí │ Chưa nộp  │ Dự án        │
 ├──────────┼─────────┼────────┼─────────┼─────────┼──────────┼───────────┼──────────────┤
 │ An       │ 150 h   │ 148 h  │ 120 h   │ 3,5 h   │ 60%      │ 1 tuần    │ HRM, ODCX    │
 └──────────┴─────────┴────────┴─────────┴─────────┴──────────┴───────────┴──────────────┘
```

- Phạm vi theo trục tổ chức (`worklog:read`), **không** có nội dung việc.
- API: `GET /api/worklogs/summary`, `GET /api/worklogs/summary/export`.

### S14. Thêm vào màn đã có

| Màn | Thêm gì | Nguồn |
|---|---|---|
| E1 Lịch tháng (`/timesheets`) — chi tiết ngày | "Đã log 6:00 / có mặt 8:05", danh sách việc đã log ngày đó, nút "Mở worklog tuần" | `GET /api/worklogs/me/week` (route ghép, feature không import nhau) |
| E1 Bảng công (danh sách) | Cột "Đã log" | như trên |
| E2 Nghỉ phép — hộp xin nghỉ | Cảnh báo "ngày này bạn đã log 3 giờ ở HRM; duyệt xong phải xóa" | `GET /api/worklogs/me/week` |
| E3 Hộp việc — đơn nghỉ của thành viên (PM là người theo dõi) | "Ảnh hưởng: An có 2 việc hạn trong thời gian nghỉ" | `GET /api/my-work?employeeId=` (PM xem được) |
| Trang chủ / dashboard | Thẻ "Việc của tôi", "Worklog tuần này", với PM: "N tuần chờ duyệt" | các API trên |

## 3. Thiết kế API

### 3.1. Quy ước chung (giữ như các module hiện có)

- Bọc `ApiResponse<T>`; danh sách phân trang `PageResponse<T>` (`page` từ 0, `size` tối đa 100).
- Ngày `yyyy-MM-dd` theo giờ văn phòng; thời điểm ISO; **thời lượng luôn là số phút** (`minutes`).
- Không được xem → **404** (không lộ dự án / việc tồn tại). Xem được nhưng không được làm → **403**.
- Bản ghi sửa được (dự án, việc) trả `version`; `PATCH` gửi lại `version`, lệch thì **409 `STALE_VERSION`**.
- Mọi bản ghi của dự án / việc trả kèm `can` (các nút giao diện cần); frontend không tự suy quyền.
- Thao tác hàng loạt trả kết quả từng phần: `{ "results": [ { "id": "...", "ok": true }, { "id": "...", "ok": false, "code": "WORKLOG_NOT_SUBMITTED" } ] }`.

### 3.2. Dự án (module `project`, Quang)

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/api/projects?q&status&type&departmentId&mine&page&size&sort` | `project:read` + trục dự án | S1 |
| POST | `/api/projects` | `project:manage` hoặc trưởng phòng / giám đốc | S2 |
| GET | `/api/projects/{id}` · `/api/projects/by-code/{code}` | VIEW | S3 đầu trang, có `myRole`, `can` |
| PATCH | `/api/projects/{id}` | EDIT_PROJECT | |
| POST | `/api/projects/{id}/close` | EDIT_PROJECT | Không còn việc đang làm, không còn tuần chờ duyệt |
| GET | `/api/projects/{id}/overview?week=` | VIEW | S3: số việc, tiến độ, đội tuần này (phần project) |
| GET | `/api/projects/{id}/members?date=` | VIEW | S7 |
| POST / DELETE | `/api/projects/{id}/observers` | MANAGE_MEMBERS | |

Ví dụ `GET /api/projects/{id}`:

```json
{
  "id": "0193…", "code": "HRM", "name": "Hệ thống nhân sự", "type": "INTERNAL", "billable": false,
  "ownerDepartment": { "id": "…", "name": "Phòng PTPM" },
  "pm": { "id": "…", "employeeCode": "NV0012", "fullName": "Lan" },
  "startDate": "2026-09-01", "endDate": "2026-12-31", "status": "ACTIVE", "version": 3,
  "myRole": "MEMBER",
  "can": { "edit": false, "close": false, "createTask": true, "manageMembers": false,
           "planOvertime": false, "approveWorklog": false, "viewTaskContent": true }
}
```

### 3.3. Việc (module `project`, Quang)

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/api/projects/{id}/tasks?status&assigneeId&q&dueFrom&dueTo&common&parentId&page&size&sort` | VIEW_TASK_CONTENT | S4, S5 |
| POST | `/api/projects/{id}/tasks` | CREATE_TASK | Trả mã `HRM-16` |
| GET | `/api/tasks/{id}` · `/api/tasks/by-key/{key}` | VIEW_TASK_CONTENT | S6: việc + con + liên kết + kỹ năng + `can` |
| PATCH | `/api/tasks/{id}` | EDIT_TASK (theo việc) | Gửi `version` |
| POST | `/api/tasks/{id}/transitions` `{ "to": "IN_PROGRESS" }` | TRANSITION | Kiểm tra bước chuyển hợp lệ |
| GET / POST | `/api/tasks/{id}/comments` | VIEW / COMMENT | |
| POST / DELETE | `/api/tasks/{id}/links` `{ "type": "BLOCKS", "targetId": "…" }` | EDIT_TASK | Chặn vòng (A chặn B chặn A) |
| GET | `/api/tasks/{id}/history` | VIEW_TASK_CONTENT | Lịch sử đổi trạng thái, người làm, hạn |
| GET | `/api/my-work?employeeId=` | Mặc định là mình; PM xem được người trong dự án mình (chỉ việc dự án đó) | S8, S14 |

Bước chuyển trạng thái hợp lệ:

| Từ \ Sang | TODO | IN_PROGRESS | IN_REVIEW | DONE | CANCELLED |
|---|---|---|---|---|---|
| TODO | | ✓ | | ✓ | ✓ (PM) |
| IN_PROGRESS | ✓ | | ✓ | ✓ | ✓ (PM) |
| IN_REVIEW | | ✓ | | ✓ | ✓ (PM) |
| DONE | | ✓ (mở lại) | | | |
| CANCELLED | ✓ (PM) | | | | |

Ví dụ tạo việc:

```json
POST /api/projects/{id}/tasks
{ "title": "Màn báo cáo", "description": "…", "parentId": null, "assigneeId": "…",
  "priority": "MEDIUM", "estimateMinutes": 960, "dueDate": "2026-11-14", "skillIds": ["…"] }
→ { "id": "…", "key": "HRM-15", "status": "TODO", "remainingMinutes": 960, "version": 0, "can": { … } }
```

### 3.4. Worklog (module `worklog`, Trường)

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/api/worklogs/me/week?start=2026-11-03` | `worklog:log` | S9 cả lưới |
| PUT | `/api/worklogs/me/entries` | `worklog:log` + LOG_WORK trên từng dự án | Lưu theo lô; `minutes = 0` là xóa; trả lại cả lưới |
| GET | `/api/worklogs?taskId=` | VIEW_TASK_CONTENT của dự án | S6 |
| GET | `/api/worklogs/me/status?weeks=4` | `worklog:log` | S8: tuần chưa nộp / bị trả lại |
| POST | `/api/worklog-submissions` `{ "projectIds": [...], "weekStart": "2026-11-03" }` | `worklog:log` | Kiểm tra lại luật chặn |
| GET | `/api/worklog-submissions?projectId&weekStart&status&page&size` | APPROVE_WORKLOG (PM, người duyệt thay) | S11 |
| GET | `/api/worklog-submissions/{id}` | người nộp, PM, người duyệt thay | Lưới ngày × việc |
| POST | `/api/worklog-submissions/decisions` | APPROVE_WORKLOG | Hàng loạt |
| POST | `/api/worklog-submissions/{id}/unlock-requests` `{ "reason": "…" }` | người nộp | Tạo yêu cầu `WORKLOG_UNLOCK` |
| POST | `/api/worklog-reminders` `{ "projectId", "weekStart", "employeeIds": [...] }` | APPROVE_WORKLOG hoặc HR | Gửi thông báo |
| GET / POST | `/api/projects/{id}/overtime-plans?month=` | PLAN_OVERTIME (PM) | S10 |
| DELETE | `/api/overtime-plans/{id}` | PLAN_OVERTIME | Chỉ khi chưa có giờ OT log vào |
| GET | `/api/worklogs/summary?from&to&projectId&officeId&groupBy=employee\|project\|day&kind` | `worklog:read` (trục tổ chức) hoặc PM (dự án mình) | S3, S13 |
| GET | `/api/worklogs/summary/export?…` | như trên | Excel |

Ví dụ `GET /api/worklogs/me/week?start=2026-11-03` (rút gọn):

```json
{
  "weekStart": "2026-11-03",
  "days": [
    { "date": "2026-11-03", "dayType": "WORKING_DAY", "leavePart": null, "presenceMinutes": 485,
      "loggedMinutes": 480, "locked": false, "warnings": [] },
    { "date": "2026-11-06", "dayType": "WORKING_DAY", "leavePart": "FULL_DAY", "presenceMinutes": 0,
      "loggedMinutes": 0, "locked": true, "lockReason": "FULL_DAY_LEAVE", "warnings": [] }
  ],
  "rows": [
    { "project": { "id": "…", "code": "HRM" }, "task": { "id": "…", "key": "HRM-12", "title": "Sửa đăng nhập" },
      "common": false, "kind": "NORMAL", "billable": false,
      "cells": { "2026-11-03": { "entryId": "…", "minutes": 240, "note": "Tìm nguyên nhân" } } }
  ],
  "submissions": [
    { "projectId": "…", "projectCode": "HRM", "status": "REJECTED", "comment": "Thiếu giờ thứ Tư",
      "canSubmit": true, "blockingWarnings": [] }
  ],
  "overtimePlans": [ { "date": "2026-11-08", "projectCode": "HRM", "maxMinutes": 240 } ],
  "limits": { "maxNormalMinutesPerDay": 480, "stepMinutes": 15,
              "overtimeMonthUsedMinutes": 720, "overtimeMonthLimitMinutes": 2400 }
}
```

Ví dụ lưu:

```json
PUT /api/worklogs/me/entries
{ "weekStart": "2026-11-03",
  "entries": [
    { "projectId": "…", "taskId": "…", "kind": "NORMAL", "date": "2026-11-05", "minutes": 180, "note": "…" },
    { "projectId": "…", "taskId": "…", "kind": "NORMAL", "date": "2026-11-04", "minutes": 0 } ] }
→ 200: cả lưới như GET (kèm cảnh báo mới)
→ 409 + errors[] theo từng ô nếu có ô vi phạm luật chặn; không ô nào được lưu (một transaction)
```

Ví dụ duyệt hàng loạt:

```json
POST /api/worklog-submissions/decisions
{ "ids": ["…", "…"], "decision": "REJECT", "comment": "Log lệch giờ có mặt thứ Sáu" }
→ { "results": [ { "id": "…", "ok": true }, { "id": "…", "ok": false, "code": "WORKLOG_NOT_SUBMITTED" } ] }
```

### 3.5. Năng lực (đặt ở `project`, đọc worklog qua service public)

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/api/capacity?from&weeks=8&departmentId&projectId&employeeIds` | Trưởng phòng / giám đốc (phòng mình), PM (dự án mình), HR | S12, S7 |

```json
{ "weeks": ["2026-11-03", "2026-11-10"],
  "people": [ { "employee": { "id": "…", "fullName": "Bình" },
    "weeks": [ { "weekStart": "2026-11-10", "capacityMinutes": 2400, "leaveMinutes": 0,
                 "committedPercent": 120, "byProject": [ { "code": "HRM", "percent": 100 }, { "code": "Y", "percent": 20 } ],
                 "remainingEstimateMinutes": 2700, "loggedMinutes": null, "flags": ["OVER_COMMITTED"] } ] } ] }
```

Phụ thuộc: `project` cần "đã log" của tuần đã qua → gọi `WorklogQueryService` sẽ tạo vòng (`worklog` đọc `project`).
Hai cách:
- `project` trả `loggedMinutes = null`, frontend lấy thêm từ `/api/worklogs/summary` (đề xuất, giữ một chiều phụ thuộc).
- Hoặc đặt API năng lực ở một module đọc cả hai (`workforce`), về sau AI-3 và dashboard cũng dùng.

### 3.6. Mã lỗi mới

| Mã | HTTP | Khi nào |
|---|---|---|
| `PROJECT_NOT_FOUND`, `TASK_NOT_FOUND` | 404 | Không tồn tại hoặc không được xem |
| `PROJECT_CODE_EXISTS` | 409 | Trùng mã dự án |
| `PROJECT_CLOSED` | 409 | Thao tác trên dự án đã đóng |
| `STALE_VERSION` | 409 | Người khác đã sửa trước |
| `TASK_INVALID_TRANSITION` | 409 | Bước chuyển không hợp lệ |
| `TASK_HAS_WORKLOG` | 409 | Xóa việc / đổi dự án khi đã có giờ |
| `TASK_LINK_CYCLE` | 400 | Liên kết chặn tạo vòng |
| `WORKLOG_NOT_MEMBER_ON_DAY` | 403 | Log vào ngày không là thành viên |
| `WORKLOG_DAY_NOT_ALLOWED` | 400 | Ngày tương lai, nghỉ tuần (giờ thường), nghỉ cả ngày |
| `WORKLOG_DAY_LIMIT` | 400 | Quá giờ thường / ngày |
| `WORKLOG_STEP` | 400 | Không đúng bước phút |
| `WORKLOG_LOCKED` | 409 | Ô đã nộp / đã duyệt / tháng đã chốt |
| `WORKLOG_OVERTIME_NOT_PLANNED` | 400 | OT không có kế hoạch, hoặc vượt tối đa kế hoạch |
| `WORKLOG_OVERTIME_LIMIT` | 409 | Vượt 40 giờ / tháng, 200 giờ / năm |
| `WORKLOG_NOT_SUBMITTED` | 409 | Duyệt tuần chưa nộp |
| `WORKLOG_SELF_APPROVAL` | 403 | PM duyệt phần của chính mình |

### 3.7. Sự kiện (cho thông báo 1.7, lương, dashboard)

| Sự kiện | Phát khi | Ai nghe |
|---|---|---|
| `TaskAssignedEvent` | Giao việc, đổi người làm | Thông báo |
| `TaskDueSoonEvent` (job hằng ngày) | Việc còn 2 ngày tới hạn | Thông báo |
| `WorklogSubmittedEvent` | Nộp tuần | Thông báo PM |
| `WorklogDecidedEvent` | Duyệt / trả lại | Thông báo người nộp; lương (khi có OT đã duyệt) |
| `WorklogUnlockedEvent` | Mở khóa được duyệt | Thông báo, audit |
| `ProjectMembershipChangedEvent` | Phân bổ bắt đầu / kết thúc | Worklog (đánh dấu nháp ngoài khoảng) |

## 4. Bảng màn × API (để chia việc và viết test)

| Màn | API của `project` (Quang) | API của `worklog` (Trường) | API đã có |
|---|---|---|---|
| S1 | `GET/POST /projects` | — | — |
| S2 | `POST/PATCH /projects`, `/close` | — | phòng ban (organization) |
| S3 | `GET /projects/{id}`, `/overview` | `GET /worklogs/summary` | `leave` qua overview |
| S4, S5 | `/projects/{id}/tasks`, `PATCH /tasks/{id}`, `/transitions` | — | — |
| S6 | `/tasks/{id}`, `/comments`, `/links`, `/history` | `GET /worklogs?taskId`, `PUT /worklogs/me/entries` | — |
| S7 | `/members`, `/observers` | — | `/allocations` (3.4) |
| S8 | `GET /my-work` | `GET /worklogs/me/status` | — |
| S9 | — | `/worklogs/me/week`, `/entries`, `/worklog-submissions` | timesheet, leave (đọc phía server) |
| S10 | — | `/projects/{id}/overtime-plans` | calendar |
| S11 | — | `/worklog-submissions`, `/decisions`, `/worklog-reminders` | timesheet (đọc phía server) |
| S12 | `GET /capacity` | `GET /worklogs/summary` (đã log) | leave, calendar |
| S13 | — | `/worklogs/summary`, `/export` | timesheet |
| S14 | `GET /my-work?employeeId` | `GET /worklogs/me/week` | `/timesheet-days`, `/leave-requests` |

## 5. Câu hỏi còn mở cho phần giao diện / API

| # | Câu hỏi | Đề xuất |
|---|---|---|
| 1 | Màn chính của dự án là List hay Board | List (S4) mặc định; Board là tab |
| 2 | Lưu worklog từng ô hay theo lô | Theo lô + tự lưu sau 2 giây; một transaction cho cả lô |
| 3 | Tự nộp tuần | Có, 2 ngày sau Chủ nhật (tham số); không tự duyệt |
| 4 | Ghi chú worklog ai xem | Người log, PM, người duyệt thay. Thành viên khác chỉ thấy tên + số giờ trên việc |
| 5 | Lịch sử việc lấy từ `audit_logs` hay bảng riêng | Bảng riêng `work_item_history` (audit hiện để cho thay đổi quan trọng, giữ 365 ngày theo nhóm) |
| 6 | API năng lực đặt ở đâu (mục 3.5) | `project` trả phần kế hoạch, frontend ghép "đã log" |
| 7 | Mã dự án trong URL (`/projects/HRM`) hay id | URL giao diện dùng mã / khóa việc cho dễ chia sẻ; API nhận cả hai qua `by-code`, `by-key` |
| 8 | Việc chung tạo sẵn khi tạo dự án | Có: "Họp", "Đào tạo", "Hỗ trợ khác" (PM thêm / tắt được) |
