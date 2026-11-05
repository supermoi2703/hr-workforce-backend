# Module `user` — Tài khoản, role, permission

Module này trả lời câu hỏi **"bạn được làm gì?"**: quản lý tài khoản (tạo, khóa, vô hiệu hóa, gán role), role và permission (RBAC).
Đăng nhập, token, phiên đăng nhập, OTP thuộc module [`auth`](../auth/README.md).

> `user` không gọi trực tiếp module `auth`. Khi cần `auth` làm gì đó (gửi OTP, thu hồi phiên), `user` **phát Spring event**:
> `UserInvitedEvent`, `UserAccessRevokedEvent`, `RolePermissionsChangedEvent`.
>
> Mọi hành động quản trị (tạo / sửa / khóa / mở khóa / vô hiệu hóa / kích hoạt lại tài khoản, đổi role, tạo / sửa / xóa role)
> đều ghi audit log **chung transaction** với thao tác, nên thao tác bị từ chối thì không có audit. Xem [`audit`](../audit/README.md).
> Permission `audit:read` (chỉ ADMIN) được thêm ở migration V8.

---

## 1. Cấu trúc thư mục

```
user/
├── controller/
│   ├── UserAdminController     /api/users (tạo, tìm kiếm, sửa, khóa, vô hiệu hóa, gán role)
│   └── RoleController          /api/roles, /api/permissions
├── service/
│   ├── UserAdminService        nghiệp vụ quản trị tài khoản + quy tắc bảo vệ
│   ├── RoleAdminService        quản trị role
│   ├── RolePermissionService   cache role → permissions (dùng ở MỌI request đã xác thực)
│   ├── UserAccountService      API nội bộ cho module auth (findByEmail, activate, recordLogin, findByGoogleSub, linkGoogle, activateWithGoogle...)
│   └── UserService             đọc thông tin user cho /api/auth/me
├── entity/                     User, Role, Permission
├── enums/UserStatus            PENDING, ACTIVE, LOCKED, DISABLED
├── event/                      UserInvitedEvent, UserAccessRevokedEvent, RolePermissionsChangedEvent
├── constant/                   RoleCodes, PermissionCodes (dùng trong @PreAuthorize)
├── repository/                 UserRepository (+ UserSpecifications), RoleRepository, PermissionRepository
├── mapper/UserMapper           MapStruct
├── validation/PasswordPolicy   8–72 byte, có chữ cái và chữ số
└── dto/                        request / response
```

---

## 2. Mô hình dữ liệu

```mermaid
erDiagram
    users ||--o{ user_roles : has
    roles ||--o{ user_roles : assigned
    roles ||--o{ role_permissions : grants
    permissions ||--o{ role_permissions : included
    users ||--o{ user_sessions : "module auth"

    users {
        uuid id PK "UUID v7"
        citext email UK "luôn chữ thường (CHECK)"
        varchar password_hash "null khi chưa kích hoạt"
        varchar google_sub UK "sub của Google, liên kết khi đăng nhập Google lần đầu"
        varchar display_name
        varchar status "PENDING | ACTIVE | LOCKED | DISABLED"
        uuid employee_id UK "liên kết hồ sơ nhân sự (sau này)"
        timestamptz email_verified_at
        timestamptz password_changed_at
        timestamptz last_login_at
    }
    roles {
        uuid id PK
        varchar code UK "ADMIN, HR, MANAGER, EMPLOYEE, role tùy chỉnh"
        varchar name
        boolean is_system "role hệ thống: không xóa / đổi mã"
    }
    permissions {
        uuid id PK
        varchar code UK "resource:action, vd user:lock"
        varchar name
    }
```

Mọi bảng có thêm cột audit của `BaseEntity`: `created_at`, `updated_at`, `created_by`, `updated_by`, `version`.

> **Lưu ý `citext`**: cột email là `citext` chỉ để UNIQUE không phân biệt hoa thường. Khi Hibernate truyền tham số
> `varchar`, phép so sánh vẫn **phân biệt** hoa thường → email luôn được chuẩn hóa bằng `EmailUtils.normalize`
> khi lưu và khi tìm.

