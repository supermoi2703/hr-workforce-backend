# Module `file` — Lưu trữ file (ảnh chấm công, đính kèm đơn...)

Module này trả lời câu hỏi **"file này nằm ở đâu, của ai, ai được xem?"**. Nội dung file nằm trên **kho object
S3-compatible**, còn bảng `stored_files` chỉ giữ metadata. Module khác lưu `id` của file (ví dụ
`attendance_punches.photo_file_id`), không lưu đường dẫn hay URL.

| Môi trường | Kho object | Ghi chú |
|---|---|---|
| Local | MinIO trong `docker-compose.yml` (service `minio`) | Image Bitnami bản cuối 07/2025 (MinIO đã ngừng phát hành image cộng đồng). Dự phòng: service `rustfs` (profile `rustfs`), cùng cổng và khóa |
| Test | MinIO trong Testcontainers (đổi sang RustFS bằng `rustfs()` nếu cần) | `FileStorageIntegrationTest` |
| Staging/prod | Supabase Storage qua giao thức S3 | Cùng một bản code, chỉ khác cấu hình |

> Quan hệ với module khác:
> - Module khác gọi **`FileService`** (service public). Không gọi `ObjectStorage` hay `StoredFileRepository`.
> - `file` chỉ phụ thuộc `common` và hằng `PermissionCodes.FILE_READ_ALL` (module `user`).
> - Phần nói chuyện với S3 nằm ở `infrastructure/storage`, không chứa nghiệp vụ.

---

## 1. Cấu trúc thư mục

```
infrastructure/storage/
├── ObjectStorage               interface mức thấp: put, presignUpload, presignDownload, head, delete
├── S3ObjectStorage             bản AWS SDK v2 (MinIO/RustFS/Supabase), lỗi kết nối → 503 STORAGE_UNAVAILABLE
├── DisabledObjectStorage       app.storage.enabled=false → mọi thao tác trả 503 (app vẫn chạy)
├── StorageConfig               tạo client S3 + presigner, tự tạo bucket nếu bật create-bucket-if-missing
└── StorageProperties           app.storage.*

modules/file/
├── controller/FileController   /api/files/upload-url, /{id}/complete, /{id}, /{id}/download-url
├── service/FileService         service public: store (backend ghi), luồng presigned, quyền xem
├── entity/StoredFile           bảng stored_files
├── enums/FilePurpose           loại file: thư mục, content type cho phép, dung lượng tối đa, ai được tải lên
├── enums/FileStatus            PENDING → ACTIVE → DELETED
├── repository/StoredFileRepository
└── dto/                        CreateUploadUrlRequest, UploadUrlResponse, DownloadUrlResponse, StoredFileResponse
```

## 2. Thiết kế dữ liệu

### 2.1. Bảng `stored_files`

Migration `V20261019_1__create_stored_files.sql`.

| Cột | Kiểu | Ghi chú |
|---|---|---|
| `id` | uuid (v7) | Module khác tham chiếu bằng cột này |
| `purpose` | varchar(40) | `FilePurpose` |
| `object_key` | varchar(512), unique | Khóa trên kho, xem 2.3 |
| `original_name` | varchar(255) | Tên file người dùng chọn (đã bỏ đường dẫn, ký tự điều khiển); null với file backend tự sinh |
| `content_type` | varchar(100) | Đã chuẩn hóa chữ thường, bỏ tham số (`image/jpeg`) |
| `size_bytes` | bigint > 0 | Với file trình duyệt tải lên: dung lượng đã khai, được ký vào URL và kiểm tra lại khi complete |
| `checksum_sha256` | varchar(64) | Chỉ có khi backend tự ghi |
| `status` | varchar(20) | `PENDING`, `ACTIVE`, `DELETED` |
| `owner_user_id` | uuid | Tài khoản sở hữu; không FK (khác module) |
| `uploaded_at` | timestamptz | Lúc nội dung có trên kho |
| `created_at` … `version` | | Cột chung của `BaseEntity` |

