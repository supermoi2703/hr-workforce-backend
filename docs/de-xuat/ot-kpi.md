# Đề xuất: làm thêm giờ (OT) và KPI theo task

> Soạn 23/11/2026, Trường. **Đang chờ Trường duyệt, chưa code.** Hình minh họa luồng: trang "Luồng OT và KPI" (artifact, gửi riêng trong nhóm).
> Liên quan: `phan-bo-theo-workload.md`, `goi-y-nhan-su-theo-task.md` (Quang), `luong-kpi-cong-giao-tiep.md`, `policies/payroll-formula.md`.
> Mọi con số trong file là ví dụ hoặc mặc định ban đầu. Ngưỡng thật là tham số (`overtime.*`, `kpi.*`, `payroll.*`), seed bằng migration.

## 0. Đã chốt (không hỏi lại)

| Chủ đề | Chốt | Nghĩa là |
|---|---|---|
| Hướng OT | D | Mặc định hết giờ thì dừng. Task chạy lố thì xử lý ở task (dời hạn, chia task, đổi người). OT chỉ là ngoại lệ có phiếu |
| Phạm vi OT | Trong dự án | Chỉ OT cho task **đang giao cho chính người làm**, ở dự án người đó **đang là thành viên**. Task ở dự án khác là việc điều phối của PM (Quang), làm sau |
| Ai khởi tạo | O3 | OT có kế hoạch: PM giao, nhân viên xác nhận. OT phát sinh: nhân viên khai trong 2 ngày làm việc, PM duyệt |
| Thỏa thuận | Ngoài hệ thống | PM và nhân viên bàn ở chat. Hệ thống lưu phiếu, trạng thái và gửi thông báo tới đúng người liên quan |
| Chấm công | C3 | Không bắt chấm ra lúc hết giờ thường. Hệ thống ghép cặp lần chấm thành khoảng có mặt |
| OT đêm | (b) | Phần sau 22:00 tách thành dòng riêng trên phiếu lương, hệ số là tham số |
| Worklog | Phương án 2 | Mức chuẩn 8 giờ/ngày. Log vượt mức mà chưa có OT thì lưu ở trạng thái "chờ OT" |
| KPI | K3 | Máy tính (đúng hạn, chuyên cần) + PM chấm 1–5 theo dự án. Sếp trực tiếp xem, sửa có lý do, rồi khóa |
| Độ khó task | Bỏ | Dùng độ ưu tiên kiểu Jira (`LOW`, `MEDIUM`, `HIGH`, `URGENT`). Ưu tiên **không** nhân vào KPI |

## 1. OT

### 1.1 Phiếu OT

Một bảng duy nhất `overtime_requests`, hai loại:

| Loại | Ai tạo | Khi nào | Ai chốt | Gửi phiếu nghĩa là |
|---|---|---|---|---|
| `ASSIGNED` (yêu cầu làm thêm giờ) | PM của dự án | Trước khung giờ | Nhân viên bấm Đồng ý hoặc Từ chối | PM đề nghị. Nhân viên bấm Đồng ý là bằng chứng đồng ý (BLLĐ 2019 Điều 107) |
| `CLAIMED` (khai báo làm thêm) | Nhân viên | Trước khung giờ, hoặc sau đó tối đa `overtime.claim_window_working_days` (2) ngày làm việc | PM của dự án duyệt qua module Phê duyệt | Nhân viên gửi phiếu là đồng ý |

Cột chính: `employee_id`, `project_id`, `task_id`, `work_date`, `start_at`, `end_at` (thời điểm đầy đủ, cho phép qua nửa đêm), `kind`, `status`, `created_by`, `reason`, `approval_request_id` (chỉ `CLAIMED`), `responded_at`, và kết quả tính: `paid_minutes_normal`, `paid_minutes_night`, `day_type` (`NORMAL`, `WEEKLY_OFF`, `HOLIDAY`), `settled_at`.

**Điều kiện khi tạo phiếu (chặn nếu sai):**

1. `task_id` đang giao cho `employee_id`, task chưa `DONE`, và là task lá (không có task con).
2. Người làm là thành viên dự án. Dự án đang chạy.
3. Ngày làm việc thường: `start_at` không sớm hơn giờ kết thúc riêng của người đó (lịch giờ linh hoạt). Ngày nghỉ tuần, ngày lễ: khung giờ nào cũng được.
4. Ngày làm việc: giờ OT trong ngày không quá `overtime.max_daily_ratio_working_day` (0.5) × giờ chuẩn, tức 4 giờ với ngày 8 giờ. Ngày nghỉ tuần, ngày lễ: không quá `overtime.max_daily_total_hours` (12). Cả hai theo BLLĐ 2019 Điều 107 khoản 2 và NĐ 145/2020 Điều 60.
5. Không trùng khung với phiếu khác của cùng người ở trạng thái còn hiệu lực.
6. Không rơi vào ngày nghỉ cả ngày đã duyệt.
7. Tổng OT trong tháng, trong năm (gồm phiếu này) không vượt `payroll.ot_monthly_hour_cap` (40) và `payroll.ot_yearly_hour_cap` (200). Mặc định là **chặn**. Tham số `overtime.enforce_caps` = false thì chỉ cảnh báo.

