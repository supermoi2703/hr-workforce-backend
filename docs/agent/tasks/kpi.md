# Phiếu việc KPI: mốc task, tính KPI theo tháng, chấm, khóa, nối lương

Nhánh `truongnd/feature/kpi` ở cả hai repo, một PR mỗi repo. Đọc `docs/agent/README.md` và `docs/agent/STATE.md` trước.

## Nguồn đặc tả (đặc tả thắng khi mâu thuẫn)

- `docs/de-xuat/ot-kpi.md` mục 2 (K3), mục 6 T14–T18.
- `docs/de-xuat/luong-kpi-cong-giao-tiep.md`: hợp đồng `KpiQueryService`, `KpiCoefficient`.
- `docs/de-xuat/goi-y-nhan-su-theo-task.md` mục 5.3: lý do nào được nói với PM dự án khác.

## Đã có để dùng lại

| Cần | Có sẵn |
|---|---|
| Task | `Task` (`status`, `completedAt`, `dueDate`, `estimateMinutes`, `assigneeEmployeeId`, `parentId`, `common`, `sprintId`, `projectId`, `type`, `priority`, `workCategoryId`). `TaskEvent` (`STATUS_CHANGED`, `DUE_CHANGED`, `ESTIMATE_CHANGED`, `ASSIGNEE_CHANGED`...). `Sprint.endDate` |
| Dự án | `ProjectQueryService.projectManagerOn(projectId, day)`, `activeProjectManagersOf(employeeId, from, to)` |
| Sếp trực tiếp | `OrgQueryService.managerOf(employeeId)`, `subordinatesOf(employeeId, directOnly)` |
| Chuyên cần | `TimesheetQueryService.summaryOf(ids, from, to)` có W. N đang tính riêng trong payroll |
| Lương | Tham số `payroll.kpi_cap` 1.5, `payroll.kpi_min_threshold` 0.5. Mã nhập `KPI_COEFFICIENT`. Cảnh báo `KPI_MISSING`. SPI `PerformancePaySource` (mặc định trả rỗng) |

## Chia bước

| Bước | Nội dung | Module | Ghi chú |
|---|---|---|---|
| K0 | **Mốc task.** Thêm cột `baseline_estimate_minutes`, `baseline_due_date`, `baseline_set_at`. Chụp mốc lần đầu task sang `IN_PROGRESS`. Sau đó chỉ PM sửa mốc, bắt buộc lý do. Đổi người làm thì chụp lại. Thêm sự kiện `BASELINE_SET`, `BASELINE_CHANGED`, `REMAINING_CHANGED`. Migration dựng lại mốc từ `task_events`. Hàm đọc theo lô `TaskQueryService.kpiTasksOf(employeeIds, month)` | project (Quang) | Trường viết, mở PR cho Quang duyệt. Chỉ thêm, không đổi hành vi giao task hay log giờ. FE: hiện mốc trong chi tiết task, PM sửa được kèm lý do |
| K1 | **Bảng và tham số.** `kpi_periods` (`OPEN` → `RATING` → `REVIEW` → `LOCKED`), `kpi_reviews` (ba thành phần, hệ số máy, hệ số sửa, lý do, người khóa), `kpi_review_tasks` (chụp danh sách task đã tính), `kpi_project_ratings` (PM, dự án, tháng, điểm 1–5, nhận xét). Khóa `kpi.weight_on_time` 0.5, `kpi.weight_attendance` 0.2, `kpi.weight_rating` 0.3, `kpi.rating_factor_1..5` 0.6/0.8/1.0/1.1/1.2, `kpi.lock_day_of_next_month` 3. ERD docs/07 | kpi (mới) | |
| W | **Worklog đọc giờ OT** (module `worklog` của Trường, phần còn lại của OT): trần ngày = 480 phút + phút OT có hiệu lực ngày đó; ngày nghỉ có OT thì cho log; phần vượt lưu `ot_state = WAIT`, chuyển `OK` khi phiếu OT có hiệu lực | worklog | Làm song song K1, không phụ thuộc KPI |
| K2 | **Tính máy.** Đúng hạn theo giờ mốc. Chuyên cần W/N: mở hàm công khai cho N ở timesheet. Điểm PM: trung bình theo giờ mốc của task đã xong ở từng dự án. Người PM cần chấm = người có task được tính ở dự án đó trong tháng (lấy từ `kpiTasksOf`, không cần hàm thành viên theo khoảng ngày). Thiếu thành phần thì chia lại trọng số. Tính theo lô cho cả công ty | kpi, timesheet | Hàm thuần, test đơn vị |
| K3 | **Chấm và khóa.** API PM chấm (chỉ PM của dự án trong tháng, không chấm chính mình). API sếp trực tiếp xem, sửa có lý do, khóa (người khóa khác người được đánh giá). HR công ty mở khóa có lý do khi kỳ lương chưa gửi duyệt. Thông báo: PM nhắc chấm, nhân viên "KPI đã khóa" | kpi | Quyền mới `kpi:read` (HR), `kpi:manage` (HR mở khóa) |
| K4 | **Nối lương.** Payroll gọi `KpiQueryService.coefficientsOf` theo lô. `LOCKED` lấy số đã khóa, `IN_REVIEW` lấy số máy kèm `KPI_NOT_LOCKED` khi V > 0. Số nhập tay `KPI_COEFFICIENT` ưu tiên cao nhất, kèm `KPI_MANUAL_OVERRIDE`. Lương hiệu suất theo cấu hình bậc và chức danh có ngày hiệu lực | payroll | T1-BE |
| K5 | **FE.** Màn PM "Chấm điểm thành viên", màn sếp "Duyệt KPI", màn nhân viên "KPI của tôi" (chỉ xem sau khi khóa, kèm danh sách task đã tính), màn HR "Tiến độ KPI" (có thể cắt) | FE | i18n vi + en |