---

## 3. Phân quyền (RBAC)

**User → nhiều Role → nhiều Permission.** Spring Security nhận authorities gồm `ROLE_<role>` và các permission.

Permission mặc định (seed bởi migration V4):

| Permission | ADMIN | HR | MANAGER | EMPLOYEE |
|---|:-:|:-:|:-:|:-:|
| `user:read` | ✅ | ✅ | | |
| `user:create` | ✅ | ✅ | | |
| `user:update` | ✅ | ✅ | | |
| `user:lock` | ✅ | ✅ | | |
| `role:read` | ✅ | ✅ | | |
| `role:assign` | ✅ | | | |
| `role:manage` | ✅ | | | |
| `session:read-all` | ✅ | | | |

- Role **ADMIN luôn có mọi permission** và bị khóa hoàn toàn (không sửa được qua API).
- HR / MANAGER / EMPLOYEE là role hệ thống: **sửa được** tên, mô tả, permission; **không** xóa / đổi mã.
- Admin tạo được role tùy chỉnh (vd `ACCOUNTANT`).
- Thêm permission mới: hằng số trong `PermissionCodes` + migration `INSERT` + **gán cho ADMIN** trong cùng migration.

### Permission được tra thế nào ở mỗi request

```mermaid
flowchart LR
    A[JWT chỉ chứa roles<br/>vd roles = HR] --> B{Cache RolePermissionService<br/>có HR chưa?}
    B -- có --> D[user:read, user:lock, ...]
    B -- chưa --> C[(DB: roles + role_permissions)] --> D
    D --> E[authorities = ROLE_HR + permissions]
    F[Admin sửa permission của HR] -->|evict ngay + evict lại sau commit| B
```

Hệ quả:
- **Sửa permission của một role** → có hiệu lực **ngay ở request tiếp theo** (không cần đăng nhập lại).
- **Đổi role của một user** → role nằm trong JWT nên có hiệu lực **sau lần refresh tiếp theo** (tối đa 15 phút).

---

## 4. Trạng thái tài khoản

```mermaid
stateDiagram-v2
    [*] --> PENDING: HR / Admin tạo (POST /api/users)
    PENDING --> ACTIVE: nhân viên kích hoạt bằng OTP
    ACTIVE --> LOCKED: lock (HR / Admin)
    LOCKED --> ACTIVE: unlock (HR / Admin)
    PENDING --> DISABLED: disable
    ACTIVE --> DISABLED: disable (vd nghỉ việc)
    LOCKED --> DISABLED: disable
    DISABLED --> ACTIVE: enable (CHỈ ADMIN)
```

- `lock` / `disable` → phát `UserAccessRevokedEvent` → module auth **thu hồi mọi refresh token** và **xóa OTP** (nếu còn PENDING).
  Access token đang dùng còn hiệu lực tối đa 15 phút.
- Không có xóa cứng tài khoản (dữ liệu khác tham chiếu tới user); nghỉ việc → `DISABLED`.
- Chuyển trạng thái sai (vd unlock một tài khoản ACTIVE) → `409 INVALID_STATUS_TRANSITION`.

## 5. Quy tắc bảo vệ

Áp dụng cho mọi thao tác thay đổi tài khoản (`UserAdminService`):

1. **Không thao tác lên chính mình** (khóa, vô hiệu hóa, đổi role, buộc đăng xuất) → `409 CANNOT_MODIFY_SELF`.
2. **Chỉ ADMIN** mới thao tác được trên tài khoản có role ADMIN, và mới gán / gỡ được role ADMIN → `403 ADMIN_ACCOUNT_PROTECTED`.
3. Khi tạo tài khoản: role mặc định `EMPLOYEE`; role khác cần permission `role:assign`.

→ Hai quy tắc đầu đảm bảo hệ thống **luôn còn ít nhất 1 ADMIN đang ACTIVE**: người thao tác luôn là ADMIN ACTIVE
và không thể tự khóa / tự hạ quyền.

