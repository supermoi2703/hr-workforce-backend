# Module `audit` — Nhật ký bảo mật & quản trị

Module này trả lời câu hỏi **"ai đã làm gì, lúc nào, từ đâu?"**. Bảng `audit_logs` dùng chung cho mọi module: auth và user hiện đã ghi, các module sau (chấm công, nghỉ phép...) dùng lại.

> Quan hệ với các module khác: auth và user gọi `AuditService`; module audit **không gọi** module nào khác. Ngoại lệ duy nhất là controller dùng hằng số `PermissionCodes.AUDIT_READ`.

---

## 1. Cấu trúc thư mục

```
audit/
├── config/AuditConfig, AuditProperties     app.audit.retention.*
├── controller/AuditLogController           GET /api/audit-logs (Admin), GET /api/auth/activity (chính mình)
├── dto/AuditEvent                          builder sự kiện; dto/response/AuditLogResponse, MyActivityResponse
├── entity/AuditLog                         @Immutable — chỉ thêm, không sửa
├── enums/AuditAction (kèm nhóm + selfVisible), AuditCategory, AuditOutcome, AuditTargetType
├── repository/AuditLogRepository, AuditLogSpecifications
└── service/AuditService, AuditCleanupJob
```

## 2. Hai cách ghi

```mermaid
flowchart LR
    A[Nghiệp vụ thành công / hành động quản trị] -->|record| B[(Chung transaction)]
    B -->|commit| C[audit_logs có dòng]
    B -->|rollback| D[không có dòng — không bao giờ ghi 'đã khóa' khi khóa thất bại]
    E[Thất bại sắp ném lỗi: đăng nhập sai, đổi mật khẩu sai...] -->|recordIndependent| F[(Transaction RIÊNG - REQUIRES_NEW)]
    F --> G[luôn còn dòng dù nơi gọi rollback; ghi lỗi chỉ log.warn]
```

| Tình huống | Dùng |
|---|---|
| Sự kiện thành công, hành động quản trị (khóa, đổi role...) | `auditService.record(event)` |
| Sự kiện thất bại mà ngay sau đó code ném `BusinessException` | `auditService.recordIndependent(event)` |

```java
auditService.record(AuditEvent.of(AuditAction.USER_LOCKED)
        .actor(actor)                          // bỏ trống → lấy người đang đăng nhập (SecurityContext)
        .targetUser(userId, email)             // hoặc .targetRole(code); tự thao tác trên mình → .self(id, email)
        .meta("from", "ACTIVE").meta("to", "LOCKED"));
```

- **IP và User-Agent** được tự lấy từ request hiện tại. Ngoài request (job, async) thì để null.
- **Làm sạch dữ liệu:** User-Agent cắt còn 512 ký tự; email và label cắt còn 254 ký tự; bỏ ký tự điều khiển (CR, LF...) để không ai giả được dòng log.
- **TUYỆT ĐỐI không đưa mật khẩu, OTP, token, hash vào `meta`.** Bảng audit được Admin xem và giữ tới một năm.
- `actor_email` và `target_label` là **ảnh chụp tại thời điểm ghi**. Bảng không có FK tới `users`, nên bản ghi vẫn đọc được khi user đổi email hoặc bị xóa.

## 3. Danh sách sự kiện

