# Module `auth` — Xác thực, phiên đăng nhập, kích hoạt tài khoản

Module này trả lời câu hỏi **"bạn là ai?"**: đăng nhập, cấp và kiểm tra token, quản lý phiên đăng nhập (refresh token), đăng xuất, kích hoạt tài khoản bằng OTP, quên / đổi mật khẩu.
Câu hỏi **"bạn được làm gì?"** (tài khoản, role, permission) thuộc module [`user`](../user/README.md).

> Mọi sự kiện đăng nhập / đăng xuất / phiên / mật khẩu / kích hoạt đều được ghi vào audit log: xem [`audit`](../audit/README.md).
>
> Quan hệ giữa 2 module: `auth` → gọi **service** của `user` (`UserAccountService`, `UserAdminService`, `RolePermissionService`).
> `user` → `auth` chỉ đi qua **Spring event** (`UserInvitedEvent`, `UserAccessRevokedEvent`) để không phụ thuộc vòng tròn.

---

## 1. Cấu trúc thư mục

```
auth/
├── controller/
│   ├── AuthController              /api/auth/login, refresh, logout, logout-all, me
│   ├── SessionController           /api/auth/sessions (thiết bị đang đăng nhập của chính mình)
│   ├── UserSessionAdminController  /api/users/{id}/sessions, /api/users/{id}/logout-all (admin)
│   ├── ActivationController        /api/auth/activation, /activation/resend, /api/users/{id}/resend-activation
│   └── PasswordController          /api/auth/password/forgot, reset, change
├── service/
│   ├── AuthService                 login / refresh / logout — nơi DUY NHẤT ném BusinessException
│   ├── SessionService              tạo / xoay vòng / thu hồi phiên (trả kết quả, không ném lỗi)
│   ├── SessionCleanupJob           03:00 hằng ngày xóa phiên hết hạn / bị thu hồi > 30 ngày
│   ├── ActivationService           gửi OTP khi tạo tài khoản, gửi lại, kích hoạt
│   ├── PasswordService             quên mật khẩu (OTP), đặt lại, đổi mật khẩu
│   ├── OtpService                  OTP trên Redis theo mục đích (OtpPurpose): HMAC, TTL, số lần sai, cooldown
│   ├── AuthMailer                  email kích hoạt / đặt lại mật khẩu / thông báo đổi mật khẩu (@Async)
│   └── UserAccessRevokedListener   tài khoản bị khóa → thu hồi phiên + xóa OTP
├── security/
│   ├── JwtConfig, JwtProperties, JwtService           phát & kiểm tra access token (HS256)
│   ├── JwtToUserAuthenticationConverter               JWT → AuthenticatedUser + authorities
│   ├── PublicAuthEndpointsBearerTokenResolver         bỏ qua header Authorization ở endpoint công khai
│   ├── RestAuthenticationEntryPoint                   401 TOKEN_EXPIRED / INVALID_TOKEN / UNAUTHORIZED
│   ├── RefreshTokenCodec, RefreshTokenCookieService   sinh / băm refresh token, tạo / xóa cookie
│   ├── OriginValidator                                chống CSRF cho /refresh, /logout
│   └── AuthProperties, OtpProperties                  cấu hình app.auth.*, app.otp.*
├── oauth2/                     đăng nhập Google (OIDC)
│   ├── RedisAuthorizationRequestRepository            state / PKCE / nonce trên Redis + cookie chống login CSRF
│   ├── GoogleOidcUserService, LinkedOidcUser          sau khi Spring kiểm tra ID token → khớp tài khoản
│   ├── GoogleAccountService                           khớp theo google_sub / email, liên kết, tự kích hoạt PENDING
│   └── OAuth2LoginSuccessHandler, OAuth2LoginFailureHandler   tạo phiên + cookie / redirect ?error=CODE
├── entity/UserSession          bảng user_sessions
├── enums/                      SessionRevokeReason, OtpPurpose (ACTIVATION, PASSWORD_RESET)
├── event/PasswordChangedEvent  → gửi email thông báo sau khi commit
├── repository/UserSessionRepository
└── dto/                        LoginRequest, ActivateAccountRequest, AuthResponse, MeResponse, SessionResponse...
```

---

## 2. Mô hình token

| | Access token | Refresh token |
|---|---|---|
| Dạng | JWT ký HS256 | Chuỗi ngẫu nhiên 256 bit (base64url), **không phải JWT** |
| Thời hạn | 15 phút | 7 ngày, **gia hạn trượt** mỗi lần refresh |
| Frontend giữ ở đâu | **Bộ nhớ JS** (không localStorage, không cookie) | Cookie `refresh_token`: `HttpOnly; Secure; SameSite=Strict; Path=/api/auth` |
| Gửi lên bằng | Header `Authorization: Bearer <token>` | Trình duyệt tự gửi cookie (chỉ tới `/api/auth/*`) |
| Server lưu gì | Không lưu (stateless) | SHA-256 của token trong bảng `user_sessions` |
| Nội dung | `sub`=userId, `email`, `roles`, `iss`, `aud`, `jti`, `iat`, `exp` | — |

- **Permission KHÔNG nằm trong JWT**: mỗi request, server tra `role → permissions` từ cache (`RolePermissionService`). Sửa quyền của role có hiệu lực **ngay**.
- **Không có token_version**: khóa tài khoản / đổi role → refresh token bị thu hồi **ngay**, access token còn dùng được **tối đa 15 phút** (đã chấp nhận).

---

## 3. Các luồng chính

### 3.1. Một request có access token đi qua backend như thế nào