Thứ tự: K0 → (K1, K2 song song) → K3 → K4. K5 làm theo hợp đồng API, chốt sau K1. **K0 làm trước seed 1.000 người**, để seed sinh sẵn mốc.

## Kịch bản test (rút từ đặc tả)

- **K0:**
  - task sang `IN_PROGRESS` lần đầu thì có mốc;
  - người làm sửa hạn sau đó thì mốc không đổi;
  - PM sửa mốc mà không có lý do → 400;
  - đổi người làm thì chụp lại mốc;
  - migration dựng đúng mốc từ sự kiện của task seed.
- **T14:** 10 giờ mốc đúng hạn và 30 giờ mốc trễ → đúng hạn = 0,25.
- **T15:** không task, W/N = 1,0, PM không chấm → hệ số 1,053 (chuyên cần 1,0 ÷ 0,95). W/N = 0,95 → 1,0.
- **T16:** sếp sửa hệ số không có lý do → 400.
- **T17:** quá hạn khóa → lương dùng số máy, cảnh báo `KPI_NOT_LOCKED`.
- **T18:** có `KPI_COEFFICIENT` nhập tay → lương dùng số nhập tay, cảnh báo `KPI_MANUAL_OVERRIDE`.
- **Thêm:**
  - task cha và việc chung không tính;
  - task hủy không tính;
  - task không có hạn (backlog chưa giao như HRM-10, việc chung như HRM-11) không vào tỷ lệ đúng hạn;
  - task đã tính ở tháng đã khóa, sau đó mở lại và xong lần nữa: không tính lại;
  - người làm ở hai dự án thì điểm PM tính trung bình theo giờ mốc;
  - PM tự chấm mình → 403;
  - người khóa là chính người được đánh giá → 403.

## Đã chốt (Trường, 24/11)

- Task không có hạn: bỏ khỏi tỷ lệ đúng hạn. Trong dữ liệu mẫu đó chỉ là việc backlog chưa giao (HRM-10) và việc chung (HRM-11). Không lấy ngày hết sprint thay hạn.
- Tháng đã khóa thì không mở lại, trừ giai đoạn hiệu chỉnh (HR công ty mở khóa có lý do). Task mở lại rồi xong ở tháng sau là việc PM tự sắp xếp: **không tính lại**, mỗi task chỉ tính một lần ở tháng xong đầu tiên.
- Bỏ hàm "thành viên dự án trong khoảng ngày": danh sách người PM chấm lấy từ task được tính.
- Worklog đọc giờ OT do Trường làm (module `worklog` là của Trường).

