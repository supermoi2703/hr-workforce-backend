# Module `leave` — Đơn nghỉ, đơn làm từ xa và quỹ phép năm

Việc 2.4 (quỹ phép) và phần đơn nghỉ, WFH của 2.5 (`docs/06` B2, B3). Chủ sở hữu: Trường.
Luật: `docs/policies/leave.md`, `docs/policies/remote-work.md`. Duyệt đi qua bộ máy chung (`modules/approval`).

## 1. Làm gì

| Phần | Nội dung |
|---|---|
| Loại nghỉ | `leave_types`, seed 4 loại: `ANNUAL` (phép năm, có lương, trừ quỹ), `PERSONAL_PAID` (việc riêng có lương, tối đa 3 ngày), `SICK` (nghỉ ốm, không lương, được gửi sau), `UNPAID` |
| Đơn nghỉ | `LeaveRequestService`: cả ngày (một hoặc nhiều ngày) hoặc nửa ngày (sáng / chiều, chỉ một ngày). Số ngày = số ngày làm việc thực theo lịch văn phòng. Gửi đơn → `ApprovalType.LEAVE`; quản lý trực tiếp duyệt, đơn từ `approval.leave_hr_step_min_days` ngày thêm bước HR văn phòng |
| Xem trước | `preview`: số ngày, ngày làm việc trong khoảng, có bị đánh dấu **gấp** không, hạn gửi đúng hạn, số dư trước / sau, lỗi sẽ gặp nếu gửi. Giao diện gọi mỗi khi người dùng đổi ngày / buổi / loại |
| Hủy đơn đã duyệt | `cancel` → yêu cầu mới `ApprovalType.LEAVE_CANCEL` (cùng `ref_id`); quản lý trực tiếp duyệt; duyệt xong đơn thành `CANCELLED`, hoàn phép, bảng công tính lại |
| Rút | `withdraw`: rút đơn đang chờ hoặc yêu cầu hủy đang chờ (chỉ người gửi) |
| Sổ phép năm | `LeaveBalanceService`: bút toán chỉ ghi thêm, số dư = tổng theo năm (mục 3) |
| Đơn làm từ xa | `RemoteWorkService`, bảng `remote_work_requests`: mỗi đơn một ngày, cả ngày hoặc một buổi. Gửi đơn → `ApprovalType.WFH`, quản lý trực tiếp duyệt. Hủy đơn đã duyệt → `ApprovalType.WFH_CANCEL`. Luật ở mục 6 |
| Cho module khác | `LeaveQueryService.approvedLeaveDays(employeeIds, from, to)`: ngày nghỉ đã duyệt, gộp sáng + chiều. `approvedRemoteDays(employeeIds, from, to)`: buổi WFH đã duyệt. Bảng công (`timesheet`) dùng hai hàm này; khi đơn được duyệt / hủy, module phát `LeaveDaysChangedEvent` để bảng công tính lại |

## 2. Luật kiểm tra khi gửi

| Kiểm tra | Mã lỗi |
|---|---|
| Loại nghỉ tồn tại, đang dùng | `LEAVE_TYPE_NOT_FOUND` |
| Ngày kết thúc ≥ ngày bắt đầu; nửa ngày chỉ khi một ngày; không dài quá `leave.max_request_days` ngày lịch | `LEAVE_INVALID_RANGE` |
| Ngày đã qua: chỉ loại được gửi sau (`SICK`), lùi tối đa `leave.backdate_max_days` | `LEAVE_IN_PAST` |
| Có ít nhất một ngày làm việc | `LEAVE_NO_WORKING_DAY` |
| Không quá số ngày tối đa của loại | `LEAVE_TYPE_MAX_DAYS` |
| Không trùng buổi với đơn nghỉ hoặc đơn WFH đang chờ / đã duyệt (sáng và chiều cùng ngày là hai buổi khác nhau) | `LEAVE_OVERLAP` |
| Phép năm: đủ số dư còn dùng được (đã trừ phần tạm giữ) | `LEAVE_INSUFFICIENT_BALANCE` |
| Lý do bắt buộc | `VALIDATION_ERROR` |

**Gửi gấp** (bắt đầu sớm hơn `leave.min_notice_days` ngày, mặc định 2, với loại cần báo trước): **vẫn gửi được**, đơn
có `shortNotice = true` và tiêu đề ở hộp việc của người duyệt có tiền tố `[Gấp]`. Người duyệt quyết định. Nghỉ ốm không
bị đánh dấu.

## 3. Sổ phép năm

| Bút toán | Dấu | Khi nào |
|---|---|---|
| `ACCRUAL` | + | Đầu mỗi tháng: `leave.annual_days / 12`. Cộng lười khi xem số dư / gửi đơn; index unique theo tháng nên không cộng trùng |
| `HOLD` | − | Gửi đơn phép năm |
| `RELEASE` | + | Đơn kết thúc (duyệt, từ chối, rút): trả phần tạm giữ |
| `DEDUCT` | − | Đơn được duyệt |
| `REFUND` | + | Đơn đã duyệt được hủy |
| `ADJUSTMENT` | ± | HR điều chỉnh tay (chưa có API) |

