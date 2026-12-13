# Hạ tầng, CI/CD và cloud — HRM & Workforce

> Tài liệu tham chiếu cho cả nhóm và cho AI agent khi setup môi trường. Đặt tại
> `docs/05-ha-tang-va-cloud.md` ở cả `hr-workforce-backend` và `hr-workforce-frontend`; khi sửa, sửa
> ở cả hai nơi. Quyết định gốc: `04-phan-cong-nhiem-vu.md` mục 7 (C1, C2, C7).
>
> Cập nhật: 14/10/2026. **Thay thế các hướng dẫn trước có dùng Neon.** DB và object storage dùng Supabase.
> Nguyên tắc: làm đến đâu cập nhật đến đó; mục nào chưa làm ghi rõ "chưa làm".

---

## 0. Đọc nhanh

| Hạng mục | Đã chốt | Ghi chú |
|---|---|---|
| Cách làm việc | **Local trước, cloud sau** | Code và test mọi module trên máy. Chỉ đưa lên cloud khi chạy ổn ở local |
| Frontend | Vercel (Hobby) | Repo public để Vercel Hobby deploy được khi nhiều người commit |
| Backend chính | Render, web service free, chạy Docker image | 2 service: staging và prod |
| AI service (Python) | Render, web service riêng | Có thể dùng tài khoản Render thứ 2 vì hạn mức 750 giờ tính theo workspace |
| Database | Supabase Postgres | 2 project: `hrm-staging` và `hrm-prod` |
| Object storage | Supabase Storage (S3 API) | Đổi sang Cloudflare R2 nếu ảnh vượt 1 GB; code không đổi, chỉ đổi biến môi trường |
| Redis | **Giữ.** Dùng cho rate limit, có thể thêm token blacklist | Cloud: Upstash (free). Local: Redis trong Docker |
| CI/CD | GitHub Actions + GitHub Container Registry (ghcr.io) + Render deploy hook | CI backend đã chạy (14/10); CD chưa làm |
| Vùng | Singapore cho mọi dịch vụ | |
| Không dùng | Neon, Supabase Auth, MinIO trên cloud, Hugging Face Spaces | Lý do ở mục 13 |

---

## 1. Khái niệm CI/CD (cho người mới)

- **CI (Continuous Integration):** mỗi khi có Pull Request, một máy của GitHub tự tải code về, build, chạy test. Test đỏ thì nút Merge bị khóa. Mục đích: code hỏng không lọt được vào `main`.
- **CD (Continuous Delivery/Deployment):** mỗi khi `main` (hoặc `production`) có code mới, máy của GitHub tự đóng gói ứng dụng thành Docker image, đẩy lên kho image, rồi báo Render chạy bản mới. Mục đích: không ai phải deploy bằng tay.
- **Image:** một "hộp" chứa ứng dụng đã build cùng môi trường chạy (JRE, thư viện). Cùng một image chạy ở máy local, CI hay Render đều giống nhau.
- **Render KHÔNG chạy docker-compose.** Mỗi image là một Web Service riêng. `docker-compose.yml` chỉ dùng ở máy local.

Con người chỉ làm 2 việc: **mở PR** và **bấm merge**. Mọi bước còn lại do workflow làm.

---

## 2. Lộ trình theo giai đoạn

Không làm hết một lúc. Mỗi giai đoạn có điều kiện bắt đầu rõ ràng.

| Giai đoạn | Làm gì | Bắt đầu khi | Ước lượng |
|---|---|---|---|
| **P0. Local** | docker-compose (Postgres, Redis, Mailpit; S3 giả lập khi có module file), chạy bằng IntelliJ | Ngay bây giờ | 0,5 ngày |
| **P1. CI** | Workflow `ci.yml` ở 2 repo; bật branch protection cho `main` | Backend: **đã xong** 14/10. Frontend: chưa làm | 1–2 giờ |
| **P2. Staging** | Supabase `hrm-staging`, Upstash, Render `hrm-api-staging`, Vercel Preview, workflow `cd.yml` | Có ít nhất 1 luồng chạy ổn ở local (ví dụ đăng nhập) | 0,5 ngày |
| **P3. Production** | Supabase `hrm-prod`, Render `hrm-api-prod`, nhánh `production`, release | Có luồng nghiệp vụ đầu tiên để demo (cuối Sprint 1–2) | 2–3 giờ |
| **P4. AI service** | Image thứ 2, service Render thứ 2 | Module chấm công khuôn mặt chạy đúng ở local và đã đo RAM | 2–3 giờ |
| **P5. Tuần demo** | Giữ prod thức, sao lưu DB, chạy thử kịch bản demo | 1 tuần trước bảo vệ | |

**Khuyến nghị: làm P1 (CI) sớm, ngay sau P0.** CI rẻ (chỉ cần GitHub, không cần tài khoản cloud) và chặn được tình trạng `main` bị hỏng do merge chéo giữa 3 người. CD (P2, P3) thì đợi đến khi có thứ đáng để deploy.

---

## 3. P0 · Môi trường local

### 3.1. Hai cách chạy backend

| Cách | Khi nào dùng | Lệnh |
|---|---|---|
| **A. IntelliJ (mặc định khi code)** | Phát triển hằng ngày, debug, ít tốn RAM | `docker compose up -d` (chỉ chạy hạ tầng) → Run `BackendApplication` (đọc `application.yaml` cá nhân) |
| **B. Docker image** | Trước khi mở PR có sửa Dockerfile, cấu hình hoặc dependency; kiểm tra giống cloud | `docker compose --profile app up -d --build` (service `api`, profile `cloud`, trỏ vào hạ tầng trong compose) |