```mermaid
sequenceDiagram
    autonumber
    participant FE as Frontend
    participant F as BearerTokenAuthenticationFilter<br/>(Spring Security)
    participant R as PublicAuthEndpointsBearerTokenResolver
    participant D as JwtDecoder (JwtConfig)
    participant C as JwtToUserAuthenticationConverter
    participant API as Controller

    FE->>F: GET /api/users<br/>Authorization: Bearer eyJ...
    F->>R: tách token từ header
    alt login / refresh / logout / activation
        R-->>F: null (bỏ qua header)
        F->>API: đi tiếp như request không có token
    else endpoint khác
        R-->>F: "eyJ..."
        F->>D: kiểm tra chữ ký HS256, exp, iss, aud
        alt token hết hạn / sai
            D-->>FE: 401 TOKEN_EXPIRED / INVALID_TOKEN (RestAuthenticationEntryPoint)
        else hợp lệ
            D->>C: Jwt
            C->>C: roles → permissions (cache RolePermissionService)
            C->>API: AuthenticatedUser + authorities (ROLE_x, user:read, ...)
            API->>API: @PreAuthorize("hasAuthority('user:read')")
            API-->>FE: 200 / 403 FORBIDDEN
        end
    end
```

> `permitAll()` **không** ngăn filter kiểm tra header `Authorization`. Endpoint công khai không dùng access token
> phải được khai báo trong `PublicAuthEndpointsBearerTokenResolver.PUBLIC_AUTH_ENDPOINTS`, nếu không token cũ
> (frontend tự gắn) sẽ làm login / refresh bị 401.

### 3.2. Đăng nhập

```mermaid
sequenceDiagram
    autonumber
    participant FE as Frontend
    participant AC as AuthController
    participant AS as AuthService
    participant U as UserAccountService (module user)
    participant S as SessionService
    participant DB as Postgres

    FE->>AC: POST /api/auth/login {email, password}
    AC->>AS: login()
    AS->>U: findByEmail (email chuẩn hóa chữ thường)
    U-->>AS: UserAccount | rỗng
    AS->>AS: passwordEncoder.matches(...)<br/>(không có user → so với HASH GIẢ để thời gian phản hồi như nhau)
    alt sai email / sai mật khẩu / chưa có mật khẩu
        AS-->>FE: 401 INVALID_CREDENTIALS (cùng 1 message)
    else mật khẩu đúng nhưng không ACTIVE
        AS-->>FE: 403 ACCOUNT_NOT_ACTIVATED / ACCOUNT_LOCKED / ACCOUNT_DISABLED
    else OK
        AS->>U: recordLogin (last_login_at)
        AS->>S: create(userId, ip, userAgent)
        S->>DB: quá 10 phiên → thu hồi phiên cũ nhất (SESSION_LIMIT)<br/>INSERT user_sessions (hash token, family mới)
        AS-->>AC: accessToken + refresh token gốc
        AC-->>FE: 200 {accessToken, expiresIn, user}<br/>Set-Cookie: refresh_token=...
    end
```

**Không giữ kết nối DB trong lúc chạy BCrypt.**
- `login` (cùng với `changePassword` và `resetPassword`) **không** có `@Transactional` ở cấp method. Phần kiểm tra mật khẩu (BCrypt khoảng 100ms) và ghi audit khi sai chạy ngoài transaction. Chỉ nhánh thành công mới mở transaction, qua `TransactionTemplate`.
- **Lý do:** nếu giữ kết nối trong lúc băm, lại thêm audit thất bại xin kết nối thứ hai (`REQUIRES_NEW`), thì vài lần đăng nhập sai đồng thời đủ làm cạn pool kết nối. Khi đó mọi API khác phải chờ, thành một kiểu DoS. `LoginConnectionPoolIntegrationTest` kiểm tra trường hợp này với pool chỉ có 2 kết nối.

### 3.2b. Giới hạn đăng nhập (thay cho khóa tài khoản)

| Lớp | Key Redis | Mặc định | Đếm gì |
|---|---|---|---|
| Email sai | `ratelimit:login:fail:email:{sha256(email)}` | 5 lần / 15 phút | Lần sai, **kể cả email không tồn tại** (429 không làm lộ email nào có thật) |
| IP sai | `ratelimit:login:fail:ip:{ipBucket}` | 50 lần / 15 phút | Lần sai. Đặt rộng vì cả văn phòng thường dùng chung một IP (NAT) |
| IP tổng | `ratelimit:login:req:ip:{ipBucket}` | 300 request / phút | Mọi request `/login`, chỉ để chống flood (đặt rộng vì văn phòng dùng chung IP; chống dò mật khẩu đã có 2 lớp trên) |
| Bắt đầu đăng nhập Google | `ratelimit:oauth2-authorize:ip:{ipBucket}` | 60 / phút | Mọi `GET /oauth2/authorization/**`, chống làm đầy Redis |

**Cách hoạt động**
- **Kiểm tra trước BCrypt.** Đã bị chặn thì trả `429 TOO_MANY_REQUESTS` ngay, kèm header `Retry-After: <giây>`, **kể cả khi mật khẩu đúng**. Nhờ vậy kẻ tấn công không biết được lần thử nào đúng, và server không tốn CPU cho request bị chặn.
- **Đăng nhập đúng** thì xóa bộ đếm của email đó. Bộ đếm của IP vẫn giữ nguyên.
- **Mật khẩu đúng nhưng tài khoản LOCKED, DISABLED hoặc PENDING** không bị tính là một lần sai.
- **`ipBucket`:**
  - IPv4 giữ nguyên.
  - IPv6 gom theo dải `/64`, vì một máy có cả dải `/64` nên đổi địa chỉ trong dải là lách được giới hạn.
  - Địa chỉ dạng `::ffff:a.b.c.d` được đưa về IPv4.
- **Redis lỗi:** vẫn cho đăng nhập (fail-open) và ghi log cảnh báo.
- **Email bị chặn:** người dùng vẫn đăng nhập được bằng Google hoặc dùng quên mật khẩu. Kẻ xấu cố tình nhập sai để chặn email của người khác thì chỉ chặn được 15 phút.
- **Vượt giới hạn đăng nhập Google:** trình duyệt bị chuyển về `{frontend-url}/login?error=TOO_MANY_REQUESTS`.
- **IP lấy qua `ClientIpResolver`.**
  - Deploy sau reverse proxy thì phải bật `server.forward-headers-strategy: native`, nếu không mọi người dùng chung IP của proxy.
  - **Chỉ bật khi thật sự có proxy**: không có proxy mà bật thì client tự giả được header `X-Forwarded-For`.

