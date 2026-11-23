# Hợp đồng API làm thêm giờ (OT), cho BE và FE

> Chốt 23/11/2026 để BE và FE làm song song. Bổ sung cho `ot-kpi.md` mục 1.9. BE có thể thêm trường, nhưng không đổi tên hay bỏ trường mà không cập nhật file này.

## 1. Kiểu dữ liệu

- `OvertimeKind`: `ASSIGNED`, `CLAIMED`.
- `OvertimeStatus`: `WAIT_EMPLOYEE`, `WAIT_APPROVAL`, `ACTIVE`, `REJECTED`, `CANCELLED`, `EXPIRED`, `SETTLED`.
- `DayType`: `WORKING_DAY`, `WEEKLY_OFF`, `HOLIDAY` (enum lịch có sẵn).
- Ngày `yyyy-MM-dd`. Giờ trong body `HH:mm`. Thời điểm trả về dạng ISO-8601 có múi giờ.
- Khung giờ gửi lên là `workDate` + `startTime` + `endTime`. Nếu `endTime <= startTime` thì kết thúc vào ngày hôm sau.

### OvertimeRequestResponse

| Trường | Kiểu | Ghi chú |
|---|---|---|
| `id` | uuid | |
| `kind`, `status` | enum | |
| `employeeId`, `employeeName` | uuid, string | |
| `projectId`, `projectName` | uuid, string | null được (dự phòng OT ngoài dự án) |
| `taskId`, `taskKey`, `taskTitle` | uuid, string, string | null được |
| `workDate` | date | |
| `startAt`, `endAt` | datetime | |
| `plannedMinutes` | int | |
| `reason` | string | null được |
| `createdById`, `createdByName` | uuid, string | |
| `respondedAt` | datetime | Lúc nhân viên bấm, hoặc lúc duyệt xong |
| `approvalRequestId` | uuid | Chỉ `CLAIMED`. FE dẫn tới `/approvals/{id}` |
| `dayType` | enum | |
| `paidMinutesNormal`, `paidMinutesNight` | int | null khi chưa tính xong (chỉ có số khi `SETTLED`) |
| `pendingHrDecision` | bool | Số lần chấm lẻ, chờ HR quyết |
| `settledAt`, `createdAt` | datetime | |
| `canAccept`, `canDecline`, `canCancel` | bool | Tính cho người đang gọi API. FE chỉ hiện nút theo các cờ này |
| `employeeCode` | string | BE thêm |
| `punchIssue` | enum | BE thêm. `ODD_PUNCHES` (số lần chấm lẻ, phiếu giữ `ACTIVE` với 0 phút, HR sửa bằng nhập tay giờ OT ở lương), `NO_PUNCHES` (không có lần chấm, phiếu `SETTLED` với 0 phút), null |
| `closeReason` | enum | BE thêm. Vì sao `CANCELLED`: `PM_CANCELLED`, `WITHDRAWN`, `LEAVE_APPROVED` |
| `responseNote` | string | BE thêm. Lý do từ chối / hủy / ghi chú của người duyệt khi từ chối |
| `warnings` | string[] | BE thêm. Chỉ có ở response của lệnh tạo: `OT_MONTH_CAP`, `OT_YEAR_CAP` khi `overtime.enforce_caps = false` (vượt trần nhưng vẫn tạo) |

Không có trường tiền nào. `status` của phiếu `WAIT_EMPLOYEE` đã qua giờ bắt đầu được trả là `EXPIRED` ngay cả khi job dọn (5 phút một lần) chưa chạy.

## 2. Endpoint

| Phương thức | Đường dẫn | Ai | Body / query | Trả về |
|---|---|---|---|---|
| `POST` | `/api/overtime/assignments` | PM của dự án chứa task | `{employeeId, taskId, workDate, startTime, endTime, reason?}` | `OvertimeRequestResponse` |
| `POST` | `/api/overtime/claims` | Nhân viên (chính mình) | `{taskId, workDate, startTime?, endTime?, reason?}` (bỏ trống cả hai giờ: BE lấy khung gợi ý như claim-draft, không có gợi ý thì `OVERTIME_INVALID_WINDOW`) | `OvertimeRequestResponse` |
| `POST` | `/api/overtime/{id}/accept` | Nhân viên được giao | — | `OvertimeRequestResponse` |
| `POST` | `/api/overtime/{id}/decline` | Nhân viên được giao | `{reason?}` | `OvertimeRequestResponse` |
| `POST` | `/api/overtime/{id}/cancel` | PM (`ASSIGNED`, trước giờ bắt đầu), hoặc nhân viên (`CLAIMED` đang chờ duyệt: rút đơn) | `{reason?}` | `OvertimeRequestResponse` |
| `GET` | `/api/overtime/{id}` | Người làm, PM dự án, người có `overtime:read` | — | `OvertimeRequestResponse` |
| `GET` | `/api/overtime/me` | Nhân viên | `month=yyyy-MM` | `{items: OvertimeRequestResponse[], usage: OvertimeUsage}` |
| `GET` | `/api/overtime/claim-draft` | Nhân viên | `date=yyyy-MM-dd` | `{workDate, suggestedStart?, suggestedEnd?, withinWindow, deadline, tasks: [{taskId, taskKey, taskTitle, projectId, projectName}], dayType, scheduledEnd?, punches: datetime[], suggestedMinutes}` (4 trường cuối BE thêm) |
| `GET` | `/api/overtime/usage` | Nhân viên (chính mình), PM (thành viên dự án mình) | `employeeId, date` | `OvertimeUsage` |
| `GET` | `/api/projects/{projectId}/overtime` | PM dự án | `month` | `OvertimeRequestResponse[]` |
| `GET` | `/api/overtime` | `overtime:read` | `month, officeId?, status?, page, size` | Trang `OvertimeRequestResponse` theo kiểu phân trang của repo |