Ví dụ: An thuộc dự án MINHLONG, được giao MINHLONG-7. Lan (PM MINHLONG) tạo phiếu 10/12, 18:00–21:00 cho An. Lan không chọn được Bình vì MINHLONG-7 không giao cho Bình. An không khai được OT trên task HRM-31 nếu An không thuộc dự án HRM.

**PM tự làm thêm:** PM không tự giao cho mình. PM khai `CLAIMED`, người duyệt là trưởng phòng (`DEPARTMENT_HEAD`).

### 1.2 Trạng thái

```
ASSIGNED:  WAIT_EMPLOYEE --đồng ý--> ACTIVE
                         --từ chối--> REJECTED
                         --PM hủy--> CANCELLED
                         --tới start_at mà chưa bấm--> EXPIRED
CLAIMED:   WAIT_APPROVAL --PM duyệt--> ACTIVE
                         --PM từ chối--> REJECTED
                         --nhân viên rút--> CANCELLED
ACTIVE --đơn nghỉ cả ngày được duyệt, hoặc PM hủy trước start_at--> CANCELLED
ACTIVE --tính giờ thật xong--> SETTLED
```

- `CLAIMED` gửi vào `ApprovalService.submit` với `ApprovalType.OVERTIME`, một bước `SPECIFIC` là PM dự án (hoặc `DEPARTMENT_HEAD` nếu người khai là PM). Handler `OvertimeApprovalHandler` đổi trạng thái ở `onApproved/onRejected/onWithdrawn`.
- `ASSIGNED` không qua module Phê duyệt: PM đã là người quyết, nhân viên chỉ xác nhận. Xác nhận là một API riêng.
- Phiếu `SETTLED` được tính lại nếu lần chấm hoặc quyết định của HR về ngày đó thay đổi trước khi kỳ công khóa.

### 1.3 Tính giờ OT thật (ghép cặp lần chấm)

1. Lấy mọi lần chấm của người đó trong `work_date` (và phần qua nửa đêm của phiếu), xếp theo giờ.
2. Ghép 1–2, 3–4, ... thành **khoảng có mặt**. Số lần chấm lẻ thì ngày đó coi như thiếu chấm ra. OT bằng 0 tạm thời cho tới khi HR quyết (dùng lại luồng "HR quyết ngày thiếu check-out").
3. Giờ OT trả = giao của (khoảng có mặt) với (khung phiếu), trừ phần trùng giờ làm thường trong lịch, làm tròn xuống theo bước `overtime.rounding_minutes` (15).
4. Tách phần nằm trong 22:00–06:00 thành giờ đêm (BLLĐ Điều 106).
5. Phiếu qua nửa đêm thì cả phiếu tính cho `work_date` của phiếu, loại ngày theo `work_date`. `end_at` không muộn hơn `overtime.latest_end_next_day` (06:00 hôm sau).

**Gán ngày cho lần chấm sau nửa đêm (sửa ở module chấm công).** Hiện `work_date` của lần chấm là ngày lịch theo múi giờ văn phòng, nên lần chấm 01:30 rơi sang hôm sau. Ngày hôm sau khi đó có số lần chấm lẻ, bị báo thiếu chấm ra, và `firstIn` sai. Luật mới: lần chấm trước `end_at + overtime.punch_grace_minutes` (30) của một phiếu `ACTIVE` ngày hôm trước thì gán `work_date` = ngày hôm trước. Ngoài khoảng đó thì giữ như cũ. Ví dụ: quên chấm ra, sáng hôm sau 9:00 mới chấm. Lần chấm 9:00 vẫn thuộc hôm sau.

| Tình huống | Lần chấm | Khung | Trả |
|---|---|---|---|
| Ở lại liền | 8:58 · 20:45 | 18:00–21:00 | 2:45 thường |
| Ở lại liền, giờ lẻ | 8:58 · 20:40 | 18:00–21:00 | 2:30 thường (làm tròn xuống bước 15 phút) |
| Về rồi quay lại | 8:58 · 18:01 · 20:55 · 23:10 | 21:00–23:00 | 1:00 thường + 1:00 đêm |
| Lẻ lần chấm | 8:58 · 18:01 · 20:55 | 21:00–23:00 | 0, chờ HR |
| Qua nửa đêm (thứ Bảy 12/12) | 20:58 · 01:32 (13/12) | 21:00–01:30 | 1:00 nghỉ tuần + 3:30 đêm nghỉ tuần, tính cho 12/12 |
| Ở lại ngoài khung | 8:58 · 22:00 | 18:00–20:00 | 2:00. Phần 20:00–22:00 không trả, vào báo cáo "ở lại không đăng ký" |

Ví dụ qua nửa đêm đặt vào ngày nghỉ, vì ngày làm việc chỉ được tối đa 4 giờ OT. Muốn không làm tròn thì đặt `overtime.rounding_minutes` = 1.