### 3.3. Refresh (xoay vòng refresh token)

```mermaid
sequenceDiagram
    autonumber
    participant FE as Frontend
    participant AC as AuthController
    participant O as OriginValidator
    participant AS as AuthService
    participant S as SessionService
    participant DB as Postgres

    FE->>AC: POST /api/auth/refresh<br/>Cookie: refresh_token=OLD, Origin: http://localhost:3000
    AC->>O: Origin / Referer có trong app.cors.allowed-origins?
    O-->>FE: không → 403 INVALID_ORIGIN
    AC->>AS: refresh(OLD)
    AS->>S: rotate(OLD)
    S->>DB: SELECT ... FOR UPDATE theo hash(OLD)
    alt không tìm thấy / hết hạn / bị thu hồi (logout...)
        S-->>AS: NOT_FOUND / EXPIRED / REVOKED
        AS-->>FE: 401 INVALID_REFRESH_TOKEN (+ xóa cookie)
    else OLD vừa bị xoay vòng ≤ 10 giây (nhiều tab)
        S-->>AS: ROTATED_WITHIN_GRACE
        AS-->>FE: 401 REFRESH_TOKEN_ROTATED (giữ cookie → FE thử lại 1 lần)
    else OLD đã xoay vòng > 10 giây → nghi bị đánh cắp
        S->>DB: thu hồi CẢ HỌ PHIÊN (REUSE_DETECTED)
        AS-->>FE: 401 INVALID_REFRESH_TOKEN
    else hợp lệ
        S->>DB: OLD.revoked = ROTATED<br/>INSERT phiên mới cùng family_id, hạn = now + 7 ngày
        AS->>AS: đọc lại user từ DB (role, status mới nhất)
        alt user không còn ACTIVE
            AS->>DB: thu hồi cả họ phiên (ACCOUNT_INACTIVE)
            AS-->>FE: 403 ACCOUNT_LOCKED / ACCOUNT_DISABLED
        else
            AS-->>FE: 200 {accessToken mới, user}<br/>Set-Cookie: refresh_token=NEW
        end
    end
```

Vòng đời một phiên (một dòng `user_sessions`):

```mermaid
stateDiagram-v2
    [*] --> Active: login (family mới) / rotate (cùng family)
    Active --> Revoked: ROTATED (refresh)
    Active --> Revoked: LOGOUT / LOGOUT_ALL / FORCED_BY_ADMIN
    Active --> Revoked: SESSION_LIMIT (đăng nhập phiên thứ 11)
    Active --> Revoked: ACCOUNT_INACTIVE (khóa / vô hiệu hóa tài khoản)
    Active --> Expired: quá 7 ngày không refresh
    Revoked --> Revoked: REUSE_DETECTED (thu hồi cả family)
    Revoked --> [*]: SessionCleanupJob (sau 30 ngày)
    Expired --> [*]: SessionCleanupJob (sau 30 ngày)
```

### 3.4. Đăng xuất

- `POST /api/auth/logout` (cookie + Origin): thu hồi phiên hiện tại (`LOGOUT`), **luôn 200 và xóa cookie** (kể cả không có cookie).
- `POST /api/auth/logout-all` (Bearer): thu hồi mọi phiên của mình (`LOGOUT_ALL`). Access token trên thiết bị khác còn dùng được tối đa 15 phút.

### 3.5. Tạo tài khoản & kích hoạt bằng OTP

```mermaid
sequenceDiagram
    autonumber
    participant HR
    participant UC as UserAdminController (module user)
    participant UA as UserAdminService (module user)
    participant AS as ActivationService
    participant OTP as OtpService
    participant R as Redis
    participant M as AuthMailer (@Async)
    actor NV as Nhân viên

    HR->>UC: POST /api/users {email, displayName}
    UC->>UA: createUser → users(status=PENDING, không mật khẩu, role EMPLOYEE)
    UA-->>HR: 201 PENDING
    Note over UA,AS: publish UserInvitedEvent → chỉ xử lý SAU KHI COMMIT
    AS->>OTP: issue(userId, bypass=true)
    OTP->>R: SET otp:activation:cooldown:{id} (60s)<br/>HSET otp:activation:{id} codeHash=HMAC, attempts=0 (TTL 5 phút)
    OTP-->>AS: mã 6 số (không lưu mã gốc)
    AS->>M: send(email, tên, mã)
    M-->>NV: Email "Activate your HR Workforce account"
    NV->>AS: POST /api/auth/activation {email, otp, password tự đặt}
    AS->>AS: giới hạn IP · PasswordPolicy (mật khẩu yếu → WEAK_PASSWORD, chưa tốn lượt OTP)
    AS->>OTP: verify(userId, otp)
    OTP->>R: HINCRBY attempts · so HMAC (constant-time)<br/>đúng hoặc sai lần 5 → xóa key
    alt sai / hết hạn / email lạ / không còn PENDING
        AS-->>NV: 400 INVALID_OTP (cùng 1 message)
    else đúng
        AS->>UA: UPDATE users SET ACTIVE, password_hash WHERE status = PENDING
        AS-->>NV: 200 "Account activated, please sign in" → FE chuyển về trang login
    end
```

Gửi lại mã:

| Ai | Endpoint | Cooldown 60s | Giới hạn 5 lần / giờ | Giới hạn IP 20 / giờ | Phản hồi |
|---|---|---|---|---|---|
| HR / Admin | `POST /api/users/{id}/resend-activation` | ✔ → 429 `ACTIVATION_RESEND_TOO_SOON` | ✘ (không tính) | ✘ | 200 / 409 nếu không còn PENDING |
| Nhân viên | `POST /api/auth/activation/resend` | ✔ (im lặng) | ✔ (im lặng) | ✔ → 429 | **Luôn 200** cùng một message |

### 3.6. Quên mật khẩu & đổi mật khẩu