## 6. Các luồng chính

### 6.1. Tạo tài khoản

```mermaid
sequenceDiagram
    autonumber
    actor HR
    participant C as UserAdminController
    participant S as UserAdminService
    participant DB as Postgres
    participant AUTH as Module auth (ActivationService)

    HR->>C: POST /api/users {email, displayName, roleCodes?}
    C->>C: @PreAuthorize user:create
    C->>S: createUser(actor, request)
    S->>DB: email đã tồn tại? → 409 EMAIL_ALREADY_EXISTS
    S->>S: roleCodes rỗng → EMPLOYEE<br/>role khác mà thiếu role:assign → 403<br/>có ADMIN mà actor không phải ADMIN → 403
    S->>DB: INSERT users (PENDING, chưa có mật khẩu) + user_roles
    S-->>HR: 201 UserDetailResponse
    S-)AUTH: UserInvitedEvent (xử lý SAU KHI COMMIT)
    AUTH-)AUTH: sinh OTP (Redis) + gửi email kích hoạt (@Async)
```

### 6.1b. Tài khoản gắn hồ sơ nhân viên (1.4)

- **Cấp tài khoản cho nhân viên: `POST /api/employees/{id}/account`** (`EmployeeAccountController`, quyền `user:create`, hồ sơ trong phạm vi):
  - Email = `work_email`, tên = họ tên của hồ sơ, gắn `employee_id`, OTP kích hoạt như luồng 6.1. Body `{"roleCodes": [...]}` không bắt buộc.
  - Đã có tài khoản **chưa gắn hồ sơ** cùng email → gắn tài khoản đó (audit `USER_LINKED_TO_EMPLOYEE`).
  - Hồ sơ đã có tài khoản → `409 EMPLOYEE_ALREADY_HAS_ACCOUNT`. Hồ sơ đã nghỉ việc → `409 EMPLOYEE_TERMINATED`.
- **`POST /api/users`** vẫn tạo tài khoản **không có hồ sơ** (Admin, tài khoản kỹ thuật). Tài khoản này chỉ người có phạm vi ALL thấy.
- **Phạm vi:** mọi API `/api/users` (danh sách, chi tiết, sửa, khóa, gán role, phiên, gửi lại OTP) lọc theo phạm vi của `user:read`, tính theo hồ sơ gắn tài khoản. HR văn phòng chỉ thấy tài khoản của văn phòng mình; ngoài phạm vi → `404`.
- **Đi theo hồ sơ** (`EmployeeAccountListener`, đồng bộ cùng transaction):
  - Hồ sơ chuyển `TERMINATED` → tài khoản `ACTIVE` thành `LOCKED`, `PENDING` thành `DISABLED`, thu hồi phiên (`UserAccessRevokedEvent`), audit `USER_LOCKED` / `USER_DISABLED` với `reason: EMPLOYEE_TERMINATED`. Tài khoản ADMIN chỉ ADMIN làm được.
  - Đổi `work_email` của hồ sơ → đổi email tài khoản. Email đã thuộc tài khoản khác → `409 EMAIL_ALREADY_EXISTS`, cả lần sửa hồ sơ quay lại.
- Module employee không phụ thuộc user: thông tin "đã có tài khoản" lấy qua SPI `EmployeeAccountDirectory`, module này cài đặt bằng `UserEmployeeAccountDirectory`.

### 6.2. Khóa tài khoản

```mermaid
sequenceDiagram
    autonumber
    actor HR
    participant S as UserAdminService
    participant DB as Postgres
    participant L as UserAccessRevokedListener (auth)

    HR->>S: POST /api/users/{id}/lock
    S->>S: không phải chính mình · không phải tài khoản ADMIN (nếu HR) · đang ACTIVE
    S->>DB: UPDATE status = LOCKED
    S->>L: UserAccessRevokedEvent (đồng bộ, cùng transaction)
    L->>DB: thu hồi mọi user_sessions (ACCOUNT_INACTIVE)
    L->>L: xóa OTP kích hoạt trên Redis
    S-->>HR: 200 status LOCKED
    Note over HR,L: Người bị khóa: login → 403 ACCOUNT_LOCKED, refresh → bị từ chối,<br/>access token cũ còn dùng tối đa 15 phút
```

