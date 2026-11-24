# API chấm, duyệt và khóa KPI (K3)

Các API yêu cầu đăng nhập. Tháng dùng `yyyy-MM`, ID là UUID, thời điểm dùng ISO 8601. Response thành công dùng
`{success, code, message, data, timestamp}`. FE dịch lỗi theo `code`. Một dòng KPI có trạng thái `IN_REVIEW` hoặc
`LOCKED`. Kỳ công ty có trạng thái `OPEN` → `RATING` → `REVIEW` → `LOCKED`.

## 1. Endpoint theo màn hình

| Phương thức và đường dẫn | Ai gọi | Đầu vào và kết quả `data` |
|---|---|---|
| `GET /api/kpi-ratings/mine` | PM | Query `month`. Trả `MyRatings` gồm `month, periodStatus, canRate, projects[]`. Mỗi dự án có `projectId, projectCode, projectName, total, rated, people[]`. |
| `PUT /api/kpi-ratings` | PM của dự án trong tháng | Body `{month, projectId, employeeId, rating, note?}`. Trả `{id, month, projectId, employeeId, rating, note, ratedAt}`. |
| `GET /api/kpi-reviews/team` | Quản lý trực tiếp | Query `month`. Trả `{month, periodStatus, timesheetLocked, lockDeadline, maxCoefficient, items: ReviewRow[]}`. |
| `GET /api/kpi-reviews/{id}` | Quản lý trực tiếp, HR có quyền xem trong phạm vi, hoặc chính chủ sau khi dòng khóa | Trả `{review: ReviewRow, periodStatus, timesheetLocked, maxCoefficient, tasks[], ratings[]}`. |
| `PUT /api/kpi-reviews/{id}/adjustment` | Quản lý trực tiếp | Body `{coefficient, reason}`. Gửi `coefficient: null` kèm lý do để quay về số máy. Trả `ReviewRow`. |
| `POST /api/kpi-reviews/{id}/lock` | Quản lý trực tiếp | Trả `ReviewRow` đã khóa. |
| `GET /api/kpi-reviews/me` | Nhân viên | Query `month`. Trả `{month, periodStatus, status, visible, lockDeadline, review, tasks[]}`. Khi `visible=false`, `review=null` và `tasks=[]`. |
| `GET /api/kpi-periods` | `kpi:read` | Query `year`. Trả danh sách `Period` theo tháng, số liệu trong phạm vi được xem. |
| `GET /api/kpi-periods/{month}` | `kpi:read` | Trả `{period: Period, departments[]}`. Mỗi phòng có `departmentId, departmentCode, departmentName, total, locked, pmNotRated`. |
| `GET /api/kpi-reviews` | `kpi:read` | Query `month`, tùy chọn `officeId, departmentId, status, page, size`. Trả `{content: ReviewRow[], page, size, totalElements, totalPages}`. Trang bắt đầu từ 0, mặc định 50 dòng, thứ tự theo tên. |
| `POST /api/kpi-periods/{month}/recompute` | `kpi:manage`, phạm vi công ty | Mở kỳ `OPEN` nếu cần. Trả `{month, periodLocked, computed, changed, lockedSkipped}`. |
| `POST /api/kpi-periods/{month}/transition` | `kpi:manage`, phạm vi công ty | Body `{status}`, lần lượt `RATING`, `REVIEW`, `LOCKED`. Trả `Period`. |
| `POST /api/kpi-periods/{month}/unlock` | `kpi:manage`, phạm vi công ty | Body `{reason}`. Đưa kỳ `LOCKED` về `REVIEW`, giữ nguyên trạng thái từng dòng. Trả `Period`. |
| `POST /api/kpi-reviews/{id}/unlock` | `kpi:manage`, phạm vi công ty | Body `{reason}`. Đưa dòng về `IN_REVIEW` và kỳ về `REVIEW` nếu kỳ đang khóa. Trả `ReviewRow`. |

`Period` có `month, status, openedAt, ratingStartedAt, reviewStartedAt, lockedAt, unlockedAt, unlockReason,
computedAt, lockDeadline, timesheetLocked, payrollSubmitted, progress`. `progress` gồm `total, locked, adjusted,
pmNotRated`.

