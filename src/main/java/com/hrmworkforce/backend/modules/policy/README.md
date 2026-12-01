# Module `policy` — Tham số chính sách có ngày hiệu lực

`06` yêu cầu quy tắc nghiệp vụ là **tham số, không viết cứng**, và **có ngày hiệu lực, không ghi đè bản cũ**. Ví dụ: số ngày WFH tối đa mỗi tuần, số lần đi muộn có phép, ngưỡng thêm bước HR, ngưỡng nhận diện khuôn mặt, giới hạn phân bổ. Module nào cần tham số thì đọc qua `PolicySettings`.

> **Không thuộc module này:**
> - Tham số pháp lý của lương: tỷ lệ BH, biểu thuế, lương tối thiểu vùng. Phần này là bảng có phiên bản riêng ở **B6 (Trường)**.
> - Giờ làm, ngày lễ, dải IP của văn phòng. Phần này thuộc **C2 (Quang)**.

## 1. Mô hình

```mermaid
erDiagram
    policy_definitions ||--o{ policy_values : "policy_key"
    policy_definitions {
        varchar key PK "module.ten_khoa"
        varchar value_type "INTEGER DECIMAL BOOLEAN STRING DURATION TIME"
        varchar description
        varchar owner_module
        numeric min_value
        numeric max_value
        boolean office_overridable
    }
    policy_values {
        uuid id PK
        varchar policy_key FK
        uuid office_id "null = toàn công ty"
        varchar value
        date valid_from
    }
```

**Thứ tự tìm giá trị** cho bộ (khóa, văn phòng, ngày):
1. Giá trị **của văn phòng** có `valid_from ≤ ngày`, lấy bản mới nhất. Chỉ áp dụng khi `office_overridable = true`.
2. Không có thì lấy giá trị **toàn công ty** có `valid_from ≤ ngày`, bản mới nhất.
3. Vẫn không có thì báo `IllegalStateException`. Đây là lỗi cấu hình, hệ thống **không âm thầm trả giá trị mặc định**.

**Đổi chính sách nghĩa là thêm một giá trị mới có ngày hiệu lực.** Bản cũ giữ nguyên, nên khi tính lại tháng trước vẫn ra đúng kết quả cũ.

## 2. Đọc ở module khác

```java
@Service
@RequiredArgsConstructor
class LeaveRequestService {
    private final PolicySettings policySettings;

    boolean needsHrStep(LeaveRequest leave, UUID officeId) {
        // Áp quy tắc ĐÚNG ngày bắt đầu nghỉ (không phải hôm nay) và theo văn phòng của nhân viên
        int threshold = policySettings.getInt("approval.leave_hr_step_min_days", officeId, leave.getStartDate());
        return leave.getDays() >= threshold;
    }
}
```

| Hàm | Kiểu |
|---|---|
| `getInt(key)` / `getInt(key, officeId, date)` | `int` |
| `getDecimal(...)` | `BigDecimal` |
| `getBoolean(...)` | `boolean` |
| `getDuration(...)` | `Duration`. Giá trị lưu theo ISO-8601: `PT2M` là 2 phút, `PT8H` là 8 giờ |
| `getTime(...)` | `LocalTime`. Giá trị lưu đúng dạng `HH:mm` (24 giờ), vd `08:30` |
| `getString(...)` | `String`. Đọc được cả khóa `TIME` (trả `"HH:mm"`) |

- Hàm một tham số (`getInt(key)`) dùng giá trị **toàn công ty** của **hôm nay**.
- Khi tính lại dữ liệu quá khứ (bảng công, lương) thì **luôn truyền ngày** của dữ liệu đó.
- Gọi sai kiểu hoặc dùng khóa không tồn tại sẽ báo `IllegalStateException`.
- **Giờ trong ngày dùng kiểu `TIME`, không dùng `STRING`.** API chỉ nhận đúng `HH:mm`, nên không ai lưu được "8h30" làm hỏng code đọc giờ. Khóa `STRING` thì API nhận mọi chuỗi.
- Giá trị được **cache** trong bộ nhớ và cache bị xóa mỗi khi có thay đổi qua API, nên đọc nhiều lần không tốn truy vấn DB.

## 3. Thêm khóa cho module của mình

Mỗi module seed khóa và giá trị ban đầu **trong migration của chính mình** (tên migration theo C1):

```sql
-- V20261025_1__seed_leave_policies.sql (ví dụ của module leave)
INSERT INTO policy_definitions (key, value_type, description, owner_module, min_value, max_value, office_overridable)
VALUES ('leave.wfh_max_days_per_week', 'INTEGER', 'Maximum WFH days per week', 'leave', 0, 5, true);

INSERT INTO policy_values (policy_key, office_id, value, valid_from)
VALUES ('leave.wfh_max_days_per_week', NULL, '2', DATE '2000-01-01');
```