| Nhóm (giữ) | Action | Ghi ở |
|---|---|---|
| `AUTHENTICATION` (180 ngày) | `LOGIN_SUCCESS`, `LOGIN_FAILED` (`reason`: BAD_PASSWORD / UNKNOWN_EMAIL + `attemptedEmail` / NO_PASSWORD / LOCKED...; `method`: PASSWORD / GOOGLE) | `AuthService.login`, `GoogleOidcUserService`, OAuth2 handlers |
| | `LOGIN_LOCKED_OUT`: **1 dòng** lúc bắt đầu bị chặn (`scope`: EMAIL / IP) | `AuthService.login` |
| | `LOGOUT`, `LOGOUT_ALL`, `SESSION_REVOKED`, `SESSIONS_REVOKED_BY_ADMIN`, `REFRESH_TOKEN_REUSE_DETECTED` | `AuthService` |
| `ACCOUNT` (365 ngày) | `ACCOUNT_ACTIVATED` (OTP / GOOGLE), `ACTIVATION_CODE_RESENT` (HR), `GOOGLE_LINKED` | `ActivationService`, `GoogleAccountService` |
| | `PASSWORD_RESET_REQUESTED` (chỉ khi thật sự gửi mã), `PASSWORD_RESET`, `PASSWORD_CHANGED`, `PASSWORD_CHANGE_FAILED` | `PasswordService` |
| `ADMINISTRATION` (365 ngày) | `USER_CREATED`, `USER_UPDATED`, `USER_LOCKED/UNLOCKED/DISABLED/ENABLED` (`from`, `to`), `USER_ROLES_CHANGED` (`from`, `to`) | `UserAdminService` |
| | `ROLE_CREATED`, `ROLE_UPDATED` (`added`, `removed`), `ROLE_DELETED` | `RoleAdminService` |

**Không ghi:**
- Refresh thành công (mỗi 15 phút một lần cho mỗi người dùng, chỉ là rác).
- Các request đọc (GET).
- Từng request bị 429.
- Lỗi 403 do thiếu quyền.
- Nhập sai OTP (đã có giới hạn 5 lần rồi hủy mã).
- Người dùng tự gửi lại mã kích hoạt.

**Module mới thêm sự kiện:**
1. Thêm hằng vào `AuditAction`, kèm nhóm và `selfVisible`.
2. Nếu cần loại đối tượng mới, thêm vào `AuditTargetType` (ví dụ `LEAVE_REQUEST`).
3. Gọi `record` / `recordIndependent` ở service.

## 3b. Lịch sử theo nhân viên (1.8)

Cột `subject_employee_id` cho biết dòng nói về nhân viên nào, để tab "Lịch sử" trong hồ sơ gộp được các đối tượng khác nhau. Cột không có FK.

| Đối tượng | Nhân viên lấy từ |
|---|---|
| `EMPLOYEE` | Tự gán trong `AuditEvent.target(...)`, kể cả log kỹ năng của module `skill` |
| `CONTRACT` | `contract.getEmployeeId()` |
| `APPROVAL_REQUEST` | `subjectEmployeeId`, không có thì `requesterEmployeeId` |
| `USER` | Tạo, khóa / mở, vô hiệu / bật, đổi role, gắn hồ sơ. **Không gắn** `USER_UPDATED` khi đồng bộ email: `EMPLOYEE_UPDATED` đã có `workEmail` trước / sau, nên sửa hồ sơ ra đúng 1 dòng |

Module khác muốn log của mình hiện ở tab thì gọi `.subjectEmployee(id)` **và** thêm action vào `EmployeeHistoryGroup` (kèm khóa metadata được hiện). Log đăng nhập không gắn nhân viên. API đọc: `GET /api/employees/{id}/history`, xem README `employee` mục 7.

**Trước / sau:** hồ sơ và hợp đồng ghi `changes: {trường: {before, after}}`. Thông tin cá nhân chỉ ghi tên trường (`personalFields`), thông tin nhạy cảm chỉ ghi tên trường (`fields`), số tiền không ghi. Đây là chủ đích: dữ liệu đó không được nằm trong log giữ 365 ngày.

**Chỉ ghi thêm:** trigger `trg_audit_logs_no_update` chặn `UPDATE` ở tầng DB, kể cả SQL viết tay. `DELETE` vẫn được cho job dọn. Test cần dòng cũ thì `INSERT` thẳng, không `UPDATE` được `created_at`.

**Hạn lưu giữ:** lịch sử hồ sơ cũng theo mục 5, tức 365 ngày. `06` A4 ghi "không xóa", đã báo nhóm sửa cho khớp.