Index: `owner_user_id`; `(status, created_at)` cho job dọn dẹp sau này.
Quyền `file:read-all` thuộc **ADMIN**, **HR** và **HR_COMPANY**. Ảnh chấm công áp dụng thêm quy tắc theo nhân viên trong ảnh.

### 2.2. `FilePurpose`: mỗi loại file một luật

| Giá trị | Thư mục trên kho | Ai tải lên | Content type | Tối đa | Dùng ở |
|---|---|---|---|---|---|
| `CHECKIN_PHOTO` | `attendance/checkin` | Chỉ backend (`FileService.store`) | `image/webp`, `image/jpeg` | 512 KB | Chấm công kiosk (ảnh đã thu nhỏ khoảng 320px) |
| `FACE_ENROLLMENT` | `face/enrollment` | Chỉ backend (`FileService.store`) | `image/webp`, `image/jpeg` | 512 KB | Ảnh mẫu khi HR đăng ký khuôn mặt (ảnh vuông quanh mặt) |
| `LEAVE_ATTACHMENT` | `leave/attachments` | Trình duyệt (presigned URL) | `application/pdf`, `image/jpeg`, `image/png` | 5 MB | Đính kèm đơn từ (giấy khám bệnh...) |
| `ANNOUNCEMENT_COVER` | `announcement/covers` | Trình duyệt (presigned URL) | `image/webp`, `image/jpeg`, `image/png` | 5 MB | Ảnh bìa bài bảng tin (module `announcement`; frontend nén thành WebP trước khi tải) |
| `AVATAR` | `employee/avatars` | Trình duyệt (presigned URL) | `image/webp`, `image/jpeg`, `image/png` | 1 MB | Ảnh đại diện (module `employee`; frontend cắt vuông, thu nhỏ 256px) |
| `TASK_ATTACHMENT` | `project/attachments` | Trình duyệt (presigned URL) | Ảnh (png, jpeg, webp, gif), PDF, Word / Excel / PowerPoint, txt, csv, zip | 10 MB | File đính kèm task (module `project`, tối đa 10 file / task) |

**Hai hàm cho module khác** (không kiểm tra quyền xem: module gọi tự kiểm tra trước, rồi mới truyền file của dữ liệu mà người xem được phép xem):
- `findActive(fileId, purpose)`: file đã tải xong (`ACTIVE`) và đúng mục đích; dùng để xác nhận trước khi gắn file vào dữ liệu của mình. Chủ file nằm trong kết quả (`ownerUserId`) để module gọi tự kiểm tra người tải lên.
- `downloadUrls(fileIds)`: ký link xem (có hạn) cho nhiều file một lần, vd ảnh bìa của cả một trang bài. Kho chưa cấu hình hoặc lỗi thì trả tập rỗng và ghi log, **không ném lỗi**: trang của module gọi vẫn mở, chỉ thiếu ảnh.
- `namedDownloadUrls(fileIds)`: như trên, link kèm `Content-Disposition` theo tên file gốc (ảnh và PDF `inline` để mở
  xem, loại khác `attachment` để tải về đúng tên, kể cả tiếng Việt qua `filename*`).
- `discard(fileId, purpose)`: module gọi bỏ file của mình (vd gỡ đính kèm task): xóa object, đánh dấu `DELETED`. Kho
  lỗi vẫn đánh dấu `DELETED`, object còn lại cho job dọn.

Giới hạn dung lượng là giới hạn kỹ thuật, chỉnh khi có số liệu thật. **Module mới cần lưu file** thì thêm một giá trị
vào `FilePurpose` và cập nhật bảng này. Dự kiến sau này có: `CONTRACT_SCAN` (hợp đồng).

### 2.3. Bucket và khóa object

- **Một bucket private** `hrm-files` cho cả hệ thống. Không bao giờ để public; mọi lượt đọc đi qua presigned URL.
- Khóa object: `<thư mục của purpose>/<yyyy>/<MM>/<dd>/<uuid>.<đuôi>`. Ví dụ
  `attendance/checkin/2026/10/20/0199f1c2-....webp`.
  - Ngày tính theo giờ Việt Nam để dễ tra trên giao diện kho.
  - **Không chứa tên người hay tên file gốc**: khóa xuất hiện trong log và URL, không được lộ dữ liệu cá nhân.
  - UUID ngẫu nhiên, không đoán được.

