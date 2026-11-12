# Module `transfer`: điều chuyển nhân sự và lịch sử công tác

`06` A7: chuyển một nhân viên sang văn phòng, phòng ban, team hoặc chức vụ khác. Là **đề xuất có duyệt**, hồ sơ chỉ đổi **từ ngày hiệu lực**.

> **Trạng thái: xong (1.9).** Migration `V20261112_1__create_employee_transfers.sql`. Giao diện: tab "Công tác" và nút "Điều chuyển" trong hồ sơ.

## 1. Luồng

```mermaid
flowchart TD
    A[Manager / HR đề xuất: POST /api/transfers] --> B[Bước 1: bên giữ người và bên nhận]
    B --> C[Bước 2: HR văn phòng hiện tại xác nhận]
    C -->|duyệt xong| D{Ngày hiệu lực}
    D -->|đã tới| E[Hồ sơ đổi ngay]
    D -->|chưa tới| F[APPROVED, chờ]
    F -->|TransferEffectiveJob 00:20 hằng ngày| E
    B -->|từ chối / rút| G[Hồ sơ giữ nguyên]
    C -->|từ chối / rút| G
    F -->|HR hủy, nghỉ việc, đơn vị đích ngừng dùng| H[CANCELLED]
```

**Vì sao đổi hồ sơ khi tới ngày chứ không phải khi duyệt:** quản lý trực tiếp suy ra từ tổ chức. Đổi sớm thì đơn nghỉ, bảng công của người đó đi theo quản lý mới từ hôm nay, trong khi họ còn làm ở chỗ cũ tới ngày hiệu lực.

## 2. Ai duyệt (`TransferService.steps`)

| Thay đổi | Bước 1 | Bước 2 |
|---|---|---|
| Đổi phòng | **Cả hai:** quản lý hiện tại của người đó + trưởng phòng nơi đến (trống thì giám đốc) | HR văn phòng hiện tại (một HR là đủ) |
| Đổi team, cùng phòng | Trưởng phòng | Như trên |
| Chỉ đổi văn phòng hoặc chức vụ | Quản lý trực tiếp | Như trên |

- Người được chuyển là `subjectEmployeeId` của yêu cầu duyệt: người duyệt và chuỗi đẩy lên tính theo họ, họ **không bao giờ duyệt** đơn về chính mình, và không tự thấy đơn (`approval.md` mục 7).
- **Người tạo nằm trong một bước thì coi như đã đồng ý bước đó** (`withRequesterApproval`): quản lý đề xuất thì bước 1 phía họ xong; HR đề xuất thì bước "HR xác nhận" xong.
- Bước không tìm được người thì bộ máy duyệt tự đẩy lên (`approval.md` mục 4).
- Tiêu đề: `Điều chuyển · NV00001 Nguyễn An`. Mô tả liệt kê **chỉ các trường đổi** kèm tên đơn vị, để người duyệt đọc ngay ở hộp việc cần duyệt.

## 3. Luật

**Tạo đề xuất** (`employee:transfer`, trong phạm vi dữ liệu; kiểm tra trong `pg_advisory_xact_lock` theo nhân viên):
- Ngoài phạm vi → `404 EMPLOYEE_NOT_FOUND`.
- Không tự đề xuất cho mình (`403 TRANSFER_SELF`).
- Hồ sơ `ONBOARDING` → `409 TRANSFER_EMPLOYEE_ONBOARDING` (sửa trực tiếp được); `TERMINATED` → `409 EMPLOYEE_TERMINATED`.
- Mỗi nhân viên **một đề xuất đang chạy** (`PENDING` hoặc `APPROVED`): `409 TRANSFER_ALREADY_OPEN`. Index duy nhất một phần chặn cả khi hai request song song.
- Gửi trạng thái **đích đầy đủ**; đơn vị không đổi thì gửi lại giá trị hiện tại. Phải đổi ít nhất một đơn vị (`400 TRANSFER_NO_CHANGE`).
- Đơn vị tồn tại, đang dùng, team thuộc đúng phòng (`400 EMPLOYEE_ORG_UNIT_INVALID`).
- Ngày hiệu lực từ hôm nay trở đi, theo giờ Việt Nam (`400 TRANSFER_INVALID_DATE`). Không lùi ngày để khỏi sửa ngược công và lương đã tính.
- Người đang là trưởng phòng / trưởng team mà rời phòng / team: trả kèm cảnh báo `EMPLOYEE_IS_UNIT_HEAD`, HR nên gán trưởng mới. Không chặn.

**Áp dụng** (`TransferApplier`): hồ sơ đã nghỉ việc hoặc đơn vị đích không còn dùng tới ngày hiệu lực thì **hủy kèm lý do** (`ORG_UNIT_UNAVAILABLE`), không ném lỗi: ném lỗi sẽ làm quay lại cả lần duyệt hoặc làm job kẹt mãi ở một đề xuất. Mỗi đề xuất một transaction, lỗi ở một cái không chặn các cái khác. Lỡ một ngày chạy thì lần sau vẫn bắt được; chạy lại không đổi thêm.

**Hủy:** HR hủy đề xuất `APPROVED` chưa tới ngày bằng `POST /api/transfers/{id}/cancel`. Đề xuất đang chờ duyệt thì người tạo **rút ở `/api/approvals`**.

