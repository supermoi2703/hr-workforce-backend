# Module `overtime` — Làm thêm giờ trong dự án

Đề xuất `docs/de-xuat/ot-kpi.md` mục 1, hợp đồng API `docs/de-xuat/ot-kpi-api.md`. Chủ sở hữu: Trường.
ERD: `docs/07` mục A11. Migration `V20261126_1..4`.

## 1. Hai luồng, một bảng `overtime_requests`

| Luồng | Ai tạo | Trạng thái |
|---|---|---|
| `ASSIGNED` | PM của dự án chứa task, trước giờ bắt đầu | `WAIT_EMPLOYEE` → nhân viên `accept` (`ACTIVE`) / `decline` (`REJECTED`); quá giờ bắt đầu chưa trả lời → `EXPIRED`; PM hủy trước giờ bắt đầu → `CANCELLED` (`PM_CANCELLED`) |
| `CLAIMED` | Nhân viên khai sau khi làm, trong `overtime.claim_window_working_days` ngày làm việc | `WAIT_APPROVAL` qua module Phê duyệt (`ApprovalType.OVERTIME`, một bước `SPECIFIC` là PM; người khai là PM thì `DEPARTMENT_HEAD`). Duyệt → `ACTIVE`, từ chối → `REJECTED`, rút → `CANCELLED` (`WITHDRAWN`) |

`ACTIVE` qua giờ kết thúc, lần chấm đủ cặp (hoặc không có lần chấm) → `SETTLED`. Đơn nghỉ cả ngày được duyệt hủy phiếu chờ / hiệu lực của ngày đó (`LEAVE_APPROVED`).

## 2. Kiểm tra khi tạo

1–2. `TaskQueryService.requireOvertimeTask` (module dự án): task giao cho đúng người, đang mở, là việc lá, người đó là thành viên không phải OBSERVER vào ngày làm thêm, dự án đang chạy. Người giao phải là PM.
3. Ngày làm việc: không bắt đầu trước giờ kết thúc riêng của người đó.
4. Tổng phút trong ngày: ngày làm việc ≤ `overtime.max_daily_ratio_working_day` x `payroll.hours_per_day`, ngày nghỉ ≤ `overtime.max_daily_total_hours`.
5. Không trùng phiếu đang giữ chỗ. 6. Không rơi vào ngày nghỉ cả ngày đã duyệt.
7. Trần tháng / năm (`payroll.ot_monthly_hour_cap`, `payroll.ot_yearly_hour_cap`): chặn khi `overtime.enforce_caps`, không thì cảnh báo.

Khung `startTime`–`endTime` là giờ địa phương; `endTime <= startTime` là sang hôm sau, không muộn hơn `overtime.latest_end_next_day`.

## 3. Tính giờ thật

`calc/OvertimePairing` (hàm thuần): ghép lần chấm 1–2, 3–4 thành khoảng có mặt, giao với khung phiếu, trừ giờ làm trong lịch, tách 22:00–06:00 (`overtime.night_start/night_end`), mỗi phần làm tròn xuống `overtime.rounding_minutes`. Số lần chấm lẻ: 0 phút, giữ `ACTIVE`, `punch_issue = ODD_PUNCHES` (HR sửa bằng nhập tay giờ OT ở lương).

Lần chấm sau nửa đêm thuộc phiếu hôm trước nếu trước `end_at + overtime.punch_grace_minutes` (`OvertimePunchDaySource` cài SPI `attendance.spi.OvertimeWindowSource`; phiếu hiệu lực sau khi đã chấm thì `AttendancePunchService.moveToDay`).

Tính lại khi: có lần chấm (`AttendancePunchRecordedEvent`), phiếu vừa hiệu lực, job `OvertimeJob` (5 phút). Phiếu `SETTLED` không tính lại khi kỳ công tháng đó đã khóa.

## 4. Nối với module khác

| Module | Nối thế nào |
|---|---|
| Bảng công | `OvertimeChangedEvent` → `TimesheetOvertimeListener` tính lại ngày; phiếu được duyệt sau khi khóa kỳ → `timesheet_late_changes` nguồn `OVERTIME_APPROVED`. Phiếu `WAIT_EMPLOYEE` / `WAIT_APPROVAL` chặn khóa kỳ (`LOCK_BLOCKED_PENDING_OVERTIME`) |
| Lương | `OvertimeQueryService.minutesOf(ids, tháng)`: sáu số (thường / đêm theo ba loại ngày), chỉ `SETTLED` |
| Workload (module dự án) | `OvertimeCapacitySource` cài SPI `project.spi.CapacityExtraSource`: phút OT của phiếu `ACTIVE` (khung đăng ký) / `SETTLED` (giờ thật) cộng vào năng lực ngày đó, cả ngày nghỉ; giờ làm thêm tháng của workload gồm phần này (ot-kpi.md mục 1.6) |
| Worklog | `OvertimeQueryService.approvedMinutesByDay(id, from, to)`: phút theo khung đăng ký của phiếu `ACTIVE`/`SETTLED`; `OvertimeChangedEvent` → `WorklogOvertimeListener` tính lại `ot_state` ngày đó |
| Thông báo | `OVERTIME_ASSIGNED`, `OVERTIME_RESPONDED`, `OVERTIME_CANCELLED` gửi sau commit (`OvertimeListeners`); handler phê duyệt không gửi |

## 5. Quyền

PM và nhân viên không cần quyền riêng (xét theo vai trò trong dự án / chính chủ). `overtime:read` (ADMIN, HR, HR_COMPANY): danh sách HR và xem phiếu của người trong phạm vi dữ liệu. Không có số tiền trong response.

## 6. Chưa làm

Gợi ý `OVERTIME_CLAIM_HINT` (khóa `overtime.claim_hint_enabled` đã seed), báo cáo "ở lại không đăng ký", `worked` của bảng công theo tổng khoảng có mặt.