`ReviewRow` có các nhóm trường sau.

- Người và kỳ gồm `id, month, employeeId, employeeCode, employeeName, officeId, departmentId, status`.
- Đúng hạn gồm `taskMinutes, onTimeMinutes, noBaselineTasks, onTimeRatio, onTimeScore`.
- Chuyên cần gồm `paidUnits, standardDays, attendanceRatio, attendanceScore`.
- PM chấm gồm `ratingProjects, ratedProjects, ratingScore, pmNotRated`.
- Kết quả gồm `machineCoefficient, adjustedCoefficient, adjustReason, adjustedById, adjustedByName, adjustedAt,
  finalCoefficient, lockedById, lockedByName, lockedAt, computedAt, canAdjust, canLock, canUnlock`.

`tasks[]` có `taskId, taskKey, projectId, projectCode, baselineMinutes, noBaseline, baselineDueDate, completedAt,
onTime`. `ratings[]` có `projectId, projectCode, projectName, raterId, raterName, rating, note, ratedAt`.
`people[]` ở màn PM có `employeeId, employeeCode, employeeName, taskCount, doneMinutes, rating, note, ratedAt, locked`.

## 2. Điều kiện hiển thị và thao tác

- **PM** chấm số nguyên 1–5 trong `RATING` hoặc `REVIEW` khi dòng còn mở. Hiện nút theo `canRate && !person.locked`.
  API dựa vào task đã tính và PM hiệu lực vào cuối tháng hoặc ngày hiện tại nếu tháng đang diễn ra. PM không tự chấm.
- **Quản lý trực tiếp** sửa và khóa ở `REVIEW`. Lý do bắt buộc, tối đa 500 ký tự. Hệ số từ 0 đến
  `maxCoefficient` (lấy từ `payroll.kpi_cap`), lưu 3 chữ số thập phân. Hiện nút theo `canAdjust` và `canLock`.
  Khi kỳ công chưa khóa, hiển thị câu `KPI_TIMESHEET_NOT_LOCKED` ở bảng dưới.
- **Nhân viên** dùng `visible` để chuyển từ trạng thái chờ sang chi tiết KPI và snapshot task của mình. Việc khóa kỳ
  giữ nguyên những dòng chưa được quản lý khóa.
- **HR** dùng `progress` và `departments` để xem tiến độ. Kỳ lương chưa có hoặc chưa từng gửi duyệt cho phép HR công ty
  mở khóa có lý do. Lần gửi duyệt đầu tiên kết thúc giai đoạn mở khóa KPI, kể cả khi phiếu duyệt bị trả lại.
- Job chạy mặc định 01:30 giờ Việt Nam, chỉnh bằng `app.kpi.recompute-cron`. Job tính lại tháng hiện tại, tháng trước
  và các kỳ cũ đang mở. Dòng và kỳ đã khóa được giữ nguyên. `lockDeadline` lấy từ chính sách
  `kpi.lock_day_of_next_month`.

## 3. Mã lỗi và nội dung dịch

