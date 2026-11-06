# Module `timesheet` — Giờ làm riêng và bảng công ngày

Việc 2.3 (bảng công) và phần đăng ký giờ làm của B2 (`docs/06`). Chủ sở hữu: Trường.
Luật: `docs/policies/attendance.md` (mục 1, 4, 5, 7), `docs/policies/flexible-hours.md`, `docs/policies/remote-work.md` (mục 8).

## 1. Làm gì

| Phần | Nội dung |
|---|---|
| Giờ làm áp dụng | `WorkScheduleService`: giờ riêng đã duyệt (nếu có, cùng văn phòng) đè lên lịch văn phòng (`OfficeCalendarService`). Loại ngày luôn theo lịch văn phòng |
| Đăng ký giờ riêng | `ShiftChangeService`: nhân viên chọn giờ bắt đầu (7:30–9:30, bước 30 phút); quản lý trực tiếp duyệt (`ApprovalType.SHIFT_CHANGE`); `ShiftChangeApprovalHandler` ghi giờ mới, áp dụng từ **ngày hôm sau ngày duyệt** |
| Bảng công ngày | `TimesheetService`: mỗi lần đọc thì tính lại từ lịch áp dụng + đơn nghỉ đã duyệt (`LeaveQueryService`) + lần chấm (`AttendancePunchService.dailyPunches`) và upsert `timesheet_days` cho các ngày đã tới. Có lần chấm mới thì `TimesheetPunchListener` tính lại ngày đó; đơn nghỉ được duyệt / hủy thì `TimesheetLeaveListener` tính lại các ngày của đơn |
| Luật tính một ngày | `TimesheetCalculator` (không đọc DB, có unit test) |

Nghỉ trưa cố định 12:00–13:00, một ngày 8 giờ: mọi lịch chỉ cần **giờ bắt đầu** (`WorkSchedule.ofStart`).

## 2. Luật tính công một ngày

| Loại ngày / lần chấm | Trạng thái | Công |
|---|---|---|
| Ngày lễ, nghỉ bù | `HOLIDAY` | 1 |
| Thứ Bảy, Chủ nhật (trừ ngày làm bù) | `OFF` | 0 |
| Ngày làm việc, nghỉ cả ngày có đơn đã duyệt | `LEAVE_PAID` / `LEAVE_UNPAID` | 1 / 0 |
| Ngày làm việc, nghỉ nửa ngày có đơn | Trạng thái của buổi còn lại (dòng dưới) | 0,5 nếu đủ lần chấm + 0,5 nếu buổi nghỉ có lương |
| Ngày có đơn WFH đã duyệt, đủ một lần vào và một lần ra | `REMOTE`, vẫn ghi số phút muộn / sớm | 1 (nửa còn lại nghỉ có đơn: 0,5 + phần có lương) |
| Ngày có đơn WFH đã duyệt, thiếu lần chấm hoặc hai lần chấm quá gần | `MISSING_OUT` / `ABSENT` như ngày thường | 0, chờ giải trình |
| Ngày làm việc, ≥ 2 lần chấm | `WORK` / `LATE` / `EARLY` / `LATE_EARLY` | 1 |
| Ngày làm việc, 1 lần chấm | Đã qua: `MISSING_OUT`; hôm nay: `IN_PROGRESS` | 0 (chưa chốt, xem mục 4) |
| Ngày làm việc, không chấm | Đã qua: `ABSENT`; hôm nay / tương lai: `UPCOMING` | 0 |

- Vào = lần chấm đầu, ra = lần chấm cuối. So đến **giây**: vào sau giờ bắt đầu 1 giây là muộn; số phút làm tròn lên.
- Ở lại muộn không bù đi muộn. Giờ đã làm không tính 12:00–13:00.
- **Không đếm "đủ 8 tiếng" riêng.** Giờ kết thúc = giờ bắt đầu + 9 tiếng (8 giờ làm + 1 giờ nghỉ trưa); vào đúng giờ và
  ra đúng giờ là đủ 8 tiếng. `worked_minutes` chỉ để tham khảo.
- Nghỉ nửa ngày: nghỉ sáng thì khung phải có mặt là 13:00 → giờ kết thúc; nghỉ chiều thì giờ bắt đầu → 12:00.
  `scheduledStart` / `scheduledEnd` trả về khung này.
- WFH: một lần vào và một lần ra trong ngày, kể cả WFH nửa ngày. Hai lần chấm phải cách nhau ít nhất
  `attendance.remote_min_span_percent` của khung phải có mặt. Tắt `attendance.remote_requires_punch` thì ngày WFH tính
  `REMOTE` không cần chấm. `remotePart` trả về buổi WFH đã duyệt, kể cả ngày tương lai, để vẽ lịch.
- `outsideOffice`: ngày có lần chấm nguồn `WEB` mà không có đơn WFH đã duyệt. Vẫn tính công như thường, HR rà soát. Lưu
  theo ngày, không lưu theo lần chấm, nên đơn được duyệt sau đó thì cờ tự mất.

## 3. API

| Method | Path | Quyền |
|---|---|---|
| GET | `/api/timesheet-days?from&to&employeeId` (tối đa 62 ngày; mặc định là mình) | `attendance:read` + phạm vi dữ liệu |
| GET | `/api/timesheet-days/team?from&to&officeId` (tối đa 31 ngày, 200 người; HR phải chọn văn phòng) | `attendance:read` + phạm vi dữ liệu |
| GET | `/api/work-schedules/me` (giờ hôm nay, giờ sắp áp dụng, đơn đang chờ, lịch sử, các giờ được chọn) | `attendance:punch` |
| POST | `/api/shift-change-requests` `{startTime: "09:00" \| null, reason}` | `attendance:punch` |
| POST | `/api/shift-change-requests/{id}/withdraw` `{reason?}` (chỉ người gửi, khi đang chờ) | `attendance:punch` |
| GET | `/api/shift-change-requests/me` | `attendance:punch` |

Tham số (`policy_settings`): `schedule.start_earliest`, `schedule.start_latest`, `schedule.start_step_minutes`,
`schedule.effective_delay_days`, `schedule.max_changes_per_month`.

## 4. Chưa làm

- Giải trình (phần còn lại của 2.5): `TimesheetCalculator` chưa xét. Đơn nghỉ và đơn WFH đã xét (module `leave`).
- Ghi nhận sự cố chấm công (`attendance.md` mục 6).
- Khóa kỳ (2.6): khi có thì không tính lại các ngày của kỳ đã khóa.
- **Chưa chốt:** ngày thiếu giờ ra (`MISSING_OUT`) có được tính công khi chưa giải trình không. Tạm tính 0.
- PM là người theo dõi đơn đăng ký giờ (khi có module dự án).
