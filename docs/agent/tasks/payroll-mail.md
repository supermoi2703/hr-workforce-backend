# Phiếu việc: gửi thông báo phiếu lương qua mail (M-L8, bản tối thiểu)

Nguồn: `research_notes/thiet-ke-giao-dien-luong.md` mục M-L8; `docs/agent/STATE.md` việc #6. Chỉ chế độ NOTIFY (thông báo kèm link), có lời nhắn đầu mail tùy chọn và xem trước. Không có PDF.

## Mục tiêu
HR_COMPANY gửi mail "phiếu lương tháng MM/yyyy đã phát hành" cho người có phiếu trong kỳ, xem trước mail, xem từng người đã nhận được chưa, gửi lại mail lỗi. Mail, log, audit TUYỆT ĐỐI không có số tiền.

## Endpoint (module payroll, `PayrollMailController`)
| Endpoint | Quyền | Kết quả |
|---|---|---|
| `POST /api/payroll/periods/{month}/mail` `{scope: ALL\|IDS, employeeIds?, intro?}` | `payroll:manage`, phạm vi toàn công ty | 202 `{queued}`; 409 `PERIOD_NOT_PUBLISHED` khi kỳ không phải PUBLISHED (CLOSED cũng 409); 400 `VALIDATION_ERROR` khi `intro` quá 300 ký tự |
| `GET /api/payroll/periods/{month}/mail/preview?intro=` | `payroll:manage`, toàn công ty | `{subject, body}` của mail mẫu (tên giả "Nguyễn Văn A"); không gửi, không ghi log, không audit |
| `GET /api/payroll/periods/{month}/mail/status?page&size` | `payroll:read` hoặc `payroll:manage`, cắt theo phạm vi | trang `{employeeId, employeeCode, fullName, maskedEmail, status, error, attempts, sentAt}` + `counts` |
| `POST /api/payroll/periods/{month}/mail/retry` `{employeeIds?}` | như POST đầu | 202 `{queued}`: chỉ dòng FAILED (nếu có `employeeIds` thì giao với danh sách); 409 khi kỳ không PUBLISHED |

`intro`: cắt khoảng trắng, tối đa 300 ký tự, chèn vào đầu nội dung mail (HTML được escape bởi `th:text`). `intro` chỉ đi theo sự kiện trong bộ nhớ, không lưu DB, không vào log hay audit. Retry không có `intro`.

## Bảng `payslip_mail_logs`
Duy nhất (kỳ, nhân viên); `masked_email` (không lưu email đầy đủ); `status` PENDING/SENT/FAILED; `last_error` ngắn (mã lỗi, không có địa chỉ); `attempts`; `sent_at`.

## Luồng
1. Giao dịch: kiểm quyền, kiểm kỳ, tạo hoặc cập nhật dòng PENDING, audit `PAYROLL_MAIL_QUEUED` (tháng, kiểu, số người), phát sự kiện.
2. Sau commit (`@TransactionalEventListener(AFTER_COMMIT)` + `@Async(mailExecutor)`): `PayslipMailSender` gửi từng người, mỗi người một giao dịch cập nhật SENT/FAILED; lỗi một người không dừng lô.
3. Email lấy từ `EmployeeQueryService` (workEmail). Không có thì FAILED `NO_EMAIL`.

## Kịch bản test (rút từ đặc tả)
| Mã | Ca |
|---|---|
| ML-01 | Kỳ CALCULATED, APPROVED, CLOSED: POST, retry, preview đều 409 `PERIOD_NOT_PUBLISHED`; kỳ không tồn tại 404 |
| ML-02 | Kỳ PUBLISHED, ALL: 202, đủ dòng log, mail đúng người, nội dung KHÔNG chứa Net/Gross của phiếu, có link `/payslips` và hạn thắc mắc |
| ML-03 | Một người gửi lỗi: FAILED, người khác SENT |
| ML-04 | ALL lần hai không gửi lại người SENT; IDS chỉ lấy người có phiếu; thiếu `employeeIds` hoặc `scope` thì 400 |
| ML-05 | Retry chỉ gửi FAILED |
| ML-06 | Nhân viên không có email: FAILED `NO_EMAIL` |
| ML-07 | EMPLOYEE, MANAGER, ADMIN, HR văn phòng gọi POST/retry: 403; status của EMPLOYEE, MANAGER, ADMIN: 403 |
| ML-08 | Status trả trang đúng, email đã che, đếm theo trạng thái |
| ML-09 | Audit không chứa số tiền, không chứa lời nhắn |
| ML-10 | Lời nhắn chèn vào mail, HTML bị escape, quá 300 ký tự 400 |
| ML-11 | Preview: có tên mẫu và lời nhắn, không có số tiền, không tạo dòng log, không gửi; EMPLOYEE, HR văn phòng 403 |

## Quyết định
- Không thêm quyền mới, dùng `payroll:manage` (ADMIN không có).
- Chỉ kỳ PUBLISHED được gửi, gửi lại và xem trước (đặc tả M-L8 thắng; trước đó bản đầu cho cả CLOSED).
- ALL bỏ qua người đã SENT và người PENDING mới xếp hàng (dưới 10 phút, tránh bấm đôi); dòng PENDING cũ hơn 10 phút (hàng đợi mail đầy làm rơi tác vụ) được xếp lại. IDS cho phép gửi lại cả người SENT (người dùng chọn rõ).
- Mail tiếng Việt kèm câu tiếng Anh ngắn; link `{app.frontend-url}/payslips` (property có sẵn, không thêm cấu hình mới).
- Test chạy trong giao dịch rollback nên AFTER_COMMIT không bắn; test gọi `PayslipMailSender.sendPending` trực tiếp sau POST (giả định).
