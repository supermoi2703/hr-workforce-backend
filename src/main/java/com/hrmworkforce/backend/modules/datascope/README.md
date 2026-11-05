# Module `datascope` — Phạm vi dữ liệu (SELF / TEAM / OFFICE / ALL)

Cùng một API, mỗi người gọi phải nhận về dữ liệu khác nhau (06 A2):
- Employee chỉ thấy dữ liệu của mình.
- Manager thấy dữ liệu của đội.
- HR văn phòng thấy dữ liệu của văn phòng mình.
- HR toàn công ty thấy tất cả.

Mọi module dùng chung **một** `DataScopeService` để không bị mỗi nơi tự viết một kiểu.

> **Trạng thái: bản thật (1.2)** `OrgDataScopeService`. Phạm vi lấy từ cột `roles.data_scope`. TEAM tính theo sơ đồ tổ chức thật (`OrgQueryService` của Quang).
> Interface `DataScopeService` giữ nguyên như bản giả lập 0.4, nên code của module khác không phải sửa.

## 1. Interface

| Hàm | Ý nghĩa |
|---|---|
| `Optional<DataScope> scopeOf(permission)` | Phạm vi rộng nhất trong các role **có** permission đó. Rỗng nếu không role nào có |
| `Optional<Set<UUID>> visibleEmployeeIds(permission)` | `Optional.empty()` nghĩa là **xem tất cả**. Set rỗng nghĩa là **không thấy gì**. Còn lại là tập `employeeId` được xem |
| `canAccessEmployee(permission, employeeId)` | `true` / `false` |
| `requireAccess(permission, employeeId)` | Ném `BusinessException(FORBIDDEN)` nếu không được xem |

Enum `DataScope` nằm ở `common/security`.

## 2. Phạm vi của từng role

Mỗi role có cột **`data_scope`**. Admin đổi được qua API role (`dataScope` trong `POST` / `PUT /api/roles`).

| Role | `data_scope` | Ghi chú |
|---|---|---|
| `EMPLOYEE` | SELF | |
| `MANAGER` | TEAM | |
| `HR` | **OFFICE** | HR văn phòng |
| `HR_COMPANY` | ALL | **HR toàn công ty.** Role **không phải hệ thống**, có cùng permission với HR. Gán **thêm** cho HR trụ sở, tức là người đó mang cả `HR` và `HR_COMPANY`, để vẫn được tính là HR văn phòng khi tìm người duyệt |
| `ADMIN` | ALL | |
| Role tự tạo | Tự chọn | Mặc định SELF |

**Quy tắc chung:**
- **Chỉ tính những role có cấp permission đang hỏi.** Người có nhiều role thì lấy phạm vi rộng nhất. Ví dụ Manager không có quyền `payroll:read` thì không thấy lương của ai, kể cả người trong đội.
- **Tài khoản chưa gắn hồ sơ**, ví dụ Admin, mà phạm vi là SELF, TEAM hoặc OFFICE thì nhận **tập rỗng**, tuyệt đối không phải "xem tất cả". Riêng phạm vi ALL thì không cần hồ sơ.
- **Không có người đăng nhập** (job chạy nền, async): mọi hàm trả về rỗng.

## 3. Cách tính tập nhân viên

| Phạm vi | Tập nhân viên (luôn gồm chính mình) |
|---|---|
| SELF | Chính mình |
| TEAM | Mình và **mọi cấp dưới nhiều tầng** theo sơ đồ tổ chức (`OrgQueryService.subordinatesOf(me, false)`). Trưởng team thấy cả team. Trưởng phòng thấy cả phòng. Giám đốc (trưởng Ban Giám đốc) thấy cả công ty. Người có role MANAGER mà không làm trưởng đơn vị nào thì **chỉ thấy mình**. **Người đã nghỉ việc không tính** |
| OFFICE | Mọi người cùng văn phòng (`employees.office_id`), **kể cả người đã nghỉ việc**, vì HR còn phải chốt công và lương cuối cho họ |
| ALL | Tất cả (`Optional.empty()`) |

- **Ghi nhớ trong một request:** kết quả của `visibleEmployeeIds` được lưu trong request hiện tại, nên gọi nhiều lần (danh sách rồi kiểm tra từng dòng) chỉ tính một lần. Request sau sẽ tính lại, vì vậy đổi tổ chức có hiệu lực ngay, không cần xóa cache. Ngoài request (job) thì tính lại ở mỗi lần gọi.
- **Đổi role hoặc phạm vi của role:** role của một người nằm trong JWT, nên có hiệu lực từ lần refresh token tiếp theo (tối đa 15 phút). Permission và phạm vi **của role** được cache và xóa ngay khi Admin sửa role.

## 4. Dùng ở module nghiệp vụ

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
- **Thêm permission cho module mới:** tạo một migration (tên theo C1):
  - `INSERT` vào bảng `permissions`.
  - Gán permission đó cho **ADMIN** (bắt buộc theo quy tắc V4).
  - Gán thêm cho những role cần dùng. **Nếu gán cho `HR` thì phải gán cả cho `HR_COMPANY`.** Quên một trong hai thì `RolePermissionSeedTest` đỏ.
  - Khai báo hằng số trong `PermissionCodes`.
- **Danh sách khoảng 1.000 id** dùng `IN (...)` vẫn ổn. Nếu bảng rất lớn thì join theo `employee_id`.
- **Đơn duyệt:** `GET /api/approvals` (`approval:read-all`) cũng lọc theo phạm vi, tính theo người tạo đơn. HR văn phòng chỉ thấy đơn của người cùng văn phòng.
- **Tài khoản `/api/users`** (1.4): lọc theo phạm vi của `user:read`, tính theo hồ sơ gắn với tài khoản. HR văn phòng chỉ thấy và thao tác trên tài khoản của văn phòng mình; tài khoản không có hồ sơ chỉ người có phạm vi ALL thấy. Ngoài phạm vi → 404.
- **Hồ sơ `/api/employees`** (1.4): `employee:read` (Manager thấy đội, không thấy thông tin cá nhân), `employee:manage`, `employee:sensitive`. Xem README `employee` mục 7.
- **Chưa hỗ trợ:** phạm vi theo dự án, ví dụ PM xem ngày nghỉ của thành viên dự án.

## 5. Test

`DataScopeServiceIntegrationTest` dựng một phòng, một team và người trưởng của từng đơn vị trên bảng tổ chức thật. Permission tạm `test:read` được gán cho các role. Test kiểm tra:
- EMPLOYEE thấy chính mình.
- Trưởng team thấy team, không thấy người đã nghỉ việc.
- Trưởng phòng thấy cả phòng.
- MANAGER không làm trưởng đơn vị nào chỉ thấy mình.
- HR văn phòng thấy văn phòng mình, kể cả người đã nghỉ việc, và không thấy văn phòng khác.
- `HR` + `HR_COMPANY` và ADMIN thấy tất cả.
- Role tự tạo có phạm vi TEAM.
- Người có nhiều role được phạm vi rộng nhất.
- Không có hồ sơ, không có permission, không có người đăng nhập.
- `requireAccess` trả 403.
- Kết quả được ghi nhớ trong một request.