| HTTP | Code | Tiếng Việt | English |
|---|---|---|---|
| 404 | `KPI_PERIOD_NOT_FOUND` | Chưa có kỳ KPI cho tháng này. | There is no KPI period for this month yet. |
| 404 | `KPI_REVIEW_NOT_FOUND` | Không tìm thấy dòng KPI. | KPI review does not exist. |
| 400 | `KPI_FUTURE_MONTH` | Chỉ mở KPI từ khi tháng bắt đầu. | KPI cannot be opened before the month starts. |
| 409 | `KPI_PERIOD_INVALID_TRANSITION` | Kỳ KPI không thể chuyển sang trạng thái này. | The KPI month cannot move to this status. |
| 409 | `KPI_PERIOD_LOCKED` | Kỳ KPI đã khóa. | The KPI month is locked. |
| 409 | `KPI_RATING_NOT_OPEN` | Tháng này chưa mở chấm điểm PM. | Project manager rating has not started for this month. |
| 409 | `KPI_REVIEW_NOT_OPEN` | Tháng này chưa mở duyệt KPI. | Direct manager review has not started for this month. |
| 403 | `KPI_NOT_PROJECT_MANAGER` | Chỉ PM của dự án trong tháng mới được chấm. | Only the project manager for this month can rate its people. |
| 403 | `KPI_SELF_RATING` | PM không thể tự chấm điểm. | A project manager cannot rate themselves. |
| 403 | `KPI_NOT_RATABLE` | Người này không có task được tính ở dự án trong tháng. | This person has no counted task in the project this month. |
| 409 | `KPI_REVIEW_LOCKED` | Dòng KPI đã khóa. | This KPI review is locked. |
| 409 | `KPI_REVIEW_NOT_LOCKED` | Dòng KPI chưa khóa. | This KPI review is not locked. |
| 403 | `KPI_NOT_DIRECT_MANAGER` | Chỉ quản lý trực tiếp mới được sửa hoặc khóa dòng KPI. | Only the direct manager can adjust or lock this KPI review. |
| 403 | `KPI_SELF_REVIEW` | Bạn không thể sửa hoặc khóa KPI của chính mình. | You cannot adjust or lock your own KPI review. |
| 400 | `KPI_ADJUST_REASON_REQUIRED` | Nhập lý do chỉnh hệ số KPI. | A reason is required to adjust the KPI coefficient. |
| 400 | `KPI_ADJUST_OUT_OF_RANGE` | Hệ số phải từ 0 đến mức trần KPI. | The adjusted coefficient must be between zero and the KPI cap. |
| 409 | `KPI_TIMESHEET_NOT_LOCKED` | Chờ HR chốt kỳ công tháng này, vì phần đi làm đều lấy từ bảng công. | Wait for HR to lock the timesheet period. Attendance comes from the timesheet. |
| 400 | `KPI_UNLOCK_REASON_REQUIRED` | Nhập lý do mở khóa KPI. | A reason is required to unlock KPI. |
| 409 | `KPI_PAYROLL_SUBMITTED` | Kỳ lương đã gửi duyệt, không thể mở khóa KPI. | KPI cannot be unlocked after payroll is submitted for approval. |
| 403 | `FORBIDDEN` | Bạn không có quyền thực hiện thao tác này. | You do not have permission to perform this action. |
| 400 | `VALIDATION_ERROR` | Kiểm tra lại dữ liệu nhập. | Check the submitted fields. |
| 400 | `MALFORMED_REQUEST` | Nội dung yêu cầu không đúng định dạng. | The request body is malformed. |
| 400 | `INVALID_PERIOD` | Tháng hoặc năm không hợp lệ. | The month or year is invalid. |
| 403 | `EMPLOYEE_PROFILE_REQUIRED` | Tài khoản cần được liên kết với hồ sơ nhân viên. | The account must be linked to an employee profile. |
| 401 | `UNAUTHORIZED` | Đăng nhập để tiếp tục. | Sign in to continue. |

## 4. Thông báo trong ứng dụng

Các loại dưới đây dùng `params.month`. FE thêm `Notifications.types.<TYPE>` trong cả hai ngôn ngữ.

| Type | Người nhận | Link | Tiếng Việt / English |
|---|---|---|---|
| `KPI_RATING_OPENED` | PM của dự án có người cần chấm | `/kpi/ratings?month={month}` | Đã mở chấm điểm KPI tháng {month}. / KPI ratings are open for {month}. |
| `KPI_REVIEW_READY` | Quản lý trực tiếp của người có dòng cần duyệt | `/kpi/reviews?month={month}` | KPI tháng {month} đã sẵn sàng để duyệt. / KPI reviews are ready for {month}. |
| `KPI_LOCKED` | Nhân viên có dòng vừa khóa | `/kpi/me?month={month}` | KPI của bạn tháng {month} đã khóa. / Your KPI for {month} is locked. |

Audit ghi nhận chuyển kỳ, chỉnh hệ số, khóa và mở khóa. Nhãn màn audit cần các action
`KPI_PERIOD_STATUS_CHANGED`, `KPI_PERIOD_UNLOCKED`, `KPI_REVIEW_ADJUSTED`, `KPI_REVIEW_LOCKED`,
`KPI_REVIEW_UNLOCKED` và target `KPI_PERIOD`, `KPI_REVIEW`.