**Bảng công ngày đó:** công ngày vẫn tính như cũ từ lần chấm đầu và cuối. Phần OT không làm tăng công, vì công đã có trần theo lịch. Khi làm cần kiểm `TimesheetCalculator`: với 4 lần chấm, `worked` hiện tính cả khoảng nghỉ 18:01–20:55. Chỉ là con số hiển thị, nhưng nên đổi sang tổng các khoảng có mặt.

### 1.4 Tiền OT

Lương không còn nhập tay giờ OT. Lương đọc `OvertimeQueryService.hoursOf(employeeIds, period)` trả 6 con số mỗi người: thường, đêm × ngày thường, nghỉ tuần, lễ.

| Dòng | Khóa hệ số | Mặc định |
|---|---|---|
| OT ngày thường | `payroll.ot_rate_normal` | 1.5 (có sẵn) |
| OT nghỉ tuần | `payroll.ot_rate_weekly_off` | 2 (có sẵn) |
| OT lễ | `payroll.ot_rate_holiday` | 3 (có sẵn) |
| OT đêm ngày thường | `payroll.ot_night_rate_normal` | 2.0 (mới) |
| OT đêm nghỉ tuần | `payroll.ot_night_rate_weekly_off` | 2.7 (mới) |
| OT đêm lễ | `payroll.ot_night_rate_holiday` | 3.9 (mới) |

Mặc định đêm lấy theo NĐ 145/2020 Điều 57: 150% + 30% đêm + 20% × lương giờ ngày đó, ra 200% / 270% / 390%. Khi làm phải đối chiếu lại văn bản, và chỉ ghi trong policy, không viết số cứng trong code.

Mã nhập tay `OT_HOURS_*` cũ: giữ để HR sửa ngoại lệ. Nếu có giá trị nhập tay thì nó thay giá trị hệ thống cho người đó, kèm cảnh báo `OT_MANUAL_OVERRIDE`. Cảnh báo `OT_MONTH_CAP` giữ nguyên.

### 1.5 Worklog (phương án 2)

- Trần ngày = `payroll.hours_per_day` × 60 (480 phút) + số phút của phiếu OT `ACTIVE`/`SETTLED` trong ngày đó.
- Phần log trong trần: `ot_state = NONE`. Phần vượt trần: vẫn lưu, `ot_state = WAIT`. Không quá `overtime.max_daily_total_hours` (12 giờ).
- Khi phiếu OT của ngày đó chuyển `ACTIVE`: các dòng `WAIT` trong khung mới được tính lại thành `OK`.
- Phiếu bị từ chối hoặc hết hạn: dòng vẫn là `WAIT`, hiện cờ "ngoài giờ chưa duyệt". Giờ đó **vẫn tính vào giờ thực tế của task**, vì việc đã làm. Nhưng không có tiền OT.
- Cột mới `ot_state` (`NONE`, `WAIT`, `OK`). Không dùng cột `status` vì cột này dành cho duyệt worklog (3.15).

Ví dụ: 10/12 An log 6 giờ MINHLONG-7 và 4 giờ MINHLONG-9. Có phiếu 18:00–21:00 nên trần là 11 giờ, cả 10 giờ là `NONE`/`OK`. Ngày 11/12 An log 9 giờ, không có phiếu: 1 giờ là `WAIT`, và màn hình gợi ý "Khai báo làm thêm?".

### 1.6 Workload (Quang)

- OT `ACTIVE` của một ngày cộng vào năng lực ngày đó qua tham số `extra` của `CapacityCalculator` (đã có chỗ, hiện `AvailabilityReader` truyền `Map.of()`). Cần Quang mở một SPI ở module project (ví dụ `CapacityExtraSource`). Module overtime cài SPI đó. Không sửa trực tiếp module của Quang.
- `personDays` hiện chỉ cộng `extra` trong vòng lặp ngày làm việc, nên OT thứ Bảy bị bỏ. Cần cộng cả ngày nghỉ có OT.
- Workload hiện đếm "vượt 40 giờ/tháng" bằng tải vượt năng lực. Khi OT đã cộng vào năng lực, phần vượt sẽ giảm, và cảnh báo 40 giờ không bao giờ bật cho OT đã duyệt. Đề nghị: giờ vượt tháng = giờ OT đã duyệt + phần tải vẫn còn vượt sau khi cộng OT. So với một khóa chung `payroll.ot_monthly_hour_cap`, bỏ khóa riêng `workload_month_overtime_max_hours`.

### 1.7 Chốt kỳ công