Cách B tốn RAM hơn (JVM chạy trong container, kèm thêm bước build). Không cần chạy cách B mỗi ngày.

### 3.2. `docker-compose.yml` (local)

```yaml
name: hr-workforce
services:
  postgres:
    image: postgres:17-alpine   # cùng bản với Supabase staging; uuidv7() do beforeMigrate.sql tạo
    environment:
      POSTGRES_DB: hr_workforce
      POSTGRES_USER: hrm
      POSTGRES_PASSWORD: hrm
      TZ: UTC
    ports: ["5433:5432"]   # 5433 để không đụng Postgres cài sẵn trên Windows (5432)
    volumes: [pgdata:/var/lib/postgresql/data]
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U hrm -d hr_workforce"]
      interval: 5s
      retries: 10

  redis:
    image: redis:7-alpine
    command: ["redis-server", "--requirepass", "hrm-redis"]
    ports: ["6379:6379"]

  # SMTP giả lập: mail OTP xem tại http://localhost:8025
  mailpit:
    image: axllent/mailpit
    ports: ["1025:1025", "8025:8025"]

volumes:
  pgdata:
```

- Mật khẩu `hrm`, `hrm-redis` chỉ dùng ở local, được commit.
- Container Redis cũ `hr-redis` (nếu có) phải dừng trước (`docker stop hr-redis`) vì trùng cổng 6379.
- Service `api` (cách B) có trong `docker-compose.yml`, xem file để biết biến môi trường.
- **Kho file local:** service `minio` (image `bitnamilegacy/minio`, bản cuối 07/2025 vì MinIO đã ngừng phát hành image cộng đồng); dự phòng `rustfs` (profile `rustfs`). Chi tiết: `modules/file/README.md`
  khi bắt đầu module file; `face-service` khi có thư mục `face-service/`.

### 3.3. Quản lý DB local

Lệnh PowerShell, chạy ở thư mục gốc repo:

| Việc | Lệnh | Khi nào chạy |
|---|---|---|
| Bật hạ tầng | `docker compose up -d` | Đầu ngày làm việc |
| Reset DB | `docker compose down -v` rồi `docker compose up -d`; chạy app để Flyway tạo lại schema | Sau khi pull `main` có migration mới mà DB local bị lệch, hoặc đang viết migration và muốn chạy lại |
| Seed dữ liệu test | `Get-Content scripts\sql\create-admin.sql \| docker compose exec -T postgres psql -U hrm -d hr_workforce` (tương tự với `seed-sample-users.sql`) | Sau khi app đã chạy Flyway xong |

`down -v` xóa cả volume Redis lẫn Postgres. Khi nào cần script riêng (`scripts/dev-up.ps1`…) thì thêm sau.

Quy tắc khi đang viết migration chưa merge:
- Được sửa file migration **chưa merge**, sau đó reset DB để chạy lại từ đầu.
- **Không bao giờ sửa migration đã merge vào `main`.** Cần thay đổi thì tạo migration mới.

### 3.4. Cấu hình

| File | Commit? | Dùng ở đâu |
|---|---|---|
| `application.yaml` | Không (gitignore) | Máy cá nhân. Copy từ `application.yaml.example` rồi điền giá trị |
| `application.yaml.example` | Có | Mẫu cho local, khớp với `docker-compose.yml` |
| `application-test.yaml` (test) | Có | Test và CI; secret trong file chỉ dùng cho test |
| `application-cloud.yaml` | Có (chưa làm) | Staging/prod: đủ cấu hình, mọi secret đọc từ biến môi trường, không có giá trị mặc định cho secret |

Image Docker **không** được chứa `application.yaml` cá nhân (loại trong `.dockerignore`). CI không cần
file này (đã kiểm tra 14/10: build xanh khi không có `application.yaml`).

---

## 4. P1 · CI

Backend (đã chạy từ 14/10): `.github/workflows/ci.yml`, job `build-test`.

| Repo | Trigger | Các bước | Thời gian |
|---|---|---|---|
| backend | `pull_request` và `push` vào `main` | checkout → Java 21 (Temurin, cache Maven) → `./mvnw -B -ntp verify` (Testcontainers dựng Postgres + Redis) → lỗi thì tải `target/*-reports/` | khoảng 2 phút |
| frontend | (chưa làm) | checkout → Node 22 → `npm ci` → lint → `tsc --noEmit` → test → build | < 5 phút |
| face-service | (chưa làm) | checkout → Python → lint (ruff) → pytest → `docker build` | < 5 phút |

Khi có `Dockerfile`: thêm bước `docker build` (chỉ kiểm tra, không đẩy). Khi có nhánh `production`:
thêm trigger cho nhánh đó.

Bảo vệ nhánh `main` (Settings → Rules → Rulesets):
- Bắt buộc merge qua PR. Số approve: **tạm thời 0** (14/10, nhóm cho phép tự merge khi thử nghiệm);
  nâng lên 1 theo `02-quy-trinh-git.md` khi nhóm thống nhất.
- Check `build-test` phải xanh; nhánh phải cập nhật theo `main` trước khi merge.
- Chỉ cho Squash merge. Cấm force push, cấm xóa nhánh.