```mermaid
sequenceDiagram
    autonumber
    actor U as Người dùng
    participant P as PasswordService
    participant OTP as OtpService (PASSWORD_RESET)
    participant DB as Postgres
    participant M as AuthMailer (@Async)

    U->>P: POST /api/auth/password/forgot {email}
    P->>P: giới hạn IP (20 / giờ)
    alt tài khoản tồn tại và ACTIVE (kể cả chưa có mật khẩu - chỉ dùng Google)
        P->>OTP: issue (cooldown 60s, tối đa 5 lần / giờ)
        P->>M: email "Reset your HR Workforce password" (mã 6 số, 5 phút)
    end
    P-->>U: 200 luôn cùng một message (không lộ email nào tồn tại)

    U->>P: POST /api/auth/password/reset {email, otp, newPassword}
    P->>P: PasswordPolicy (yếu → WEAK_PASSWORD, chưa tốn lượt mã)
    P->>OTP: verify(..., consume = false) → sai → 400 INVALID_OTP
    P->>P: trùng mật khẩu hiện tại → 400 PASSWORD_REUSED (mã VẪN còn dùng được)
    P->>DB: cập nhật mật khẩu + thu hồi MỌI phiên (PASSWORD_CHANGED)
    P->>OTP: invalidate (xóa mã)
    P-->>U: 200 "Password has been reset, please sign in"
    P-)M: sau khi commit: email "Your password was changed" (thời điểm, IP)
```

- Mã đặt lại mật khẩu và mã kích hoạt **tách biệt**: HMAC tính trên `userId:purpose:code`, mã của mục đích này không dùng cho mục đích kia.
- Kiểm tra trùng mật khẩu cũ **sau khi mã đúng**: nếu kiểm tra trước, người không có mã vẫn dò được "X có phải mật khẩu hiện tại không".

**Đổi mật khẩu** (`POST /api/auth/password/change`, đang đăng nhập):

| Bước | Lỗi |
|---|---|
| Giới hạn 5 lần / 15 phút cho mỗi user (chặn dò mật khẩu bằng access token bị đánh cắp) | `429 TOO_MANY_REQUESTS` |
| Tài khoản chưa có mật khẩu (chỉ dùng Google) | `400 NO_PASSWORD_SET` → dùng quên mật khẩu |
| Mật khẩu hiện tại sai | `400 CURRENT_PASSWORD_INCORRECT` |
| Mật khẩu mới yếu / trùng mật khẩu hiện tại | `400 WEAK_PASSWORD` / `PASSWORD_REUSED` |
| Thành công | **Giữ phiên hiện tại** (nhận ra qua cookie `refresh_token`), thu hồi các phiên khác; gửi email thông báo |

### 3.7. Đăng nhập bằng Google (OAuth2 / OIDC)

Backend tự lo toàn bộ phần chuyển hướng qua lại với Google (Spring `oauth2Login`, Authorization Code + **PKCE** + **nonce**). Frontend chỉ cần:
1. Có một nút dẫn tới `GET /oauth2/authorization/google`.
2. Có trang `/auth/callback`, trang này gọi `POST /api/auth/refresh`.

```mermaid
sequenceDiagram
    autonumber
    actor U as Trình duyệt
    participant FE as Frontend
    participant BE as Backend
    participant R as Redis
    participant G as Google

    U->>BE: GET /oauth2/authorization/google
    BE->>R: SET oauth2:authreq:{state} (code_verifier, nonce) TTL 5 phút
    BE-->>U: 302 accounts.google.com?state&code_challenge&nonce + Set-Cookie oauth2_state
    U->>G: đăng nhập, đồng ý
    G-->>U: 302 /login/oauth2/code/google?code&state
    U->>BE: GET callback (kèm cookie oauth2_state)
    BE->>BE: state == cookie? (chống login CSRF)
    BE->>R: GETDEL oauth2:authreq:{state} (dùng 1 lần)
    BE->>G: đổi code + code_verifier lấy ID token
    BE->>BE: kiểm tra chữ ký JWKS, iss, aud, exp, nonce
    BE->>BE: GoogleAccountService.resolve(sub, email, email_verified)
    alt khớp tài khoản
        BE-->>U: 302 {frontend}/auth/callback + Set-Cookie refresh_token
        U->>FE: /auth/callback
        FE->>BE: POST /api/auth/refresh (cookie tự gửi) → access token
    else lỗi
        BE-->>U: 302 {frontend}/login?error=CODE
    end
```

Cách khớp tài khoản (**không tự tạo tài khoản mới**):

| Bước | Kết quả |
|---|---|
| Google báo `email_verified = false` | `GOOGLE_EMAIL_NOT_VERIFIED` |
| Tìm theo `google_sub` trước (không đổi được); không có thì tìm theo email (chuẩn hóa chữ thường) | Không thấy → `ACCOUNT_NOT_FOUND` |
| Tài khoản đã liên kết với một `google_sub` khác | `GOOGLE_ACCOUNT_CONFLICT` |
| `PENDING` | Tự kích hoạt → `ACTIVE`, liên kết `google_sub`, hủy OTP kích hoạt (vẫn chưa có mật khẩu; muốn có thì dùng quên mật khẩu) |
| `ACTIVE` chưa liên kết | Liên kết `google_sub` (lần sau khớp theo `sub`, kể cả khi email Google đổi) |
| `LOCKED` / `DISABLED` | `ACCOUNT_LOCKED` / `ACCOUNT_DISABLED` |

- **Chỉ chuyển hướng về `app.frontend-url`** (chống open redirect). Token không bao giờ nằm trên URL. Message lỗi gốc chỉ được ghi log.
- Cookie `oauth2_state` có các thuộc tính `HttpOnly; SameSite=Lax; Path=/login/oauth2/code` và sống 5 phút.
  - Phải dùng `Lax`, vì trình duyệt cần gửi cookie này khi Google chuyển hướng về.
  - Không có cookie hoặc cookie khác `state` → callback bị từ chối. Như vậy kẻ tấn công không thể gửi link callback của họ để nạn nhân bị đăng nhập vào tài khoản của kẻ tấn công.
- Không dùng HttpSession: API vẫn stateless, và khi chưa đăng nhập thì API trả **401 JSON** chứ không chuyển hướng sang Google.

### 3.8. Security headers & kiểm tra cấu hình