- Không cho khóa kỳ công khi còn phiếu `WAIT_EMPLOYEE` hoặc `WAIT_APPROVAL` có `work_date` trong kỳ. Thêm mã chặn `LOCK_BLOCKED_PENDING_OVERTIME` cạnh `LOCK_BLOCKED_MISSING_OUT` trong `lockCheck` (đang là SQL viết thẳng, thêm một truy vấn nữa là đủ, chưa cần SPI). Màn hình liệt kê các phiếu đang chặn.
- Hạn khai còn mở lúc khóa thì chỉ cảnh báo. Phiếu khai sau khi kỳ đã khóa vẫn được duyệt, nhưng ghi `timesheet_late_changes` với nguồn mới `OVERTIME_APPROVED` (thêm vào enum và CHECK). Tiền vào kỳ sau bằng ADJUST (giống giải trình muộn).
- Sau khi phiếu đổi trạng thái, module overtime phát `OvertimeChangedEvent(employeeId, workDate)`. Bảng công nghe sau commit để tính lại ngày đó, chép theo mẫu `TimesheetLeaveListener`.

### 1.8 Thông báo

Chỉ gửi người liên quan:

| Sự kiện | Người nhận |
|---|---|
| `OVERTIME_ASSIGNED` | Nhân viên được giao |
| `OVERTIME_RESPONDED` (đồng ý / từ chối) | PM đã giao |
| Khai báo chờ duyệt, kết quả duyệt | Qua module Phê duyệt (tự có) |
| `OVERTIME_CANCELLED` (PM hủy, trùng đơn nghỉ) | Nhân viên |
| `OVERTIME_CLAIM_HINT` (sáng hôm sau: "hôm qua bạn ở lại tới 20:00, chưa có phiếu") | Nhân viên, tham số bật/tắt |

Mỗi loại mới cần thêm nhãn i18n ở FE (vi + en).

### 1.9 API (dự kiến)

| Phương thức | Đường dẫn | Ai |
|---|---|---|
| `POST` | `/api/overtime/assignments` | PM của dự án |
| `POST` | `/api/overtime/{id}/accept`, `/decline` | Nhân viên được giao |
| `POST` | `/api/overtime/{id}/cancel` | PM (ASSIGNED) hoặc nhân viên (CLAIMED chờ duyệt) |
| `POST` | `/api/overtime/claims` | Nhân viên. Body có thể để trống giờ, hệ thống điền từ lần chấm |
| `GET` | `/api/overtime/me?month=` | Nhân viên |
| `GET` | `/api/projects/{id}/overtime?month=` | PM dự án |
| `GET` | `/api/overtime?month=&officeId=` | HR (`overtime:read`), kèm báo cáo "ở lại không đăng ký" |
| `GET` | `/api/overtime/claim-draft?date=` | Nhân viên: gợi ý task và khung giờ từ lần chấm |

Quyền: "là PM" và "là thành viên" kiểm qua service công khai của module project. Quyền mới duy nhất là `overtime:read` cho HR.

### 1.10 Màn hình

- **Nhân viên:** trang "Làm thêm giờ của tôi" (danh sách theo tháng, nút Đồng ý/Từ chối, nút Khai báo). Ở ô worklog: cờ `WAIT` và gợi ý khai báo.
- **PM:** trong chi tiết task có nút "Giao làm thêm giờ", danh sách OT của dự án. Duyệt khai báo ở trang Phê duyệt (đã có).
- **HR:** báo cáo OT theo kỳ, ở lại không đăng ký, người sắp chạm trần 40/200.

### 1.11 Tình huống biên

| # | Tình huống | Xử lý |
|---|---|---|
| 1 | Task đổi người làm sau khi phiếu đã `ACTIVE` | Phiếu giữ nguyên (người đã đồng ý vẫn làm thêm được). Phiếu mới chỉ cho người làm mới |
| 2 | Task chuyển `DONE` trước giờ OT | Phiếu vẫn `ACTIVE`. PM tự hủy nếu không cần |
| 3 | Lịch giờ linh hoạt đổi sau khi phiếu `ACTIVE` | Kiểm lại lúc tính: phần trùng giờ thường mới không được trả |
| 4 | Nghỉ nửa ngày cùng ngày | Không hủy phiếu. Chỉ đơn nghỉ cả ngày mới hủy |
| 5 | Chấm qua nửa đêm có `work_date` của ngày sau | Lúc ghép cặp, lấy thêm lần chấm ngày sau trước `end_at` của phiếu (xem mục 4) |
| 6 | PM rời dự án khi phiếu đang chờ | Người duyệt rơi về trưởng phòng (luật duyệt có sẵn) |
| 7 | Hai PM cùng dự án | PM nào cũng giao được. Duyệt khai báo: PM chính |

## 2. KPI (K3)

### 2.1 Kỳ và trạng thái

Kỳ KPI theo tháng, trùng kỳ lương. `kpi_periods`: `OPEN` → `RATING` (PM chấm) → `REVIEW` (sếp trực tiếp xem) → `LOCKED`. Mỗi người một dòng `kpi_reviews`.

### 2.2 Ba thành phần

**a. Đúng hạn (máy tính).**