### 2.4. Vì sao có bảng riêng, không để cột `avatar_url` trong bảng nghiệp vụ

Cách quen thuộc là thêm cột `avatar_url` vào bảng `users`. Cách đó **vẫn đúng** khi file là **công khai** và cả hệ
thống chỉ có một chỗ dùng file (ví dụ bucket public, URL dạng `https://cdn.../avatar.png` dùng mãi được). Hệ thống
này khác ở hai điểm, nên không dùng được cách đó:

**a) File là riêng tư, nên không có URL cố định để lưu.**

- Ảnh khuôn mặt, giấy khám bệnh là dữ liệu cá nhân, nên bucket `hrm-files` để **private**. Ai có link là xem được,
  vì vậy không thể có link vĩnh viễn.
- Mỗi lần xem, backend kiểm tra quyền rồi mới **ký một URL mới có hạn 10 phút** (presigned URL). URL này chứa chữ ký
  và thời điểm hết hạn, sau 10 phút trả 403. Lưu nó vào DB thì 10 phút sau thành link chết.
- Cái cần lưu là **khóa object** (`attendance/checkin/2026/10/20/<uuid>.webp`). Khóa không đổi, và từ khóa backend
  ký được URL mới bất cứ lúc nào.
- Lưu khóa còn giúp **đổi kho mà không sửa dữ liệu**: MinIO lúc local, Supabase lúc deploy, khác host nhưng cùng khóa.
  Nếu lưu URL đầy đủ thì đổi kho phải sửa từng dòng.

**b) Nhiều module cùng cần file, và mỗi file cần nhiều hơn một đường dẫn.**

| Cần gì | Để cột trong từng bảng nghiệp vụ | Bảng `stored_files` |
|---|---|---|
| Khóa, loại file, dung lượng, chủ sở hữu, trạng thái | Lặp 4–5 cột ở chấm công, đơn từ, hợp đồng, ảnh đại diện | Mỗi bảng nghiệp vụ chỉ thêm **một cột** `xxx_file_id` |
| File tải lên **trước** khi có bản ghi nghiệp vụ (chọn đính kèm xong mới bấm "Gửi đơn") | Chưa có dòng `leave_requests` để ghi | File có dòng riêng ở trạng thái `PENDING`, form chỉ gửi `fileId` |
| Kiểm tra quyền xem, ký URL có hạn | Mỗi module tự viết lại | Viết một lần trong `FileService` |
| Dọn file bỏ dở, xóa ảnh hết thời hạn lưu | Quét nhiều bảng | Quét một bảng theo `(status, created_at)` |

`FilePurpose` (2.2) **không phải lý do** tách bảng. Nó là thứ có được nhờ tách bảng: luật của từng loại file được gom
về một chỗ.

**Trong code:** entity `StoredFile` là bắt buộc. Entity nghiệp vụ không có `avatarUrl` + `avatarKey`, mà chỉ có một
trường id:

```java
// AttendanceRecord (dự kiến)
private UUID photoFileId;   // trỏ tới stored_files.id
```

**Đánh đổi:** thêm một bảng, và mỗi lần hiển thị file phải gọi thêm `GET /api/files/{id}/download-url`.

### 2.5. Sơ đồ lớp

