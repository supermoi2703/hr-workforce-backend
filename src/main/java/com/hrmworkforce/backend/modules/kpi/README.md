# Module `kpi` — KPI theo task

Đề xuất `docs/de-xuat/ot-kpi.md` mục 2, phiếu `docs/agent/tasks/kpi.md`, hợp đồng với lương
`docs/de-xuat/luong-kpi-cong-giao-tiep.md`. Chủ sở hữu: Trường. ERD: `docs/07` mục A12. Migration `V20261128_1..2`.

## 1. Bảng

| Bảng | Nội dung |
|---|---|
| `kpi_periods` | Một kỳ cho cả công ty mỗi tháng (trùng kỳ lương): `OPEN` → `RATING` (PM chấm) → `REVIEW` (sếp trực tiếp xem) → `LOCKED`. HR công ty mở khóa có lý do (`unlocked_*`) |
| `kpi_reviews` | Một dòng mỗi người mỗi tháng: ba thành phần máy tính, hệ số máy, hệ số sếp sửa + lý do, người khóa. `IN_REVIEW` hoặc `LOCKED` |
| `kpi_review_tasks` | Bản chụp các task đã tính (mốc giờ, hạn mốc, lần xong đầu, đúng hạn hay không) |
| `kpi_project_ratings` | PM chấm 1–5 cho một người ở một dự án trong tháng, kèm nhận xét |

Ràng buộc ở DB: điểm 1–5, PM không tự chấm mình, người khóa khác người được đánh giá, sửa hệ số phải có lý do, một dòng
mỗi (kỳ, người) và (kỳ, người, dự án). Dòng sửa tay có optimistic lock (`version`). Không có số tiền trong bảng nào.

## 2. Tham số (module `policy`, đọc theo ngày cuối tháng)

| Khóa | Mặc định | Khoảng | Theo văn phòng |
|---|---|---|---|
| `kpi.weight_on_time` | 0,5 | 0–1 | Không |
| `kpi.weight_attendance` | 0,2 | 0–1 | Không |
| `kpi.weight_rating` | 0,3 | 0–1 | Không |
| `kpi.target_on_time` | 0,95 | 0,8–1 | Có |
| `kpi.target_attendance` | 0,95 | 0,8–1 | Có |
| `kpi.criterion_cap` | 1,2 | 1–2 | Không |
| `kpi.rating_factor_1..5` | 0,6 / 0,8 / 1,0 / 1,1 / 1,2 | 0–2 | Không |
| `kpi.lock_day_of_next_month` | 3 | 1–28 | Không |

Trần chung và ngưỡng dưới dùng lại `payroll.kpi_cap` (1,5) và `payroll.kpi_min_threshold` (0,5), như đặc tả mục 2.3.
`KpiParamsProvider` gom các khóa thành `KpiParams`.

## 3. Quyền

`kpi:read` (ADMIN, HR, HR_COMPANY): HR xem KPI và tiến độ khóa trong phạm vi dữ liệu. `kpi:manage` (ADMIN,
HR_COMPANY): chuyển giai đoạn, tính lại và mở khóa với phạm vi toàn công ty. Quyền PM chấm và quản lý trực tiếp xem,
sửa, khóa dựa trên quan hệ với dự án hoặc nhân viên.

## 4. Tính máy (bước K2)

`calc/KpiCalculator` (hàm thuần) cho một người:

| Thành phần | Tỷ lệ | Điểm | Thiếu khi |
|---|---|---|---|
| Đúng hạn | phút mốc task đúng hạn / phút mốc mọi task được tính | min(tỷ lệ / `kpi.target_on_time`, `kpi.criterion_cap`) | Không có task có hạn (tổng phút mốc 0) |
| Chuyên cần | W / N | min(tỷ lệ / `kpi.target_attendance`, `kpi.criterion_cap`) | N = 0 |
| PM chấm | — | trung bình hệ số `kpi.rating_factor_*`, trọng số = phút mốc của task đã xong ở từng dự án | Chưa PM nào chấm |

Hệ số = tổng (trọng số x điểm) / tổng trọng số của phần có mặt, kẹp `payroll.kpi_cap`, làm tròn 3 chữ số, dưới
`payroll.kpi_min_threshold` thì 0. Ví dụ An (đúng hạn 40/50 giờ, công 22/23, Lan chấm 4 ở HRM 26 giờ, Minh chấm 5 ở
MINHLONG 20 giờ): 0,421 + 0,201 + 0,343 = **0,965**.

`KpiComputeService.compute(month, ids)` / `computeAll(month)`: đọc theo lô `TaskQueryService.kpiTasksOf`,
`TimesheetQueryService.attendanceOf` (N theo lịch văn phòng, chỉ trong thời gian làm việc của người đó), điểm PM của
kỳ, tham số theo ngày cuối tháng (mức đạt theo văn phòng). Kỳ tự mở `OPEN`; kỳ `LOCKED` thì không ghi. Upsert
`kpi_reviews` theo lô: chỉ phần máy, bỏ qua dòng `LOCKED`, không đổi gì nếu số liệu như cũ (không tăng `version`). Chụp
lại `kpi_review_tasks` của dòng chưa khóa. 1.000 người khoảng 1–2 giây trên Testcontainers.

## 5. Đọc từ module khác

`KpiQueryService.coefficientsOf(ids, month)` → `Map<UUID, KpiCoefficient(coefficient, status, reason)>` theo hợp đồng
`luong-kpi-cong-giao-tiep.md`: mọi id có key; chưa có dòng → `NOT_STARTED` (`NOT_COMPUTED`); chưa khóa → `IN_REVIEW`
với số máy (`NOT_LOCKED`, hoặc `NO_DATA` khi không có thành phần nào); đã khóa → `LOCKED` với số sếp sửa (`ADJUSTED`)
hoặc số máy. Không kiểm tra quyền. Lương chưa nối (bước K4).

## 6. API chấm và khóa (bước K3)

Hợp đồng REST, mã lỗi, thông báo và tích hợp FE ở `docs/de-xuat/kpi-api.md`.
Job `app.kpi.recompute-cron` mặc định chạy 01:30 giờ Việt Nam và tính lại các kỳ chưa khóa.
Bước K4 nối lương với `KpiQueryService`.
