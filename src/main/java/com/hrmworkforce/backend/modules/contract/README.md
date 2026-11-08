# Module `contract`: hợp đồng và lịch sử lương

`06` A6: biết **tại một ngày bất kỳ** nhân viên có hợp đồng gì, lương cơ bản, phụ cấp cố định và mức đóng bảo hiểm bao nhiêu. Bảng lương (Trường, 2.7) đọc qua `ContractQueryService`.

> **Trạng thái: backend xong (1.5)**, migration `V20261107_2__create_contract_tables.sql`. Frontend: `/contracts`, tab "Hợp đồng" trong hồ sơ, mục hợp đồng ở `/profile`.

## 1. Mô hình dữ liệu

```mermaid
erDiagram
    employees ||--o{ employment_contracts : "employee_id"
    employment_contracts ||--|{ contract_salaries : "contract_id"
    employees ||--o{ contract_salaries : "employee_id"

    employment_contracts {
        uuid id PK
        uuid employee_id FK
        varchar contract_number UK
        varchar type "PROBATION FIXED_TERM INDEFINITE INTERNSHIP SERVICE"
        date start_date
        date end_date "ngày cuối, tính cả ngày đó; null = không thời hạn"
        boolean employment_synced
    }
    contract_salaries {
        uuid id PK
        uuid contract_id FK
        uuid employee_id FK
        date effective_from
        numeric base_salary
        numeric lunch_allowance "không tính thuế trong hạn mức"
        numeric other_allowance
        numeric insurance_salary
        varchar reason
    }
```

- **Không có `valid_to`.** Mức lương áp dụng từ `effective_from` tới ngày trước mức kế tiếp. Khoảng `[valid_from, valid_to)` của `06` được suy ra, nên không thể chồng lấn.
- **Trạng thái không lưu**, suy ra từ ngày: `UPCOMING`, `ACTIVE`, `ENDED`.
- **Số tiền** là đồng Việt Nam, không có phần lẻ.

## 2. Luật

**Hợp đồng:**
- `INDEFINITE` không có ngày kết thúc khi ký; loại khác bắt buộc có. Không bắt đầu trước ngày vào làm.
- Hợp đồng của một người **không chồng lấn** (`409 CONTRACT_OVERLAP`). Kiểm tra trong `pg_advisory_xact_lock` theo nhân viên, nên hai HR thao tác cùng lúc vẫn đúng.
- `contract_number` unique. Hồ sơ đã nghỉ việc không tạo được hợp đồng mới.
- **Chưa bắt đầu** thì sửa / xóa được (`version` bắt buộc khi sửa). **Đã bắt đầu** thì chỉ kết thúc sớm (`POST /{id}/end`).
- Gia hạn là tạo hợp đồng mới nối tiếp.

**Mức lương:**
- Mức có hiệu lực **sau hôm nay** thì sửa / xóa được, trừ mức đầu tiên của hợp đồng.
- Hợp đồng **chưa bắt đầu** không thêm được mức trùng ngày bắt đầu (`409 CONTRACT_SALARY_LOCKED`): sửa mức đầu tiên qua `PUT` hợp đồng.
- Mức đã có hiệu lực là **bất biến**. Sai thì thêm mức mới với **lý do bắt buộc**, được chọn ngày quá khứ.
- **Cùng `effective_from` thì mức tạo sau thắng.** Mức cũ còn trong lịch sử với `replaced: true`. Đây là cách sửa số nhập sai.
- Chênh lệch ở kỳ lương đã khóa xử lý bằng `ADJUST` kỳ sau (`payroll.md` mục 8).
- `insuranceSalary` để trống thì bằng `baseSalary`. Phụ cấp để trống thì bằng 0.