## Đã chốt thêm (Trường, 24/11 chiều)

- **Mức đạt: cách B, mức cao hơn 90%.** Mặc định `kpi.target_on_time` = 0,95, `kpi.target_attendance` = 0,95, `kpi.criterion_cap` = 1,2. Đây là tham số module `policy`: HR có quyền `policy:manage` sửa trên giao diện, có ngày hiệu lực, theo công ty hoặc văn phòng, có min/max (đề xuất mức đạt 0,8–1,0). Không cần code thêm màn hình.
- **Không có chuyện "làm 90% vẫn đủ tiền".** Mức đạt là điểm hệ số bằng 1,0, không phải ngưỡng qua/trượt. Dưới mức đạt thì giảm theo tỷ lệ, trên thì tăng. Ví dụ lương hiệu suất 4 triệu, chỉ đổi phần kịp hạn (trọng số 0,5, mức đạt 0,95): kịp hạn 90% góp 0,474; 95% góp 0,500; 100% góp 0,526. Lười 10% mất khoảng 210.000 đồng/tháng so với làm đủ.
- **Chỉnh tay cho từng người** đã có trong luồng: PM chấm 1–5 (chiếm 30%), sếp trực tiếp sửa hệ số cuối kèm lý do. HR chỉ chỉnh mức đạt chung, không sửa hệ số từng người.
- **Loại task (STORY / TASK / BUG):** KPI không phân biệt loại. Loại là thiết lập lúc tạo task, không thuộc KPI.
- **Khóa KPI chỉ sau khi HR chốt kỳ công.** Nút "Khóa KPI" bị tắt kèm dòng giải thích: "Chờ HR chốt kỳ công tháng này, vì phần đi làm đều lấy từ bảng công."

Không còn câu hỏi mở. Bắt đầu từ K0 và W.

## Tiến độ

- K0, W: đã merge (#60).
- K1, K2 (24/11): module `kpi` (README ở `modules/kpi`), migration `V20261128_1..2`. Trần chung và ngưỡng dưới dùng lại `payroll.kpi_cap` / `payroll.kpi_min_threshold` (đặc tả 2.3), không thêm khóa `kpi.*` trùng. Hệ số làm tròn 3 chữ số. T15 hiểu là điểm chuyên cần 1,0 (W/N đúng mức đạt 0,95); W/N = 1,0 cho 1,053 vì mức đạt 0,95. Chưa có endpoint: K3 thêm.
- K3 (24/11): API chấm, duyệt, khóa và mở khóa, thông báo và job tính lại. Hợp đồng cho bốn màn FE ở [kpi-api.md](../../de-xuat/kpi-api.md).
- K4 / T1-BE: payroll đọc mức theo bậc và chức danh vào cuối tháng, có API cấu hình và dùng hệ số KPI theo thứ tự ưu tiên ở [README payroll](../../../src/main/java/com/hrmworkforce/backend/modules/payroll/README.md#lương-hiệu-suất-và-kpi). Giao diện cấu hình và bản dịch cảnh báo thuộc T1-FE.

## Không làm trong phiếu này

- Nhận xét 360 độ.
- Dashboard KPI.
- Gợi ý ước lượng theo nhóm công việc (giai đoạn AI).
- Dùng hệ số KPI làm đầu vào cho AI gợi ý nhân sự: **không làm**, xem `ot-kpi.md` mục 2.6.
- Phần còn chờ Quang của OT: worklog `ot_state`, cộng OT vào năng lực, đếm vượt tháng.

## Nghiệm thu

- PR BE và PR FE xanh CI.
- Test K0–K4 theo kịch bản trên.
- Thử tay trên dữ liệu `scripts/dev`: PM chấm → sếp sửa và khóa → tính lương tháng đó thấy hệ số đúng.
