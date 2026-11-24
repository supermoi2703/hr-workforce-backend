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
HR_COMPANY): mở khóa tháng đã khóa. PM chấm và sếp trực tiếp xem / sửa / khóa không cần quyền hệ thống.