- Chỉ tính task lá. Task tính cho người đang là assignee lúc hoàn thành.
- Task vào tháng mà `completed_at` rơi vào. Task có hạn mốc trong tháng mà cuối tháng chưa xong thì tính là trễ ở tháng đó. Nếu sau đó xong thì không tính lại.
- Trọng số = giờ ước lượng mốc (`baseline_estimate`), không đếm số task. Đếm số task thì người ta sẽ chia nhỏ task để ăn điểm.
- Đúng hạn nghĩa là `completed_at` ≤ cuối ngày của hạn mốc (`baseline_due`). Task không có hạn mốc thì bỏ ra khỏi phép tính.

$$\text{đúng hạn}=\frac{\sum \text{giờ mốc của task đúng hạn}}{\sum \text{giờ mốc của task tính trong tháng}}$$

**b. Chuyên cần (máy tính).** W / N lấy từ bảng công (công hưởng lương trên ngày công chuẩn). Cần mở hàm công khai cho N ở timesheet (module của Trường).

**c. PM chấm (1–5) theo từng dự án.** Đổi sang hệ số bằng `kpi.rating_factor_1..5` (mặc định 0.6, 0.8, 1.0, 1.1, 1.2). Một người ở nhiều dự án thì lấy trung bình theo giờ mốc của task đã xong ở từng dự án. PM chỉ chấm người có task được tính ở dự án mình trong tháng.

### 2.3 Công thức

$$c_{\text{máy}}=w_1\cdot\text{đúng hạn}+w_2\cdot\text{chuyên cần}+w_3\cdot\text{PM chấm}$$

- `kpi.weight_on_time` 0.5, `kpi.weight_attendance` 0.2, `kpi.weight_rating` 0.3.
- **Có mức đạt (chốt 24/11):** đúng hạn và chuyên cần chia cho mức đạt trước khi nhân trọng số, mỗi phần kẹp ở `kpi.criterion_cap` (1,2). Mặc định `kpi.target_on_time` 0,95, `kpi.target_attendance` 0,95. HR sửa trên màn tham số chính sách (module `policy`), có ngày hiệu lực. Điểm PM đổi qua bảng 1–5 nên không cần mức đạt.
- Thiếu thành phần nào (ví dụ không có task nào) thì bỏ nó ra và chia lại các trọng số còn lại cho tổng bằng 1.
- Kẹp theo `payroll.kpi_cap` (1.5) và `payroll.kpi_min_threshold` (0.5), như lương đang làm.

Ví dụ An tháng 12: đúng hạn 0.92, chuyên cần 1.0, Lan chấm 4 (1.1). c = 0.5×0.92 + 0.2×1.0 + 0.3×1.1 = 0.99. Lương hiệu suất 4.000.000 × 0.99 = 3.960.000.

### 2.4 Sếp trực tiếp xem và khóa

- Thấy từng thành phần và danh sách task đã tính. Được sửa hệ số cuối, bắt buộc ghi lý do. Lưu cả số máy tính và số đã sửa.
- Người khóa phải khác người được đánh giá. HR công ty mở khóa được, có lý do, khi kỳ lương chưa gửi duyệt.
- Hạn khóa: ngày `kpi.lock_day_of_next_month` (mặc định 3). Quá hạn mà chưa khóa thì lương dùng số máy tính, cảnh báo `KPI_NOT_LOCKED`. Không chặn lương.

### 2.5 Nối vào lương

- Cài `KpiQueryService.coefficientsOf(ids, period)` như hợp đồng trong `luong-kpi-cong-giao-tiep.md`. Trả `LOCKED` (số đã khóa), `IN_REVIEW` (số máy tính) hoặc `NOT_STARTED`.
- Mã nhập tay `KPI_COEFFICIENT` vẫn giữ, dùng để thay cho trường hợp ngoại lệ (cảnh báo `KPI_MANUAL_OVERRIDE`).
- Lương hiệu suất của từng người: cần cột ở hợp đồng (hỏi Cường). Trong lúc chờ: mã nhập `PERFORMANCE_SALARY` theo kỳ.

### 2.6 Ảnh hưởng tới thiết kế task (cần Quang)

| Cần | Vì sao | Đề xuất |
|---|---|---|
| Cột `baseline_estimate_minutes`, `baseline_due_date`, `baseline_set_at` | Ước lượng và hạn hiện sửa tự do. Không có mốc thì người làm có thể dời hạn để "đúng hạn" | Chụp mốc lần đầu task sang `IN_PROGRESS`. Sau đó chỉ PM sửa mốc, có lý do. Đổi người làm thì chụp lại cho người mới |
| Sự kiện `BASELINE_SET`, `BASELINE_CHANGED`, `REMAINING_CHANGED` | Có vết để giải thích KPI | Thêm vào `TaskEventKind` |
| Hàm đọc theo lô: task lá hoàn thành hoặc quá hạn mốc trong tháng, theo người | KPI tính cho 1.000 người không được gọi từng task | `TaskQueryService.completedLeafTasksOf(employeeIds, month)` |
| SPI năng lực OT | Mục 1.6 | `CapacityExtraSource` |
| Dữ liệu cũ và seed chưa có mốc | Không có mốc thì tháng cũ không có KPI | Migration dựng lại mốc từ `task_events`: lấy ước lượng và hạn tại lần đầu chuyển `IN_PROGRESS`. Task chưa từng sang `IN_PROGRESS` thì để trống |