- Số dư trả về: `accrued` (đã cộng), `used` (đã nghỉ), `held` (đang giữ), `available` = `accrued − used − held`.
- Tháng vào làm được cộng nếu vào làm từ **ngày 15 trở về trước**. Nghỉ việc thì dừng ở tháng nghỉ việc.
- Năm phép = năm của **ngày bắt đầu** đơn. Đơn cho năm sau chỉ dùng được số dư của năm sau (đầu năm mới có).

## 4. API

| Method | Path | Quyền |
|---|---|---|
| GET | `/api/leave-types` | `attendance:punch` |
| GET | `/api/leave-balances/me?year=` | `attendance:punch` |
| POST | `/api/leave-requests/preview` `{leaveType, startDate, endDate, part}` | `attendance:punch` |
| POST | `/api/leave-requests` `{leaveType, startDate, endDate, part, reason}` | `attendance:punch` |
| GET | `/api/leave-requests/me` (50 đơn gần nhất) | `attendance:punch` |
| GET | `/api/leave-requests/{id}` (kèm yêu cầu duyệt và yêu cầu hủy) | người gửi, hoặc người thấy bảng công của người đó (`attendance:read` + phạm vi) |
| POST | `/api/leave-requests/{id}/withdraw` `{reason?}` | người gửi |
| POST | `/api/leave-requests/{id}/cancel` `{reason}` | người gửi |

Người duyệt dùng `/api/approvals/inbox`, `/{id}/approve`, `/{id}/reject` của bộ máy chung.

## 5. Chưa làm

- Giải trình công (phần còn lại của 2.5), đính kèm giấy khám cho nghỉ ốm.
- Đăng ký WFH hàng loạt cho cả văn phòng khi có thiên tai hoặc sự cố.
- HR điều chỉnh sổ phép (API cho `ADJUSTMENT`), chuyển phép tồn sang năm sau và hết hạn 31/3.
- Chặn đơn / hủy đơn của tháng đã chốt công (khi có 2.6).
- PM là người theo dõi đơn nghỉ của thành viên dự án (khi có module dự án).

## 6. Đơn làm từ xa

Đặt trong module này vì đơn nghỉ và đơn WFH phải kiểm tra trùng nhau hai chiều. Trạng thái dùng chung
`LeaveRequestStatus`, buổi dùng chung `LeavePart`. Giờ làm áp dụng lấy qua `spi/EmployeeScheduleProvider` (module
`timesheet` implement) để `leave` không phụ thuộc ngược `timesheet`.

| Kiểm tra khi gửi, theo thứ tự | Mã lỗi |
|---|---|
| Chính thức. Thử việc, thực tập theo `remote.allow_probation`, `remote.allow_intern`. Cộng tác viên không | `REMOTE_NOT_ELIGIBLE` |
| Không phải ngày đã qua | `REMOTE_IN_PAST` |
| Là ngày làm việc | `REMOTE_NO_WORKING_DAY` |
| Gửi trong ngày: chủ động trước giờ bắt đầu của phần WFH (buổi chiều: 13:00), khách quan trước giờ kết thúc | `REMOTE_TOO_LATE` |
| Không trùng buổi với đơn nghỉ hoặc đơn WFH đang chờ / đã duyệt | `REMOTE_OVERLAP` |
| Chủ động: tuần không vượt `remote.max_personal_days_per_week` | `REMOTE_WEEK_LIMIT` |
| Chủ động: tháng không vượt `remote.max_personal_days_per_month` | `REMOTE_MONTH_LIMIT` |

Lý do chủ động: `HEALTH`, `FAMILY`, `PERSONAL_TRAVEL`. Khách quan: `DISASTER`, `OFFICE_INCIDENT`, `WORK_REQUIRED`
(không giới hạn số ngày). Gửi sát hơn `remote.min_notice_days` thì `shortNotice = true` và tiêu đề có `[Gấp]`. Nội dung
yêu cầu duyệt ghi lý do và số ngày WFH trong tháng, tách hai nhóm, để quản lý thấy khi duyệt.

| Method | Path | Quyền |
|---|---|---|
| POST | `/api/remote-work-requests/preview` `{workDate, part, reason}` | `attendance:punch` |
| POST | `/api/remote-work-requests` `{workDate, part, reason, detail}` | `attendance:punch` |
| GET | `/api/remote-work-requests/me` (50 đơn gần nhất) | `attendance:punch` |
| GET | `/api/remote-work-requests/me/usage` | `attendance:punch` |
| GET | `/api/remote-work-requests/{id}` | người gửi, hoặc người thấy bảng công của người đó |
| POST | `/api/remote-work-requests/{id}/withdraw` `{reason?}` | người gửi |
| POST | `/api/remote-work-requests/{id}/cancel` `{reason}` (chỉ trước ngày WFH) | người gửi |