| Header | Giá trị | Áp cho |
|---|---|---|
| `Content-Security-Policy` | `default-src 'none'; frame-ancestors 'none'` | Chỉ `/api/**` (API trả JSON). Swagger UI cần script nên không áp |
| `Referrer-Policy` | `no-referrer` | Mọi response |
| `Permissions-Policy` | `camera=(), microphone=(), geolocation=()` | Mọi response. **Chấm công bằng khuôn mặt sau này cần camera, nhớ mở lại** |
| `X-Content-Type-Options`, `X-Frame-Options: DENY`, `Cache-Control: no-store` | mặc định của Spring | Mọi response |
| `Strict-Transport-Security` | mặc định của Spring | Chỉ khi request là https |

- **App không khởi động** nếu `app.otp.secret` trùng `app.jwt.secret` (kiểm tra trong `JwtConfig`).
- **Lỗi do client gửi sai trả `400`, không trả `500`:** thiếu tham số / header / cookie bắt buộc trả `VALIDATION_ERROR` kèm tên field; sai Content-Type trả `MALFORMED_REQUEST`.
- **Hàng đợi mail đầy:** mail bị bỏ và có `log.error`, request vẫn thành công.
- **Log không ghi email dạng rõ:** địa chỉ được che thành `n***@gmail.com` (`EmailUtils.mask`). Email đầy đủ chỉ có trong audit log.

---

## 4. Danh sách API

| Method | Đường dẫn | Xác thực | Ghi chú |
|---|---|---|---|
| POST | `/api/auth/login` | Công khai | Body `{email, password}` → token + cookie |
| POST | `/api/auth/refresh` | Cookie + **Origin** | Xoay vòng refresh token |
| POST | `/api/auth/logout` | Cookie + **Origin** | Luôn 200, xóa cookie |
| POST | `/api/auth/logout-all` | Bearer | Thu hồi mọi phiên của mình |
| GET | `/api/auth/me` | Bearer | Thông tin + roles + permissions |
| GET | `/api/auth/activity` | Bearer | Hoạt động bảo mật của chính mình (module audit) |
| GET | `/api/auth/sessions` | Bearer (+ cookie để biết phiên `current`) | Thiết bị đang đăng nhập |
| DELETE | `/api/auth/sessions/{id}` | Bearer | Đăng xuất một thiết bị của mình |
| POST | `/api/auth/activation` | Công khai | `{email, otp, password}` |
| POST | `/api/auth/activation/resend` | Công khai | `{email}`, luôn 200 |
| POST | `/api/auth/password/forgot` | Công khai | `{email}`, luôn 200 |
| POST | `/api/auth/password/reset` | Công khai | `{email, otp, newPassword}` — thu hồi mọi phiên |
| POST | `/api/auth/password/change` | Bearer (+ cookie để giữ phiên hiện tại) | `{currentPassword, newPassword}` |
| GET | `/oauth2/authorization/google` | Công khai (trình duyệt mở) | Bắt đầu đăng nhập Google |
| GET | `/login/oauth2/code/google` | Công khai (Google redirect về) | Callback, Spring xử lý |
| POST | `/api/users/{id}/resend-activation` | `user:create` | HR gửi lại mã |
| GET | `/api/users/{id}/sessions` | `session:read-all` | Admin xem phiên của user |
| POST | `/api/users/{id}/logout-all` | `user:lock` | Admin buộc user đăng xuất |

## 5. Mã lỗi của module

| Mã | HTTP | Khi nào | Frontend nên làm gì |
|---|---|---|---|
| `UNAUTHORIZED` | 401 | Không gửi access token | Về trang login |
| `TOKEN_EXPIRED` | 401 | Access token hết hạn | Gọi `/refresh` rồi gửi lại request |
| `INVALID_TOKEN` | 401 | Token sai chữ ký / định dạng / iss / aud | Đăng xuất |
| `INVALID_CREDENTIALS` | 401 | Sai email hoặc mật khẩu | Báo lỗi đăng nhập |
| `ACCOUNT_NOT_ACTIVATED` / `ACCOUNT_LOCKED` / `ACCOUNT_DISABLED` | 403 | Mật khẩu đúng nhưng tài khoản không ACTIVE | Hiển thị hướng dẫn tương ứng |
| `INVALID_REFRESH_TOKEN` | 401 | Refresh token sai / hết hạn / bị thu hồi | Đăng xuất về trang login |
| `REFRESH_TOKEN_ROTATED` | 401 | Tab khác vừa refresh | Gọi `/refresh` lại **đúng 1 lần** |
| `INVALID_ORIGIN` | 403 | Thiếu / sai Origin ở `/refresh`, `/logout` | (lỗi cấu hình) |
| `INVALID_OTP` | 400 | Mã (kích hoạt / đặt lại mật khẩu) sai, hết hạn, đã sai 5 lần, email không hợp lệ | Báo "mã không đúng hoặc đã hết hạn" |
| `PASSWORD_REUSED` | 400 | Mật khẩu mới trùng mật khẩu hiện tại | Yêu cầu chọn mật khẩu khác |
| `CURRENT_PASSWORD_INCORRECT` | 400 | Đổi mật khẩu: mật khẩu hiện tại sai | Báo lỗi |
| `NO_PASSWORD_SET` | 400 | Đổi mật khẩu khi tài khoản chưa có mật khẩu | Hướng dẫn dùng "quên mật khẩu" |
| `WEAK_PASSWORD` | 400 | Mật khẩu không đạt 8–72 ký tự, có chữ và số | Báo yêu cầu mật khẩu |
| `ACTIVATION_RESEND_TOO_SOON` | 429 | HR gửi lại khi chưa hết 60 giây | Chờ rồi thử lại |
| `TOO_MANY_REQUESTS` | 429 | Đăng nhập sai quá nhiều (có header `Retry-After`), vượt giới hạn theo IP, hoặc đổi mật khẩu quá 5 lần / 15 phút | Hiển thị "thử lại sau N phút" theo `Retry-After` |

Mã lỗi đăng nhập Google: nằm trên URL dạng `{frontend-url}/login?error=CODE`, không phải JSON.

