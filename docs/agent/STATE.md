# Trạng thái cụm B: công và lương (cập nhật 16/11/2026)

## Đã vào main
Chấm công và bảng công, công theo tỷ lệ giờ, giải trình công, quyết ngày thiếu check-out (HR), ghi vết, chốt kỳ công (`timesheet_periods`), tài liệu lương (`modules/payroll/README.md`, `docs/policies/payroll-formula.md`).

## Đang chờ merge
Nhánh `truongnd/feature/payroll-core` (PR #43): lõi tính lương thuần, 30 khóa `payroll.*`, quyền `payroll:*`, 6 bảng lương, dịch vụ kỳ lương và khoản nhập, dịch vụ tính lương theo lô.

## Chưa có
API lương; duyệt bảng lương (`ApprovalType.PAYROLL_APPROVAL` + handler); phát hành; phiếu lương của tôi; thắc mắc; gửi phiếu qua mail; cổng KPI thật (lương hiệu suất đang 0 vì hợp đồng chưa có cột, phần của Cường); đơn OT (MVP là nhập tay); HR sửa công, sự cố, xem vết; giao diện lương (frontend); vùng lương theo văn phòng; quyền HR văn phòng xử lý thắc mắc.

## Đã chốt (không hỏi lại)
Gross = khối A (lương cơ bản theo công, phụ cấp, lương hiệu suất nhân hệ số KPI) + khối B (thưởng, thưởng vượt KPI, OT) cộng ADJUST; Net = Gross trừ BH người lao động trừ thuế TNCN. Thực tập và hợp đồng dịch vụ: Net = Gross, ghi "không khấu trừ". KPI là lương hiệu suất, không có khoản phạt tiền (BLLĐ 2019 Điều 127 khoản 2). Lương hiệu suất không nhân W/N, BH không đổi theo KPI. Trên giao diện chỉ sửa khoản cộng, trừ, hệ số của công ty; không sửa tỷ lệ luật. Một kỳ lương cho cả công ty dùng chung kỳ công, 6 trạng thái. Thắc mắc 3 ngày làm việc, sai sót thành ADJUST kỳ sau. Mail phiếu: thông báo kèm link, không có số tiền. Bảo mật dữ liệu lương là yêu cầu phi chức năng làm sau.

## Điểm cần lưu ý khi rà soát
`PayrollCalculationService` đọc `employment_contracts`, `employee_sensitive_info` và người nhân viên bằng truy vấn đọc trong module payroll vì service công khai của module kia chưa có hàm theo lô. Quy tắc dự án là gọi service công khai của module khác. Cần hỏi người sở hữu module (Cường) rồi chuyển sang service công khai khi có.

## Việc tiếp theo
Phiếu việc: `docs/agent/tasks/payroll-d-api-approval.md` (API, duyệt, phát hành, phiếu của tôi, thắc mắc). Sau đó giao diện: xem `research_notes/thiet-ke-giao-dien-luong.md` (ngoài repo, ở máy của Trường).
