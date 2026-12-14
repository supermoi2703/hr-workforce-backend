# Trạng thái cụm B: công và lương (cập nhật 24/11/2026)

## Đã vào main
- Chấm công, bảng công, công theo tỷ lệ giờ, giải trình công, HR quyết ngày thiếu check-out, ghi vết, chốt kỳ công `timesheet_periods` (#38, #40, #42).
- Tài liệu lương `modules/payroll/README.md`, `docs/policies/payroll-formula.md` (#41); khung phối hợp `docs/agent/` (#44).
- Lương phía BE, chưa có API (#43): lõi tính lương thuần `PayrollCalculator`, 30 khóa `payroll.*` và `PayrollParamsProvider`, quyền `payroll:read/manage/approve/config`, 6 bảng lương, `PayrollPeriodService`, `PayrollInputService` (thưởng, KPI_BONUS, ADJUST, giờ OT, hệ số KPI nhập tay), `PayrollCalculationService` (đọc theo lô, ghi phiếu batch, idempotent, 300 người khoảng 1 giây).

## Việc cần làm (theo thứ tự ưu tiên)

| # | Việc | Ai | Phụ thuộc | Phiếu việc / nguồn |
|---|---|---|---|---|
| P2 | BE thắc mắc bảng công theo văn phòng, hiển thị nhân viên ở thay đổi sau chốt và thông báo khi gửi hoặc trả lời thắc mắc | Trường | Không | `truongnd/feat/timesheet-dispute-office` |
| P3 | BE chốt công hai cấp, đóng băng theo nhân viên, trả lại có lý do, thông báo và seed demo riêng | Trường | P2 | `truongnd/feat/timesheet-dispute-office` |
| 0.7 | T2 Đính kèm file trong task (Cường yêu cầu 01/12): người giao việc / PM thêm, xóa; người được giao chỉ tải về; 10 MB, 10 file / task; link kèm tên file gốc. BE nhánh `truongnd/feature/task-attachments`; FE + favicon nhánh `truongnd/feature/task-attachments-fe`. Module của Quang: báo Quang trước khi merge | Trường | Kho Supabase trên Render (`APP_STORAGE_*`) | `modules/project/README.md` mục 7.7 |
| 0.6 | O1 Lịch văn phòng: sửa ngày lễ theo phạm vi (vá A1 #2: HR văn phòng không sửa ngày chung / văn phòng khác), loại `EVENT` chỉ để xem (không đổi loại ngày). BE xong; FE trang `/office-calendar` nhánh `truongnd/feature/office-calendar-fe` | Trường | Không | `modules/calendar/README.md` |
| 0.5 | C1 + C2 seed staging tự đủ sau Flyway: 167 hồ sơ (146 đang làm) vào / nghỉ trải 12 tháng, 18 tài khoản, 12 dự án theo giai đoạn với chuỗi việc tới 03–04/2027, lịch sử, worklog, bảng tin. `demo-cloud-refresh.sql` chạy trước mỗi buổi demo (công tới hôm qua, trạng thái việc theo ngày, đơn chờ; có biến ngày giả); `demo-cloud-payroll.ps1` phát hành kỳ lương T-3 / T-2 qua API. Seed local 1.000 hồ sơ (S1) vẫn dùng cho đo tải. | Trường | Flyway V20261201.2 | [Hướng dẫn seed demo](../../scripts/dev/README-demo-cloud.md), `scripts/dev/demo-1000-worktime.sql` |
| 1 | API lương D1–D4: kỳ và bảng lương, khoản nhập, duyệt (`PAYROLL_APPROVAL` + handler), phát hành, phiếu của tôi, thắc mắc, đóng kỳ. Hạn phiếu lương 29/11. **Đã merge (#46).** | Trường | Không | `docs/agent/tasks/payroll-d-api-approval.md` (mục "Quyết định khi làm") |
| 1b | **Đã merge (#49, FE #35).** Hoàn thiện lương: mã cảnh báo, xuất Excel, kiểm trước thao tác, trang người duyệt, dữ liệu demo `scripts/dev/demo-payroll.sql`. Tên hiển thị đã xong (#48, FE #34). Để sau: ngưỡng Net chênh, M-L1, OT và KPI theo plan mới (phiên riêng) | Trường | #1 | `docs/agent/tasks/payroll-finish.md` |
| 2 | **Xong 16/11 (FE #33)**. FE công: nhãn "Chờ HR quyết" (công null), nút "Gửi giải trình", trang HR xử lý thiếu check-out, trang "Kỳ công" | Trường | API đã có | `research_notes/kich-ban-chot-ky.md`, README module timesheet |
| 3 | FE lương tối thiểu: Kỳ lương, Nhập khoản, Bảng lương, Phiếu của tôi; sau đó Duyệt, Thắc mắc, Cấu hình khoản, Gửi mail | Trường | #1 | `research_notes/thiet-ke-giao-dien-luong.md` (8 màn M-L1..L8) |
| 4 | T1-BE dùng bảng mức lương hiệu suất theo bậc và chức danh, đọc cuối tháng qua `PerformancePaySource`. Còn hàm đọc theo lô danh sách người có hợp đồng và số người phụ thuộc | Trường / Cường | Không | `payroll_performance_rates`, `modules/payroll/README.md` |
| 5 | KPI theo task. K0 và W đã merge (#60), K1–K3 đã merge (#61), K4 nối lương đã merge (#63). 26/11: tháng đầu vào làm chưa có KPI tính hệ số 1,0 x W/N (`KPI_FIRST_MONTH`); chặn gửi duyệt khi khoản nhập đổi sau lần tính hoặc lần tính có người lỗi | Trường | #4 (mức lương hiệu suất) | `docs/agent/tasks/kpi.md`, `docs/de-xuat/kpi-api.md` |
| 6 | Gửi phiếu qua mail (thông báo kèm link, không có số tiền) + thông báo trong app `PAYSLIP_PUBLISHED` khi phát hành. **Đã merge (#47, FE #32)**; FE nhãn chuông cần Quang thêm loại vào `NOTIFICATION_TYPES` | Trường | #1 | `docs/agent/tasks/payroll-mail.md` |
| 7 | HR sửa công có lý do, sự cố cả văn phòng, API xem vết | Trường | Không | `research_notes/kich-ban-chot-ky.md` giai đoạn 3 |
| 8 | OT trong dự án: PM giao + nhân viên xác nhận, nhân viên khai + PM duyệt, ghép cặp lần chấm, OT đêm, worklog chờ OT, lương đọc OT. **23/11: đã merge (BE #58, FE #48).** Chưa làm: gợi ý khai OT, báo cáo "ở lại không đăng ký", giờ có mặt hiển thị ở bảng công | Trường | Worklog `ot_state` + trần: Trường làm (bước W, 24/11). Còn chờ Quang: cộng OT vào năng lực (cả ngày nghỉ), đếm vượt tháng | `docs/de-xuat/ot-kpi.md` mục 1, `docs/de-xuat/ot-kpi-api.md` |
| 9 | Bảo mật dữ liệu lương (yêu cầu phi chức năng) | Trường | #3 | Trước demo |
| 10 | Face check-in 2.10.2. T3c đã làm dọn ảnh, phân quyền ảnh và chớp mắt bằng MediaPipe. T3a đã làm ghép và thu hồi thiết bị kiosk, nhận diện theo văn phòng và kiểm IP. T3b BE đã làm tự xác nhận đồng ý, lưu nguyên văn và yêu cầu rút. Nội dung bản 1 chờ Trường duyệt | Trường | Không | `docs/policies/attendance.md` mục 2, 3, 10–11 |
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
- `PayrollCalculationService` đọc trực tiếp danh sách người có hợp đồng từ `employment_contracts` và số người phụ thuộc từ `employee_sensitive_info` vì còn thiếu hàm theo lô. Thông tin công việc của nhân viên đọc qua `EmployeeQueryService.findByIds`. Phần truy vấn trực tiếp còn ở việc #4.
- Test không chạy trong giao dịch (commit thật) phải dọn hoặc vô hiệu hóa tài khoản đã tạo, nếu không sẽ làm sai test leo thang người duyệt (đã gặp ở #43).
- Khi chạy test cục bộ, gộp thêm `com.hrmworkforce.backend.modules.approval.**` nếu có tạo tài khoản HR hoặc ADMIN.