```mermaid
classDiagram
    direction LR
    class FileController {
        +createUploadUrl(user, CreateUploadUrlRequest) UploadUrlResponse
        +complete(user, id) StoredFileResponse
        +get(user, id) StoredFileResponse
        +downloadUrl(user, id) DownloadUrlResponse
    }
    class FileService {
        +store(purpose, bytes, contentType, ownerUserId) StoredFileResponse
        +createUploadUrl(user, request) UploadUrlResponse
        +completeUpload(user, id) StoredFileResponse
        +get(user, id) StoredFileResponse
        +createDownloadUrl(user, id) DownloadUrlResponse
    }
    class StoredFileRepository
    class StoredFile {
        FilePurpose purpose
        String objectKey
        String contentType
        long sizeBytes
        FileStatus status
        UUID ownerUserId
    }
    class FilePurpose {
        <<enumeration>>
        CHECKIN_PHOTO
        LEAVE_ATTACHMENT
        +allows(contentType) boolean
    }
    class ObjectStorage {
        <<interface>>
        +put(key, bytes, contentType)
        +presignUpload(key, contentType, length, ttl) PresignedUpload
        +presignDownload(key, ttl) PresignedDownload
        +head(key) Optional~ObjectInfo~
        +delete(key)
    }
    class S3ObjectStorage
    class DisabledObjectStorage
    class AttendanceService {
        <<module khác, dự kiến>>
    }

    FileController --> FileService
    AttendanceService ..> FileService : store(CHECKIN_PHOTO, ...)
    FileService --> StoredFileRepository
    FileService --> ObjectStorage
    StoredFileRepository --> StoredFile
    StoredFile --> FilePurpose
    ObjectStorage <|.. S3ObjectStorage
    ObjectStorage <|.. DisabledObjectStorage
```

## 3. Các luồng chính

### 3.1. Backend tự ghi file (ảnh chấm công)

Dùng khi ảnh đã đi qua backend: kiosk gửi ảnh → backend → `face-service` → backend quyết định lưu
(xem `docs/06` mục B1: khớp cao, hoặc người dùng xác nhận ở vùng nghi ngờ).

```mermaid
sequenceDiagram
    autonumber
    participant K as Kiosk (trình duyệt)
    participant A as AttendanceService (dự kiến)
    participant FS as face-service
    participant F as FileService
    participant S as ObjectStorage (S3)
    participant DB as Postgres

    K->>A: POST ảnh khuôn mặt (kèm mã thiết bị)
    A->>FS: tính embedding, so khớp
    FS-->>A: nhân viên + độ khớp
    alt khớp cao, hoặc người dùng xác nhận "đúng là tôi"
        A->>F: store(CHECKIN_PHOTO, bytes, "image/webp", ownerUserId)
        F->>F: kiểm tra loại + dung lượng, tạo khóa, tính SHA-256
        F->>S: PUT object
        alt kho lỗi
            S-->>F: lỗi
            F-->>A: 503 STORAGE_UNAVAILABLE (không có dòng rác trong DB)
        else OK
            F->>DB: INSERT stored_files (ACTIVE)
            F-->>A: StoredFileResponse (id)
            A->>DB: INSERT attendance_punches (photo_file_id = id)
        end
    else khớp thấp / "không phải tôi"
        A-->>K: không lưu ảnh, camera chạy tiếp
    end
```

**Ghi object trước, ghi DB sau:** kho lỗi thì không có dòng metadata trỏ tới object không tồn tại. Ngược lại, nếu
transaction của nơi gọi rollback sau khi object đã ghi thì object bị mồ côi. Trường hợp này chấp nhận được và job
dọn dẹp sẽ xử lý (mục 6).

### 3.2. Trình duyệt tự tải file lên (presigned URL)

Dùng cho file người dùng chọn (đính kèm đơn). File **không đi qua backend**: tiết kiệm băng thông của Render và
không giữ luồng xử lý của server trong lúc tải.

```mermaid
sequenceDiagram
    autonumber
    participant B as Trình duyệt
    participant C as FileController
    participant F as FileService
    participant S as Kho S3
    participant DB as Postgres

    B->>C: POST /api/files/upload-url {purpose, fileName, contentType, sizeBytes}
    C->>F: createUploadUrl()
    F->>F: purpose cho phép tải lên? loại + dung lượng hợp lệ?
    F->>S: ký URL PUT (Content-Type + Content-Length nằm trong chữ ký, hạn 10 phút)
    F->>DB: INSERT stored_files (PENDING, owner = người gọi)
    C-->>B: 201 {fileId, uploadUrl, method: PUT, headers, expiresAt}
    B->>S: PUT uploadUrl (đúng headers + nội dung file)
    alt sai loại / sai dung lượng / hết hạn
        S-->>B: 403 (chữ ký không khớp)
    else OK
        S-->>B: 200
    end
    B->>C: POST /api/files/{fileId}/complete
    C->>F: completeUpload()
    F->>S: HEAD object
    alt chưa có object / dung lượng khác đã khai
        F-->>B: 409 FILE_UPLOAD_INCOMPLETE
    else khớp
        F->>DB: UPDATE status = ACTIVE, uploaded_at
        F-->>B: 200 {id, status: ACTIVE, ...}
    end
    Note over B,C: Sau đó trình duyệt gửi fileId kèm form nghiệp vụ (vd đơn nghỉ)
```

