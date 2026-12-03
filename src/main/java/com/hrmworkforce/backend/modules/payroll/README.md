# Module `payroll` — Kỳ lương, tính lương, phiếu lương

Việc 2.7, 2.8, 2.9 (`docs/04`) và các việc mở rộng W2..W10 (đề xuất). Chủ sở hữu: Trường.
Luật: `docs/policies/payroll.md`. Công thức, tham số, ca tính tay, căn cứ pháp luật: [`docs/policies/payroll-formula.md`](../../../../../../../../docs/policies/payroll-formula.md).
Cổng KPI (làm sau): [`docs/de-xuat/luong-kpi-cong-giao-tiep.md`](../../../../../../../../docs/de-xuat/luong-kpi-cong-giao-tiep.md).

> Trạng thái: tài liệu đặc tả, chưa có code. Số BH và thuế là **số tạm tính**, không thay kế toán.

## 1. Làm gì

| Phần | Nội dung |
|---|---|
| Kỳ lương | Một kỳ cho cả công ty, dùng chung kỳ công (tháng dương lịch), 6 trạng thái |
| Tính lương | Hàm thuần: đầu vào snapshot (công, hợp đồng, tham số, khoản nhập) -> các dòng phiếu. Tính theo lô, chạy lại cho cùng kết quả |
| Duyệt | Người có `payroll:approve` (khác người gửi) duyệt hoặc trả lại, qua `ApprovalService` |
| Phát hành, phiếu | Nhân viên chỉ xem phiếu của mình khi kỳ đã phát hành; bấm "Đúng" hoặc "Thắc mắc" |
| Xuất | Bảng lương Excel theo kỳ (có audit) |

## 2. Trạng thái kỳ lương

```mermaid
stateDiagram-v2
    [*] --> OPEN
    OPEN --> LOCKED: HR chốt công
    LOCKED --> CALCULATED: HR bấm tính lương
    CALCULATED --> CALCULATED: tính lại, nhập khoản, bị trả lại
    CALCULATED --> APPROVED: duyệt (ApprovalService)
    APPROVED --> PUBLISHED: HR phát hành
    PUBLISHED --> CLOSED: hết hạn thắc mắc, không còn thắc mắc chưa xử lý
    CLOSED --> [*]
```

- "Chờ duyệt" **không phải trạng thái kỳ**: đơn duyệt do `ApprovalService` giữ, kỳ vẫn `CALCULATED`. Khi đơn đang chờ thì không tính lại, không sửa khoản nhập.
- `LOCKED` không mở lại. Dữ liệu muộn thành `ADJUST` ở kỳ sau.
- Thu hồi duyệt (`APPROVED` về `CALCULATED`, chưa phát hành): điểm mở, mặc định cho phép, bắt buộc lý do.
- Mọi chuyển trạng thái ghi log: ai, lúc nào, từ-sang, lý do.

## 3. Luồng

| Bước | Việc | Ai |
|---|---|---|
| Chốt công | Hết `MISSING_OUT` chưa quyết, tính lại cả tháng, kỳ sang `LOCKED` | HR (`payroll:manage`) |
| Tính | Đọc công đã chốt + hợp đồng + tham số, ghi phiếu mọi người; cảnh báo không chặn | HR |
| Duyệt | Gửi duyệt; người khác người gửi duyệt hoặc trả lại kèm lý do | `payroll:approve` |
| Phát hành | Kỳ `PUBLISHED`, nhân viên xem được phiếu, nhận thông báo (khi có W7) | HR |
| Thắc mắc | 3 ngày làm việc kể từ lúc phát hành (`payroll.complaint_days`). Hết hạn không phản hồi: coi như không thắc mắc | Nhân viên, HR |

### Tính theo lô (`PayrollCalculationService.calculate(tháng)`)