> Repo private trên gói GitHub Free không bật được branch protection/ruleset và Environments (chưa
> xác minh lại 10/2026). Nếu gặp giới hạn này thì để repo public, và trước khi public phải kiểm tra
> lịch sử commit không chứa secret.

---

## 5. P2–P3 · Môi trường cloud

### 5.1. Sơ đồ môi trường

| Môi trường | Nhánh Git | Frontend | Backend | AI service | DB + Storage | Redis |
|---|---|---|---|---|---|---|
| local | nhánh feature | `next dev` :3000 | IntelliJ hoặc Docker :8080 | Docker :8000 | Postgres :5433 (+ SeaweedFS khi có module file) | Redis (Docker) |
| CI | PR | build | test | test | Postgres (Testcontainers) | Redis (Testcontainers) |
| staging | `main` | Vercel Preview (link cố định của nhánh main) | Render `hrm-api-staging` | Render `hrm-ai` (dùng chung) | Supabase `hrm-staging` | Upstash, tiền tố `stg:` |
| production | `production` | Vercel Production | Render `hrm-api-prod` | Render `hrm-ai` (dùng chung) hoặc `hrm-ai-prod` | Supabase `hrm-prod` | Upstash, tiền tố `prod:` |

**DB dev dùng chung trên cloud: không dùng.** Mỗi người dùng DB local của mình. Lý do: khi một người áp migration của nhánh riêng lên DB chung, những người khác (không có file migration đó) sẽ bị Flyway chặn khởi động; dữ liệu test của mọi người cũng giẫm lên nhau. Staging chỉ được thay đổi schema qua CD sau khi merge vào `main`. Mọi người được đọc dữ liệu staging để kiểm tra.

### 5.2. Luồng CD

```
PR merge vào main
  └─ cd.yml (backend)
       1. build image  ghcr.io/<org>/hrm-backend:sha-<7 ký tự>
       2. push lên ghcr.io
       3. POST deploy hook Render staging, kèm imgURL=<image>
       4. smoke test: chờ GET /actuator/health trả "UP" (tối đa ~6 phút vì cold start)
  └─ Vercel tự deploy frontend nhánh main (Preview)

PR "Release vX.Y" từ main sang production (cuối mỗi sprint)
  └─ cd.yml: các bước như trên, nhưng gọi hook của prod
       (sau này thêm: pg_dump DB prod trước khi deploy, mục 9)
  └─ Vercel deploy Production
```

Mỗi môi trường phải có **deploy hook riêng**, lưu ở GitHub Environment tương ứng (`staging`, `production`). Không dùng một biến hook chung cho nhiều nhánh.

AI service có workflow CD riêng (hoặc một job riêng trong cùng repo), image `ghcr.io/<org>/hrm-ai:sha-...`, deploy hook riêng.

### 5.3. Thứ tự setup lần đầu cho staging (P2)

1. GitHub: tạo Environments `staging` và `production`; bật branch protection.
2. Supabase: tạo project `hrm-staging`, vùng Singapore. Lấy chuỗi kết nối **Session pooler**; tạo access key cho S3 (Storage → S3); tạo các bucket private.
3. Upstash: tạo Redis vùng `ap-southeast-1`, lấy URL dạng `rediss://...`.
4. Merge workflow CD. Lần chạy đầu sẽ đẩy được image nhưng bước deploy lỗi vì chưa có hook; đó là bình thường.
5. Render: New → Web Service → Existing Image → image vừa đẩy; vùng Singapore; instance Free; khai báo biến môi trường (mục 6); Health Check Path `/actuator/health` (nhóm `liveness` chưa bật); **tắt Auto-Deploy**; chép Deploy Hook vào secret `RENDER_DEPLOY_HOOK` của environment `staging`, và URL service vào variable `API_URL`.
6. Chạy lại workflow CD, xác nhận API trả `UP`.
7. Vercel: import repo frontend; Production Branch = `production`; khai báo cho Preview (staging) và Production (prod): `BACKEND_URL`
   (URL backend) và `NEXT_PUBLIC_WS_URL` (`wss://<host backend>/ws`, chuông thông báo). Biến `NEXT_PUBLIC_*` được nhúng lúc
   build: khai hoặc đổi xong phải **Redeploy** thì mới có hiệu lực.

### 5.4. Việc cần làm trên cloud khi merge tính năng

Tính năng nào thêm biến môi trường hoặc cấu hình cloud thì ghi một dòng ở đây trong cùng PR. Người deploy rà bảng này
sau mỗi lần merge / release; làm xong thì đổi trạng thái.

| Từ | Việc | Ở đâu | Trạng thái |
|---|---|---|---|
| 1.7 thông báo | Khai `NEXT_PUBLIC_WS_URL` = `wss://<host backend>/ws`, rồi Redeploy | Vercel: Preview (staging) và Production (prod) | Chưa làm |
| 1.7 thông báo | `APP_CORS_ALLOWED_ORIGINS` phải có URL Vercel của môi trường (WebSocket chỉ nhận Origin trong danh sách) | Render: `hrm-api-staging`, `hrm-api-prod` | Kiểm lại |
| 1.7 thông báo | Mở 2 trình duyệt trên staging, thử chuông nhảy số ngay; để im hơn 15 phút xem Render free có cắt kết nối không | Staging | Chưa làm |
| Sửa tài liệu 12/11 | Biến proxy của frontend tên là `BACKEND_URL` (`next.config.ts`). Bản cũ của tài liệu này ghi nhầm `BACKEND_ORIGIN`: nếu đã khai theo tên cũ thì đổi tên rồi Redeploy, không thì frontend gọi nhầm `localhost:8080` | Vercel: Preview và Production | Kiểm lại |

