# Module `worklog` — Log giờ trên việc

Việc 3.14. Đặc tả: `docs/de-xuat/dieu-phoi-cong-viec.md`, phần làm thêm giờ `docs/de-xuat/ot-kpi.md` mục 1.5 (phương án 2).
Module này đọc `project` qua `TaskQueryService`, `leave` qua `LeaveQueryService`, `overtime` qua `OvertimeQueryService`. `project` không đọc ngược lại: giờ đã log nằm sẵn ở `work_items.logged_minutes`.

## Luật

| Luật | Giá trị |
|---|---|
| Ai log | PM, thành viên của dự án, phải đúng vai trò vào **ngày được log** |
| Bước | Chia hết cho 15 phút |
| Không log được | Ngày tương lai, quá 30 ngày (ngày theo múi giờ văn phòng), ngày nghỉ cả ngày, việc đã huỷ, việc xong quá 7 ngày; ngày nghỉ tuần / lễ khi không có phiếu OT `ACTIVE`/`SETTLED` |
| Trần thường | `payroll.hours_per_day` (8 giờ), nghỉ nửa ngày một nửa, ngày nghỉ tuần / lễ 0 |
| Trần ngày | Trần thường + phút theo khung đăng ký của phiếu OT `ACTIVE`/`SETTLED` ngày đó |
| Vượt trần | Vẫn lưu. `over_cap_minutes` = phút vượt trần thường; `ot_state` `NONE` (không vượt), `OK` (phiếu OT che hết), `WAIT` (còn phần chưa có phiếu: "ngoài giờ chưa duyệt"). Phần vượt rơi vào dòng tạo sau, OT che theo thứ tự tạo |
| Trần cứng | Tổng log trong ngày không quá `overtime.max_daily_total_hours` (12 giờ), quá thì `WORKLOG_DAY_LIMIT` |
| Tính lại | Khi log, xoá log, và sau commit khi phiếu OT của người đó ngày đó đổi (`WorklogOvertimeListener`) |
| Giờ chờ OT | Vẫn cộng vào giờ đã log của việc (việc đã làm), chỉ không có tiền OT |
| Ghi chú | Chỉ người log và người có `EDIT_ANY_TASK` đọc được |
| Đồng thời | Khoá theo người để không vượt trần cứng và tính lại đúng, khoá dòng việc để không mất giờ |
| Giờ còn lại | Tự trừ khi log, tự cộng lại khi xoá; người log nhập số khác được |
| Xoá | Người log, hoặc người quản lý việc (`EDIT_ANY_TASK`: PM, trưởng phòng chủ quản, giám đốc, Admin) để chỉnh log sai; dự án chưa đóng. Người khác xoá thì người log nhận thông báo `WORKLOG_DELETED` (`WorklogListeners`, sau commit) |

## API

| Method | Path | Quyền |
|---|---|---|
| GET | `/api/tasks/{taskId}/worklogs` (mỗi dòng có `otState`, `overCapMinutes`, `canDelete`) | Xem việc |
| POST | `/api/tasks/{taskId}/worklogs` `{workDate, minutes, note, remainingMinutes}` | `LOG_WORK` |
| DELETE | `/api/worklogs/{id}` | Chính người log, hoặc `EDIT_ANY_TASK` |

## Cho module khác

| Service | Hàm | Dùng ở |
|---|---|---|
| `WorklogQueryService` | `loggedMinutes(employeeIds, from, to)`: tổng phút log từng người trong khoảng, mọi dòng (chưa có duyệt). Chỉ đọc, không kiểm quyền (người gọi lọc người) | `dashboard`: tỷ lệ sử dụng thực tế |

## Chưa làm

Nộp tuần, duyệt, khoá kỳ, đối chiếu chấm công (3.15). Cột `worklogs.status` đã chừa sẵn, hiện luôn là `DRAFT`. Gợi ý
"Khai báo làm thêm?" khi có dòng `WAIT` là việc của giao diện.