`OvertimeUsage`: `{usedMonthMinutes, usedYearMinutes, monthCapMinutes, yearCapMinutes, maxDayMinutes, scheduledEnd, enforceCaps}`. `maxDayMinutes` là số phút **còn lại** được đăng ký trong ngày `date`: trần ngày (240 ngày làm việc, 720 ngày nghỉ, theo tham số) trừ phút của các phiếu đang giữ chỗ ngày đó (`WAIT_EMPLOYEE`, `WAIT_APPROVAL`, `ACTIVE`, `SETTLED`; phiếu đã tính lấy giờ thật), không âm. `usedMonthMinutes` / `usedYearMinutes` cũng tính theo các trạng thái này. `scheduledEnd` là giờ kết thúc riêng của người đó trong ngày (`HH:mm`, null nếu là ngày nghỉ).

## 3. Mã lỗi (trường `code` trong body lỗi, theo kiểu lỗi chung của repo)

`OVERTIME_TASK_NOT_ASSIGNED`, `OVERTIME_NOT_PROJECT_MEMBER`, `OVERTIME_TASK_CLOSED`, `OVERTIME_TASK_NOT_LEAF`, `OVERTIME_PROJECT_INACTIVE`, `OVERTIME_NOT_PROJECT_MANAGER`, `OVERTIME_BEFORE_SCHEDULE_END`, `OVERTIME_DAILY_LIMIT`, `OVERTIME_MONTH_CAP`, `OVERTIME_YEAR_CAP`, `OVERTIME_OVERLAP`, `OVERTIME_ON_LEAVE`, `OVERTIME_CLAIM_WINDOW_CLOSED`, `OVERTIME_END_TOO_LATE`, `OVERTIME_INVALID_STATE`.

BE thêm: `OVERTIME_NOT_FOUND` (404, không có hoặc không được xem), `OVERTIME_SELF_ASSIGN` (PM tự giao cho mình: dùng khai báo), `OVERTIME_INVALID_WINDOW` (thiếu giờ hoặc không có gợi ý), `OVERTIME_ASSIGN_TOO_LATE` (giao khi giờ bắt đầu đã qua). Ngoài ra lỗi chung `FORBIDDEN`, `EMPLOYEE_NOT_FOUND`, `VALIDATION_ERROR`.

HTTP: `OVERTIME_NOT_FOUND` 404; `OVERTIME_NOT_PROJECT_MANAGER` 403; `OVERTIME_OVERLAP`, `OVERTIME_ON_LEAVE`, `OVERTIME_MONTH_CAP`, `OVERTIME_YEAR_CAP`, `OVERTIME_INVALID_STATE` 409; còn lại 400.

## 4. Mã khác FE cần nhãn

| Loại | Mã |
|---|---|
| `NotificationType` | `OVERTIME_ASSIGNED` (params `requestId, taskKey, workDate, startTime, endTime, assignerName`; link `/overtime`), `OVERTIME_RESPONDED` (params `requestId, employeeName, taskKey, workDate, accepted`; link `/projects/{projectCode}?tab=overtime`), `OVERTIME_CANCELLED` (params `requestId, taskKey, workDate, cause` = `PM`, `LEAVE`, `EXPIRED`; link `/overtime`) |
| `ApprovalType` | `OVERTIME` (trang nguồn `/overtime`) |
| Cảnh báo lương | `OT_MANUAL_OVERRIDE` |
| Mã chặn khóa kỳ công | `LOCK_BLOCKED_PENDING_OVERTIME` (409 khi chỉ còn phiếu chờ; còn cả ngày thiếu giờ ra thì vẫn `LOCK_BLOCKED_MISSING_OUT`). Dòng chặn trong `blockers[]` có `reason = PENDING_OVERTIME` |
| Nguồn thay đổi muộn | `OVERTIME_APPROVED` |
| Quyền | `overtime:read` |
| Dòng phiếu lương | Tên dòng OT đêm do BE lưu sẵn trong `payslip_lines.name`. FE không cần nhãn. Mã dòng: `OT_NIGHT_NORMAL`, `OT_NIGHT_WEEKLY_OFF`, `OT_NIGHT_HOLIDAY` |
| Chi tiết phiếu lương | `PayslipDetail` thêm `otHoursNightNormal`, `otHoursNightWeeklyOff`, `otHoursNightHoliday` |
| Mã khoản nhập lương | `OT_HOURS_NIGHT_NORMAL`, `OT_HOURS_NIGHT_WEEKLY_OFF`, `OT_HOURS_NIGHT_HOLIDAY` (giờ, như `OT_HOURS_*` cũ) |