- `complete` gọi lại khi đã ACTIVE trả kết quả cũ (idempotent), nên trình duyệt có thể thử lại an toàn.
- Chỉ chủ file mới complete được; người khác nhận 404.

### 3.3. Xem / tải file

```mermaid
sequenceDiagram
    autonumber
    participant B as Trình duyệt
    participant F as FileService
    participant S as Kho S3

    B->>F: GET /api/files/{id}/download-url
    F->>F: kiểm quyền xem theo mục đích của file
    alt thiếu quyền / không tồn tại / chưa ACTIVE
        F-->>B: 403 hoặc 404
    else OK
        F->>S: ký URL GET (hạn 10 phút)
        F-->>B: {url, expiresAt}
        B->>S: GET url (dùng làm src của thẻ img hoặc link tải)
    end
```

## 4. API

| Method | Đường dẫn | Quyền | Kết quả |
|---|---|---|---|
| POST | `/api/files/upload-url` | Đăng nhập | 201 `{fileId, uploadUrl, method, headers, expiresAt}`. Lỗi: `400 FILE_UPLOAD_NOT_ALLOWED` (purpose chỉ backend ghi), `400 FILE_TYPE_NOT_ALLOWED`, `400 FILE_TOO_LARGE` |
| POST | `/api/files/{id}/complete` | Chủ file | 200 metadata ACTIVE. Lỗi: `409 FILE_UPLOAD_INCOMPLETE`, `404` |
| GET | `/api/files/{id}` | Theo mục đích file | 200 metadata. Lỗi: `403` hoặc `404` |
| GET | `/api/files/{id}/download-url` | Theo mục đích file | 200 `{url, expiresAt}` (chỉ file ACTIVE). Lỗi: `403` hoặc `404` |

Hai API GET trên dùng quyền chủ file hoặc `file:read-all` cho các mục đích ngoài `CHECKIN_PHOTO`. Chính nhân viên
trong ảnh và HR trong phạm vi dữ liệu được phép xem `CHECKIN_PHOTO`. Ảnh đã được dọn trả `404`. Ảnh còn lưu
ngoài phạm vi người gọi trả `403`.

Mọi API trả `503 STORAGE_UNAVAILABLE` khi kho chưa cấu hình (`app.storage.enabled=false`) hoặc không kết nối được.

**Gọi từ module khác (Java):**

```java
StoredFileResponse photo = fileService.store(FilePurpose.CHECKIN_PHOTO, webpBytes, "image/webp", employeeUserId);
record.setPhotoFileId(photo.id());
```

## 5. Cấu hình và cài đặt

```yaml
app:
  storage:
    enabled: true                     # false → app vẫn chạy, API file trả 503
    endpoint: http://localhost:9000   # backend gọi tới
    public-endpoint:                  # trình duyệt thấy; bỏ trống = endpoint
    region: us-east-1
    access-key: hrm-storage
    secret-key: hrm-storage-secret
    bucket: hrm-files
    path-style: true
    presign-ttl: 10m
    create-bucket-if-missing: true    # chỉ local
```

### 5.1. Local

1. `docker compose up -d` (đã có service `minio`).
2. Thêm khối `app.storage` ở trên vào `application.yaml` (đã có trong `application.yaml.example`).
3. Chạy backend: bucket `hrm-files` tự được tạo. Image Bitnami bản cuối **không có giao diện web** (cổng 9001 không
   lên), xem file bằng lệnh: `docker compose exec minio mc ls --recursive local/hrm-files`.
