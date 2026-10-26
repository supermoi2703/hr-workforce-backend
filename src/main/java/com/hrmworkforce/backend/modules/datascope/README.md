# Module `datascope` — Phạm vi dữ liệu (SELF / TEAM / OFFICE / ALL)

Cùng một API, mỗi người gọi phải nhận về dữ liệu khác nhau (06 A2):
- Employee chỉ thấy dữ liệu của mình.
- Manager thấy dữ liệu của đội.
- HR văn phòng thấy dữ liệu của văn phòng mình.
- HR toàn công ty thấy tất cả.

Mọi module dùng chung **một** `DataScopeService` để không bị mỗi nơi tự viết một kiểu.

> **Trạng thái: bản giả lập (0.4)** `RoleBasedDataScopeService`. Bản giả lập đọc dữ liệu thật từ bảng `employees` nên đã dùng được với dữ liệu seed.
> Bản thật làm ở **1.2**. **Interface `DataScopeService` sẽ giữ nguyên**, nên code của module khác không phải sửa.

## 1. Interface

| Hàm | Ý nghĩa |
|---|---|
| `Optional<DataScope> scopeOf(permission)` | Phạm vi rộng nhất trong các role **có** permission đó. Rỗng nếu không role nào có |
| `Optional<Set<UUID>> visibleEmployeeIds(permission)` | `Optional.empty()` nghĩa là **xem tất cả**. Set rỗng nghĩa là **không thấy gì**. Còn lại là tập `employeeId` được xem |
| `canAccessEmployee(permission, employeeId)` | `true` / `false` |
| `requireAccess(permission, employeeId)` | Ném `BusinessException(FORBIDDEN)` nếu không được xem |

## 2. Quy tắc của bản giả lập

| Role | Phạm vi | Danh sách thấy được |
|---|---|---|
| `EMPLOYEE` | SELF | Chính mình |
| `MANAGER` | TEAM | Mọi người cùng `team_id` với mình, gồm cả mình. Không thuộc team nào thì chỉ thấy mình |
| `HR` | ALL | Tất cả. Phân biệt HR văn phòng với HR toàn công ty làm ở 1.2 |
| `ADMIN` | ALL | Tất cả |
| Role tự tạo | SELF | Chính mình |

- **Chỉ tính những role có cấp permission đang hỏi.** Người có nhiều role thì lấy phạm vi rộng nhất. Ví dụ Manager không có quyền `payroll:read` thì không thấy lương của ai, kể cả người trong đội.
- **Tài khoản chưa gắn hồ sơ**, ví dụ Admin, mà phạm vi là SELF, TEAM hoặc OFFICE thì nhận **tập rỗng**, tuyệt đối không phải "xem tất cả". Riêng phạm vi ALL thì không cần hồ sơ.
- **Không có người đăng nhập** (job chạy nền, async): mọi hàm trả về rỗng.

## 3. Dùng ở module nghiệp vụ

```java
@Service
@RequiredArgsConstructor
class LeaveRequestQueryService {

    private final DataScopeService dataScopeService;
    private final LeaveRequestRepository repository;

    // Danh sách: lọc theo phạm vi
    Page<LeaveRequestResponse> list(Pageable pageable) {
        Optional<Set<UUID>> visible = dataScopeService.visibleEmployeeIds(PermissionCodes.LEAVE_READ);
        Page<LeaveRequest> page = visible
                .map(ids -> ids.isEmpty() ? Page.<LeaveRequest>empty(pageable)
                        : repository.findByEmployeeIdIn(ids, pageable))   // WHERE employee_id IN (...)
                .orElseGet(() -> repository.findAll(pageable));            // ALL
        return page.map(mapper::toResponse);
    }

    // Chi tiết một bản ghi: kiểm tra quyền xem nhân viên sở hữu bản ghi
    LeaveRequestResponse get(UUID id) {
        LeaveRequest leave = repository.findById(id).orElseThrow(...);
        dataScopeService.requireAccess(PermissionCodes.LEAVE_READ, leave.getEmployeeId()); // 403 nếu ngoài phạm vi
        return mapper.toResponse(leave);
    }
}
```

- **Controller vẫn chặn trước** bằng `@PreAuthorize("hasAuthority('leave:read')")`, để người không có quyền nhận 403 rõ ràng thay vì một danh sách rỗng.
- **Thêm permission cho module mới:** tạo một migration (tên theo C1, ví dụ `V20261025_1__seed_leave_permissions.sql`):
  - `INSERT` vào bảng `permissions`.
  - Gán permission đó cho **ADMIN** (bắt buộc theo quy tắc V4; `RolePermissionSeedTest` sẽ đỏ nếu quên).
  - Gán thêm cho những role cần dùng (EMPLOYEE / MANAGER / HR).
  - Khai báo hằng số trong `PermissionCodes`.
- **Danh sách khoảng 1.000 id** dùng `IN (...)` vẫn ổn. Nếu bảng rất lớn thì join theo `employee_id`.

## 4. Bản thật (1.2) sẽ thay gì

| Phần | Bản giả lập | Bản thật |
|---|---|---|
| TEAM | Cùng `team_id` | `OrgQueryService.subordinatesOf` (Quang): trưởng team thấy team, trưởng phòng thấy cả phòng |
| HR | ALL | HR văn phòng thấy OFFICE, HR toàn công ty thấy ALL. Cách phân biệt chốt ở 1.2 |
| Role tự tạo | Luôn SELF | Role có cột `scope` để cấu hình |

Interface và cách gọi ở mục 3 **không đổi**.

## 5. Test

`DataScopeServiceIntegrationTest` tạo permission tạm `test:read` gán cho cả 4 role, rồi kiểm tra từng dòng của bảng ở mục 2:
- Phạm vi theo role, kể cả role tự tạo.
- Người có nhiều role thì lấy phạm vi rộng nhất.
- Không có hồ sơ thì nhận tập rỗng; không có permission thì không thấy gì.
- `requireAccess` ném 403.
- Không có người đăng nhập.