**Đi theo hồ sơ:**
- Hồ sơ chuyển `TERMINATED` (`ContractEmployeeListener`, cùng transaction): hợp đồng còn chạy kết thúc tại ngày nghỉ, hợp đồng bắt đầu sau ngày nghỉ bị xóa, mức lương tương lai sau ngày nghỉ bị xóa. Vào làm lại thì tạo hợp đồng mới.
- `employees.employment_type` theo hợp đồng đang chạy: `PROBATION` → `PROBATION`; `FIXED_TERM`, `INDEFINITE` → `FULL_TIME`; `INTERNSHIP` → `INTERN`; `SERVICE` → `CONTRACTOR`. Hợp đồng đã hiệu lực thì đổi ngay. Hợp đồng tương lai thì `ContractEffectiveJob` đổi khi tới ngày (hằng ngày 00:15 giờ Việt Nam, `app.contract.effective-cron`); lỡ một lần thì lần sau vẫn bắt được, nhờ cột `employment_synced`.

## 3. API `/api/contracts`

| Method | Đường dẫn | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/me` | Có hồ sơ | Hợp đồng và lịch sử lương của chính mình |
| GET | `?employeeId&officeId&type&state&keyword&page&size&sort` | `contract:read` | Trong phạm vi. **Không có số tiền**. `keyword`: số hợp đồng, mã hoặc họ tên nhân viên |
| GET | `/expiring?days=` | `contract:read` | Trong phạm vi. Bỏ hợp đồng đã có hợp đồng nối tiếp và người đã nghỉ việc. `days` mặc định theo `contract.expiry_warning_days` (30) |
| GET | `/{id}` | `contract:read` | Có lịch sử lương. Ngoài phạm vi → 404 |
| POST | `` | `contract:manage` | Kèm `salary` là mức đầu tiên |
| PUT / DELETE | `/{id}` | `contract:manage` | Chỉ hợp đồng chưa bắt đầu |
| POST | `/{id}/end` | `contract:manage` | `{endDate, reason, version}`. Chỉ sớm hơn ngày cuối hiện tại |
| POST | `/{id}/salaries` | `contract:manage` | `{effectiveFrom, amounts, reason}` |
| PUT / DELETE | `/{id}/salaries/{salaryId}` | `contract:manage` | Chỉ mức ở tương lai |

**Quyền và phạm vi:**

| | `contract:read` / `contract:manage` |
|---|---|
| HR | Văn phòng (OFFICE) |
| HR + HR_COMPANY, ADMIN | Tất cả |
| MANAGER, EMPLOYEE | Không có. Nhân viên xem của mình qua `/me` |

| Mã lỗi | HTTP | Khi nào |
|---|---|---|
| `CONTRACT_NOT_FOUND` | 404 | Không tồn tại hoặc ngoài phạm vi |
| `CONTRACT_NUMBER_EXISTS`, `CONTRACT_OVERLAP` | 409 | Trùng số, chồng lấn |
| `CONTRACT_INVALID_DATES` | 400 | Sai luật ngày ở mục 2 |
| `CONTRACT_NOT_EDITABLE` | 409 | Hợp đồng đã bắt đầu / đã kết thúc |
| `CONTRACT_VERSION_CONFLICT` | 409 | Người khác vừa sửa |
| `CONTRACT_SALARY_LOCKED` | 409 | Mức đã hiệu lực, hoặc mức đầu tiên |
| `CONTRACT_SALARY_OUT_OF_RANGE` | 400 | Ngày hiệu lực ngoài khoảng hợp đồng |

**Audit** (target `CONTRACT`): `CONTRACT_CREATED`, `CONTRACT_UPDATED`, `CONTRACT_ENDED`, `CONTRACT_DELETED`, `CONTRACT_SALARY_ADDED`, `CONTRACT_SALARY_UPDATED`, `CONTRACT_SALARY_DELETED`. `CONTRACT_UPDATED` ghi `changes: {trường: {before, after}}` cho số hợp đồng, loại, ngày bắt đầu, ngày kết thúc. **Không ghi số tiền, không log số tiền**, vì người đọc audit không nhất thiết có quyền xem lương. Muốn xem trước / sau của mức đã hiệu lực thì xem lịch sử lương. Mọi dòng gắn với nhân viên, hiện ở tab Lịch sử trong hồ sơ (cần `contract:read`).

## 4. Dùng ở module khác: `ContractQueryService`

```java
// Tính lương cả công ty: 2 truy vấn, không theo từng người
Map<UUID, List<SalaryPeriod>> periods = contractQueryService.salaryPeriodsOf(employeeIds, firstDay, lastDay);
for (SalaryPeriod p : periods.get(employeeId)) {   // đổi lương giữa tháng thì nhiều đoạn (payroll.md 2.1)
    p.from(); p.to();                              // đều tính cả ngày đó
    p.terms().baseSalary();
    p.terms().lunchAllowance();
    p.terms().otherAllowance();
    p.terms().insuranceSalary();
}
```

| Hàm | Trả về |
|---|---|
| `salaryOn(employeeId, date)` | `Optional<SalaryTerms>`; ngày không có hợp đồng → rỗng |
| `salaryPeriods(employeeId, from, to)` | `List<SalaryPeriod>`, sắp theo ngày |
| `salaryPeriodsOf(employeeIds, from, to)` | `Map<UUID, List<SalaryPeriod>>`; mọi id đều có trong map, không có hợp đồng thì danh sách rỗng |
| `contractOn(employeeId, date)` | `Optional<ContractSummary>`, không có số tiền |
| `expiringBetween(from, to)` | `List<ContractSummary>`: chưa có hợp đồng nối tiếp, người đó chưa nghỉ việc |

⚠️ **Không lọc phạm vi, không kiểm tra quyền.** Module gọi tới được tin cậy và phải tự bảo đảm không làm lộ số tiền.

## 5. Giới hạn đã biết

- **ADMIN có quyền hợp đồng và lương**, vì quy tắc V4 bắt ADMIN có mọi permission, và Admin vẫn tự gán role được. `06` ghi "không đi kèm Admin", cần sửa cho khớp.
- **Sửa / xóa mức lương tương lai không còn giá trị cũ:** audit không ghi tiền và dòng được ghi đè. Chấp nhận vì mức đó chưa từng có hiệu lực, không ảnh hưởng kỳ lương nào.
- **Chưa làm:** file scan hợp đồng (`file:read-all` chưa theo phạm vi văn phòng), đề xuất tăng lương có duyệt (`SALARY_ADJUSTMENT`), thông báo hết hạn (cần 1.7), phụ lục hợp đồng, kiểm tra số lần ký theo Bộ luật Lao động, kiểm tra sàn lương (cảnh báo bất thường thuộc `payroll.md` mục 7).

## 6. Test

| Test | Kiểm tra |
|---|---|
| `SalaryTimelineTest` | Tính đoạn: đổi lương / đổi hợp đồng giữa tháng, khoảng trống, kết thúc giữa kỳ, cùng ngày thì mức sau thắng |
| `ContractControllerIntegrationTest` | Luật ngày, chồng lấn, phạm vi, danh sách không có tiền, sửa / xóa / kết thúc sớm, `/me`, `expiring` |
| `ContractSalaryIntegrationTest` | Mức đã hiệu lực bất biến, lý do bắt buộc, sửa nhầm cùng ngày, audit không có tiền |
| `ContractQueryServiceIntegrationTest` | Các hàm cho module khác |
| `ContractEmployeeSyncIntegrationTest` | Nghỉ việc đóng hợp đồng, đồng bộ `employment_type`, job chạy lại an toàn |
| `ContractConcurrencyIntegrationTest` | Hai request song song: chỉ một thành công |

**Thử bằng tay:** chạy `scripts/dev/demo-org.sql`, `demo-accounts.sql`, `demo-org-leads.sql`, `demo-contracts.sql` ở DB local. Mỗi hồ sơ demo có sẵn một hợp đồng.