- Cần `payroll:manage` và phạm vi toàn công ty. Nhận việc (`beginCalculation`, commit ngay), rồi MỘT giao dịch: đọc theo lô, tính từng người bằng `PayrollCalculator`, xóa phiếu cũ của kỳ, batch insert `payslips` + `payslip_lines`, `completeCalculation` (kỳ `CALCULATED`, `summary` có số phiếu, cảnh báo, lỗi, tổng quỹ). Lỗi giữa chừng: rollback giữ kết quả cũ, rồi nhả claim.
- Người tính = người có hợp đồng hiệu lực trong tháng. Có công hoặc khoản nhập mà không có hợp đồng: bỏ qua, ghi ở summary. Văn phòng chưa khai vùng lương: người đó không có phiếu, ghi lỗi, cả lô vẫn chạy.
- `N` theo lịch văn phòng từng người; `W` theo đoạn lương từ `daysOf`; phụ thuộc từ `employee_sensitive_info.tax_dependents`; thực tập và HĐ dịch vụ không khấu trừ.
- Lương hiệu suất tiềm năng và hệ số KPI được đọc theo lô cho cả kỳ. Xem mục [Lương hiệu suất và KPI](#lương-hiệu-suất-và-kpi).
- Log và audit không có số tiền.

Thắc mắc đúng thì HR tạo `ADJUST` ở **kỳ sau** (kỳ đã phát hành không sửa). Có thắc mắc chưa xử lý thì chưa đóng kỳ được.

Ví dụ: phát hành T3 10/11 thì hạn thắc mắc hết T6 13/11; nhân viên thắc mắc 12/11 "thiếu 1 công", HR chấp nhận thì kỳ T11 có `ADJUST` dương.

## 4. Gross và Net

| Thành phần | Nội dung |
|---|---|
| A. Lương cố định tháng | Lương cơ bản theo công + phụ cấp (ăn trưa, đi lại/khác) + lương hiệu suất đã nhân hệ số KPI |
| B. Thu nhập thêm | Thưởng, thưởng vượt KPI (nhập tay), OT (ngày và đêm theo ba loại ngày) |
| **Gross** | A + B (+ `ADJUST`): trước BH và thuế |
| **Net** | Gross − BH người lao động − thuế TNCN. Thưởng đã nằm trong Gross và Net |

- Lương đóng BH lấy từ hợp đồng, **không** đổi theo KPI hay theo công.
- Đối tượng không đóng BH/thuế (thực tập, HĐ dịch vụ): Net = Gross, ghi "không khấu trừ, tự khai".
- KPI là lương hiệu suất (phần biến đổi x hệ số đạt), **không có khoản phạt tiền** (BLLĐ Điều 127 khoản 2). Chuyên cần là một tiêu chí KPI, không có "trừ 1%/lần muộn". Hệ số trên 100% là thưởng vượt KPI (có trần).
- Thưởng khác phụ cấp: thưởng nhập theo kỳ, phụ cấp cố định theo hợp đồng.

Ví dụ (lương cơ bản 16.000.000 = lương đóng BH, hiệu suất 4.000.000 x 90%, ăn trưa 1.000.000, thưởng 500.000, 0 người phụ thuộc): Gross 21.100.000; BH 1.680.000; thuế 146.000; Net 19.274.000. Từng bước ở `payroll-formula.md`.

## 5. Quyền

| Mã quyền | Làm được gì | Gán cho |
|---|---|---|
| `payroll:read` | Xem bảng lương, phiếu người khác trong phạm vi dữ liệu; xuất Excel | `HR`, `HR_COMPANY` |
| `payroll:manage` | Mở kỳ, chốt, tính, nhập khoản trong phạm vi, gửi duyệt, phát hành, đóng kỳ, xử lý thắc mắc | Mặc định `HR_COMPANY` |
| `payroll:approve` | Duyệt hoặc trả lại bảng lương | `HR_COMPANY`, khác người gửi |
| `payroll:config` | Thêm giá trị tham số có ngày hiệu lực | `HR_COMPANY` |
| (không cần) | Xem phiếu của chính mình | Mọi nhân viên, khi kỳ đã phát hành |

Quản lý không xem lương cả team; admin hệ thống mặc định không có `payroll:read`. Chủ phiếu xem và phản hồi qua API cá nhân sau khi phát hành; phiếu cá nhân chưa phát hành trả 404. Chỉ `HR_COMPANY` có `payroll:manage` với phạm vi toàn công ty được xem danh sách, xem chi tiết và xử lý thắc mắc. HR văn phòng chỉ xem bảng, phiếu và số lượng trong văn phòng của mình; tổng quỹ toàn công ty chỉ có ở phạm vi toàn công ty.

Audit khi xem bảng lương, tổng quỹ, phiếu người khác, đọc hoặc sửa khoản nhập, xuất Excel và đổi trạng thái. Metadata dùng mã, ID, trạng thái và số đếm; nội dung tự do được lưu trong hồ sơ nghiệp vụ tương ứng.

## 6. Tiếp giáp

| Module | Dùng để | Ghi chú |
|---|---|---|
| `TimesheetQueryService` (Trường) | Công hưởng lương `W`, chuyên cần | Chỉ đọc khi kỳ `LOCKED` |
| `ContractQueryService` (Cường) | Lương cơ bản, phụ cấp, lương đóng BH theo đoạn hiệu lực | Không tự kiểm quyền: lương phải kiểm |
| `PolicySettings` (Cường) | Tham số có ngày hiệu lực | Cần thêm khóa `payroll.*` |
| `ApprovalService` (Cường) | Duyệt bảng lương | Cần loại `PAYROLL_APPROVAL` |
| `MailService` | Gửi phiếu (W7) | Mặc định mail kèm link + tóm tắt |
| `KpiQueryService` (sau) | Hệ số KPI đã khóa | Xem file đề xuất cổng KPI |
| `PayrollFundQueryService` (Trường) | Quỹ lương theo tháng và Net phiếu gần nhất cho dashboard, chỉ kỳ đã phát hành | Không tự kiểm quyền: dashboard kiểm `payroll:read` |

## 7. Ngoài phạm vi

Chi trả ngân hàng, hạch toán, kê khai và quyết toán thuế, tính ngược Net ra Gross, thuế 10% HĐ dưới 3 tháng. Bảo mật dữ liệu lương (W10) là yêu cầu phi chức năng, làm sau, bắt buộc trước demo.

## 8. Hoàn thiện lương (phiếu F)

| Endpoint | Quyền | Nội dung |
|---|---|---|
| `GET /api/payroll/periods/{m}/payslips?warningType=` | `payroll:read` | Lọc theo mã cảnh báo; `warnings` của phiếu là `[{code, params, text}]` (phiếu cũ lưu câu chữ: `code = LEGACY`, `text` là câu gốc) |
| `GET /api/payroll/periods/{m}/export.xlsx` | `payroll:read` | Cùng bộ lọc và phạm vi với bảng lương; audit `PAYROLL_SHEET_EXPORTED` (không số tiền); kỳ chưa tính hoặc không có dòng: 409 `PAYROLL_SHEET_EMPTY` |
| `GET /api/payroll/periods/{m}/checks?step=calculate\|submit\|publish` | `payroll:read` | Hộp kiểm tra chỉ đọc: `{step, blockers[], warnings[]}`, mỗi mục `{code, count, params}` |
| `GET /api/payroll/periods/{m}/approval-summary` | `payroll:approve` hoặc `payroll:manage` (phạm vi toàn công ty) | Trang người duyệt: tổng, so tháng trước, theo văn phòng, cảnh báo, khoản nhập, `canDecide` |

Mã cảnh báo phiếu: `W_GT_N {w, n}`, `KPI_MISSING`, `KPI_NOT_LOCKED {coefficient}`, `KPI_MANUAL_OVERRIDE {systemCoefficient, kpiStatus}`, `OT_MONTH_CAP {hours, cap}`, `NET_NEGATIVE`, `NET_BELOW_MIN_WAGE`, `REGION_FALLBACK {region}`, `TIMESHEET_PENDING {days}`, `PAID_OUTSIDE_CONTRACT`, `OT_MANUAL_OVERRIDE {systemHours}`, `KPI_FIRST_MONTH`. Giao diện dịch theo mã.

Gửi duyệt (`POST .../submit`) và hộp kiểm tra bước `submit` chặn thêm hai trường hợp (rà soát 26/11):
- `INPUTS_CHANGED` / 409 `PAYROLL_RECALC_REQUIRED`: khoản nhập hiện hành đã thêm, sửa hoặc xóa sau lần tính cuối
  (so dấu vân tay danh sách id khoản nhập lưu trong `summary.inputsFingerprint`); phải tính lại.
- `CALC_ERRORS {count}` / 409 `PAYROLL_CALC_HAS_ERRORS`: lần tính cuối có người thuộc diện tính lương nhưng không ra
  phiếu (thiếu mức lương, vùng, lịch...); sửa dữ liệu rồi tính lại.

### Lương hiệu suất và KPI

`PerformancePaySource` đọc bậc và chức danh từ `EmployeeQueryService.findByIds`, rồi tra một lần các mức có hiệu lực đến ngày cuối tháng. Với mỗi bậc, lấy mức mới nhất cho chức danh khớp. Nếu thiếu, dùng mức chung mới nhất của bậc đó. Nếu vẫn thiếu thì V = 0.

Mức chung từ 01/01/2026 (VND) là INTERN 0, FRESHER 1.000.000, JUNIOR 2.000.000, MIDDLE 3.000.000, SENIOR 4.500.000, LEAD 6.000.000 và PRINCIPAL 8.000.000.

- `GET /api/payroll/performance-rates` trả danh sách mức hiện hành, lịch sử và tương lai. `active` đánh dấu mức mới nhất đã tới ngày hiệu lực của từng cặp bậc và chức danh (hoặc mức chung của bậc).
- `POST /api/payroll/performance-rates` nhận `{level, positionId?, amount, effectiveFrom}`. `amount` là số nguyên VND không âm. Bỏ qua `positionId` hoặc gửi null để áp dụng chung, hoặc gửi ID chức danh đang dùng. Tổ hợp bậc, chức danh và ngày hiệu lực phải duy nhất.
- `DELETE /api/payroll/performance-rates/{id}` xóa mức có ngày hiệu lực sau hôm nay. Mức đã tới ngày hiệu lực trả 409 `RATE_IN_USE`.

Cả ba API yêu cầu `payroll:config`. Khi tính lương, payroll gọi `KpiQueryService.coefficientsOf` một lần và áp dụng thứ tự sau.

| Ưu tiên | Hệ số sử dụng | Cảnh báo |
|---|---|---|
| Có khoản nhập `KPI_COEFFICIENT` | Số nhập tay | `KPI_MANUAL_OVERRIDE` với `systemCoefficient` (có thể null) và `kpiStatus` |
| `LOCKED` có hệ số | Số đã khóa | |
| `IN_REVIEW` có hệ số | Số máy | `KPI_NOT_LOCKED` với `coefficient` khi V > 0 |
| Các trường hợp còn lại | null (lương hiệu suất 0) | `KPI_MISSING` khi V > 0 |

**Tháng đầu vào làm** (ngày vào nằm trong kỳ, sau ngày đầu kỳ; Trường chốt 25/11): lương hiệu suất nhân thêm tỷ lệ công
W/N như dòng lương cơ bản. Chưa có hệ số theo bảng trên thì dùng 1,0 và cảnh báo `KPI_FIRST_MONTH` thay cho `KPI_MISSING`.
Ví dụ Chi bậc SENIOR (V = 4.500.000) vào ngày 15, đi 11/22 công, chưa có KPI: 4.500.000 x 1,0 x 11/22 = 2.250.000.
Người cũ không nhân W/N vì KPI đã phản ánh việc làm trong tháng.

### Giờ làm thêm (đã làm, đề xuất `docs/de-xuat/ot-kpi.md` mục 1.4)

- Lương đọc `OvertimeQueryService.minutesOf(ids, tháng)`: sáu số mỗi người (thường, đêm x ngày thường, nghỉ tuần, lễ), chỉ phiếu `SETTLED`, đổi phút sang giờ (2 chữ số).
- OT đêm (22:00-06:00) là ba dòng riêng `OT_NIGHT_NORMAL`, `OT_NIGHT_WEEKLY_OFF`, `OT_NIGHT_HOLIDAY` (nhóm B), hệ số `payroll.ot_night_rate_*` (mặc định 2.0 / 2.7 / 3.9). Cột phiếu `ot_hours_night_*`.
- Phần miễn thuế của mỗi dòng OT = tiền OT - tiền giờ đó theo đơn giá thường, như ba dòng ban ngày.
- `OT_MONTH_CAP` so tổng cả sáu loại giờ với `payroll.ot_monthly_hour_cap` (chỉ cảnh báo; module overtime đã chặn lúc tạo phiếu).
- Nhập tay: HR thêm bất kỳ mã `OT_HOURS_*` nào (sáu mã, gồm `OT_HOURS_NIGHT_*`) cho một người thì cả sáu số của người đó lấy từ nhập tay (mã không nhập = 0), phiếu có cảnh báo `OT_MANUAL_OVERRIDE {systemHours}`. Dùng khi phiếu làm thêm bị lệch lần chấm (`ODD_PUNCHES`).
