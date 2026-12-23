# Công thức lương, tham số và căn cứ pháp luật

> Đặc tả công thức cho module `payroll` (`src/main/java/com/hrmworkforce/backend/modules/payroll/README.md`). Mức dev: đủ để viết code và test.
> Là chắt lọc phục vụ đồ án, **không phải tư vấn pháp lý**. Số liệu chưa đối chiếu bản gốc được ghi rõ ở [mục 8](#8-căn-cứ-pháp-luật) và [mục 9](#9-cần-đối-chiếu-bản-gốc).
> Luật nghiệp vụ cho nhân viên đọc: `payroll.md`. File này bổ sung phần Gross/Net, lương hiệu suất KPI và chi tiết tính.

## 1. Quy ước

- Tiền VND, tính từng tháng dương lịch. **R(x)** = làm tròn HALF_UP về đồng (tham số `payroll.round_unit`). Đại lượng trung gian (tỷ lệ, đơn giá giờ) **không làm tròn**; mỗi dòng phiếu làm tròn **một lần**.
- **N** = ngày công chuẩn (T2-T6 trừ lễ, cộng T7 làm bù, theo lịch văn phòng). **W** = công hưởng lương = tổng `paid_units` của bảng công đã chốt.
- **L** = lương cơ bản, **S** = lương đóng BH (đều theo hợp đồng hiệu lực; tháng nhiều đoạn lương thì cộng từng đoạn).
- Dấu "x" là nhân, "/" là chia.
- Tham số resolve theo **ngày cuối kỳ**; giá trị đã resolve được lưu cứng vào phiếu.

## 2. Gross và Net

| Thành phần | Nội dung |
|---|---|
| A. Lương cố định tháng | Lương cơ bản theo công + phụ cấp (ăn trưa, đi lại/khác) + lương hiệu suất đã nhân hệ số KPI |
| B. Thu nhập thêm | Thưởng, thưởng vượt KPI (nhập tay), OT |
| Gross | A + B (+ `ADJUST`): trước BH và thuế |
| Net | Gross − BH người lao động − thuế TNCN. Thưởng nằm trong cả hai |

Đối tượng không đóng BH/thuế (thực tập, HĐ dịch vụ): Net = Gross, ghi "không khấu trừ, tự khai". Lương đóng BH không đổi theo KPI. Thưởng khác phụ cấp (thưởng nhập theo kỳ, phụ cấp cố định theo hợp đồng).

## 3. Công thức

Lương theo công và phụ cấp (**P** = mức phụ cấp trong hợp đồng, gồm ăn trưa và phụ cấp khác):

- **BASIC** = R(L x W / N)
- **ALLOW** (từng phụ cấp) = R(P x W / N)

Lương hiệu suất (**V** = phần biến đổi trong hợp đồng, **c** = hệ số đạt KPI đã khóa, 0 ≤ c ≤ trần):

- **PERF** = R(V x c)

OT ở mục 5, thưởng **BONUS** nhập tay. Tổng:

- **Gross** = BASIC + tổng các ALLOW + PERF + BONUS + tổng các dòng OT + ADJUST

BH người lao động, kẹp lương đóng giữa sàn và trần (**m** = lương tối thiểu vùng, **b** = lương cơ sở):

- Lương đóng BHXH, BHYT: **b1** = min(max(S, m), 20 x b)
- Lương đóng BHTN: **b2** = min(max(S, m), 20 x m)
- **SI** = R(8% x b1) + R(1,5% x b1) + R(1% x b2)

Thuế (**n** = số người phụ thuộc, **H** = hạn mức ăn trưa miễn thuế):

- Thu nhập chịu thuế: **TNCT** = Gross − min(phụ cấp ăn trưa, H) − phần OT được miễn thuế (mục 5)
- Thu nhập tính thuế: **TNTT** = max(0, TNCT − 15,5 triệu − 6,2 triệu x n − SI)
- Thuế TNCN: **PIT** = R(tổng thuế từng bậc). Phần TNTT rơi vào bậc nào thì nhân thuế suất của bậc đó (lũy tiến từng phần).
- **Net** = Gross − SI − PIT

Biểu thuế (tháng):

| Bậc | Phần thu nhập tính thuế trong tháng | Thuế suất |
|---|---|---|
| 1 | Đến 10 triệu | 5% |
| 2 | Trên 10 đến 30 triệu | 10% |
| 3 | Trên 30 đến 60 triệu | 20% |
| 4 | Trên 60 đến 100 triệu | 30% |
| 5 | Trên 100 triệu | 35% |

Net không làm tròn thêm; âm hoặc nhỏ hơn lương tối thiểu vùng thì cảnh báo, không chặn. `ADJUST` có dấu (dương truy lĩnh, âm truy thu), cộng vào thu nhập chịu thuế kỳ nhận, không tính BH. Phần công ty (21,5% + 2% công đoàn) chỉ để báo cáo chi phí.

## 4. Bảng tham số có ngày hiệu lực

Tham số `payroll.region_min_wage`, `payroll.base_salary`, `payroll.insurance_cap_multiple`, `payroll.rate_social`, `payroll.rate_health`, `payroll.rate_unemployment`.
Tham số `payroll.personal_deduction`, `payroll.dependent_deduction`, `payroll.lunch_exempt_cap`, `payroll.ot_rate_normal`, `payroll.ot_rate_weekly_off`, `payroll.ot_rate_holiday`, `payroll.ot_monthly_hour_cap`, `payroll.ot_yearly_hour_cap`.

| Tham số | Giá trị | Hiệu lực từ | Ghi chú |
|---|---|---|---|
| Lương tối thiểu vùng I | 5.310.000 | 01/01/2026 | Nguồn thứ cấp (NĐ 293/2025) |
| Lương cơ sở | 2.530.000 | 01/7/2026 | Nguồn thứ cấp (NĐ 161/2026) |
| Trần BHXH, BHYT | 20 x lương cơ sở = 50.600.000 | 01/7/2026 | Phép tính |
| Trần BHTN (vùng I) | 20 x LTTV = 106.200.000 | 01/01/2026 | Phép tính |
| BH người lao động | 8% BHXH, 1,5% BHYT, 1% BHTN | theo luật | BHYT 1,5% nguồn thứ cấp |
| Giảm trừ bản thân | 15.500.000 | kỳ thuế 2026 | NQ 110/2025/UBTVQH15, thứ cấp |
| Giảm trừ người phụ thuộc | 6.200.000 | kỳ thuế 2026 | Như trên |
| Biểu thuế 5 bậc | 5/10/20/30/35% | kỳ thuế 2026 | Luật 109/2025/QH15 Điều 9 |
| Hạn mức ăn trưa miễn thuế | 1.200.000 | 01/7/2026 | NĐ 253/2026, thứ cấp |
| Hệ số OT | 150% / 200% / 300% | theo luật | BLLĐ Điều 98 |
| Trần OT | 40 giờ/tháng, 200 giờ/năm | theo luật | BLLĐ Điều 107; ở lương chỉ cảnh báo |
| `payroll.hours_per_day` | 8 | | |
| Trần hệ số KPI | 150% | | Mặc định, là tham số |
| Ngưỡng KPI tối thiểu | 50% (dưới ngưỡng thì c = 0) | | Mặc định, là tham số |
| `payroll.complaint_days` | 3 ngày làm việc | | |

## 5. OT (làm thêm giờ)

- **Đơn giá giờ** = L / (N x 8)
- Mỗi dòng OT = R(số giờ x đơn giá giờ x hệ số **k**)

Hệ số k = 150% (ngày thường), 200% (nghỉ tuần), 300% (lễ). Chỉ tính giờ có **đơn đã duyệt**; chưa có module OT thì HR nhập giờ theo loại ngày (MVP). Vượt 40 giờ/tháng hoặc 200 giờ/năm: cảnh báo, vẫn trả đủ giờ đã duyệt. OT đêm ngoài phạm vi v1. OT tính trên lương cơ bản (điểm mở).

Miễn thuế phần vượt lương giờ thường (cần đối chiếu NĐ 253/2026 Điều 26):

- **Phần OT được miễn thuế** = tổng các dòng OT của (tiền OT − R(số giờ x đơn giá giờ))

## 6. KPI

- KPI là **lương hiệu suất**: phần biến đổi x hệ số đạt. **Không có khoản phạt tiền** (BLLĐ Điều 127 khoản 2); kết quả kém được thể hiện bằng hệ số thấp. Thường xuyên không hoàn thành công việc theo quy chế thì xem Điều 36 khoản 1 điểm a (không phải Điều 125).
- Chuyên cần là một tiêu chí KPI (tính từ công), không có "trừ 1%/lần muộn". Đi muộn đã được phản ánh trong `paid_units`.
- Hệ số trên 100% là thưởng vượt KPI, có trần. Lương chỉ nhận hệ số đã khóa; chưa khóa thì cảnh báo, không chặn. Hợp đồng cổng: `docs/de-xuat/luong-kpi-cong-giao-tiep.md`.
- Quy chế thưởng/KPI phải công bố công khai (BLLĐ Điều 104 khoản 2).

## 7. Ca tính tay (tháng 10/2026, vùng I, N = 22)

Đã tính lại bằng script Python độc lập (Decimal, HALF_UP); mọi số dưới đây **khớp** với đặc tả v1.

**Ca 1: đủ công, 0 phụ thuộc.** L = 20.000.000 (= lương đóng BH), ăn trưa 1.000.000, W = 22.
Gross = 21.000.000. SI = 1.600.000 + 300.000 + 200.000 = 2.100.000. TNCT = 21.000.000 − 1.000.000 = 20.000.000. TNTT = 20.000.000 − 15.500.000 − 2.100.000 = 2.400.000. PIT = 5% x 2.400.000 = 120.000. **Net = 21.000.000 − 2.100.000 − 120.000 = 18.780.000.**

**Ca 1b: ca 1 có ADJUST** = R(20.000.000/21) = 952.381. TNCT = 20.952.381; TNTT = 3.352.381; PIT = R(167.619,05) = 167.619. **Net = 21.000.000 + 952.381 − 2.100.000 − 167.619 = 19.684.762.**

**Ca 2: nghỉ không lương, muộn, sớm; 0 phụ thuộc.** L = 15.000.000, ăn trưa 1.200.000, khác 800.000; W = 19 + 0,9 + 0,9 = 20,8.
BASIC = R(14.181.818,18) = 14.181.818; ăn trưa = 1.134.545; khác = 756.364; Gross = 16.072.727. SI = 10,5% x 15.000.000 = 1.575.000. TNCT = 16.072.727 − 1.134.545 = 14.938.182. TNTT = 14.938.182 − 15.500.000 − 1.575.000 < 0, kẹp về 0; PIT = 0. **Net = 16.072.727 − 1.575.000 = 14.497.727.**

**Ca 3: có OT, 2 phụ thuộc.** L = 40.000.000, ăn trưa 1.200.000, W = 22; OT 10 giờ x 150% và 8 giờ x 200%. Đơn giá = 40.000.000/176 = 227.272,7273.
OT150 = 3.409.091; OT200 = 3.636.364; Gross = 48.245.455. SI = 4.200.000 (dưới trần 50.600.000). Miễn OT = (3.409.091 − 2.272.727) + (3.636.364 − 1.818.182) = 2.954.546. TNCT = 48.245.455 − 1.200.000 − 2.954.546 = 44.090.909. TNTT = 44.090.909 − 4.200.000 − 27.900.000 = 11.990.909. PIT = 500.000 + 10% x 1.990.909 = 699.091. **Net = 48.245.455 − 4.200.000 − 699.091 = 43.346.364.**

Kiểm thêm: ví dụ `payroll.md` mục 9.1 (28.800.000, 1 phụ thuộc) ra Net 26.772.200; BH với lương đóng 60.000.000 ra 5.407.000. Cả hai khớp.

### Ví dụ Gross đến Net có KPI

L = 16.000.000 (= lương đóng BH), hiệu suất V = 4.000.000 x c = 90% = 3.600.000, ăn trưa 1.000.000, thưởng 500.000, 0 phụ thuộc, W = N.

| Bước | Phép tính | Kết quả (đ) |
|---|---|---|
| Gross | 16.000.000 + 3.600.000 + 1.000.000 + 500.000 | 21.100.000 |
| BH | (8% + 1,5% + 1%) x 16.000.000 | 1.680.000 |
| Chịu thuế | 21.100.000 − 1.000.000 | 20.100.000 |
| Tính thuế | 20.100.000 − 15.500.000 − 1.680.000 | 2.920.000 |
| PIT | 5% x 2.920.000 | 146.000 |
| **Net** | 21.100.000 − 1.680.000 − 146.000 | **19.274.000** |

Cài đặt: `PayrollCalculationService` tính theo lô cho cả kỳ, ghi snapshot đầy đủ vào phiếu (xem README module payroll). Giả định: lương đóng BH, loại hợp đồng, phụ cấp ghi trên phiếu lấy theo đoạn lương cuối tháng; thưởng và thưởng vượt KPI gộp một dòng `BONUS`; tham số chỉ có một mức lương tối thiểu vùng nên vùng II-IV vẫn dùng mức đó và có cảnh báo.

## 8. Căn cứ pháp luật

Chắt lọc để làm tài liệu đồ án. "Nguồn thứ cấp" = lấy từ trang tổng hợp, chưa xác minh bản gốc.

| Vấn đề | Căn cứ | Ghi chú |
|---|---|---|
| Thông báo bảng kê trả lương | BLLĐ 45/2019/QH14 (hiệu lực 01/01/2021), [Điều 95 khoản 3](https://hethongphapluat.com/bo-luat-lao-dong-2019/dieu-95) | Phiếu lương mỗi lần trả |
| Kỳ hạn trả lương | [Điều 97](https://hethongphapluat.com/bo-luat-lao-dong-2019/dieu-97) | |
| OT: hệ số | [Điều 98](https://hethongphapluat.com/bo-luat-lao-dong-2019/dieu-98) | Ngày thường >= 150%, nghỉ tuần 200%, lễ 300%; đêm +30%, OT đêm +20%. 200/300% qua tóm tắt, cần đối chiếu nguyên văn |
| Khấu trừ lương | [Điều 102](https://hethongphapluat.com/bo-luat-lao-dong-2019/dieu-102) | Chỉ để bồi thường, <= 30% lương thực trả mỗi tháng |
| Quy chế thưởng | [Điều 104 khoản 2](https://hethongphapluat.com/bo-luat-lao-dong-2019/dieu-104) | Công bố công khai |
| Giới hạn OT | [Điều 107](https://hethongphapluat.com/bo-luat-lao-dong-2019/dieu-107) | <= 50% giờ chuẩn/ngày, <= 12 giờ/ngày, <= 40 giờ/tháng, <= 200 giờ/năm |
| Hình thức kỷ luật | [Điều 124](https://hethongphapluat.com/bo-luat-lao-dong-2019/dieu-124) | 4 hình thức |
| Cấm phạt tiền | [Điều 127 khoản 2](https://hethongphapluat.com/bo-luat-lao-dong-2019/dieu-127) | Cấm phạt tiền, cắt lương thay kỷ luật |
| Không hoàn thành công việc | [Điều 36 khoản 1 điểm a](https://hethongphapluat.com/bo-luat-lao-dong-2019/dieu-36) | Thường xuyên không hoàn thành theo quy chế thì có thể đơn phương chấm dứt HĐ. Không phải Điều 125 (chỉ các lỗi nặng) |
| Thuế TNCN | Luật 109/2025/QH15, hiệu lực 01/7/2026; tiền lương/tiền công áp dụng từ kỳ tính thuế 2026 (Điều 29 khoản 2) | Biểu 5 bậc: Điều 9 |
| Miễn thuế OT, làm đêm | Luật 109/2025/QH15 Điều 4 | Phạm vi phần vượt: chưa xác minh |
| Giảm trừ gia cảnh | NQ 110/2025/UBTVQH15, hiệu lực 01/01/2026, kỳ tính thuế 2026 | 15,5 tr bản thân, 6,2 tr/người phụ thuộc. Nguồn thứ cấp |
| Ăn trưa, khấu trừ 10% | NĐ 253/2026/NĐ-CP; TT 87/2026/TT-BTC | Ăn trưa <= 1.200.000/tháng; khấu trừ 10% HĐ dưới 3 tháng khi chi từ 5 tr/lần (ngoài phạm vi v1). Nguồn thứ cấp, chưa xác minh bản gốc |
| BHXH | Luật 41/2024/QH15 Điều 33 khoản 1 điểm a (NLĐ đóng 8%); trần 20 lần mức tham chiếu (Điều 31) | |
| BHYT | Luật sửa đổi 51/2024/QH15: 4,5%, NLĐ 1,5% | Nguồn thứ cấp. Trần 20 lần: chưa xác minh |
| BHTN | Luật Việc làm 74/2025/QH15 Điều 33 khoản 1 điểm a (NLĐ đóng "tối đa 1%"); Điều 34 (trần 20 lần LTTV vùng) | Đồ án dùng 1% |
| Lương cơ sở, LTTV | NĐ 161/2026 (2.530.000 từ 01/7/2026); NĐ 293/2025 (vùng I 5.310.000 từ 01/01/2026) | Nguồn thứ cấp. Trần 50.600.000 và 106.200.000 là phép tính |
| Thực tập sinh, HĐ dịch vụ | Chưa xác minh | Suy luận: không có hợp đồng lao động nên không thuộc diện BH bắt buộc |

Mâu thuẫn cần ghi:
- Hiệu lực 01/01/2026 (NQ 110) so với 01/7/2026 (Luật 109): Luật 109 có hiệu lực 01/7/2026 nhưng riêng tiền lương/tiền công áp dụng từ kỳ tính thuế 2026 (Điều 29 khoản 2), và NQ 110 áp dụng cho kỳ tính thuế 2026; hai ngày không mâu thuẫn.
- PR-15 của đặc tả v1 ghi "kỳ trước 01/7/2026 ngoài phạm vi" cho thuế là **chưa chính xác**: thuế áp dụng cho cả kỳ tính thuế 2026. Chỉ các tham số gắn mốc 01/7/2026 (lương cơ sở, hạn mức ăn trưa) mới có ranh giới này. Chưa sửa đặc tả v1.
- Đặc tả v1 (PR-07) có "Tổng thu nhập" không gồm `ADJUST`, còn Gross ở đây gồm `ADJUST`. Số tiền cuối không đổi, chỉ khác tên gọi; cần thống nhất khi viết code.
- `payroll.md` còn ghi "kể cả ngày lễ", "đi muộn không bị trừ lương"; đã lệch đặc tả v1 (mục 8 của v1), chưa sửa.

## 9. Cần đối chiếu bản gốc

- NĐ 253/2026 Điều 8, 26, 50; TT 87/2026/TT-BTC.
- NĐ 158/2025, NĐ 161/2026, NĐ 293/2025 (lương cơ sở, LTTV).
- Phạm vi miễn thuế OT (phần vượt hay toàn bộ).
- Trần BHYT (20 lần lương cơ sở).
- Thực tập sinh và HĐ dịch vụ có thuộc diện BH, thuế khấu trừ không.
- Nguyên văn BLLĐ Điều 98 (200%, 300%).
