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
| GET | `/api/timesheet-days/pending-decisions?officeId&from&to` (ngày `MISSING_OUT` chưa quyết, tối đa 500, cắt theo phạm vi dữ liệu) | `attendance:manage` |
| POST | `/api/timesheet-days/decisions` `{employeeId, workDate, choice: FULL\|HALF\|ZERO, reason, currentDecisionId?}` (403 công của chính mình / khác phạm vi, 409 người khác đã quyết, 400 thiếu lý do hoặc ngày không phải `MISSING_OUT`) | `attendance:manage` |
| POST | `/api/timesheet-days/decisions/batch` `{items: [...]}` (tối đa 100; từng ngày độc lập, kết quả từng ngày có `success`, `errorCode`, `httpStatus`) | `attendance:manage` |
| POST | `/api/attendance-explanations` `{workDate, claimedIn?, claimedOut?, reason, attachmentFileId?}` (ngày đã qua, trong 7 ngày dương lịch; `MISSING_OUT` đi đường HR, ngày `ABSENT` / `LATE` / `EARLY` / `LATE_EARLY` qua `ApprovalService`; 400 quá hạn / ngày không hợp lệ / thiếu lý do, 409 đã có đơn chờ hoặc HR đã quyết ngày đó) | `attendance:punch` |
| POST | `/api/attendance-explanations/{id}/cancel?reason` (chỉ người gửi, khi còn chờ) | `attendance:punch` |
| GET | `/api/attendance-explanations/me` (50 đơn mới nhất, kèm lý do từ chối / ghi chú trong `decisionNote`) | `attendance:punch` |
| GET | `/api/attendance-explanations/hr-queue` (giải trình `MISSING_OUT` còn chờ, cắt theo phạm vi dữ liệu) | `attendance:manage` |
| POST | `/api/attendance-explanations/{id}/hr-approve` `{reason}` (giờ khai thành nguồn `EXPLANATION`, tính lại ngày; 403 đơn của chính mình / khác phạm vi, 409 người khác xử lý trước) | `attendance:manage` |
| POST | `/api/attendance-explanations/{id}/hr-reject` `{reason}` (ngày công không đổi, vẫn chờ quyết ĐỦ / NỬA / 0) | `attendance:manage` |
| GET | `/api/timesheet-days/periods?year=2026` (12 tháng `{month, status, startDate, endDate, lockedAt, lockedByName, canLock, blockerCount}`, tạo lười dòng thiếu, số chặn cắt theo phạm vi) | `attendance:manage` |
| GET | `/api/timesheet-days/periods/{yyyy-MM}/status` (`{month, status, lockedAt}`, không có người chốt, không có summary) | đăng nhập |
| GET | `/api/timesheet-days/periods/{yyyy-MM}/offices` (trạng thái, người và các mục chặn chốt theo văn phòng) | `attendance:manage` + phạm vi văn phòng |
| POST | `/api/timesheet-days/periods/{yyyy-MM}/offices/{officeId}/close` (chốt hoặc chốt bổ sung) | `attendance:manage` + phạm vi văn phòng |
| POST | `/api/timesheet-days/periods/{yyyy-MM}/offices/{officeId}/reopen` với `{reason}` (trả lại khi kỳ còn mở) | `attendance:manage` + phạm vi toàn công ty |
| GET | `/api/timesheet-days/periods/{yyyy-MM}/lock-check` (trả `unclosedOffices`, `blockers` tối đa 200 kèm `blockerTotal`, `warnings`, `canLock`, `scope`) | `attendance:manage` |
| POST | `/api/timesheet-days/periods/{yyyy-MM}/lock` (khóa khi đủ văn phòng và sạch việc. Lần hai trả `alreadyLocked=true`. Còn văn phòng chưa chốt trả 409 `OFFICES_NOT_CLOSED` sau khi kiểm các mục chặn của kỳ) | `attendance:manage` + phạm vi toàn công ty |
| POST | `/api/timesheet-days/late-changes` `{employeeId, date, proposedPaidUnits?, reason}` (kỳ phải LOCKED: 409 `PERIOD_NOT_LOCKED`; 400 `REASON_REQUIRED`; 403 `SELF_ADJUST_FORBIDDEN` công của chính mình / 403 khác phạm vi). Trả thêm `employeeCode`, `employeeName`, `officeName` | `attendance:manage` |
| GET | `/api/timesheet-days/late-changes?month=yyyy-MM&consumed=false` (tối đa 500 cờ, cắt theo phạm vi người xem; `consumed=false` chỉ lấy cờ lương chưa dùng). Mỗi dòng có `employeeCode`, `employeeName`, `officeName` | `attendance:manage` |
| GET | `/api/timesheet-days/periods/{yyyy-MM}/my-confirmation` (`canRespond`, tổng công hiện tại, `changed`, câu trả lời gần nhất) | `attendance:punch` |
| POST | `/api/timesheet-days/periods/{yyyy-MM}/my-confirmation` `{kind: CONFIRM\|DISPUTE, note?}` (thắc mắc phải có `note`. Trả lời lại thì ghi đè. 409 `PERIOD_NOT_ENDED`, `OFFICE_TIMESHEET_CLOSED` hoặc `PERIOD_LOCKED`) | `attendance:punch` |
| GET | `/api/timesheet-days/periods/{yyyy-MM}/confirmations` (số người đã xác nhận / thắc mắc trong phạm vi người xem). `disputes` có tối đa 200 dòng với `officeId`, `officeName` hiện tại. `offices` đếm tổng và số thắc mắc còn chờ theo văn phòng trên toàn bộ kết quả, sắp theo tên. Tham số tùy chọn `officeId` chỉ lọc `disputes` trong phạm vi người xem | `attendance:manage` |
| POST | `/api/timesheet-days/confirmations/{id}/handle` `{note}` (ghi kết quả xử lý thắc mắc; 403 `SELF_ADJUST_FORBIDDEN`, 404 khác phạm vi, 409 `TIMESHEET_DISPUTE_HANDLED`) | `attendance:manage` |
| POST | `/api/timesheet-days/adjustments` (HR sửa công có lý do) | `attendance:manage` |
| GET | `/api/timesheet-days/{employeeId}/{date}/history` (lịch sử ngày công) | của mình hoặc `attendance:manage` |
| GET / POST | `/api/attendance-incidents` (xem, ghi nhận, hủy sự cố chấm công của văn phòng) | `attendance:manage` |