---

## 6. Biến môi trường

### Backend

Local đọc `application.yaml` cá nhân (mục 3.4), không cần biến môi trường. Trên cloud, đặt biến môi
trường theo tên chuẩn của Spring (thuộc tính viết hoa, `.` và `-` thành `_`), nên **không phải sửa
code Java**. `application-cloud.yaml` giữ các giá trị không bí mật (TTL, issuer, giới hạn...).

| Biến (Render) | Thuộc tính | Giá trị staging / prod |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | | `cloud` |
| `SPRING_DATASOURCE_URL` | `spring.datasource.url` | `jdbc:postgresql://aws-<n>-ap-southeast-1.pooler.supabase.com:5432/postgres?sslmode=require` (Session pooler) |
| `SPRING_DATASOURCE_USERNAME` | `spring.datasource.username` | `postgres.<project-ref>` |
| `SPRING_DATASOURCE_PASSWORD` | `spring.datasource.password` | Lấy từ Supabase, mỗi môi trường một mật khẩu riêng |
| `SPRING_DATA_REDIS_HOST` / `_PORT` / `_PASSWORD` | `spring.data.redis.*` | Lấy từ Upstash |
| `SPRING_DATA_REDIS_SSL_ENABLED` | `spring.data.redis.ssl.enabled` | `true` (Upstash bắt buộc TLS) |
| `SPRING_MAIL_HOST` / `_PORT` | `spring.mail.host` / `.port` | Render free chặn cổng 25/465/587 (mục 11) nên dùng Brevo SMTP relay: `smtp-relay.brevo.com` / `2525` |
| `SPRING_MAIL_USERNAME` / `_PASSWORD` | `spring.mail.*` | Brevo → SMTP & API: login dạng `...@smtp-brevo.com` và SMTP key (không phải mật khẩu Gmail) |
| `APP_MAIL_FROM` | `app.mail.from` | `"HRM Workforce <gmail nhóm>"`; Gmail nhóm phải được xác nhận là sender trên Brevo |
| `SPRING_SECURITY_OAUTH2_CLIENT_REGISTRATION_GOOGLE_CLIENT_ID` / `_CLIENT_SECRET` | `spring.security.oauth2.client.registration.google.*` | Google Cloud → Google Auth Platform → Clients (Web application). Redirect URI: `https://<fe-vercel>/login/oauth2/code/google`; app ở chế độ Testing thì thêm Gmail vào Test users |
| `APP_JWT_SECRET` | `app.jwt.secret` | `openssl rand -base64 48`, mỗi môi trường khác nhau |
| `APP_OTP_SECRET` | `app.otp.secret` | Như trên, **khác** `APP_JWT_SECRET` |
| `APP_CORS_ALLOWED_ORIGINS` | `app.cors.allowed-origins` | URL Vercel của môi trường đó (nhiều giá trị cách nhau bằng dấu phẩy) |
| `APP_FRONTEND_URL` | `app.frontend-url` | URL Vercel của môi trường đó |
| `APP_STORAGE_ENABLED` | `app.storage.enabled` | `true` khi đã tạo bucket `hrm-files` (private) trên Supabase Storage; chưa đặt thì API file trả 503 |
| `APP_STORAGE_ENDPOINT` / `_REGION` | `app.storage.endpoint` / `.region` | Supabase → Storage → Settings → S3 Connection (`https://<ref>.storage.supabase.co/storage/v1/s3`) |
| `APP_STORAGE_ACCESS_KEY` / `_SECRET_KEY` | `app.storage.access-key` / `.secret-key` | Tạo ở cùng trang; toàn quyền mọi bucket, chỉ để ở backend (`modules/file/README.md` mục 5.2) |
| `JAVA_TOOL_OPTIONS` | | Không đặt: Dockerfile đã có sẵn (heap 50%, trần metaspace/code cache/direct memory, `-Xss512k`, SerialGC). Chỉ đặt khi cần thử cấu hình khác; biến này ghi đè toàn bộ dòng trong Dockerfile |
| `APP_AI_LLM_API_KEY` | `app.ai.llm.api-key` | Khóa Gemini (Google AI Studio). Trống thì tính năng AI tắt, app vẫn chạy |
| `APP_AI_LLM_CHAT_MODEL` / `_FALLBACK_CHAT_MODELS` | `app.ai.llm.chat-model` / `.fallback-chat-models` | Mô hình chính và dự phòng, cách nhau bằng dấu phẩy |
| `APP_AI_LLM_BASE_URL` | `app.ai.llm.base-url` | `https://<fe-vercel>/llm-proxy`. Google chặn Gemini từ Render Singapore (`400 User location is not supported`), nên backend gọi qua route `/llm-proxy` của frontend, chạy ở vùng Mỹ trên Vercel. Trống = gọi thẳng Google (local) |
| `APP_AI_LLM_PROXY_SECRET` | `app.ai.llm.proxy-secret` | `openssl rand -base64 32`; gửi trong header `x-proxy-secret`. **Cùng giá trị** với biến `LLM_PROXY_SECRET` bên Vercel để route chỉ nhận lệnh của backend |
| `APP_WEB_CLIENT_IP_SECRET` | `app.web.client-ip-secret` | `openssl rand -base64 32`. **Cùng giá trị** với `CLIENT_IP_SECRET` bên Vercel. Trống thì hệ thống chỉ thấy IP của proxy, kiểm IP kiosk không dùng được |

