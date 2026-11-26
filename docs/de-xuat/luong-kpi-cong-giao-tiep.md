# Đề xuất: cổng KPI giữa lương và module KPI

> Soạn 14/11/2026. Quang **chưa được giao** việc này; module KPI thật ghi là "KPI thật, sau dashboard". Trường làm cổng và nhập tay trước (W4a), Quang đọc file này khi nhận việc (W4b). Công thức tiền: `policies/payroll-formula.md` mục 3, 6.

## 1. Nguyên tắc

- KPI là **lương hiệu suất** (phần biến đổi x hệ số đạt), **không có khoản phạt tiền** (BLLĐ Điều 127 khoản 2). Hệ số trên 100% là thưởng vượt KPI, có trần.
- Lương chỉ nhận **hệ số đã khóa**. Chưa khóa thì cảnh báo trong lúc tính, **không chặn**; dùng hệ số mặc định theo tham số hoặc giá trị HR nhập tay.
- Chuyên cần là một tiêu chí KPI, do lương tự tính từ `TimesheetQueryService` (không bắt module KPI tính lại).

## 2. Hợp đồng cổng

```java
public interface KpiQueryService {
    Map<UUID, KpiCoefficient> coefficientsOf(Collection<UUID> employeeIds, YearMonth period);
}

public record KpiCoefficient(
    BigDecimal coefficient,   // hệ số đạt, 0..trần (mặc định trần 150%); chưa có: người cũ lương hiệu suất 0 + KPI_MISSING; tháng đầu vào làm dùng 1.0 x W/N (xem README payroll)
    KpiStatus status,         // NOT_STARTED, IN_REVIEW, LOCKED
    String reason             // lý do: dưới ngưỡng, chưa đánh giá, nhập tay...
) {}
```

- Mọi id đều có key; người không có KPI trả `NOT_STARTED`, không trả thiếu key. Đọc theo lô, không gọi từng người.
- Hàm **không** kiểm quyền: lương kiểm quyền `payroll:*` trước khi gọi.
- Bản đầu (W4a, Trường): cài đặt nhập tay, HR nhập hệ số và lý do theo kỳ. Bản thật (W4b) thay cài đặt, không đổi giao diện.

## 3. Công thức hệ số

$$c=\min\Big(\text{trần},\ \sum_i w_i\cdot\min\big(\tfrac{\text{thực tế}_i}{\text{chỉ tiêu}_i},\ \text{trần}_i\big)\Big)$$

$w_i$ là trọng số tiêu chí (tổng bằng 1), trần tiêu chí là tham số. Nếu $c$ dưới ngưỡng 50% thì $c=0$. Mặc định trần = 150%.

## 4. Chuyên cần

Tiêu chí chuyên cần = công hưởng lương $W$ trên ngày công chuẩn $N$ (hoặc tỷ lệ ngày đúng giờ, chốt khi làm). Lương lấy từ `TimesheetQueryService.summaryOf/daysOf`, không có quy tắc "trừ 1%/lần muộn".

## 5. Cần thêm ở hợp đồng (hỏi Cường trước)

Bảng `contract_salaries` của Cường hiện chỉ có `base_salary`, `lunch_allowance`, `other_allowance`, `insurance_salary`. Lương hiệu suất theo từng người cần thêm cột (ví dụ `performance_salary`) hoặc bảng riêng có ngày hiệu lực, và `ContractQueryService.SalaryTerms` phải trả thêm. **Phải hỏi Cường trước khi làm**; trong lúc chờ, lương hiệu suất có thể nhập qua khoản nhập có mã.

## 6. Câu hỏi mở cho phần KPI task

| # | Câu hỏi | Gợi ý mặc định |
|---|---|---|
| 1 | Tiêu chí đo bằng gì: số task xong, điểm trên giờ log, điểm quản lý chấm? | Bắt đầu bằng số task xong đúng hạn so với giao, cộng chuyên cần |
| 2 | Task giao sang người khác (đổi người làm giữa chừng) tính cho ai? | Người hoàn thành, trừ khi PM ghi chú khác |
| 3 | Trần hệ số và trần từng tiêu chí | 150% và 120%, là tham số có ngày hiệu lực |
| 4 | Ngưỡng dưới (50%) có áp cho mọi chức danh không | Có, ngoại lệ theo văn phòng nếu cần |
| 5 | Khi nào khóa hệ số | Trước hạn chốt công của kỳ lương, người khóa khác người nhập |
| 6 | Quy chế KPI công bố ở đâu | Đính vào `policies/` (BLLĐ Điều 104 khoản 2) |

## 7. Phạm vi

Không thuộc cổng này: giao diện đánh giá, nhận xét 360, dashboard. Việc W4b (module KPI thật) chỉ bắt đầu sau dashboard và khi Trường chốt giao cho Quang.
