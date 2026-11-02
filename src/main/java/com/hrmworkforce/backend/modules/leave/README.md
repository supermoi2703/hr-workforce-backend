# Module `leave` — Đơn nghỉ và quỹ phép năm

Việc 2.4 (quỹ phép) và phần đơn nghỉ của 2.5 (`docs/06` B2, B3). Chủ sở hữu: Trường.
Luật: `docs/policies/leave.md`. Duyệt đi qua bộ máy chung (`modules/approval`).

## 1. Làm gì

| Phần | Nội dung |
|---|---|
| Loại nghỉ | `leave_types`, seed 4 loại: `ANNUAL` (phép năm, có lương, trừ quỹ), `PERSONAL_PAID` (việc riêng có lương, tối đa 3 ngày), `SICK` (nghỉ ốm, không lương, được gửi sau), `UNPAID` |
| Đơn nghỉ | `LeaveRequestService`: cả ngày (một hoặc nhiều ngày) hoặc nửa ngày (sáng / chiều, chỉ một ngày). Số ngày = số ngày làm việc thực theo lịch văn phòng. Gửi đơn → `ApprovalType.LEAVE`; quản lý trực tiếp duyệt, đơn từ `approval.leave_hr_step_min_days` ngày thêm bước HR văn phòng |
| Xem trước | `preview`: số ngày, ngày làm việc trong khoảng, có bị đánh dấu **gấp** không, hạn gửi đúng hạn, số dư trước / sau, lỗi sẽ gặp nếu gửi. Giao diện gọi mỗi khi người dùng đổi ngày / buổi / loại |
| Hủy đơn đã duyệt | `cancel` → yêu cầu mới `ApprovalType.LEAVE_CANCEL` (cùng `ref_id`); quản lý trực tiếp duyệt; duyệt xong đơn thành `CANCELLED`, hoàn phép, bảng công tính lại |
| Rút | `withdraw`: rút đơn đang chờ hoặc yêu cầu hủy đang chờ (chỉ người gửi) |
| Sổ phép năm | `LeaveBalanceService`: bút toán chỉ ghi thêm, số dư = tổng theo năm (mục 3) |
| Cho module khác | `LeaveQueryService.approvedLeaveDays(employeeIds, from, to)`: ngày nghỉ đã duyệt, gộp sáng + chiều. Bảng công (`timesheet`) dùng hàm này; khi đơn được duyệt / hủy, module phát `LeaveDaysChangedEvent` để bảng công tính lại |

## 2. Luật kiểm tra khi gửi

| Kiểm tra | Mã lỗi |
|---|---|
| Loại nghỉ tồn tại, đang dùng | `LEAVE_TYPE_NOT_FOUND` |
| Ngày kết thúc ≥ ngày bắt đầu; nửa ngày chỉ khi một ngày; không dài quá `leave.max_request_days` ngày lịch | `LEAVE_INVALID_RANGE` |
| Ngày đã qua: chỉ loại được gửi sau (`SICK`), lùi tối đa `leave.backdate_max_days` | `LEAVE_IN_PAST` |
| Có ít nhất một ngày làm việc | `LEAVE_NO_WORKING_DAY` |
| Không quá số ngày tối đa của loại | `LEAVE_TYPE_MAX_DAYS` |
| Không trùng buổi với đơn đang chờ / đã duyệt (sáng và chiều cùng ngày là hai buổi khác nhau) | `LEAVE_OVERLAP` |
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

- WFH và giải trình công (phần còn lại của 2.5), đính kèm giấy khám cho nghỉ ốm.
- HR điều chỉnh sổ phép (API cho `ADJUSTMENT`), chuyển phép tồn sang năm sau và hết hạn 31/3.
- Chặn đơn / hủy đơn của tháng đã chốt công (khi có 2.6).
- PM là người theo dõi đơn nghỉ của thành viên dự án (khi có module dự án).
