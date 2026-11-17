# Phiếu việc F: hoàn thiện lương (Excel, kiểm trước thao tác, trang người duyệt, mã cảnh báo, dữ liệu demo)

Nhánh `truongnd/feature/payroll-finish` ở cả hai repo, một PR mỗi repo cho cả đợt (không tách PR lẻ). Đọc `docs/agent/README.md`, `docs/agent/STATE.md` trước.

## Nguồn đặc tả (đặc tả thắng khi mâu thuẫn)
`D:\WorkSpace\DoAn\research_notes\dac-ta-luong-v1.md` mục 4 (cảnh báo trước khi gửi duyệt), mục 5 PR-34 (xuất Excel), mục 6 PR-42 (audit); `thiet-ke-giao-dien-luong.md` M-L2 (hộp kiểm tra), M-L4 (xuất Excel, cảnh báo), M-L5 (duyệt).

## Đã có để dùng lại
`PayrollQueryService` (bảng lương, phạm vi dữ liệu, tên hiển thị), `PayrollCalculator` (5 cảnh báo dạng câu: W > N, chưa có hệ số KPI, OT vượt trần tháng, Net âm, Net < lương tối thiểu vùng), tham số `payroll.ot_monthly_hour_cap`, `payroll.region_min_wage`, `payroll.kpi_min_threshold`, `PayrollInputService.list`, `PayrollPeriodService.assertCalculable`.

## Chia bước

| Bước | Nội dung | BE | FE |
|---|---|---|---|
| F1 | **Mã cảnh báo**: calculator ghi mã thay câu (`W_GT_N`, `KPI_MISSING`, `OT_MONTH_CAP`, `NET_NEGATIVE`, `NET_BELOW_MIN_WAGE`, `NO_CONTRACT`...) kèm tham số (số giờ, W, N); phiếu cũ còn câu thì FE hiện nguyên văn | `PayrollCalculator`, `PayslipRow/Detail.warnings` thành `[{code, params}]` (giữ đọc được dữ liệu cũ) | Dịch `Payroll.warnings.<code>` vi/en; lọc `warningType` |
| F2 | **Xuất Excel bảng lương** `GET /api/payroll/periods/{m}/export.xlsx` cùng bộ lọc bảng lương, cắt theo phạm vi, audit `PAYROLL_SHEET_EXPORTED` (ai, kỳ, bộ lọc, số dòng; không số tiền) | Apache POI (kiểm pom đã có chưa), stream, không giữ file trên server | Nút "Xuất Excel" ở bảng lương, nhắc "không chia sẻ" |
| F3 | **Kiểm trước thao tác** `GET /api/payroll/periods/{m}/checks?step=calculate\|submit\|publish` → `{blockers[], warnings[]}` mỗi mục `{code, count, params}` (chỉ đọc) | calculate: kỳ công chưa LOCKED (chặn), văn phòng chưa có vùng lương (chặn), người có công không hợp đồng (cảnh báo); submit: đếm theo mã cảnh báo của phiếu, người tự duyệt (thông báo cần ≥ 2 HR_COMPANY); publish: số người sẽ nhận | Hộp kiểm tra trước nút Tính, Gửi duyệt, Phát hành (tick xanh, đỏ, vàng; bấm cảnh báo thì lọc bảng lương) |
| F4 | **Trang người duyệt** `GET /api/payroll/periods/{m}/approval-summary` → `{totals, prevTotals, byOffice[], warnings[], inputsSummary, submittedBy, submittedAt, note, canDecide}`; cần `payroll:approve` | Tổng từ DB (một truy vấn group by), không tải mọi phiếu | Màn M-L5 `/payroll/[month]/review`: thẻ tổng có % so tháng trước, bảng theo văn phòng, cảnh báo, khoản nhập; nút Duyệt/Trả lại gọi `/api/approvals/{id}/approve\|reject`; người gửi chỉ xem |
| F5 | **Dữ liệu demo lương** `scripts/dev/demo-payroll.sql` chạy lại không nhân đôi: HR_COMPANY thứ hai, hợp đồng còn hiệu lực cho vài nhân viên demo, vùng lương văn phòng, kỳ công tháng trước đã LOCKED | Script SQL + dòng hướng dẫn trong README module payroll | — |

## Kịch bản test (rút từ đặc tả)
- F1: mỗi loại cảnh báo sinh đúng mã và tham số; không có câu tiếng Việt trong JSON mới; phiếu cũ (câu) vẫn đọc được.
- F2: HR văn phòng chỉ xuất người văn phòng mình; EMPLOYEE, MANAGER, ADMIN 403; có audit, audit không chứa số tiền; file mở được, số dòng bằng `totalElements` của cùng bộ lọc; kỳ chưa tính trả 409 `PAYROLL_SHEET_EMPTY`.
- F3: kỳ công chưa chốt thì `calculate` có blocker; OT vượt trần đếm đúng số người; chỉ một HR_COMPANY thì `submit` có thông báo; chỉ đọc (không đổi trạng thái); thiếu quyền 403.
- F4: người gửi `canDecide = false`; người có `payroll:approve` khác người gửi `canDecide = true`; tổng khớp tổng bảng lương; kỳ trước không có thì `prevTotals` null; HR văn phòng, EMPLOYEE 403.
- F5: chạy hai lần không lỗi, không nhân đôi; sau khi chạy, luồng mở kỳ → chốt → tính → gửi duyệt → duyệt chạy được bằng tài khoản demo.

## Đã chốt (Trường, 17/11)
1. Ngưỡng "Net chênh nhiều so với tháng trước": **để sau**, F3 không làm cảnh báo này.
2. Xuất Excel kỳ chưa tính: **không xuất được**. BE trả 409 `PAYROLL_SHEET_EMPTY` (kỳ chưa CALCULATED hoặc 0 phiếu); FE khóa nút và hiện "Kỳ chưa tính lương, chưa xuất được".

## Phân công song song
- Subagent A (BE): F1 -> F2 -> F3 -> F4, tuần tự, chạy test Maven.
- Subagent B (BE): F5, chỉ `scripts/dev/demo-payroll.sql` (không sửa code Java, không chạy Maven).
- Subagent C (FE): giao diện F1–F4 theo hợp đồng API ở bảng trên, trường mới khai báo optional.

## Không làm trong phiếu này
Cấu hình khoản lương M-L1 (phiếu riêng, lớn); PDF phiếu; bảo mật dữ liệu lương (việc #9); lương hiệu suất từ hợp đồng (chờ Cường).

## Nghiệm thu
BE: `./mvnw -B -Dmaven.repo.local=D:/DevCache/maven-repo -Dtest='com.hrmworkforce.backend.modules.payroll.**,ErdDocumentationTest,*Permission*,*Role*,AuditServiceTest' test` xanh rồi `verify` trước PR; Docker đã tắt. FE: lint, typecheck, test, build xanh. Báo cáo theo mẫu `docs/agent/README.md`.