| Mã | Khi nào | Frontend hiển thị |
|---|---|---|
| `ACCOUNT_NOT_FOUND` | Email Google chưa có tài khoản trong hệ thống | "Liên hệ HR để được cấp tài khoản" |
| `GOOGLE_EMAIL_NOT_VERIFIED` | Google chưa xác minh email | Báo lỗi |
| `GOOGLE_ACCOUNT_CONFLICT` | Tài khoản đã liên kết với một Google khác | Đăng nhập bằng đúng Google đã liên kết / mật khẩu |
| `ACCOUNT_LOCKED` / `ACCOUNT_DISABLED` | Tài khoản bị khóa / vô hiệu hóa | Hướng dẫn tương ứng |
| `GOOGLE_LOGIN_CANCELLED` | Người dùng bấm Hủy ở màn hình Google | Quay lại trang login, không cần báo lỗi |
| `TOO_MANY_REQUESTS` | Bắt đầu đăng nhập Google quá 60 lần / phút từ một IP | "Thử lại sau ít phút" |
| `GOOGLE_LOGIN_FAILED` | Lỗi khác (state sai / hết 5 phút, ID token không hợp lệ...) | "Đăng nhập Google thất bại, thử lại" |

## 6. Cấu hình & dữ liệu

```yaml
app:
  jwt:        { secret, issuer, audience, access-token-ttl: 15m }
  auth:       { refresh-token-ttl: 7d, refresh-reuse-grace: 10s, max-sessions-per-user: 10,
                session-retention: 30d, cookie: { secure: true } }
  otp:        { secret, ttl: 5m, max-attempts: 5, resend-cooldown: 60s,
                max-sends-per-hour: 5, ip-limit-per-hour: 20 }   # dùng chung kích hoạt + quên mật khẩu
  cors:       { allowed-origins: http://localhost:3000 }
  frontend-url: http://localhost:3000
  mail:       { from: "HR Workforce <...>" }

spring.security.oauth2.client.registration.google:
  client-id: ...apps.googleusercontent.com
  client-secret: ...
  scope: openid, profile, email   # BẮT BUỘC có block này, thiếu thì app không khởi động
```

Key trên Redis:

| Key | Kiểu | TTL | Nội dung |
|---|---|---|---|
| `otp:{purpose}:{userId}` | Hash | 5 phút | `codeHash` (HMAC-SHA256), `attempts` — purpose = `activation` / `password-reset` |
| `otp:{purpose}:cooldown:{userId}` | String | 60 giây | Chặn gửi lại quá sớm |
| `otp:{purpose}:sent:{userId}` | Counter | 1 giờ | Số lần người dùng tự yêu cầu mã |
| `ratelimit:{purpose}:ip:{ip}` | Counter | 1 giờ | Request OTP công khai theo IP |
| `ratelimit:password-change:user:{userId}` | Counter | 15 phút | Số lần đổi mật khẩu |
| `oauth2:authreq:{state}` | String | 5 phút | OAuth2AuthorizationRequest (code_verifier, nonce), đọc-và-xóa khi callback |
| `ratelimit:login:fail:email:{sha256}` / `ratelimit:login:fail:ip:{ip}` | Counter | 15 phút | Số lần đăng nhập sai |
| `ratelimit:login:req:ip:{ip}` | Counter | 1 phút | Tổng request `/login` |
| `ratelimit:oauth2-authorize:ip:{ip}` | Counter | 1 phút | Số lần bắt đầu đăng nhập Google |

---

## 7. Test bằng tay (curl / Postman)

> Chuẩn bị: Docker + `docker start hr-redis`, chạy app, tạo tài khoản mẫu bằng
> `scripts/sql/create-admin.sql` và `scripts/sql/seed-sample-users.sql` (mật khẩu `Admin12345`).
> Ví dụ dùng Git Bash; trong Postman nhớ chọn **No Auth** cho các endpoint công khai.

### 7.1. Đăng nhập → gọi API → refresh → đăng xuất

```bash
# 1. Đăng nhập, lưu cookie refresh_token vào file
curl -i -c cookies.txt -H "Content-Type: application/json" \
  -d '{"email":"admin@test.com","password":"Admin12345"}' \
  http://localhost:8080/api/auth/login
```
```json
{
  "success": true, "code": "OK", "message": "Success",
  "data": {
    "accessToken": "eyJhbGciOiJIUzI1NiIs...", "tokenType": "Bearer", "expiresIn": 900,
    "user": { "id": "...", "email": "admin@test.com", "displayName": "Test Admin", "status": "ACTIVE",
              "roles": ["ADMIN"], "permissions": ["role:assign", "role:manage", "role:read", "...", "user:update"] }
  }
}
```
```bash
TOKEN="<accessToken ở trên>"

# 2. Gọi API cần đăng nhập
curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/auth/me

# 3. Refresh (bắt buộc có Origin; Postman/curl phải tự thêm)
curl -i -b cookies.txt -c cookies.txt -H "Origin: http://localhost:3000" \
  -X POST http://localhost:8080/api/auth/refresh

# 4. Xem các thiết bị đang đăng nhập (cookie giúp đánh dấu phiên "current": true)
curl -b cookies.txt -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/auth/sessions

# 5. Đăng xuất
curl -i -b cookies.txt -c cookies.txt -H "Origin: http://localhost:3000" \
  -X POST http://localhost:8080/api/auth/logout
```

> Nếu refresh báo `INVALID_REFRESH_TOKEN` ngay sau khi login: curl / Postman có thể không gửi lại cookie
> `Secure` qua `http://`. Khi test local đặt `app.auth.cookie.secure: false`.

### 7.2. Kịch bản lỗi nên thử