**Nghỉ việc** (`TransferEmployeeListener`, cùng transaction): đề xuất đang chờ bị rút, đề xuất đã duyệt bị hủy (`EMPLOYEE_TERMINATED`).

## 4. Đơn đang chờ khi tổ chức đổi (C12)

Khi điều chuyển có hiệu lực, `EmployeeEmploymentService.applyTransfer` phát `EmployeeTransferredEvent` (cùng transaction). Module `approval` nghe:

| Tình huống | Xử lý |
|---|---|
| Đơn đang chờ **về người được chuyển** (đơn nghỉ đang ở trưởng team cũ) | Văn phòng của đơn đổi sang văn phòng mới; bước đang chờ tính lại theo tổ chức mới. Lý do `SUBJECT_MOVED`. Bước `SPECIFIC` giữ người đã chỉ định |
| Đơn đang chờ **chính người được chuyển** duyệt (họ là quản lý ở bước quy tắc) | Giao lại nếu họ không còn là quản lý hợp lệ (`UNIT_HEAD_CHANGED`, như khi thôi làm trưởng) |

## 5. API

| Method | Đường dẫn | Quyền | Ghi chú |
|---|---|---|---|
| POST | `/api/transfers` | `employee:transfer` | `{employeeId, officeId, departmentId, teamId, positionId, effectiveDate, reason}`. Trả `{transfer, warnings}` |
| GET | `/api/transfers/{id}` | `employee:read` | Trong phạm vi. Có `approvalRequestId` để link sang `/approvals` |
| POST | `/api/transfers/{id}/cancel` | `employee:manage` | `{reason}`. Chỉ đề xuất `APPROVED` |
| GET | `/api/employees/{id}/transfers` | `employee:read` | **Lịch sử công tác**, mới nhất trước |

**Quyền `employee:transfer`:** ADMIN, HR, HR_COMPANY, MANAGER. Phạm vi theo role: Manager đề xuất cho người trong đội, HR trong văn phòng, HR_COMPANY và Admin cho cả công ty. Nhân viên không có.

**Khóa sửa trực tiếp:** `PUT /api/employees/{id}` đổi văn phòng / phòng / team / chức vụ của hồ sơ đã làm việc → `409 EMPLOYEE_UNIT_CHANGE_REQUIRES_TRANSFER`. Hồ sơ `ONBOARDING` vẫn sửa trực tiếp được để chữa nhập sai trước ngày vào làm.

| Mã lỗi | HTTP | Khi nào |
|---|---|---|
| `TRANSFER_NOT_FOUND` | 404 | Không tồn tại hoặc ngoài phạm vi |
| `TRANSFER_SELF` | 403 | Tự đề xuất cho mình |
| `TRANSFER_EMPLOYEE_ONBOARDING`, `TRANSFER_ALREADY_OPEN`, `TRANSFER_NOT_CANCELLABLE` | 409 | Xem mục 3 |
| `TRANSFER_NO_CHANGE`, `TRANSFER_INVALID_DATE` | 400 | Xem mục 3 |

**Audit** (target `TRANSFER`, gắn nhân viên): `TRANSFER_CREATED`, `TRANSFER_APPLIED`, `TRANSFER_CANCELLED`. Hồ sơ đổi ghi thêm **một** `EMPLOYEE_UPDATED` với `changes` trước / sau và `reason: TRANSFER`, nên tab "Lịch sử" không có dòng trùng.

## 6. Dữ liệu

`employee_transfers` vừa là đề xuất vừa là **lịch sử công tác**. Dòng `APPLIED` giữ vĩnh viễn, không nằm trong `audit_logs` (audit chỉ giữ 365 ngày). Cột `from_*` là ảnh chụp lúc tạo, `to_*` là trạng thái đích đầy đủ; không FK tới đơn vị để ảnh chụp còn nguyên khi đơn vị đổi tên hoặc ngừng dùng. Xem ERD ở `docs/07` mục A8.

## 7. Giới hạn đã biết

- **Chấm công và giờ làm theo văn phòng** (module của Trường): đổi văn phòng giữa tháng thì từ ngày hiệu lực dùng giờ và múi giờ của văn phòng mới. Phần đã tính trước đó không đổi.
- **Chưa làm:** bên nhận chủ động "xin người"; điều chuyển hàng loạt; chuyển cả team sang phòng khác (`de-xuat/to-chuc-va-luat-duyet.md` câu 13); nhân viên tự xem lịch sử công tác ở `/profile`; thăng level, điều chỉnh lương (`SALARY_ADJUSTMENT`).
- Ngày hiệu lực không lùi được. Muốn ghi nhận một điều chuyển đã xảy ra, HR đề xuất với ngày hôm nay.

## 8. Test

| Test | Kiểm tra |
|---|---|
| `TransferControllerIntegrationTest` | Bước duyệt theo từng loại thay đổi; HR tạo coi như đã xác nhận; hiệu lực hôm nay đổi ngay, ngày tương lai chờ job; luật tạo; phạm vi và quyền; cảnh báo trưởng đơn vị; hủy; lịch sử công tác; khóa sửa trực tiếp |
| `TransferLifecycleIntegrationTest` | Từ chối, rút; job hủy đề xuất có đơn vị đích ngừng dùng mà vẫn chạy các đề xuất khác; nghỉ việc; đơn đang chờ đổi người duyệt và văn phòng (C12) |