Không nhân độ ưu tiên vào KPI. Ưu tiên chỉ để PM xếp việc. Gợi ý ước lượng theo trung vị/P80 của loại task (chỉ khi có từ 5 task cùng loại trở lên) để giai đoạn AI sau.

**KPI đọc gì từ task** (đối chiếu `main` 23/11):

| Trường | Dùng để | Ghi chú |
|---|---|---|
| `status`, `completedAt` | Task xong tháng nào. `CANCELLED` thì bỏ | Có |
| `baseline_due_date` | Đúng hạn hay trễ | Mốc chưa có. Task không có hạn thì bỏ khỏi tỷ lệ đúng hạn (chốt 24/11) |
| `baseline_estimate_minutes` | Trọng số | Mốc chưa có. Không có mốc thì dùng `estimateMinutes` lúc xong, gắn cờ "không có mốc" |
| `assigneeEmployeeId` lúc xong | Tính cho ai | Có |
| `parentId` (task lá), `common` (việc chung) | Bỏ task cha và việc chung | Có |
| `projectId` | Gộp theo dự án để nhân với điểm PM | Có |
| `type` (STORY: tính năng lớn; TASK: việc thường; BUG: sửa lỗi) | Tính như nhau | Mặc định, chờ Trường chốt |
| `priority`, `workCategoryId`, `loggedMinutes` | Chỉ hiển thị, không tính điểm | Có |

**Quan hệ với AI gợi ý nhân sự (kế hoạch của Quang):**

- Phần gợi ý theo luật trước M5 (vùng tải → kỹ năng → tuần cao nhất) **không đổi**.
- Phần AI học sau M5 (dự đoán giờ thật và khả năng đúng hạn) cần đúng hai cột mốc này làm đáp án. Nếu ước lượng và hạn sửa tự do thì "giờ thật / ước lượng" luôn gần 1 và mô hình không học được gì. Vì vậy làm mốc cho KPI là làm luôn dữ liệu cho AI.
- **AI không dùng hệ số KPI** làm đầu vào, chỉ dùng lịch sử task thô (giờ thật / mốc, đúng hạn, theo nhóm công việc). Lý do:
  - KPI thấp → ít được gợi ý → ít task → KPI càng thấp;
  - điểm PM chấm là chủ quan;
  - KPI gắn với lương, không được lộ cho PM dự án khác (mục 5.3 của `goi-y-nhan-su-theo-task.md`).
- Seed 1.000 người nhiều tháng (việc M5 của Trường) phải sinh task **có mốc và lịch sử sự kiện khớp nhau**, để một bộ dữ liệu dùng được cho cả KPI, AI học và timeline. Cột mốc vì thế làm **trước** seed.

### 2.7 Màn hình

- **PM:** "Chấm điểm thành viên" theo dự án và tháng: 1–5 và một dòng nhận xét.
- **Sếp trực tiếp:** "Duyệt KPI": bảng nhân viên, ba thành phần, số máy, ô sửa, lý do, nút khóa.
- **Nhân viên:** "KPI của tôi": xem sau khi khóa, kèm danh sách task đã tính.
- **HR:** tiến độ khóa theo phòng, mở khóa.

### 2.8 Tình huống biên

| # | Tình huống | Xử lý |
|---|---|---|
| 1 | Task mở lại sau khi đã tính ở tháng trước | Không tính lại. Tháng đã khóa chỉ mở trong giai đoạn hiệu chỉnh; task xong lại ở tháng sau cũng không tính (chốt 24/11) |
| 2 | Người vào giữa tháng | Chuyên cần theo N của người đó (bảng công đã xử lý) |
| 3 | Không thuộc dự án nào | Chỉ còn chuyên cần, nhưng sếp vẫn sửa được hệ số |
| 4 | PM không chấm trước hạn | Thiếu thành phần c, chia lại trọng số. Sếp thấy cờ "PM chưa chấm" |
| 5 | PM tự chấm mình | Không cho. PM được chấm bởi sếp trực tiếp ở bước xem |

## 3. Điểm cắm vào code

Dò ngày 23/11 trên `main` a074d03. Đường dẫn tính từ `src/main/java/com/hrmworkforce/backend/modules/`.

