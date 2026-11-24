# Trạng thái cụm B: công và lương (cập nhật 23/11/2026)

## Đã vào main
- Chấm công, bảng công, công theo tỷ lệ giờ, giải trình công, HR quyết ngày thiếu check-out, ghi vết, chốt kỳ công `timesheet_periods` (#38, #40, #42).
- Tài liệu lương `modules/payroll/README.md`, `docs/policies/payroll-formula.md` (#41); khung phối hợp `docs/agent/` (#44).
- Lương phía BE, chưa có API (#43): lõi tính lương thuần `PayrollCalculator`, 30 khóa `payroll.*` và `PayrollParamsProvider`, quyền `payroll:read/manage/approve/config`, 6 bảng lương, `PayrollPeriodService`, `PayrollInputService` (thưởng, KPI_BONUS, ADJUST, giờ OT, hệ số KPI nhập tay), `PayrollCalculationService` (đọc theo lô, ghi phiếu batch, idempotent, 300 người khoảng 1 giây).

## Việc cần làm (theo thứ tự ưu tiên)

| # | Việc | Ai | Phụ thuộc | Phiếu việc / nguồn |
|---|---|---|---|---|
| 1 | API lương D1–D4: kỳ và bảng lương, khoản nhập, duyệt (`PAYROLL_APPROVAL` + handler), phát hành, phiếu của tôi, thắc mắc, đóng kỳ. Hạn phiếu lương 29/11. **16/11: code và test xong trên nhánh `truongnd/feature/payroll-core`, chưa push/PR** (còn gộp `origin/main` và `verify` trước PR) | Trường | Không | `docs/agent/tasks/payroll-d-api-approval.md` (mục "Quyết định khi làm") |
| 1b | **17/11: xong trên nhánh `truongnd/feature/payroll-finish` (BE + FE)**. Hoàn thiện lương: mã cảnh báo, xuất Excel, kiểm trước thao tác, trang người duyệt, dữ liệu demo `scripts/dev/demo-payroll.sql`. Tên hiển thị đã xong (#48, FE #34). Để sau: ngưỡng Net chênh, M-L1, OT và KPI theo plan mới (phiên riêng) | Trường | #1 | `docs/agent/tasks/payroll-finish.md` |
| 2 | **Xong 16/11 (FE #33)**. FE công: nhãn "Chờ HR quyết" (công null), nút "Gửi giải trình", trang HR xử lý thiếu check-out, trang "Kỳ công" | Trường | API đã có | `research_notes/kich-ban-chot-ky.md`, README module timesheet |
| 3 | FE lương tối thiểu: Kỳ lương, Nhập khoản, Bảng lương, Phiếu của tôi; sau đó Duyệt, Thắc mắc, Cấu hình khoản, Gửi mail | Trường | #1 | `research_notes/thiet-ke-giao-dien-luong.md` (8 màn M-L1..L8) |
| 4 | Cột lương hiệu suất ở hợp đồng; hàm đọc theo lô cho hợp đồng, người phụ thuộc, nhân viên (thay chỗ payroll đang đọc thẳng bảng) | Hỏi Cường | Không | `PerformancePaySource` đang trả 0 |
| 5 | KPI theo task (K3: máy tính đúng hạn + chuyên cần, PM chấm 1–5, sếp trực tiếp sửa có lý do rồi khóa) và `KpiQueryService`. **23/11: Trường nhận, OT xong (#58, FE #48). Phiếu KPI-0..5 viết xong, bắt đầu 24/11** (K0 mốc task làm trước seed 1.000 người) | Trường | #4, K0 cần Quang duyệt | `docs/agent/tasks/kpi.md`, `docs/de-xuat/ot-kpi.md` mục 2 |
| 6 | Gửi phiếu qua mail (thông báo kèm link, không có số tiền) + thông báo trong app `PAYSLIP_PUBLISHED` khi phát hành. **16/11: BE xong (nhánh `truongnd/feature/payroll-mail`), FE màn M-L8 ở PR FE #32**; FE nhãn chuông cần Quang thêm loại vào `NOTIFICATION_TYPES` | Trường | #1 | `docs/agent/tasks/payroll-mail.md` |
| 7 | HR sửa công có lý do, sự cố cả văn phòng, API xem vết | Trường | Không | `research_notes/kich-ban-chot-ky.md` giai đoạn 3 |
| 8 | OT trong dự án: PM giao + nhân viên xác nhận, nhân viên khai + PM duyệt, ghép cặp lần chấm, OT đêm, worklog chờ OT, lương đọc OT. **23/11: đã merge (BE #58, FE #48).** Chưa làm: gợi ý khai OT, báo cáo "ở lại không đăng ký", giờ có mặt hiển thị ở bảng công | Trường | Còn chờ Quang: worklog `ot_state` + trần, cộng OT vào năng lực, đếm vượt tháng | `docs/de-xuat/ot-kpi.md` mục 1, `docs/de-xuat/ot-kpi-api.md` |
| 9 | Bảo mật dữ liệu lương (yêu cầu phi chức năng) | Trường | #3 | Trước demo |
| 10 | Face check-in 2.10.2 phần còn lại | Trường | Không | |
| 11 | Khung bài toán phân bổ (2 giai đoạn × 2 trục). Phần workload và gợi ý nhân sự do Quang làm theo `goi-y-nhan-su-theo-task.md` | Quang | Không | `docs/de-xuat/phan-bo-theo-workload.md` |
| 12 | **Hạn ship toàn dự án khoảng 07/12.** Kế hoạch PR OT-1..3, KPI-1..2 | Trường | #8, #5 | `docs/de-xuat/ot-kpi.md` mục 5 |

FE: Next.js 16, shadcn, i18n vi + en bắt buộc (test fail nếu lệch key), menu `/payroll` và `/payslips` đã khai báo; PR FE cần một người duyệt.

## Quyết định tạm theo mặc định (Trường chốt 16/11: dùng mặc định, kiểm khi demo, sai thì ghi lại để họp nhóm)
- HR sửa công: chống lạm quyền bằng lý do bắt buộc, ghi vết chỉ thêm, audit, không sửa công chính mình, chỉ khi kỳ chưa chốt. Chưa có duyệt cấp hai.
- Khoản nhập lương sửa được khi kỳ OPEN, LOCKED, CALCULATED (chưa gửi duyệt); chặn khi đang chờ duyệt hoặc đã duyệt.
- Thiết kế giao diện C1–C8: tham số luật chỉ xem, đổi bằng migration; cờ "tính BH" của khoản không đổi lương đóng BH; danh mục khoản mức nhỏ 4 kiểu tính; không có khoản trừ riêng, chỉ ADJUST âm (trần 30% khi bồi thường); mail không có số tiền; hệ số KPI vượt trần thì kẹp; HR văn phòng không thấy tổng quỹ công ty; xem trước dùng nhân viên thật trong phạm vi quyền, có audit.
- Thắc mắc lương: chỉ `HR_COMPANY` xử lý (HR văn phòng chưa có quyền).
- Lương tối thiểu vùng: một mức chung (`payroll.region_min_wage`), chưa phân vùng II–IV.
- Giải trình gửi sau khi kỳ công đã chốt: từ chối, HR ghi "thay đổi muộn".

## Đã chốt (không hỏi lại)
Gross = khối A (lương cơ bản theo công, phụ cấp, lương hiệu suất nhân hệ số KPI) + khối B (thưởng, thưởng vượt KPI, OT) cộng ADJUST; Net = Gross trừ BH người lao động trừ thuế TNCN. Thực tập và hợp đồng dịch vụ: Net = Gross, ghi "không khấu trừ". KPI là lương hiệu suất, không có khoản phạt tiền (BLLĐ 2019 Điều 127 khoản 2). Lương hiệu suất không nhân W/N, BH không đổi theo KPI. Trên giao diện chỉ sửa khoản cộng, trừ, hệ số của công ty; không sửa tỷ lệ luật. Một kỳ lương cho cả công ty dùng chung kỳ công, 6 trạng thái. Thắc mắc 3 ngày làm việc, sai sót thành ADJUST kỳ sau. Bảo mật dữ liệu lương làm sau.

## Lưu ý khi rà soát
- `PayrollCalculationService` đọc `employment_contracts`, `employee_sensitive_info` và nhân viên bằng truy vấn đọc trong module payroll vì module kia chưa có hàm theo lô (trái quy ước "gọi service công khai"). Xử lý ở việc #4.
- Test không chạy trong giao dịch (commit thật) phải dọn hoặc vô hiệu hóa tài khoản đã tạo, nếu không sẽ làm sai test leo thang người duyệt (đã gặp ở #43).
- Khi chạy test cục bộ, gộp thêm `com.hrmworkforce.backend.modules.approval.**` nếu có tạo tài khoản HR hoặc ADMIN.