Tham số (`policy_settings`): `schedule.start_earliest`, `schedule.start_latest`, `schedule.start_step_minutes`,
`schedule.effective_delay_days`, `schedule.max_changes_per_month`.

## 4. Chưa làm

- Giải trình công (mục 3, `AttendanceExplanationService` + `AttendanceExplanationApprovalHandler`) đã làm: duyệt xong thì `DayOverrideSource` lấy giờ khai làm nguồn `EXPLANATION`. Còn thiếu: hạn 7 ngày chưa là tham số cấu hình (hằng số trong code); loại file đính kèm xem dưới; loại file đính kèm (`FilePurpose`) cho minh chứng; thông báo cho nhân viên khi HR xử lý (đường quản lý đã có qua `ApprovalCompletedEvent`).
- Chốt kỳ (2.6, PR 3 giai đoạn 1+2) đã làm: mục 6. Còn thiếu: bước HR chốt đơn, thông báo cho nhân viên khi kỳ được chốt. Đơn đổi giờ làm (`ShiftChangeService`) chưa kiểm kỳ vì giờ mới chỉ áp từ ngày hôm sau ngày duyệt.
- **Đã chốt:** ngày thiếu giờ ra (`MISSING_OUT`) chờ HR quyết ĐỦ / NỬA / 0 (`paid_units` null = chờ); phần HR quyết đã làm ở mục 3. Chốt kỳ phải chặn khi còn ngày chờ (2.6).
- PM là người theo dõi đơn đăng ký giờ (khi có module dự án).

## 5. TimesheetQueryService (cho module khác)

Các hàm truy vấn đọc dòng **đã lưu** trong `timesheet_days`. Module gọi tự kiểm tra quyền và phạm vi dữ liệu. Bên gọi đang ghi dữ liệu dùng `isLocked` hoặc `assertOfficeUnfrozen` để giữ khóa chia sẻ dòng kỳ. Hai hàm này khởi tạo dòng kỳ khi thiếu.

| Hàm | Trả về |
|---|---|
| `daysOf(ids, from, to)` | `Map<UUID, Map<LocalDate, TimesheetDayView>>`. Mọi id đều có key (không có dòng thì map rỗng). Id rỗng: `Map.of()` |
| `attendanceOf(employees, month)` | `Map<UUID, MonthAttendance>` cho KPI: W = tổng công hưởng lương đã lưu, N = ngày làm việc của lịch văn phòng, cả hai chỉ trong thời gian làm việc của người đó trong tháng (vào giữa tháng thì N nhỏ hơn). Mọi người đều có key |
| `summaryOf(ids, from, to)` | `Map<UUID, TimesheetSummary>`, mọi id đều có key (không có dòng thì toàn 0). Nghỉ / WFH nửa ngày = 0,5. Dùng chung `TimesheetSummarizer` với bảng công |
| `missingCheckouts(day)` | `List<UUID>`: `MISSING_OUT` và `IN_PROGRESS` của ngày **đã qua**; hôm nay hoặc tương lai trả rỗng ("hôm nay" theo `Clock` ứng dụng, múi giờ nghiệp vụ) |