### 6.3. Sửa permission của role

```mermaid
sequenceDiagram
    autonumber
    actor Admin
    participant S as RoleAdminService
    participant DB as Postgres
    participant Cache as RolePermissionService

    Admin->>S: PUT /api/roles/HR {name, permissionCodes}
    S->>S: role ADMIN → 409 SYSTEM_ROLE_PROTECTED<br/>permission không tồn tại → 400 PERMISSION_NOT_FOUND
    S->>DB: cập nhật role_permissions
    S->>Cache: evict("HR") ngay
    S-->>Admin: 200 RoleResponse
    Note over S,Cache: RolePermissionsChangedEvent → evict("HR") lần nữa SAU KHI COMMIT<br/>(tránh request song song nạp lại dữ liệu cũ)
```

---

## 7. Danh sách API

| Method | Đường dẫn | Permission | Mô tả |
|---|---|---|---|
| GET | `/api/users?keyword=&status=&role=&page=&size=&sort=` | `user:read` | Tìm kiếm, lọc, phân trang (tối đa 100 / trang, xem [Phân trang & sắp xếp](#phân-trang--sắp-xếp)) |
| POST | `/api/users` | `user:create` | Tạo tài khoản PENDING, gửi email OTP |
| GET | `/api/users/{id}` | `user:read` | Chi tiết |
| PATCH | `/api/users/{id}` | `user:update` | Sửa `displayName` |
| POST | `/api/users/{id}/lock` | `user:lock` | ACTIVE → LOCKED |
| POST | `/api/users/{id}/unlock` | `user:lock` | LOCKED → ACTIVE |
| POST | `/api/users/{id}/disable` | `user:lock` | → DISABLED |
| POST | `/api/users/{id}/enable` | role **ADMIN** | DISABLED → ACTIVE |
| PUT | `/api/users/{id}/roles` | `role:assign` | Thay toàn bộ role `{"roleCodes": [...]}` |
| GET | `/api/roles` | `role:read` | Danh sách role + permission + số user |
| GET | `/api/roles/{code}` | `role:read` | Chi tiết role |
| POST | `/api/roles` | `role:manage` | Tạo role tùy chỉnh (mã `^[A-Z][A-Z0-9_]{2,49}$`, không đổi được) |
| PUT | `/api/roles/{code}` | `role:manage` | Sửa tên, mô tả, permission (ADMIN bị khóa) |
| DELETE | `/api/roles/{code}` | `role:manage` | Xóa role tùy chỉnh chưa có ai giữ |
| GET | `/api/permissions` | `role:read` | Danh sách permission (cho màn hình phân quyền) |

API do module auth xử lý nhưng nằm dưới `/api/users`: `POST /{id}/resend-activation`, `GET /{id}/sessions`, `POST /{id}/logout-all`.

### Phân trang & sắp xếp

| Tham số | Mặc định | Ghi chú |
|---|---|---|
| `page` | `0` | Bắt đầu từ 0 |
| `size` | `20` | Tối đa `100` (`spring.data.web.pageable.max-page-size`), lớn hơn sẽ bị cắt về 100 |
| `sort` | `createdAt,desc` | Dạng `field,asc` hoặc `field,desc`; lặp lại tham số để sort nhiều cột: `sort=status,asc&sort=email,asc` |

Field sort được: `email`, `displayName`, `status`, `createdAt`, `updatedAt`, `lastLoginAt`.
Field không tồn tại (`sort=abc`) hoặc có ký tự lạ (`sort=["string"]`) → `400 INVALID_SORT_PROPERTY`.

> **Swagger UI**: `page`, `size`, `sort` là 3 ô riêng. Ô `sort` để trống (dùng mặc định) hoặc nhập `email,asc`.
> Đừng để nguyên giá trị mẫu `string` mà Swagger tự điền.

## 8. Mã lỗi của module

| Mã | HTTP | Khi nào |
|---|---|---|
| `FORBIDDEN` | 403 | Thiếu permission |
| `RESOURCE_NOT_FOUND` | 404 | User / role không tồn tại |
| `VALIDATION_ERROR` | 400 | Body sai, id không phải UUID, `status` không hợp lệ |
| `INVALID_SORT_PROPERTY` | 400 | `sort` theo field không tồn tại hoặc sai cú pháp (`sort=["string"]`) |
| `EMAIL_ALREADY_EXISTS` | 409 | Email đã dùng (không phân biệt hoa thường) |
| `CANNOT_MODIFY_SELF` | 409 | Thao tác lên chính mình |
| `ADMIN_ACCOUNT_PROTECTED` | 403 | Không phải ADMIN mà thao tác trên tài khoản / role ADMIN |
| `INVALID_STATUS_TRANSITION` | 409 | Chuyển trạng thái không hợp lệ |
| `ROLE_NOT_FOUND` | 400 | Gán role không tồn tại |
| `PERMISSION_NOT_FOUND` | 400 | Role chứa permission không tồn tại |
| `ROLE_CODE_EXISTS` | 409 | Trùng mã role |
| `ROLE_IN_USE` | 409 | Xóa role còn user đang giữ |
| `SYSTEM_ROLE_PROTECTED` | 409 | Sửa role ADMIN / xóa role hệ thống |

---

## 9. Test bằng tay (curl / Postman)

> Chuẩn bị dữ liệu: `scripts/sql/create-admin.sql` (admin@test.com, admin2@test.com) và
> `scripts/sql/seed-sample-users.sql` (hr@, manager@, employee@test.com + user001..050), mật khẩu `Admin12345`.
> Lấy access token cho từng người bằng `POST /api/auth/login` (xem README module auth).

```bash
ADMIN="Bearer <token admin@test.com>"
HR="Bearer <token hr@test.com>"
EMP="Bearer <token employee@test.com>"
BASE=http://localhost:8080
```

### 9.1. Tìm kiếm & xem

```bash
curl -H "Authorization: $HR" "$BASE/api/users?keyword=user0&page=0&size=10&sort=email,asc"
curl -H "Authorization: $HR" "$BASE/api/users?status=LOCKED"
curl -H "Authorization: $HR" "$BASE/api/users?role=MANAGER"
curl -H "Authorization: $HR" "$BASE/api/users/<id>"
```
```json
{
  "success": true, "code": "OK", "message": "Success",
  "data": {
    "content": [ { "id": "...", "email": "user001@test.com", "displayName": "Nhân viên 001",
                   "status": "ACTIVE", "roles": ["HR"], "lastLoginAt": null } ],
    "page": 0, "size": 10, "totalElements": 50, "totalPages": 5
  }
}
```

### 9.2. Tạo tài khoản

```bash
curl -H "Authorization: $HR" -H "Content-Type: application/json" \
  -d '{"email":"banla+nv1@gmail.com","displayName":"Nhan Vien 1"}' $BASE/api/users
# → 201, status PENDING, roles ["EMPLOYEE"], email OTP được gửi (kích hoạt: xem README auth)

curl -H "Authorization: $ADMIN" -H "Content-Type: application/json" \
  -d '{"email":"banla+lead@gmail.com","displayName":"Team Lead","roleCodes":["MANAGER","EMPLOYEE"]}' $BASE/api/users
```

### 9.3. Khóa / mở khóa / vô hiệu hóa / gán role

```bash
curl -X POST -H "Authorization: $HR"    $BASE/api/users/<empId>/lock      # 200 LOCKED
curl -X POST -H "Authorization: $HR"    $BASE/api/users/<empId>/unlock    # 200 ACTIVE
curl -X POST -H "Authorization: $HR"    $BASE/api/users/<empId>/disable   # 200 DISABLED
curl -X POST -H "Authorization: $ADMIN" $BASE/api/users/<empId>/enable    # 200 ACTIVE (HR → 403)

curl -X PUT -H "Authorization: $ADMIN" -H "Content-Type: application/json" \
  -d '{"roleCodes":["MANAGER"]}' $BASE/api/users/<empId>/roles
```

### 9.4. Role & permission

```bash
curl -H "Authorization: $HR" $BASE/api/roles
curl -H "Authorization: $HR" $BASE/api/permissions

curl -H "Authorization: $ADMIN" -H "Content-Type: application/json" \
  -d '{"code":"ACCOUNTANT","name":"Accountant","permissionCodes":["user:read"]}' $BASE/api/roles   # 201

curl -X PUT -H "Authorization: $ADMIN" -H "Content-Type: application/json" \
  -d '{"name":"Human Resources","permissionCodes":["user:read","role:read"]}' $BASE/api/roles/HR

curl -X DELETE -H "Authorization: $ADMIN" $BASE/api/roles/ACCOUNTANT
```

### 9.5. Kịch bản phân quyền nên thử

| # | Request | Token | Kỳ vọng |
|---|---|---|---|
| 1 | `GET /api/users` | employee | `403 FORBIDDEN` |
| 2 | `POST /api/users/{admin}/lock` | hr | `403 ADMIN_ACCOUNT_PROTECTED` |
| 3 | `POST /api/users/{chính mình}/lock` | admin | `409 CANNOT_MODIFY_SELF` |
| 4 | `POST /api/users/{admin2}/lock` | admin | `200` (admin được khóa admin khác) |
| 5 | `POST /api/users/{emp}/unlock` khi emp đang ACTIVE | hr | `409 INVALID_STATUS_TRANSITION` |
| 6 | `POST /api/users` với `"roleCodes":["MANAGER"]` | hr | `403` (thiếu `role:assign`) |
| 7 | `PUT /api/roles/HR` bỏ `user:lock`, rồi HR khóa emp **bằng token cũ** | admin → hr | HR bị `403` **ngay**; nhớ trả lại quyền cho HR |
| 8 | `PUT /api/users/{emp}/roles` → HR, rồi emp gọi `GET /api/users` bằng token cũ | admin → emp | Vẫn `403` tới khi emp refresh / đăng nhập lại |
| 9 | `PUT /api/roles/ADMIN` | admin | `409 SYSTEM_ROLE_PROTECTED` |
| 10 | Gán `ACCOUNTANT` cho emp rồi `DELETE /api/roles/ACCOUNTANT` | admin | `409 ROLE_IN_USE` |
| 11 | `GET /api/users?sort=abc` và `GET /api/users?sort=["string"]` | admin | Cả hai `400 INVALID_SORT_PROPERTY` |
| 12 | `GET /api/users/not-a-uuid` | admin | `400 VALIDATION_ERROR` |

Trả lại quyền mặc định cho HR sau kịch bản 7:

```bash
curl -X PUT -H "Authorization: $ADMIN" -H "Content-Type: application/json" \
  -d '{"name":"Human Resources","permissionCodes":["user:read","user:create","user:update","user:lock","role:read"]}' \
  $BASE/api/roles/HR
```

---

## 10. Test tự động

| Test | Nội dung |
|---|---|
| `UserAdminControllerIntegrationTest` | Tìm kiếm / lọc / phân trang, khóa → thu hồi phiên, quy tắc bảo vệ, gán role |
| `UserCreateIntegrationTest` | Tạo tài khoản, role mặc định, email trùng, phân quyền khi tạo, email OTP được gửi |
| `RoleControllerIntegrationTest` | CRUD role, khóa role ADMIN, xóa role đang dùng, sửa permission có hiệu lực ngay |
| `RolePermissionServiceTest` | Cache role → permissions và evict |

Chạy: `./mvnw test` (cần Docker Desktop đang chạy).