## 4. API

| Method | Đường dẫn | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/api/audit-logs` | `audit:read` (chỉ ADMIN) | Lọc `action`, `outcome`, `actorId`, `targetType`, `targetId`, `from`, `to` (ISO-8601, ví dụ `2026-10-01T00:00:00Z`); `page`, `size` ≤ 100; chỉ sort theo `createdAt` (mặc định mới nhất trước), sort cột khác → `400 INVALID_SORT_PROPERTY` |
| GET | `/api/auth/activity` | Đăng nhập | Hoạt động trên **tài khoản của chính mình** (chỉ các action `selfVisible`). Không có email Admin và không có `metadata`: người dùng thấy "tài khoản bị khóa lúc X" nhưng không thấy ai khóa |

## 5. Lưu giữ & dung lượng

```yaml
app:
  audit:
    retention:            # không bắt buộc, đây là giá trị mặc định
      authentication: 180d
      account: 365d
      administration: 365d
      workflow: 365d      # gửi / duyệt / từ chối / rút yêu cầu (module approval)
```

- `AuditCleanupJob` chạy 03:30 hằng ngày, xóa theo từng nhóm, mỗi lô 10.000 dòng trong một transaction ngắn. Nhờ vậy không khóa bảng lâu và autovacuum dọn kịp.
- Mỗi dòng khoảng 0,6–1 KB (gồm cả index). Mỗi nhân viên khoảng 1–3 dòng mỗi ngày (refresh token sống 7 ngày nên ít khi phải đăng nhập lại).

| Quy mô | Dung lượng ổn định (sau năm đầu) |
|---|---|
| 200 nhân viên | ~100–150 MB |
| 1.000 nhân viên | ~0,5–0,8 GB |

## 6. Test bằng tay (Postman)

1. Đăng nhập sai rồi đăng nhập đúng bằng `employee@test.com`.
2. Admin khóa `user010@test.com` (`POST /api/users/{id}/lock`) và đổi role `employee@test.com` (`PUT /api/users/{id}/roles`).
3. `GET /api/audit-logs?action=USER_LOCKED` với token Admin: thấy `actor`, `target`, `metadata.from/to`.
4. Cùng request đó với token HR: `403 FORBIDDEN`.
5. `GET /api/auth/activity` với token employee: thấy `LOGIN_FAILED`, `LOGIN_SUCCESS`, `USER_ROLES_CHANGED`, không có email Admin.
6. Xem trong DB:
   ```sql
   SELECT created_at, action, outcome, actor_email, target_label, ip_address, metadata
   FROM audit_logs ORDER BY created_at DESC LIMIT 20;
   ```

## 7. Test tự động

| Test | Nội dung |
|---|---|
| `AuditServiceTest` | `record` rollback cùng nghiệp vụ; `recordIndependent` còn sau rollback; IP / UA từ request, cắt 512 ký tự, bỏ CR/LF; lấy actor từ SecurityContext; metadata jsonb; gắn nhân viên; `UPDATE` bị chặn, `DELETE` vẫn được |
| `AuditSubjectBackfillTest` | Chạy lại phần điền dữ liệu cũ của migration, kể cả hợp đồng đã xóa |
| `AuditCleanupJobTest` | Xóa theo nhóm (đăng nhập 200 ngày bị xóa, quản trị 200 ngày được giữ) |
| `AuditLogControllerIntegrationTest` | Quyền `audit:read`, lọc, phân trang, mới nhất trước, chặn sort lạ, `/api/auth/activity` |
| `AuthAuditIntegrationTest`, `AdminAuditIntegrationTest` | Sự kiện thật từ các luồng auth / quản trị; bị chặn chỉ ghi 1 dòng; thao tác bị từ chối không có audit |

Lưu ý khi viết test: bản ghi `recordIndependent` đã commit thật, không rollback theo test. `AbstractIntegrationTest` xóa `audit_logs` sau mỗi test bằng một transaction riêng.