Đặt cố định trong `application-cloud.yaml`: `app.auth.cookie.secure: true`,
`server.forward-headers-strategy: native` (Tomcat lấy IP sau proxy Render cho rate limit và kiểm IP kiosk),
`spring.flyway.out-of-order: true` (`01` mục 2), `spring.datasource.hikari.maximum-pool-size: 5`,
`management.health.redis.enabled: false`, `management.health.mail.enabled: false`.

**IP thật của người dùng.** Request đi trình duyệt → Vercel → Cloudflare của Render → Tomcat, nên `getRemoteAddr()` trên
cloud là địa chỉ của Cloudflare. `vercel.json` của frontend chép IP mà Vercel thấy (`x-real-ip` ở lớp định tuyến) vào
`X-Client-Ip` và gắn khóa chung vào `X-Client-Ip-Secret`; trình duyệt tự gửi hai header này thì bị ghi đè. `ClientIpResolver`
chỉ tin `X-Client-Ip` khi khóa đúng, còn lại dùng `getRemoteAddr()` (local, gọi thẳng vào Render).
Không dùng `X-Forwarded-For` hay `X-Real-Ip` nhận ở backend: đo ngày 14/12, khi client tự gửi các header này thì Vercel có
lúc chuyển nguyên giá trị giả. [Vercel: vercel.json transforms](https://vercel.com/docs/project-configuration/vercel-json#transform-examples)
IP này dùng cho kiểm IP kiosk, giới hạn số lần thử và nhật ký. Trước khi bật `ENFORCE`, mở trang Thiết bị chấm công trên
staging bằng mạng văn phòng và kiểm rằng "IP hiện tại" khớp IP công cộng của văn phòng.
[Tomcat RemoteIpValve](https://tomcat.apache.org/tomcat-10.1-doc/api/org/apache/catalina/valves/RemoteIpValve.html)

Chưa làm, thêm khi có module tương ứng: `S3_*` (object storage), tiền tố khóa Redis theo môi trường (`stg:`, `prod:`).

### Frontend (Vercel)

| Biến | local (`.env.local`) | Preview | Production |
|---|---|---|---|
| `BACKEND_URL` | `http://localhost:8080` | URL `hrm-api-staging` | URL `hrm-api-prod` |
| `NEXT_PUBLIC_APP_ENV` | `local` | `staging` | `production` |
| `NEXT_PUBLIC_WS_URL` | `ws://localhost:8080/ws` | `wss://` + host `hrm-api-staging` + `/ws` | `wss://` + host `hrm-api-prod` + `/ws` |
| `LLM_PROXY_SECRET` | không cần | trùng `APP_AI_LLM_PROXY_SECRET` của backend staging | trùng `APP_AI_LLM_PROXY_SECRET` của backend prod |
| `CLIENT_IP_SECRET` | không cần | trùng `APP_WEB_CLIENT_IP_SECRET` của backend staging | trùng `APP_WEB_CLIENT_IP_SECRET` của backend prod |

Frontend gọi `/api/*` trên chính domain của nó; `next.config.ts` có rewrite chuyển tiếp sang `BACKEND_URL`. Nhờ vậy không cần CORS, và cookie refresh token là cookie cùng site.

Chuông thông báo (1.7) và bảng việc của dự án (kênh `/topic/projects/{id}/board`) dùng chung một kết nối WebSocket ở
`/ws`, mà rewrite của Vercel không chuyển tiếp WebSocket, nên trình duyệt nối **thẳng** tới backend qua `NEXT_PUBLIC_WS_URL`. Backend chỉ nhận Origin trong `APP_CORS_ALLOWED_ORIGINS`, nên biến đó
phải có URL Vercel của môi trường. Render bản free ngủ sau 15 phút không có request: kiểm trên staging xem kết nối đang
mở có giữ máy thức không. Để trống biến thì không nối: chuông hỏi lại mỗi 30 giây, board 15 giây, tổng quan dự án 30 giây.
Khi deploy, backend có kênh mới phải lên **trước** frontend: SUBSCRIBE bị từ chối làm đóng cả phiên STOMP, chuông sẽ nối lại liên tục.

### GitHub Environments

| Environment | Secrets | Variables |
|---|---|---|
| `staging` | `RENDER_DEPLOY_HOOK`, `RENDER_AI_DEPLOY_HOOK` | `API_URL`, `AI_URL` |
| `production` | `RENDER_DEPLOY_HOOK`, `RENDER_AI_DEPLOY_HOOK`, (sau này) `PROD_DB_URL_FOR_BACKUP` | `API_URL`, `AI_URL` |

---

## 7. Redis: rate limit và kiểm soát truy cập

### 7.1. Mục đích

1. **Rate limit**: giới hạn số request theo IP hoặc theo người dùng, để chống dò mật khẩu và chống spam.
2. **Token blacklist** (tùy chọn): access token bị thu hồi trước khi hết hạn (đăng xuất, khóa tài khoản).
3. **Không dùng Redis làm nơi lưu audit lâu dài.** Redis chỉ giữ bộ đếm. Sự kiện cần lưu vết thì ghi vào Postgres (mục 7.3).

### 7.2. Quy tắc rate limit đề xuất (giá trị để trong cấu hình, không viết cứng)

| Nhóm endpoint | Khóa đếm | Giới hạn | Khi vượt |
|---|---|---|---|
| `POST /auth/login` | IP + email | 5 lần/phút, 20 lần/giờ | 429 `RATE_LIMITED`, header `Retry-After`, ghi `security_events` |
| `POST /auth/refresh` | user | 30 lần/giờ | 429 |
| API chung có đăng nhập | user | 120 lần/phút | 429 |
| Check-in khuôn mặt | user | 6 lần/phút | 429 |
| API AI (hỏi đáp) | user | 30 lần/ngày | 429 |
| Upload (xin presigned URL) | user | 20 lần/giờ | 429 |

Hiện có: module auth đã dùng Redis cho OTP và giới hạn tần suất OTP (`infrastructure/redis/RedisRateLimiter`, giá trị trong `app.otp.*`). Các quy tắc ở bảng trên là đề xuất cho phần còn lại; nên tái dùng `RedisRateLimiter` trước khi thêm thư viện mới.

Triển khai gợi ý: Bucket4j kết hợp Redis (Lettuce), hoặc tự viết fixed window bằng `INCR` + `EXPIRE` gói trong một Lua script (1 lệnh Redis mỗi request). Có một filter chung; mỗi nhóm endpoint khai báo quy tắc của mình. Nếu Redis không kết nối được thì **cho request đi qua** (fail-open), ghi log cảnh báo, không làm sập API.

### 7.3. Bảng `security_events` (Postgres)

`id, occurred_at, event_type (LOGIN_FAILED, LOGIN_LOCKED, RATE_LIMITED, FORBIDDEN, TOKEN_REVOKED), user_id, ip, user_agent, path, detail jsonb`

- Chỉ ghi các sự kiện bảo mật. **Không ghi mọi request**: DB free của Supabase chỉ có 500 MB.
- Log request thông thường ghi ra stdout; Render tự lưu log.
- Bảng này tách biệt với `audit_logs` (lưu thay đổi dữ liệu nghiệp vụ).

### 7.4. Hạn mức Upstash free

- 500.000 lệnh/tháng, tức khoảng 16.000 lệnh/ngày. Nếu mỗi request API tốn 1 lệnh rate limit thì đủ cho khoảng 16.000 request/ngày, dư cho dev và demo.
- **Không chạy load test vào Upstash.** Muốn thử tải thì chạy Redis local.
- Tắt health check Redis của Spring Actuator (`management.health.redis.enabled: false`). Nếu không tắt, mỗi lần Render gọi health check sẽ tốn thêm lệnh.
- Mỗi môi trường dùng một tiền tố khóa riêng (`stg:`, `prod:`) nếu chung một DB Upstash.

---

## 8. Object storage

### 8.1. Nguyên tắc

- Dùng **AWS SDK v2 (S3 API)** thông qua một lớp `ObjectStorageClient` dùng chung. Đổi nhà cung cấp (SeaweedFS local, Supabase, R2) chỉ là đổi biến môi trường. Bật `pathStyleAccessEnabled(true)` khi có `endpointOverride`.
- **File không đi qua backend.** Trình duyệt upload thẳng lên storage bằng presigned PUT, tải về bằng presigned GET. Backend chỉ ký URL, kiểm tra quyền và lưu metadata. Lý do thêm: Render Hobby chỉ có 5 GB băng thông/tháng.
- **Mọi bucket đều private.** Không có bucket public. Link tải có hạn 5–15 phút.

### 8.2. Bucket

| Bucket | Nội dung | Ai đọc | Thời gian giữ |
|---|---|---|---|
| `avatars` | Ảnh đại diện (đã thu nhỏ còn 256 px) | Người đã đăng nhập | Lâu dài |
| `face-enroll` | Ảnh đăng ký khuôn mặt, 3–5 ảnh/người | Chỉ backend và face-service | Đến khi nhân viên nghỉ việc |
| `checkin-photos` | Ảnh vùng mặt mỗi lần check-in (160–224 px, WebP) | HR, quản lý trực tiếp | 60–90 ngày rồi tự xóa; riêng các lần nhận diện thất bại hoặc tin cậy thấp thì giữ lâu hơn |
| `documents` | Scan hợp đồng, giấy tờ (PDF) | HR | Lâu dài |

### 8.3. Bảng `stored_files`

`id, bucket, object_key, owner_type, owner_id, purpose, content_type, size_bytes, sha256, created_by, created_at, expires_at, deleted_at`

- Mọi module tham chiếu file qua `stored_files.id`, không tự lưu đường dẫn.
- `object_key` dạng `<purpose>/<yyyy>/<mm>/<uuid>.<ext>`; tên file gốc không đưa vào key.
- Có một job chạy theo lịch xóa các file có `expires_at` đã qua (Supabase Storage không có lifecycle rule như R2).

### 8.4. Ảnh check-in và dung lượng

- Trình duyệt tự cắt vùng mặt, thu nhỏ còn 160–224 px, nén WebP chất lượng khoảng 75, ra khoảng 5–12 KB mỗi ảnh. Con số này cần đo lại với webcam thật.
- Nhận diện so ảnh chụp lúc check-in với **embedding** của ảnh đăng ký (lưu trong DB). Ảnh check-in chỉ là bằng chứng.
- Ước tính quy mô thật: 1000 nhân viên × 3 lần/ngày × 22 ngày = 66.000 ảnh/tháng, khoảng 0,5 GB/tháng nếu là ảnh cắt mặt. Supabase Storage free có 1 GB, nên **bắt buộc có chính sách tự xóa**. Khi demo thì chỉ có ảnh của thành viên nhóm, nên dung lượng không đáng kể.
- Khi chuyển sang R2 (10 GB free, không tính phí băng thông tải ra), chỉ đổi biến `S3_*`.

---

## 9. Supabase: những điểm cần biết

| Điểm | Chi tiết | Việc cần làm |
|---|---|---|
| Kiểu kết nối | Direct connection chỉ có IPv6 ở gói free. Session pooler (cổng 5432) có IPv4 và hỗ trợ prepared statement. Transaction pooler (cổng 6543) **không** hỗ trợ prepared statement | Backend và Flyway dùng **Session pooler** |
| Tạm dừng | Project free tự tạm dừng sau 7 ngày không hoạt động. Tạm dừng không mất dữ liệu; vào dashboard bấm Restore để chạy lại | Có workflow chạy theo lịch, 3 ngày/lần, gọi một endpoint có truy vấn DB của staging và prod |
| Giới hạn | 2 project free, mỗi project có DB 500 MB, Storage 1 GB, băng thông 5 GB | Theo dõi trang Usage mỗi tuần |
| Sao lưu | Không dựa vào sao lưu của gói free | Giai đoạn sau: thêm bước `pg_dump` DB prod vào CD trước mỗi lần release, lưu thành artifact GitHub (giữ 30 ngày) |
| Auth | Không dùng Supabase Auth; hệ thống có auth riêng (đầu mục 1.1) | |
| Hikari | Pool nhỏ: `maximum-pool-size: 5` | Session pooler giới hạn số kết nối của gói free |
| Phiên bản Postgres | Supabase đang là 17 (14/10/2026). Migration dùng `uuidv7()`, chỉ có sẵn từ 18 | `db/migration/beforeMigrate.sql` tự tạo hàm thay thế nếu thiếu. Compose và Testcontainers dùng `postgres:17-alpine` cho giống staging |

---

## 10. face-service (Python)

### 10.1. Vai trò

- Nhận diện khuôn mặt cho check-in (2.10): face-service chỉ **tìm mặt, tính embedding 512 số và cắt ảnh mặt**. So khớp
  với khuôn mặt đã đăng ký, quyết định ghi công và lưu ảnh đều ở backend Java. Gọi LLM (3.10, 3.11) nằm luôn trong backend.

### 10.2. Giao tiếp

- Backend gọi face-service qua HTTPS công khai, kèm header `X-Internal-Key` (biến `FACE_SERVICE_KEY` bên face-service,
  `APP_AI_FACE_INTERNAL_KEY` bên backend). face-service từ chối mọi request thiếu khóa (401).
- **Trình duyệt và điện thoại kiosk không gọi trực tiếp face-service.** Luồng: kiosk → backend (kiểm IP văn phòng,
  quyền) → face-service.
- Backend có bản chính (`app.ai.face.url`, timeout ngắn) và bản dự phòng (`app.ai.face.fallback-url`, timeout 30 giây
  vì có thể phải khởi động). Bản chính lỗi thì gọi bản dự phòng và bỏ qua bản chính 60 giây. Lỗi ảnh (422) không gọi lại.

### 10.3. Nơi chạy (chốt 04/12/2026)

| Bản | Nơi chạy | Ghi chú |
|---|---|---|
| Chính | Máy phụ Ubuntu của nhóm (i5-5200U, 7 GB RAM), `face-service/deploy/compose.yaml`, nghe ở `127.0.0.1:8000` | Ra internet qua **Tailscale Funnel** cổng 8443 (không cần tên miền, IP tĩnh hay mở cổng router). Đo 30 ảnh LFW: p50 0,33 s, p95 0,36 s; RAM 390–440 MB |
| Dự phòng | Google Cloud Run (1 GiB, scale về 0) | Dùng khi máy phụ mất điện/mạng. Lần gọi đầu sau lúc rảnh chờ nạp model |

- Hai bản dùng **cùng một Dockerfile**: model `buffalo_l` đóng sẵn trong image và kiểm SHA-256, `FACE_DET_SIZE=320`
  (kích thước đã dùng khi chốt ngưỡng). Model hoặc kích thước khác nhau thì khuôn mặt đăng ký ở bản này so sai ở bản kia.
- Đã loại: Render free (512 MB, 0,1 CPU: không đủ cho `buffalo_l`), Hugging Face Spaces (mục 13).
- Rủi ro IP động **không** nằm ở face-service (backend gọi qua địa chỉ `*.ts.net` cố định) mà ở điện thoại kiosk khi
  kiểm dải IP văn phòng: xem `modules/attendance/README.md` (chế độ OFF/AUDIT/ENFORCE).

### 10.4. RAM

- RAM khi chạy = RAM nền (Python, thư viện, trọng số mô hình đã nạp, thường trực) cộng RAM tăng thêm khi có request
  (giải mã ảnh, suy luận, vài chục MB). Thiếu RAM không làm nhận diện sai đi mà làm service sập hoặc chậm.
- `compose.yaml` giới hạn 1,5 GB; Cloud Run đặt 1 GiB.

---

## 11. Hạn mức free và cách tránh vượt

| Dịch vụ | Giới hạn | Dễ vượt vì | Cách tránh |
|---|---|---|---|
| Render | 750 giờ/workspace/tháng; ngủ sau 15 phút không có request, dậy mất khoảng 1 phút; 5 GB băng thông; RAM 512 MB | Giữ nhiều service thức 24/7; file đi xuyên qua backend; JVM vượt RAM | Chỉ giữ thức trong tuần demo; dùng presigned URL; JVM heap 50% + trần các vùng ngoài heap, Tomcat tối đa 20 luồng |
| Render (SMTP) | **Đã xác minh 02/12/2026**: gói free chặn cổng 25, 465, 587 (từ 26/09/2025) | OTP, mail kích hoạt qua Gmail SMTP không gửi được | Gửi qua Brevo SMTP relay cổng 2525 (300 mail/ngày, không đổi code); chuyển BE sang host khác thì dùng lại Gmail |
| Supabase | DB 500 MB, Storage 1 GB, băng thông 5 GB, 2 project, tạm dừng sau 7 ngày | Ghi log mọi request vào DB; lưu ảnh không nén, không tự xóa | `security_events` chỉ ghi sự kiện bảo mật; nén ảnh + tự xóa; workflow giữ project hoạt động |
| Upstash | 500.000 lệnh/tháng; DB free để lâu không dùng có thể bị xóa (02/12/2026 DB cũ mất, phải tạo lại) | Health check gọi Redis; load test | Tắt health check Redis; load test ở local; ping BE hằng ngày (cron-job.org) để giữ Supabase, Upstash hoạt động |
| Vercel Hobby | 100 GB băng thông, 100.000 lượt gọi function | Ít khả năng vượt | |
| GitHub Actions | Repo public không tính phút | | Giữ repo public |

Mỗi thứ Hai, xem trang Usage của Render, Supabase và Upstash (khoảng 2 phút).

---

## 12. Quy tắc cho Claude Code / agent khi làm việc với hạ tầng

1. Không commit secret, mật khẩu hay chuỗi kết nối thật. Chỉ commit `.env.example`.
2. Không trỏ cấu hình local vào DB staging hay prod.
3. Không sửa migration đã merge vào `main`. Tên migration: `V<yyyyMMdd>_<n>__<mo_ta_ngan>.sql` (`01` mục 2).
4. `ddl-auto: validate` ở mọi môi trường. Schema chỉ thay đổi qua Flyway.
5. Mọi bucket private; mọi upload và download qua presigned URL.
6. Mỗi môi trường có deploy hook, mật khẩu DB và JWT secret riêng.
7. Thay đổi workflow CI/CD phải qua PR như code thường; mô tả PR ghi rõ đã thử ở đâu.
8. Thêm dịch vụ cloud mới thì cập nhật tài liệu này trong cùng PR.
9. Gặp giới hạn của gói free thì báo lại cho người dùng; không tự nâng gói hay thêm phương thức thanh toán.

---

## 13. Lựa chọn đã loại và lý do

| Lựa chọn | Lý do loại |
|---|---|
| Neon | Đã gom DB và Storage vào Supabase để bớt một tài khoản |
| DB dev dùng chung trên cloud | Xung đột Flyway giữa các nhánh; Supabase free chỉ có 2 project |
| MinIO làm storage trên cloud | Render free không có ổ đĩa lưu lâu dài; MinIO bản cộng đồng không còn phát hành image và bản vá |
| Supabase Auth | Đã có auth riêng; đổi lúc này là làm lại từ đầu |
| Hugging Face Spaces cho face-service | Từ 07/2026, tài khoản free mới không tạo được Space Docker |
| Koyeb, Fly.io, Railway | Không còn gói free dùng lâu dài |
| Render Postgres free | Tự hết hạn sau 30 ngày |

---

## 14. Việc còn mở

- [ ] Thư viện rate limit: Bucket4j hay tự viết bằng Lua script.
- [x] face-service: chung repo backend (thư mục `face-service/`); model `buffalo_l`, chạy ở máy phụ + Cloud Run (mục 10.3).
- [ ] Sao lưu DB prod: thêm bước `pg_dump` vào CD (làm ở P3 hoặc P5).
- [ ] Xác minh: presigned PUT/GET với endpoint S3 của Supabase; cú pháp SeaweedFS local; R2 có bắt buộc thẻ không.
- [x] Cập nhật schema chấm công: `attendance_punches` (mỗi lần quẹt một dòng, đã có 28/10). Bảng theo ngày đổi tên thành `timesheet_days`, làm ở việc 2.3 (bảng công).

---

## Nguồn (tra ngày 13–14/10/2026)

- Supabase connection strings: https://supabase.com/docs/reference/postgres/connection-strings
- Supabase pricing 2026 (blog bên thứ ba, chưa xác minh với trang chính thức https://supabase.com/pricing): https://www.jetadmin.io/blog/supabase-pricing-2026-guide-to-plans-limits-and-real-world-costs/
- Render free tier: https://render.com/docs/free
- Upstash Redis pricing: https://upstash.com/pricing/redis
- Cloudflare R2 pricing: https://developers.cloudflare.com/r2/pricing/
- MinIO CE 2026 (blog bên thứ ba, chưa xác minh): https://glukhov.org/data-infrastructure/object-storage/minio-dead/
- GitHub plans (branch protection, environments): https://docs.github.com/en/get-started/learning-about-github/githubs-plans
- Tham khảo cách làm của nhóm khác: https://github.com/IamHDA/Englow3_BE, https://github.com/IamHDA/Englow3_FE