| Request | Kỳ vọng |
|---|---|
| Login sai mật khẩu, email không tồn tại | Cả hai `401 INVALID_CREDENTIALS`, cùng message |
| Login `user010@test.com` (LOCKED) đúng mật khẩu | `403 ACCOUNT_LOCKED` |
| `GET /api/auth/me` với `Bearer abc` | `401 INVALID_TOKEN` |
| `GET /api/auth/me` sau 15 phút | `401 TOKEN_EXPIRED` |
| `POST /api/auth/refresh` không có header `Origin` | `403 INVALID_ORIGIN` |
| Refresh 2 lần với **cùng** cookie cũ trong 10 giây | Lần 2: `401 REFRESH_TOKEN_ROTATED` |
| Login kèm header `Authorization: Bearer <token hết hạn>` | Vẫn `200` (endpoint công khai bỏ qua header) |
| Đăng nhập 11 lần cùng tài khoản | Phiên đầu tiên bị thu hồi (`SESSION_LIMIT`) |
| Login sai 5 lần với `employee@test.com`, lần 6 dùng **đúng** mật khẩu | `429 TOO_MANY_REQUESTS`, header `Retry-After: ~900` |
| Login sai 5 lần với email không tồn tại | Lần 6 cũng `429` (không lộ email) |
| Sai 4 lần → đúng 1 lần → sai 4 lần nữa | Không bị chặn (đăng nhập đúng xóa bộ đếm) |
| Gửi `/login` quá 300 lần / phút từ một máy (dùng Postman Runner) | `429` (kể cả với email khác nhau) |
| F5 liên tục `http://localhost:8080/oauth2/authorization/google` hơn 60 lần / phút (hoặc tạm đặt `oauth2-authorize-per-minute: 5`) | Bị chuyển về `localhost:3000/login?error=TOO_MANY_REQUESTS` |

Gỡ chặn khi đang test:
```bash
docker exec -it hr-redis redis-cli -a <redis-password>
KEYS ratelimit:login:*            # key email là chuỗi hash, không có email dạng rõ
TTL ratelimit:login:fail:email:<hash>
DEL ratelimit:login:fail:email:<hash>
```

### 7.3. Tạo tài khoản & kích hoạt

> Mẹo: Gmail bỏ qua phần sau dấu `+`, nên `banla+test1@gmail.com`, `banla+test2@gmail.com`… đều về hộp thư
> `banla@gmail.com` nhưng là các tài khoản khác nhau trong hệ thống.

```bash
HR_TOKEN="<accessToken của hr@test.com>"

# 1. HR tạo tài khoản → 201, status PENDING, email OTP được gửi
curl -H "Authorization: Bearer $HR_TOKEN" -H "Content-Type: application/json" \
  -d '{"email":"banla+test1@gmail.com","displayName":"Nhan Vien Moi"}' \
  http://localhost:8080/api/users

# 2. Nhân viên nhập mã trong email (sống 5 phút) và tự đặt mật khẩu
curl -H "Content-Type: application/json" \
  -d '{"email":"banla+test1@gmail.com","otp":"482017","password":"MatKhau123"}' \
  http://localhost:8080/api/auth/activation
# → {"success":true,"code":"OK","message":"Account activated, please sign in"}

# 3. Đăng nhập bằng mật khẩu vừa đặt
curl -H "Content-Type: application/json" \
  -d '{"email":"banla+test1@gmail.com","password":"MatKhau123"}' \
  http://localhost:8080/api/auth/login

# Gửi lại mã — nhân viên tự yêu cầu (luôn 200)
curl -H "Content-Type: application/json" -d '{"email":"banla+test1@gmail.com"}' \
  http://localhost:8080/api/auth/activation/resend

# Gửi lại mã — HR (429 nếu chưa đủ 60 giây kể từ lần gửi trước)
curl -X POST -H "Authorization: Bearer $HR_TOKEN" \
  http://localhost:8080/api/users/<userId>/resend-activation
```

| Kịch bản | Kỳ vọng |
|---|---|
| Mã sai | `400 INVALID_OTP`; nhập lại mã đúng vẫn được |
| Sai 5 lần rồi nhập đúng | Vẫn `400 INVALID_OTP` (mã đã bị hủy) |
| `"password":"abc"` | `400 WEAK_PASSWORD`, mã vẫn còn dùng được |
| Email không tồn tại / tài khoản đã ACTIVE | `400 INVALID_OTP`, cùng message với mã sai |
| Quá 5 phút | `400 INVALID_OTP` |
| Vô hiệu hóa tài khoản PENDING rồi dùng mã cũ | `400 INVALID_OTP` |
| > 20 request kích hoạt / gửi lại công khai trong 1 giờ từ một máy | `429 TOO_MANY_REQUESTS` |

### 7.4. Quên mật khẩu & đổi mật khẩu

```bash
# Quên mật khẩu (luôn 200) → mail "Reset your HR Workforce password" có mã 6 số
curl -H "Content-Type: application/json" -d '{"email":"employee@test.com"}' \
  http://localhost:8080/api/auth/password/forgot

# Đặt lại bằng mã → thu hồi mọi phiên, mail thông báo "Your password was changed"
curl -H "Content-Type: application/json" \
  -d '{"email":"employee@test.com","otp":"593104","newPassword":"NewPass2026"}' \
  http://localhost:8080/api/auth/password/reset

# Đổi mật khẩu khi đang đăng nhập (gửi kèm cookie để giữ phiên hiện tại)
curl -b cookies.txt -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"currentPassword":"Admin12345","newPassword":"NewPass2026"}' \
  http://localhost:8080/api/auth/password/change
```

| Kịch bản | Kỳ vọng |
|---|---|
| Quên mật khẩu với email lạ / tài khoản PENDING / LOCKED | 200, **không có mail** |
| Đặt lại với mật khẩu mới = mật khẩu cũ | `400 PASSWORD_REUSED`, sau đó dùng **cùng mã** với mật khẩu khác vẫn được |
| Dùng mã **kích hoạt** để đặt lại mật khẩu | `400 INVALID_OTP` |
| Sau khi đặt lại: refresh bằng cookie cũ | `401 INVALID_REFRESH_TOKEN` |
| Đổi mật khẩu với mật khẩu hiện tại sai | `400 CURRENT_PASSWORD_INCORRECT` |
| Đổi mật khẩu thành công | Thiết bị hiện tại refresh được, thiết bị khác bị đăng xuất |
| Đổi mật khẩu sai 5 lần rồi thử lần 6 | `429 TOO_MANY_REQUESTS` |

Xem dữ liệu OTP:

```bash
docker exec -it hr-redis redis-cli -a <redis-password>
KEYS otp:*
HGETALL otp:activation:<userId>     # chỉ có HMAC + attempts, không có mã gốc
TTL otp:activation:<userId>
KEYS otp:password-reset:*
DEL ratelimit:activation:ip:0:0:0:0:0:0:0:1   # xóa bộ đếm IP khi bị 429 lúc test (password-reset tương tự)
```

### 7.5. Đăng nhập Google

**Bước 1 — Tạo OAuth client trên [Google Cloud Console](https://console.cloud.google.com/)** (làm một lần):
1. Tạo project, hoặc chọn project có sẵn.
2. Vào *APIs & Services → OAuth consent screen*:
   - User type chọn **External**, điền tên app và email hỗ trợ.
   - Để ở chế độ **Testing**, rồi **thêm Gmail dùng để test vào "Test users"**. Email không có trong danh sách này thì Google sẽ chặn.
3. Vào *Credentials → Create credentials → OAuth client ID*:
   - Application type chọn **Web application**.
   - Authorized redirect URIs: `http://localhost:8080/login/oauth2/code/google` (phải khớp chính xác, kể cả cổng).
4. Copy *Client ID* và *Client secret* vào `application.yaml` theo mẫu ở mục 6. Không commit file này.

**Bước 2 — Thử bằng trình duyệt.** Không làm được bằng Postman / curl, vì cần màn hình đăng nhập của Google.
1. Đảm bảo tài khoản đã có trong hệ thống. Ví dụ HR tạo `banla+gg@gmail.com`; hoặc sửa email của một user mẫu thành Gmail thật của bạn.
2. Mở `http://localhost:8080/oauth2/authorization/google` và đăng nhập Google.
3. Trình duyệt chuyển hướng về `http://localhost:3000/auth/callback`. Nếu frontend chưa chạy thì trình duyệt báo không mở được trang; **đó là bình thường**.
4. Mở DevTools → *Application → Cookies → `http://localhost:8080`* sẽ thấy `refresh_token`. Kiểm tra trong DB:
   ```sql
   SELECT email, status, google_sub, last_login_at FROM users WHERE email = '<gmail>';
   SELECT created_at, user_agent FROM user_sessions ORDER BY created_at DESC LIMIT 1;
   ```
5. Lấy access token: copy giá trị cookie đó rồi gọi
   ```bash
   curl -i -H "Origin: http://localhost:3000" -H "Cookie: refresh_token=<giá trị>" \
     -X POST http://localhost:8080/api/auth/refresh
   ```

| Kịch bản | Kỳ vọng |
|---|---|
| Gmail chưa có tài khoản | Redirect `/login?error=ACCOUNT_NOT_FOUND` |
| Bấm "Cancel" ở màn hình Google | `/login?error=GOOGLE_LOGIN_CANCELLED` |
| Tài khoản PENDING đăng nhập Google | Thành công, `status = ACTIVE`, `google_sub` được lưu, mã OTP kích hoạt cũ hết hiệu lực |
| Tài khoản LOCKED (`user010@test.com` sửa email thành Gmail của bạn) | `/login?error=ACCOUNT_LOCKED` |
| Chờ > 5 phút ở màn hình Google rồi mới đăng nhập | `/login?error=GOOGLE_LOGIN_FAILED` |
| `redirect_uri_mismatch` ngay trên trang Google | Redirect URI trên Console chưa khớp `http://localhost:8080/login/oauth2/code/google` |

> Deploy sau reverse proxy: bật `server.forward-headers-strategy: native`, để redirect URI được tạo đúng theo domain/https thật.

---

## 8. Test tự động

| Test | Nội dung |
|---|---|
| `JwtServiceTest`, `RefreshTokenCodecTest`, `OriginValidatorTest`, `PublicAuthEndpointsBearerTokenResolverTest` | Unit test, không cần Docker |
| `AuthControllerIntegrationTest` | `/me`, các loại 401 |
| `AuthLoginIntegrationTest`, `AuthRefreshIntegrationTest`, `AuthLogoutIntegrationTest` | Login, rotation, ân hạn 10s, reuse detection, Origin, cookie, giới hạn 10 phiên |
| `SessionControllerIntegrationTest`, `SessionCleanupJobTest` | Thiết bị đang đăng nhập, buộc đăng xuất, dọn phiên |
| `OtpServiceTest`, `ActivationIntegrationTest` | OTP trên Redis (tách theo mục đích), trọn luồng tạo → kích hoạt → đăng nhập, gửi lại, giới hạn IP |
| `PasswordResetIntegrationTest`, `PasswordChangeIntegrationTest` | Quên / đặt lại / đổi mật khẩu, thu hồi phiên, email thông báo, giới hạn |
| `GoogleAccountServiceTest` | Khớp theo email / `sub`, email đổi, xung đột, PENDING → ACTIVE, LOCKED / DISABLED |
| `RedisAuthorizationRequestRepositoryTest` | Lưu / đọc theo state, dùng 1 lần, TTL, cookie chống login CSRF |
| `OAuth2LoginHandlersTest` | Tạo phiên + cookie + redirect callback; ánh xạ mã lỗi, không lộ message |
| `OAuth2LoginFlowIntegrationTest` | Redirect sang Google có state / PKCE / nonce, hủy ở Google, thiếu cookie, API vẫn 401 JSON |
| `LoginRateLimitIntegrationTest`, `LoginRateLimiterTest` | 5 lần sai → 429 + `Retry-After` kể cả mật khẩu đúng, email lạ, reset khi đúng, giới hạn IP / IPv6 /64 |
| `ClientIpResolverTest`, `OAuth2AuthorizationRateLimitFilterTest` | Gom IP, giới hạn bắt đầu đăng nhập Google không ghi thêm state vào Redis |

Chạy: `./mvnw test` (cần Docker Desktop đang chạy — Testcontainers tạo Postgres + Redis riêng cho test).
Lưu ý viết test: luồng có listener `AFTER_COMMIT` không được dùng `@Transactional` (xem `AbstractActivationFlowTest`).