- `from` sau `to` hoặc tham số null: `BusinessException` `VALIDATION_ERROR`, không trả rỗng im lặng.
- Dòng bảng công chỉ được lưu cho ngày đã tới và chỉ khi khoảng đó từng được tính (mở bảng công, có lần chấm, đổi đơn).
  Vì vậy `daysOf` có thể thiếu ngày do chưa tính, không có nghĩa là không có dữ liệu. Chốt kỳ (2.6) phải tính lại cả
  tháng trước khi đọc.
- Hiện trạng so với đặc tả v2: `paid_units` của `MISSING_OUT` đang lưu 0 (cột `NOT NULL DEFAULT 0`), đặc tả muốn null
  (chờ quyết); chưa có trạng thái "đã quyết" và `INCIDENT`. Chờ quyết vì vậy không cộng công, nhưng chưa phân biệt được
  với "đã quyết 0".

## 6. Chốt công văn phòng và chốt kỳ

`timesheet_periods` giữ trạng thái `OPEN` / `LOCKED` cho cả công ty. `timesheet_office_closings` lưu mỗi lần chốt và trả lại, tối đa một lần có hiệu lực mỗi văn phòng và tháng. `timesheet_office_closing_employees` lưu người đã đóng băng với khóa `(period_month, employee_id)`.

- `GET /api/timesheet-days/periods/{month}/offices` hiển thị các văn phòng có người làm trong tháng, sắp theo tên. Cần `attendance:manage` và phạm vi văn phòng. Trạng thái `PARTIAL` cho biết văn phòng đã chốt và có người mới cần chốt bổ sung.
- `POST .../offices/{officeId}/close` tính lại người chưa chốt của văn phòng sau khi hết tháng. Ngày thiếu giờ ra chưa quyết, OT chờ và thắc mắc chưa trả lời chặn chốt. Chưa phản hồi xác nhận chỉ cảnh báo. Lần bổ sung gắn người mới vào lần chốt đang có hiệu lực.
- `POST .../offices/{officeId}/reopen` yêu cầu phạm vi toàn công ty và `reason` từ 1 đến 1000 ký tự khi kỳ còn mở. Hệ thống lưu lý do, bỏ đóng băng cho lần chốt được trả lại, tính lại theo văn phòng hiện tại và thông báo HR văn phòng.
- `GET .../lock-check` trả thêm `unclosedOffices`. `POST .../lock` yêu cầu phạm vi toàn công ty và tất cả nhân viên làm việc trong tháng đã được chốt ở văn phòng. Hệ thống báo HR toàn công ty khi văn phòng cuối cùng hoàn tất.
- Chốt và trả lại giữ `FOR UPDATE` dòng kỳ trong một giao dịch đến khi ghi audit. Đường tính lại trong giao dịch này dùng khóa dòng kỳ. Các đường ghi thông thường giữ `FOR SHARE` trước khi kiểm đóng băng và lấy khóa advisory nhân viên khi cần.
- Người đã đóng băng xem các dòng công đã lưu. Chấm công, tính lại và job bỏ qua dòng đóng băng. Sửa công, quyết thiếu giờ ra, gửi hoặc duyệt giải trình, xác nhận hoặc thắc mắc, tạo hoặc hủy sự cố của văn phòng đã đóng băng và khai hoặc giao OT bị chặn khi kỳ còn mở. Duyệt hoặc hủy phép / WFH bị rollback nếu khoảng đơn chạm tháng đóng băng. Vẫn có thể từ chối hoặc rút giải trình và quyết toán OT đã duyệt.
- Sau khi kỳ `LOCKED`, các thay đổi muộn tiếp tục được ghi theo cơ chế `timesheet_late_changes` để xử lý ở kỳ lương sau. Giải trình mới bị chặn. HR quyết đủ / nửa / 0 cho ngày thiếu giờ ra thì giải trình đang chờ của ngày đó tự đóng, có vết `EXPLAIN_REJECTED`.

`timesheet_confirmations` lưu phản hồi mới nhất mỗi người mỗi tháng cùng tổng công tại thời điểm phản hồi. HR trả lời thắc mắc riêng với thao tác sửa công. Khi gửi thắc mắc, hệ thống báo HR văn phòng, dự phòng HR công ty khi thiếu người nhận. Khi HR trả lời, hệ thống báo nhân viên.