| Chỗ | Hiện có | Sửa | Của ai |
|---|---|---|---|
| Mẫu đơn | WFH: `leave/RemoteWorkService` một ngày, một bước duyệt, có `*_CANCEL` | Module mới `overtime` chép mẫu WFH cho `CLAIMED`. `ApprovalType.OVERTIME` (enum không có CHECK ở DB) | Trường |
| Nhân viên xác nhận | `ApproverResolver` không cho người được duyệt tự duyệt | `ASSIGNED` giữ xác nhận là trạng thái của module, không qua Phê duyệt | Trường |
| Rút đơn | `approvalService.withdrawByModule(type, id, reason)` | Dùng cho `CLAIMED` đang chờ | Trường |
| Lần chấm | `AttendancePunchService.record` (:82–118) đặt `work_date` theo ngày lịch. `summarizeByDay` chỉ trả min, max, count | Thêm `punchesOf(employeeId, day)` trả mọi lần chấm. Thêm luật gán ngày sau nửa đêm (mục 1.3) | Trường |
| Bảng công | `TimesheetCalculator` (:145–152) tính `worked = lastOut − firstIn − nghỉ trưa` | Đổi sang tổng các khoảng có mặt (mục 1.3) | Trường |
| Chốt kỳ | `TimesheetPeriodService.lockCheck` (:160–174, :429–473) | Mã chặn mới. `LateChangeSource.OVERTIME_APPROVED` + migration CHECK | Trường |
| Tính lại | `TimesheetLeaveListener` (AFTER_COMMIT, REQUIRES_NEW) | `TimesheetOvertimeListener` cùng mẫu | Trường |
| Lương | `PayrollCalculator` (:77–99) có 3 dòng OT từ `payroll_inputs`. `PayrollCalculationService.build` (:254–272) cộng giờ nhập tay | `OvertimeQueryService` đọc theo lô, nạp vào `PayrollInput`. Thêm 3 dòng đêm vào mảng `ots`, `groupOf/nameOf`, cột `ot_hours_night_*` ở `payslips`, 3 khóa hệ số mới | Trường |
| Worklog | `WorklogService.validate` (:100–120): trần 480/240, chặn ngày nghỉ | Đọc phút OT `ACTIVE` của ngày một lần. Ngày nghỉ có OT thì cho log. Cộng trần. Cột `ot_state` | Quang (module project) |
| Kiểm task cho OT | Chưa có hàm "task giao cho X và X là thành viên ngày D". `requireLoggableTask` kiểm quyền người đang đăng nhập | `TaskQueryService.requireOvertimeTask(taskId, employeeId, day)` | Quang |
| Năng lực | `AvailabilityReader` :50–51 truyền `extra` rỗng. `CapacityCalculator` :54–74 bỏ ngày nghỉ | SPI `CapacityExtraSource`, cộng cả ngày nghỉ | Quang |
| Vượt tháng | `WorkloadCalculator` :195–209 | Đếm theo mục 1.6 | Quang |
| Thông báo | `NotificationType` 12 loại. Đơn đi qua Phê duyệt đã có `APPROVAL_*` | 3 loại mới cho `ASSIGNED` (mục 1.8). FE: `Notifications.types.*`, `Approvals.types.*`, `Leave.inbox.types.*`, `AuditLog.values.*`, `approvals/types.ts`, `rules.ts SOURCE_PAGES` | Trường |

Tài liệu cũ cần sửa cho khớp: `payroll/README.md:102` ("OT đêm" chưa làm), `attendance/README.md:41` (OT không lấy từ lần chấm), `du-an-task-worklog-gop-y.md` mục 5 (OT chung, dự án tùy chọn). Mục 5 đó là hướng rộng hơn. Bản này làm trước trường hợp trong dự án.

Lỗi nhỏ thấy khi dò: `WorklogService.validate` lấy "hôm nay" bằng `LocalDate.now(clock)`, không theo múi giờ văn phòng. Báo Quang.

## 4. Việc cần người khác

| Ai | Việc | Cần trước |
|---|---|---|
| Quang | `TaskQueryService.requireOvertimeTask` | PR OT-1 (khoảng 26/11) |
| Quang | SPI `CapacityExtraSource` (cả ngày nghỉ); đếm vượt tháng theo OT đã duyệt; dùng chung khóa 40 giờ | PR OT-2 |
| Trường | Worklog: đọc phút OT, cho log ngày nghỉ có OT, cột `ot_state` (module `worklog` của Trường) | Phiếu KPI, bước W |
| Quang | Cột mốc của task, 3 loại sự kiện, hàm đọc task lá theo lô | PR KPI-1 (khoảng 30/11) |

Nếu Quang bận, Trường viết các thay đổi này trong module project, mở PR để Quang duyệt. Không gộp khi chưa có Quang đồng ý.
| Cường | Cột lương hiệu suất ở hợp đồng. Báo Cường: đơn OT (W5b) nay là việc của Trường | PR KPI-2 |

## 5. Kế hoạch (tới 07/12)

| PR | Nội dung | Ngày |
|---|---|---|
| M5 | Việc M5 của Trường: seed 1.000 người kèm lịch sử task nhiều tháng, `PayrollSource` cho dashboard | 23–28/11 |
| OT-1 (BE) | Bảng `overtime_requests`, hai luồng, `ApprovalType.OVERTIME` + handler, API, thông báo, ghép cặp lần chấm, `OvertimeQueryService` | 24–28/11 |
| OT-2 (BE) | Lương đọc OT + 3 khóa đêm, chặn khóa kỳ công, `ot_state` worklog, SPI năng lực | 28/11–01/12 |
| OT-3 (FE) | 3 màn nhân viên, PM, HR + i18n | 27/11–02/12 |
| KPI-1 (BE) | `kpi_periods`, `kpi_reviews`, `kpi_project_ratings`, tính máy, chấm, khóa, `KpiQueryService` | 01–04/12 |
| KPI-2 (FE) | 4 màn | 03–05/12 |
| Chốt | `policies/overtime.md`, `policies/kpi.md` (BLLĐ Điều 104: công bố quy chế), dữ liệu demo, sửa lỗi | 05–07/12 |

