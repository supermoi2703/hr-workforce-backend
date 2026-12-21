# HRM & Workforce: Hệ thống quản trị nhân sự và điều phối nhân lực

Đồ án xây dựng hệ thống quản trị nhân sự cho **một doanh nghiệp công nghệ cụ thể** (10 văn phòng, khoảng 1.000 nhân
viên). Ngoài phần nhân sự lõi (hồ sơ, hợp đồng, chấm công, nghỉ phép, tiền lương), hệ thống quản lý cả phía
**workforce**: cơ cấu tổ chức, phân bổ người vào dự án, khối lượng công việc, KPI và các quy trình phê duyệt nhiều bước.
AI được gắn vào nghiệp vụ thật: chấm công bằng khuôn mặt, hỏi đáp chính sách nội bộ, gợi ý phân bổ nhân sự.

- **Bản demo:** <https://hrm-workforce-navi.vercel.app>
- **Mã nguồn:** [hr-workforce-backend](https://github.com/supermoi2703/hr-workforce-backend) (repo này) ·
  [hr-workforce-frontend](https://github.com/supermoi2703/hr-workforce-frontend)
- **Tổng quan đề tài:** [docs/00-project-overview.md](docs/00-project-overview.md)

<!-- Ảnh chụp màn hình: đặt vào docs/images/ rồi bỏ comment các dòng dưới.
![Bảng điều khiển](docs/images/dashboard.png)
![Chấm công khuôn mặt](docs/images/face-checkin.png)
-->

## Mục lục

1. [Thành phần hệ thống](#1-thành-phần-hệ-thống)
2. [Tính năng chính](#2-tính-năng-chính)
3. [Vai trò người dùng](#3-vai-trò-người-dùng)
4. [Kiến trúc](#4-kiến-trúc)
5. [Công nghệ](#5-công-nghệ)
6. [Chạy hệ thống trên máy](#6-chạy-hệ-thống-trên-máy)
7. [Kiểm thử và CI/CD](#7-kiểm-thử-và-cicd)
8. [Tài liệu](#8-tài-liệu)
9. [Nhóm thực hiện](#9-nhóm-thực-hiện)
10. [Giấy phép và lưu ý](#10-giấy-phép-và-lưu-ý)

## 1. Thành phần hệ thống

| Thành phần | Vị trí | Vai trò |
|---|---|---|
| **Backend** | Repo này (`src/`) | API REST và WebSocket, toàn bộ nghiệp vụ, phân quyền, quy trình duyệt, gọi LLM |
| **Frontend** | Repo [hr-workforce-frontend](https://github.com/supermoi2703/hr-workforce-frontend) | Giao diện web cho mọi vai trò, trang kiosk chấm công tại văn phòng |
| **face-service** | Repo này ([face-service/](face-service/README.md)) | Dịch vụ Python tính embedding khuôn mặt. Chỉ tính toán, không lưu dữ liệu |

## 2. Tính năng chính

**Nền tảng và hồ sơ nhân sự**
- Đăng nhập bằng mật khẩu hoặc Google, kích hoạt tài khoản qua OTP, phân quyền theo vai trò và quyền chi tiết,
  giới hạn phạm vi dữ liệu theo tổ chức (người quản lý chỉ thấy đội mình).
- Hồ sơ nhân viên, hợp đồng, điều chuyển và lịch sử công tác.
- Quy trình phê duyệt nhiều bước dùng chung cho mọi loại đơn; thông báo thời gian thực; nhật ký thay đổi (audit).
- Bảng tin nội bộ.

**Công và lương**
- Chấm công tại kiosk văn phòng bằng khuôn mặt (nhận diện 1:N) và chấm công cá nhân (xác minh 1:1), có kiểm tra IP
  văn phòng.
- Lịch làm việc và ngày lễ theo văn phòng; bảng công ngày và tháng; chốt công hai cấp.
- Đơn nghỉ phép, làm việc từ xa và làm thêm giờ, đi qua quy trình duyệt và tự phản ánh vào bảng công.
- Chạy lương theo kỳ (mở, khóa, tính, duyệt, phát hành); nhân viên xem phiếu lương của mình.

**Tổ chức, workforce và phân tích**
- Văn phòng, phòng ban, team, chức vụ, ban điều hành; sơ đồ tổ chức.
- Danh mục kỹ năng, nhân viên tự khai và quản lý xác nhận.
- Dự án, thành viên, sprint, công việc, ghi giờ làm (worklog); đề xuất phân bổ nhân sự có duyệt và giới hạn tổng
  100% thời gian mỗi người.
- KPI theo tháng tính từ công việc, công và điểm đánh giá của quản lý dự án.
- Dashboard theo vai trò.

**AI gắn với nghiệp vụ** (nguyên tắc: AI chỉ tra cứu, giải thích, gợi ý; không tự sửa dữ liệu, không thay quy trình duyệt)

| Tính năng | Cách làm | Kết quả đánh giá |
|---|---|---|
| Chấm công khuôn mặt | SCRFD + ArcFace (InsightFace `buffalo_l`) chạy bằng ONNX Runtime | [docs/ai-eval/face](docs/ai-eval/face/README.md) |
| Hỏi đáp chính sách nội bộ | RAG trên bộ chính sách công ty và bảng tin, trả lời kèm nguồn bằng Google Gemini | [docs/ai-eval/policy-qa.md](docs/ai-eval/policy-qa.md) |
| Gợi ý phân bổ nhân sự | Đoán nhóm việc và kỹ năng cần cho công việc, xếp hạng người phù hợp theo kỹ năng và tải hiện tại | [docs/ai-eval/allocation-assistant.md](docs/ai-eval/allocation-assistant.md) |

Bộ chính sách nội bộ giả định của công ty (nghỉ phép, lương, chấm công, làm từ xa...) nằm ở [docs/policies/](docs/policies/).

## 3. Vai trò người dùng

| Vai trò | Dùng hệ thống để |
|---|---|
| **Admin** | Cấu hình hệ thống, cơ cấu tổ chức, tài khoản và phân quyền |
| **HR** | Vận hành nhân sự toàn công ty: hồ sơ, hợp đồng, bảng công, lương, duyệt các thay đổi nhân sự |
| **Manager** | Duyệt đơn của nhân viên mình quản lý, theo dõi hiệu suất và tải công việc của đội, tham gia phân bổ nhân sự |
| **Employee** | Tự phục vụ: hồ sơ, chấm công, xin nghỉ, xem lương, KPI và dự án đang tham gia |

Vai trò theo tổ chức hoặc dự án (trưởng phòng, trưởng nhóm, quản lý dự án) tách khỏi vai trò hệ thống: một nhân viên
vẫn có thể là quản lý của một dự án. Chi tiết: [docs/08-vai-tro-va-phan-quyen.md](docs/08-vai-tro-va-phan-quyen.md).

## 4. Kiến trúc

```mermaid
flowchart LR
    U[Người dùng<br/>trình duyệt / kiosk] --> FE[Frontend Next.js<br/>Vercel]
    FE -- "/api/* (rewrite)" --> BE[Backend Spring Boot<br/>Docker trên Render]
    U -. "WebSocket /ws<br/>thông báo" .-> BE
    U -. "tải file qua<br/>presigned URL" .-> S3[(Object storage<br/>S3 API)]
    BE --> DB[(PostgreSQL<br/>Supabase)]
    BE --> R[(Redis<br/>Upstash)]
    BE --> S3
    BE --> FS[face-service<br/>Python, ONNX]
    BE --> LLM[Google Gemini]
```

- **Backend chia theo module nghiệp vụ** (`modules/<tên>`), mỗi module có controller, service, repository riêng và
  một `README.md` mô tả. Module không đọc thẳng bảng của module khác mà gọi service công khai hoặc qua sự kiện Spring.
- **Bảo mật:** JWT trong cookie HttpOnly, phiên lưu trong DB, phân quyền theo quyền chi tiết ở mọi endpoint, giới hạn
  tần suất bằng Redis, mọi bucket file đều private.
- **Dữ liệu:** schema chỉ thay đổi qua Flyway migration; mọi bảng có cột audit và khóa lạc quan.
- **face-service** chỉ nhận ảnh và trả embedding. So khớp, ghi công, lưu ảnh đều ở backend. Trình duyệt không gọi
  thẳng face-service.

Chi tiết hạ tầng: [docs/05-ha-tang-va-cloud.md](docs/05-ha-tang-va-cloud.md). Thiết kế bảng và sơ đồ ERD:
[docs/07-bang-va-ham-dung-chung.md](docs/07-bang-va-ham-dung-chung.md).

## 5. Công nghệ

| Phần | Công nghệ |
|---|---|
| Backend | Java 21, Spring Boot 4.1 (Web, Security, Data JPA, WebSocket), Flyway, MapStruct, springdoc OpenAPI |
| Frontend | Next.js 16 (App Router), React 19, TypeScript, Tailwind CSS 4, shadcn/ui |
| Dữ liệu | PostgreSQL 17, Redis 7, object storage chuẩn S3 (Supabase Storage; MinIO khi chạy local) |
| AI | Python, FastAPI, ONNX Runtime, InsightFace `buffalo_l`; Google Gemini cho hỏi đáp và gợi ý |
| Kiểm thử | JUnit 5, Testcontainers, JaCoCo; Vitest; pytest |
| Hạ tầng | Docker, GitHub Actions, GitHub Container Registry, Render, Vercel, Supabase, Upstash |

## 6. Chạy hệ thống trên máy

**Cần cài:** JDK 21, Node.js 24, Docker Desktop. Python 3 chỉ cần nếu chạy face-service.

```bash
# 1. Clone hai repo cạnh nhau
git clone https://github.com/supermoi2703/hr-workforce-backend.git
git clone https://github.com/supermoi2703/hr-workforce-frontend.git

# 2. Hạ tầng: PostgreSQL (cổng 5433), Redis, Mailpit, MinIO
cd hr-workforce-backend
docker compose up -d

# 3. Backend: tạo file cấu hình cá nhân từ mẫu (đã khớp docker-compose), rồi chạy
cp src/main/resources/application.yaml.example src/main/resources/application.yaml
./mvnw spring-boot:run            # Windows: mvnw.cmd spring-boot:run

# 4. Frontend (cửa sổ khác)
cd ../hr-workforce-frontend
cp .env.example .env.local
npm install
npm run dev
```

| Địa chỉ | Dùng để |
|---|---|
| <http://localhost:3000> | Giao diện web |
| <http://localhost:8080/swagger-ui.html> | Tài liệu API (Swagger) |
| <http://localhost:8025> | Mailpit: xem mail OTP, mail kích hoạt |
| <http://localhost:9001> | MinIO: xem file đã tải lên |

**Dữ liệu mẫu.** Sau khi backend khởi động lần đầu (Flyway đã tạo bảng), chạy
[scripts/dev/demo-accounts.sql](scripts/dev/demo-accounts.sql) để có tài khoản cho từng vai trò, và các file
`scripts/dev/demo-*.sql` khác để có tổ chức, dự án, công, lương mẫu. Dữ liệu demo trên cloud (12 tháng hoạt động của
công ty giả định) dựng theo [scripts/dev/README-demo-cloud.md](scripts/dev/README-demo-cloud.md).

**Tùy chọn:**
- Chấm công khuôn mặt cần chạy face-service, xem [face-service/README.md](face-service/README.md). Không chạy thì API
  khuôn mặt trả `503`, phần còn lại vẫn dùng được.
- Hỏi đáp chính sách và gợi ý phân bổ cần khóa Gemini trong `application.yaml` (mục `app.ai`).
- Chỉ làm giao diện, không chạy backend: đặt `NEXT_PUBLIC_AUTH_MODE=mock` trong `.env.local` của frontend.

## 7. Kiểm thử và CI/CD

```bash
./mvnw verify                                                      # backend: test + báo cáo JaCoCo (cần Docker cho Testcontainers)
npm run lint && npm run typecheck && npm test && npm run build     # frontend
python -m pytest                                                   # face-service (trong thư mục face-service)
```

- Backend có khoảng 200 lớp test, chạy trên PostgreSQL và Redis thật bằng Testcontainers. Frontend có khoảng 80 file
  test Vitest. Độ chính xác của các tính năng AI được đo bằng bộ ca riêng trong [docs/ai-eval/](docs/ai-eval/).
- **CI:** mỗi Pull Request vào `main` ở cả hai repo đều chạy build và test trên GitHub Actions. CI đỏ thì không merge
  được.
- **CD:** merge vào `main` thì backend được đóng gói thành Docker image, đẩy lên GitHub Container Registry, deploy lên
  Render và kiểm tra `/actuator/health`. Frontend được build và deploy lên Vercel sau khi CI xanh.
- Quy trình nhánh, Pull Request và review: [docs/02-quy-trinh-git.md](docs/02-quy-trinh-git.md).

## 8. Tài liệu

Tài liệu viết bằng tiếng Việt, nằm trong [docs/](docs/).

| Tài liệu | Nội dung |
|---|---|
| [00 Tổng quan](docs/00-project-overview.md) | Đề tài, phạm vi, actor, quy trình nghiệp vụ, định hướng AI |
| [01 Quy ước và cấu trúc](docs/01-quy-uoc-du-an-va-cau-truc-file.md) | Quy ước code, cấu trúc thư mục backend và frontend, Definition of Done |
| [02 Quy trình git](docs/02-quy-trinh-git.md) | Đặt tên nhánh, commit, Pull Request, review |
| [03 Dùng AI agent](docs/03-quy-trinh-su-dung-ai-agent.md) | Quy tắc khi dùng AI hỗ trợ viết code |
| [04 Phân công](docs/04-phan-cong-nhiem-vu.md) | Lịch sprint, mốc, phân công module, các quyết định đã chốt |
| [05 Hạ tầng và cloud](docs/05-ha-tang-va-cloud.md) | Môi trường local và cloud, CI/CD, biến môi trường, hạn mức |
| [06 Đặc tả nghiệp vụ](docs/06-dac-ta-phan-vung-va-luong-nghiep-vu.md) | Phân vùng chức năng và luồng nghiệp vụ |
| [07 Bảng và hàm dùng chung](docs/07-bang-va-ham-dung-chung.md) | Thiết kế bảng, sơ đồ ERD, service dùng chung giữa các module |
| [08 Vai trò và phân quyền](docs/08-vai-tro-va-phan-quyen.md) | Vai trò, quyền, phạm vi dữ liệu |
| [policies/](docs/policies/) | Bộ chính sách nội bộ giả định của công ty (nguồn cho hỏi đáp AI) |
| [ai-eval/](docs/ai-eval/) | Bộ ca và kết quả đánh giá các tính năng AI |
| [de-xuat/](docs/de-xuat/) | Đề xuất thiết kế chi tiết cho từng tính năng |

Mỗi module backend có `README.md` riêng trong `src/main/java/com/hrmworkforce/backend/modules/<tên>/`. Tài liệu riêng
của frontend (cách làm một màn hình mới) nằm trong repo
[hr-workforce-frontend/docs](https://github.com/supermoi2703/hr-workforce-frontend/tree/main/docs).

## 9. Nhóm thực hiện

| Thành viên | Phụ trách |
|---|---|
| **Cường** | Nền tảng và hồ sơ nhân sự: khung backend, xác thực, phân quyền, quy trình duyệt, hồ sơ nhân viên, hợp đồng, audit, điều chuyển, hỏi đáp chính sách bằng AI |
| **Trường** | Công và lương: lịch văn phòng, chấm công, dịch vụ khuôn mặt, bảng công và chốt công, nghỉ phép, tiền lương và phiếu lương, môi trường demo |
| **Quang** | Tổ chức, workforce và phân tích: khung frontend, CI, cơ cấu tổ chức, kỹ năng, dự án và phân bổ, thông báo, dashboard, KPI, gợi ý phân bổ bằng AI |

<!-- Giảng viên hướng dẫn: điền tên -->

Thời gian thực hiện: 12/10/2026 – 05/12/2026, chia 4 sprint. Phân công chi tiết:
[docs/04-phan-cong-nhiem-vu.md](docs/04-phan-cong-nhiem-vu.md).

## 10. Giấy phép và lưu ý

- Đây là sản phẩm đồ án. Dữ liệu demo, tên công ty và chính sách nội bộ đều là giả định.
- Model nhận diện khuôn mặt của InsightFace (`buffalo_l`) chỉ được dùng cho **nghiên cứu phi thương mại**.
- Ảnh khuôn mặt tự chụp dùng để đánh giá không được đưa vào repo vì là dữ liệu sinh trắc học.