- **Tên khóa:** dạng `<module>.<ten_khoa>`, viết thường, ngăn cách bằng dấu gạch dưới. DB kiểm tra bằng `CHECK`.
- **Giá trị ban đầu luôn đặt `valid_from = 2000-01-01`**, để mọi ngày trong quá khứ (ví dụ seed 3 tháng chấm công) đều có giá trị.
- **Lúc khởi động**, nếu có khóa nào chưa có giá trị toàn công ty hiệu lực từ hôm nay trở về trước thì app **không khởi động**. Nhờ vậy migration seed thiếu sẽ lộ ra ngay.
- **Đặt tên hằng số trong code** cho tên khóa của module, tránh gõ chuỗi rải rác ở nhiều nơi.

**Khóa đang có:**

| Khóa | Kiểu | Mặc định | Ghi đè theo văn phòng | Module |
|---|---|---|---|---|
| `approval.leave_hr_step_min_days` | INTEGER (1–365) | 3 | Có | approval (Cường) |

Các module khác seed khóa trong migration của mình (`face.*`, `attendance.*`, `calendar.*`, `schedule.*`, `leave.*`, `project.*`); xem bằng `GET /api/policies`. Ba khóa giờ `calendar.work_start`, `schedule.start_earliest`, `schedule.start_latest` là kiểu `TIME` (từ `V20261103_1`).

## 4. API (Admin, HR)

| Method | Đường dẫn | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/api/policies?ownerModule=` | `policy:read` | Danh sách khóa kèm giá trị toàn công ty hôm nay, số văn phòng có ghi đè |
| GET | `/api/policies/{key}` | `policy:read` | Định nghĩa và toàn bộ lịch sử giá trị (mới nhất trước), có cờ `inEffect` |
| POST | `/api/policies/{key}/values` | `policy:manage` | Body `{"officeId": null, "value": "5", "validFrom": "2026-12-01"}`, trả `201` |
| DELETE | `/api/policies/{key}/values/{id}` | `policy:manage` | Chỉ xóa được giá trị chưa có hiệu lực |

**Quy tắc ghi:**
- Giá trị phải đúng kiểu và nằm trong khoảng `min` / `max`. Chỉ được truyền `officeId` khi khóa cho phép ghi đè theo văn phòng. Sai thì trả `400 INVALID_POLICY_VALUE`.
- `validFrom` **không được ở quá khứ**. Thêm trùng ngày với một giá trị đã có hiệu lực, hoặc xóa giá trị đã có hiệu lực, đều trả `409 POLICY_VALUE_IN_EFFECT`.
- Thêm trùng (khóa, văn phòng, ngày) với một giá trị **chưa tới ngày hiệu lực** thì **cập nhật** giá trị đó, không tạo dòng mới.
- Mỗi thay đổi ghi audit `POLICY_UPDATED` (kèm giá trị cũ và mới, `validFrom`, `officeId`) hoặc `POLICY_VALUE_DELETED`.

**Quyền:** `policy:read` và `policy:manage` cấp cho **ADMIN và HR** (HR_COMPANY có cùng quyền với HR), vì theo `06` HR là người cấu hình phép, lịch làm việc và lương.

**Phạm vi khi thêm / xóa** (theo `roles.data_scope` của role cấp `policy:manage`):

| Người thao tác | Toàn công ty | Văn phòng mình | Văn phòng khác |
|---|---|---|---|
| Phạm vi `ALL` (ADMIN, HR_COMPANY) | Được | Được | Được |
| Phạm vi `OFFICE` (HR văn phòng) | Không | Được | Không |
| `TEAM`, `SELF`, hoặc chưa gắn hồ sơ nhân viên | Không | Không | Không |

- Ngoài phạm vi trả `403 POLICY_OUT_OF_SCOPE`. Xem (`policy:read`) không bị giới hạn.
- `GET /api/policies/{key}` trả thêm `manageScope: {companyWide, officeId}` của người đang xem để frontend ẩn nút.
- Khóa `payroll.*` vẫn cần thêm `payroll:config`.

## 5. Lưu ý

- **`docs/policies/*.md` (văn bản cho trợ lý AI-2)** phải khớp với giá trị trong DB. Khi làm AI-2, nên lấy con số từ `PolicySettings` thay vì viết cứng trong file md.
- **Cache nằm trong bộ nhớ của một instance.** Nếu chạy nhiều instance thì phải xóa cache đồng loạt (broadcast evict), giống `RolePermissionService`.
- **Test có tạo khóa tạm** thì gọi `policySettings.evict()` trước và sau mỗi test. Xem `PolicySettingsIntegrationTest`.
