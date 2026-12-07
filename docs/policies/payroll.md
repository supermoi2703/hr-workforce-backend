# Quy chế tính lương

> Chính sách giả định của công ty cho đồ án (docs/04 mục 4.4, phần của Trường).
> Viết cho nhân viên đọc và để trợ lý hỏi đáp chính sách (AI-2) trích dẫn.
>
> **Phạm vi:** hệ thống tính **lương tạm tính hằng tháng** theo một quy chế lương cố định của công ty. Bảo hiểm và thuế
> thu nhập cá nhân là **số tạm tính** theo tỷ lệ và biểu thuế công bố. Số chính thức để kê khai, nộp và quyết toán do
> kế toán xác nhận. Hệ thống **không** thay vai trò kế toán.
>
> **Cách tính là cố định** (viết trong code, có test). Chỉ **các con số** (tỷ lệ bảo hiểm, mức giảm trừ, biểu thuế, hệ số
> làm thêm giờ...) là tham số có ngày hiệu lực: luật đổi con số thì HR thêm giá trị mới kèm ngày hiệu lực, không phải sửa
> code, và các kỳ lương đã khóa không bị ảnh hưởng.
>
> **Trạng thái: bản nháp 29/10/2026.** Số liệu pháp lý lấy từ trang tư vấn pháp luật, **chưa đối chiếu Công báo**.
> Các điểm chưa chốt nằm ở [mục 10](#10-điểm-chờ-chốt-xóa-mục-này-khi-chốt-xong).

## 1. Kỳ lương

- Kỳ lương là **tháng dương lịch**, từ ngày 1 đến ngày cuối tháng.
- Lương được tính sau khi HR **chốt công** của tháng (`attendance.md` mục 9), và chi trả khoảng **ngày 10 tháng sau**.

## 2. Các khoản trong phiếu lương

| Mã | Khoản | Cách tính |
|---|---|---|
| `BASIC` | Lương theo ngày công | Lương cơ bản × ngày công hưởng lương / ngày công chuẩn |
| `ALLOWANCE` | Phụ cấp cố định | Phụ cấp trong hợp đồng × ngày công hưởng lương / ngày công chuẩn |
| `OT` | Làm thêm giờ | Đơn giá giờ × số giờ làm thêm đã duyệt × hệ số |
| `BONUS`, `KPI_BONUS`... | Thưởng và các khoản khác | HR nhập theo kỳ, mỗi khoản có mã |
| `SI_EMP` | Bảo hiểm người lao động đóng | 10,5% × lương đóng bảo hiểm |
| `PIT` | Thuế thu nhập cá nhân | Biểu lũy tiến từng phần ([mục 4](#4-thuế-thu-nhập-cá-nhân)) |
| `ADJUST` | Truy lĩnh, truy thu, điều chỉnh kỳ trước | HR nhập, ghi lý do |
| | **Thực lĩnh** | Tổng thu nhập − bảo hiểm − thuế ± điều chỉnh |

Giải thích các đại lượng:
- **Lương cơ bản, phụ cấp cố định, lương đóng bảo hiểm:** lấy từ hợp đồng **đang có hiệu lực**. Lương thử việc ghi trong hợp đồng thử việc (tối thiểu 85% lương chính thức).
- **Ngày công hưởng lương** = ngày đi làm + ngày làm từ xa đã duyệt + ngày nghỉ có lương (phép năm, việc riêng có lương) + ngày lễ.
- **Ngày công chuẩn** = số ngày làm việc của tháng theo lịch văn phòng (thứ Hai đến thứ Sáu, kể cả ngày lễ). Tham số `payroll.standard_days_mode`.
- Ngày nghỉ không lương và ngày vắng không có trong ngày công hưởng lương.
- **Đi muộn, về sớm không bị trừ lương** (`attendance.md` mục 4).
- **Đơn giá giờ** = lương cơ bản / (ngày công chuẩn × 8). Tham số `payroll.hours_per_day`.

### 2.1. Tháng có thay đổi lương

Tăng lương, hết thử việc hay đổi hợp đồng **giữa tháng** thì tháng đó được chia thành các đoạn theo ngày hiệu lực. Mỗi đoạn tính với mức lương của đoạn đó, theo tỷ lệ ngày công trong đoạn.

## 3. Bảo hiểm bắt buộc

Tham số `payroll.rate_social`, `payroll.rate_health`, `payroll.rate_unemployment`, `payroll.insurance_cap_multiple`, `payroll.base_salary`, `payroll.region_min_wage`.
| | Người lao động | Công ty |
|---|---|---|
| Bảo hiểm xã hội | 8% | 17,5% |
| Bảo hiểm y tế | 1,5% | 3% |
| Bảo hiểm thất nghiệp | 1% | 1% |
| **Cộng** | **10,5%** | **21,5%** |
| Kinh phí công đoàn | — | 2% |

- Tính trên **lương đóng bảo hiểm** trong hợp đồng.
- **Mức sàn:** không thấp hơn lương tối thiểu vùng của văn phòng.
- **Mức trần:** bảo hiểm xã hội và y tế tối đa 20 lần lương cơ sở; bảo hiểm thất nghiệp tối đa 20 lần lương tối thiểu vùng.
- Phần của công ty không trừ vào lương, nhưng được tính vào **chi phí lương** trên báo cáo quỹ lương.

## 4. Thuế thu nhập cá nhân

- **Thu nhập chịu thuế** = tổng thu nhập − các khoản không tính thuế (phần tiền làm thêm giờ cao hơn lương giờ bình thường; tiền ăn trưa trong hạn mức).
- **Thu nhập tính thuế** = thu nhập chịu thuế − giảm trừ bản thân − giảm trừ người phụ thuộc − bảo hiểm người lao động đóng. Nhỏ hơn 0 thì bằng 0.
- **Thuế** tính lũy tiến từng phần theo biểu 5 bậc:

Tham số `payroll.personal_deduction`, `payroll.dependent_deduction`, `payroll.lunch_exempt_cap`.
Tham số `payroll.tax_bracket_1_upto`, `payroll.tax_bracket_2_upto`, `payroll.tax_bracket_3_upto`, `payroll.tax_bracket_4_upto`.
Tham số `payroll.tax_bracket_1_rate`, `payroll.tax_bracket_2_rate`, `payroll.tax_bracket_3_rate`, `payroll.tax_bracket_4_rate`, `payroll.tax_bracket_5_rate`.
| Bậc | Thu nhập tính thuế mỗi tháng | Thuế suất |
|---|---|---|
| 1 | Đến 10 triệu | 5% |
| 2 | Trên 10 đến 30 triệu | 10% |
| 3 | Trên 30 đến 60 triệu | 20% |
| 4 | Trên 60 đến 100 triệu | 30% |
| 5 | Trên 100 triệu | 35% |

- Số người phụ thuộc lấy theo đăng ký của nhân viên trong hồ sơ.
- Hệ thống chỉ tính **thuế tạm khấu trừ hằng tháng**, không quyết toán năm.

## 5. Làm thêm giờ

- Chỉ tính giờ làm thêm có **đơn đã duyệt**.
- Hệ số: ngày thường **150%**, ngày nghỉ hằng tuần **200%**, ngày lễ **300%**.
- Giới hạn: không quá **40 giờ/tháng** và **200 giờ/năm** (Bộ luật Lao động 2019, Điều 107). Đơn vượt giới hạn bị chặn khi gửi. Tham số `payroll.ot_rate_normal`, `payroll.ot_rate_weekly_off`, `payroll.ot_rate_holiday`, `payroll.ot_monthly_hour_cap`, `payroll.ot_yearly_hour_cap`.

## 6. Tham số có ngày hiệu lực

Tham số `payroll.region_min_wage`, `payroll.base_salary`, `payroll.insurance_cap_multiple`, `payroll.personal_deduction`, `payroll.dependent_deduction`, `payroll.lunch_exempt_cap`.
| Tham số | Giá trị | Hiệu lực từ | Căn cứ |
|---|---|---|---|
| Lương tối thiểu vùng I / II / III / IV | 5.310.000 / 4.730.000 / 4.140.000 / 3.700.000 đ | 01/01/2026 | NĐ 293/2025/NĐ-CP |
| Lương cơ sở | 2.340.000 đ | trước 01/7/2026 | |
| Lương cơ sở | 2.530.000 đ | 01/7/2026 | NĐ 161/2026/NĐ-CP |
| Trần bảo hiểm xã hội, y tế | 20 × lương cơ sở (46,8 triệu → 50,6 triệu từ 01/7/2026) | | Luật BHXH 2024 |
| Trần bảo hiểm thất nghiệp | 20 × lương tối thiểu vùng (vùng I: 106,2 triệu) | 01/01/2026 | Luật Việc làm 2025 |
| Giảm trừ bản thân | 15.500.000 đ/tháng | 01/01/2026 | NQ 110/2025/UBTVQH15 |
| Giảm trừ mỗi người phụ thuộc | 6.200.000 đ/tháng | 01/01/2026 | NQ 110/2025/UBTVQH15 |
| Biểu thuế 5 bậc | Mục 4 | Kỳ tính thuế 2026 | Luật Thuế TNCN 2025 (109/2025/QH15) |
| Tiền ăn trưa không tính thuế | 1.200.000 đ/tháng | 01/7/2026 | NĐ 253/2026/NĐ-CP |

Văn phòng nào thuộc vùng lương nào: xem `office.md`.

## 7. Duyệt và phát hành bảng lương

1. HR **tạo kỳ lương** sau khi công của tháng đã chốt.
2. Hệ thống **tính lương** cho cả công ty. HR rà soát, sửa các khoản nhập rồi **tính lại** bao nhiêu lần cũng được.
3. HR **gửi duyệt**. Người có quyền duyệt bảng lương duyệt hoặc trả lại kèm lý do.
4. Duyệt xong thì bảng lương **bị khóa**, không sửa được nữa.
5. HR **phát hành**: từ lúc này nhân viên mới xem được phiếu lương của mình.

Trước khi gửi duyệt, hệ thống cảnh báo các trường hợp bất thường để HR kiểm tra, ví dụ lương chênh nhiều so với tháng trước, thực lĩnh thấp hơn lương tối thiểu vùng, giờ làm thêm gần chạm giới hạn.

## 8. Phiếu lương

- Nhân viên xem phiếu lương **của chính mình**, gồm từng khoản và cách tính.
- Trong **3 ngày làm việc** sau khi phát hành, nhân viên bấm "Đúng" hoặc "Khiếu nại" kèm ghi chú. Tham số `payroll.complaint_days`.
- HR xử lý khiếu nại. Nếu sai thì khoản chênh lệch được đưa vào **kỳ lương sau** (`ADJUST`). Kỳ đã phát hành không sửa lại.
- Quản lý **không** xem được lương của nhân viên trong đội.

## 9. Không thuộc phạm vi

- Chi trả lương qua ngân hàng, hạch toán kế toán.
- Kê khai, nộp bảo hiểm và thuế; quyết toán thuế năm.
- Tính ngược từ lương thực nhận (net) ra lương tổng (gross).
- Khấu trừ thuế 10% cho hợp đồng dưới 3 tháng, cộng tác viên.
- Lương tháng 13, thưởng Tết: nếu có thì HR nhập như một khoản thưởng.

### 9.1. Ví dụ

Tháng 7/2026, văn phòng vùng I. Lương cơ bản 28.800.000 đ (cũng là lương đóng bảo hiểm), tiền ăn trưa 1.200.000 đ, 1 người phụ thuộc. Đi làm đủ công, không làm thêm giờ.

| Bước | Số tiền (đ) |
|---|---|
| Tổng thu nhập = 28.800.000 + 1.200.000 | 30.000.000 |
| Bảo hiểm người lao động = 10,5% × 28.800.000 | 3.024.000 |
| Thu nhập chịu thuế = 30.000.000 − 1.200.000 (ăn trưa trong hạn mức) | 28.800.000 |
| Giảm trừ = 15.500.000 + 6.200.000 | 21.700.000 |
| Thu nhập tính thuế = 28.800.000 − 3.024.000 − 21.700.000 | 4.076.000 |
| Thuế = 5% × 4.076.000 | 203.800 |
| **Thực lĩnh** = 30.000.000 − 3.024.000 − 203.800 | **26.772.200** |
| Chi phí công ty = 30.000.000 + 21,5% × 28.800.000 + 2% × 28.800.000 | 36.768.000 |

---

## 10. Điểm chờ chốt (xóa mục này khi chốt xong)

| # | Điểm | Đề xuất trong bản nháp |
|---|---|---|
| 1 | Ngày công chuẩn: theo lịch tháng hay cố định 22/26 | Theo lịch tháng của văn phòng (D9 trong `06`) |
| 2 | Ai duyệt bảng lương (hệ thống không có vai trò Kế toán/Giám đốc) | Người có quyền `payroll.approve`, ví dụ trưởng phòng HR |
| 3 | Trạng thái kỳ lương | Kỳ công: Mở → Đã khóa. Kỳ lương: Đã tính → Chờ duyệt → Đã duyệt (khóa) → Đã phát hành; trả lại từ Chờ duyệt về Đã tính. Không có "Đã chi trả" (`research_notes/trang_thai_ki_luong.md`) |
| 4 | Nghỉ không lương từ 14 ngày làm việc trở lên trong tháng thì không đóng bảo hiểm tháng đó | Theo hiểu biết chung, cần đối chiếu. Nếu khó thì ghi là giới hạn |
| 5 | Số người phụ thuộc lưu ở đâu | Cột trong hồ sơ nhân viên (A5, phần của Cường) hoặc khoản nhập theo kỳ |
| 6 | Phụ cấp nào chịu thuế | Chỉ tách tiền ăn trưa; các phụ cấp khác coi là chịu thuế |
| 7 | Cảnh báo bất thường (mục 7) | Tính bằng luật, ngưỡng là tham số; có thể để LLM viết câu giải thích |
| 8 | Hạn khiếu nại phiếu lương | 3 ngày làm việc |