4. Frontend ở `http://localhost:3000` PUT thẳng lên kho nên kho phải trả header CORS. MinIO mặc định cho mọi origin.
   Nếu dùng RustFS dự phòng (`docker compose stop minio && docker compose --profile rustfs up -d rustfs`) thì origin
   frontend phải có trong `RUSTFS_CORS_ALLOWED_ORIGINS`.

Người không làm tới file có thể để `enabled: false` và không cần chạy service `minio`.

### 5.2. Supabase (staging)

1. Supabase Dashboard → **Storage** → tạo bucket `hrm-files`, **tắt Public**.
2. **Storage → Settings → S3 Connection**: bật kết nối S3, chép **Endpoint** và **Region**, tạo **Access key**.
   Endpoint có dạng `https://<project_ref>.storage.supabase.co/storage/v1/s3`.
3. Đặt biến môi trường trên Render: `APP_STORAGE_ENABLED=true`, `APP_STORAGE_ENDPOINT`, `APP_STORAGE_REGION`,
   `APP_STORAGE_ACCESS_KEY`, `APP_STORAGE_SECRET_KEY`.
4. Khóa S3 của Supabase có **toàn quyền mọi bucket, bỏ qua RLS**: chỉ để ở backend, không bao giờ đưa xuống frontend.

## 6. Lưu giữ và dung lượng

- Job chấm công dọn file `CHECKIN_PHOTO` theo ngày công và `attendance.photo_retention_days`. File đã dọn có trạng
  thái `DELETED`; tham chiếu từ lần chấm được bỏ sau khi xóa object.
- Ước lượng: ảnh khoảng 15 KB × 2 lượt/ngày × 1.000 người × 22 ngày ≈ 660 MB/tháng. Gói Supabase miễn phí có 1 GB,
  nên khi chạy seed lớn trên cloud phải bật thời hạn lưu. Seed không sinh ảnh.
- **Việc còn lại (chưa làm):** job xóa file `PENDING` quá hạn presign (trình duyệt bỏ dở), xóa object mồ côi, chuyển
  `ACTIVE → DELETED` khi hết thời hạn lưu.

## 7. Test

| Test | Cần Docker | Nội dung |
|---|---|---|
| `FileServiceTest` | Không | Khóa object theo giờ VN, SHA-256, chặn sai loại/quá dung lượng mà không đụng kho, PENDING khi xin URL, complete khi thiếu object hoặc sai dung lượng, quyền xem (chủ, `file:read-all`, người khác 404), làm sạch tên file |
| `StoragePropertiesTest` | Không | Tắt thì không cần cấu hình kết nối; bật thì bắt buộc; `public-endpoint` mặc định |
| `FileStorageIntegrationTest` | Có (MinIO + Postgres + Redis) | Presigned PUT thật → complete → presigned GET ra đúng nội dung; PUT sai dung lượng bị kho từ chối và complete trả 409; backend ghi ảnh đăng ký, HR xem được, nhân viên khác 404; purpose chỉ backend ghi bị chặn; chưa đăng nhập 401 |

```bash
./mvnw test -Dtest='FileServiceTest,StoragePropertiesTest'   # không cần Docker
./mvnw test -Dtest=FileStorageIntegrationTest                # cần Docker Desktop đang chạy
```

## 8. Test bằng tay (Swagger hoặc Postman)

1. Đăng nhập lấy access token.
2. `POST /api/files/upload-url` với `{"purpose":"LEAVE_ATTACHMENT","fileName":"a.pdf","contentType":"application/pdf","sizeBytes":<dung lượng thật>}`.
3. Postman: `PUT <uploadUrl>`, tab Body → binary → chọn đúng file đó, thêm header `Content-Type: application/pdf`.
4. `POST /api/files/{fileId}/complete` → `ACTIVE`.
5. `GET /api/files/{fileId}/download-url` → mở `url` trên trình duyệt thấy file.
6. Dùng tài khoản nhân viên khác gọi lại bước 5 → `404`; tài khoản HR → `200`.