Nếu thiếu giờ, cắt theo thứ tự: gợi ý `OVERTIME_CLAIM_HINT`, báo cáo "ở lại không đăng ký", màn HR tiến độ KPI.

## 6. Kịch bản kiểm thử (rút từ đặc tả)

| # | Cho | Khi | Thì |
|---|---|---|---|
| T1 | An thuộc MINHLONG, MINHLONG-7 giao cho An | Lan giao OT 18–21 ngày 10/12 | Phiếu `WAIT_EMPLOYEE`. Chỉ An có thông báo |
| T2 | MINHLONG-7 giao cho An | Lan giao OT cho Bình trên MINHLONG-7 | 400, task không giao cho Bình |
| T3 | An không thuộc HRM | An khai OT trên HRM-31 | 400 |
| T4 | Phiếu T1 | An đồng ý, chấm 8:58 và 20:45 | Sau khi tính: 165 phút thường |
| T4b | Phiếu T1 | An đồng ý, chấm 8:58 và 20:40 | 150 phút (làm tròn xuống bước 15) |
| T4c | Ngày làm việc | Lan giao OT 17:30–22:30 (5 giờ) | 400, quá 4 giờ |
| T4d | Phiếu thứ Bảy 21:00–01:30 `ACTIVE` | Chấm 20:58 (12/12) và 01:32 (13/12) | Lần chấm 01:32 có `work_date` 12/12. Trả 60 nghỉ tuần + 210 đêm nghỉ tuần. Ngày 13/12 không bị báo thiếu chấm ra |
| T5 | Phiếu T1 | Không ai bấm tới 18:00 | `EXPIRED`, 0 phút |
| T6 | Phiếu 21–23 `ACTIVE` | Chấm 8:58, 18:01, 20:55, 23:10 | 60 thường + 60 đêm |
| T7 | Như T6 nhưng thiếu 23:10 | Tính | 0, ngày vào danh sách HR quyết |
| T8 | An đã có 38 giờ OT trong tháng | Lan giao thêm 3 giờ | Bị chặn (`enforce_caps` = true) |
| T9 | Phiếu `ACTIVE` ngày 10/12 | Đơn nghỉ cả ngày 10/12 được duyệt | Phiếu `CANCELLED`, An có thông báo |
| T10 | Phiếu `WAIT_APPROVAL` trong kỳ | HR khóa kỳ công | Bị chặn, phiếu được liệt kê |
| T11 | Kỳ công đã khóa | Khai báo ngày cuối kỳ được duyệt | Có dòng `timesheet_late_changes` |
| T12 | Không phiếu | An log 9 giờ trong ngày | 60 phút `WAIT` |
| T13 | T12, sau đó khai và được duyệt 18–19 | Tính lại | 60 phút `OK` |
| T14 | 2 task xong: 10 giờ mốc đúng hạn, 30 giờ mốc trễ | Tính KPI | Đúng hạn = 0.25 |
| T15 | Không task, PM không chấm | Tính KPI | W/N = 1,0 → hệ số 1,053 (chuyên cần 1,0 ÷ 0,95). W/N = 0,95 → 1,0 |
| T16 | Sếp sửa hệ số mà không ghi lý do | Lưu | 400 |
| T17 | Quá hạn khóa | Tính lương | Dùng số máy, cảnh báo `KPI_NOT_LOCKED` |
| T18 | Có `KPI_COEFFICIENT` nhập tay | Tính lương | Dùng số nhập tay, cảnh báo `KPI_MANUAL_OVERRIDE` |

## 7. Câu hỏi còn mở (đang dùng mặc định)

| # | Câu hỏi | Mặc định |
|---|---|---|
| 1 | Làm tròn giờ OT | Xuống theo bước 15 phút |
| 2 | Vượt trần 40/200 giờ: chặn hay cảnh báo | Chặn |
| 3 | Hạn khai OT phát sinh | 2 ngày làm việc |
| 4 | Chụp mốc task lúc nào | Lần đầu sang `IN_PROGRESS` |
| 5 | Trọng số KPI 0.5 / 0.2 / 0.3 và hệ số chấm 0.6–1.2 | Như trên, là tham số |
| 6 | Hạn khóa KPI | Ngày 3 tháng sau |
| 7 | Lương hiệu suất lấy ở đâu | Chờ Cường. Tạm dùng mã nhập |
| 8 | Người không thuộc dự án nào (HR, kế toán) làm thêm giờ thế nào | Bản này chưa có. Bảng để `project_id`, `task_id` cho phép null. Sau này mở `CLAIMED` không gắn task, sếp trực tiếp duyệt |
