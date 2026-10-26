-- Metadata của file lưu trên kho object (MinIO khi chạy local, Supabase Storage trên cloud).
-- Nội dung file nằm ở kho object; bảng này giữ khóa object, loại, dung lượng, chủ sở hữu và trạng thái,
-- để module khác tham chiếu file bằng id (ví dụ attendance_records.photo_file_id) thay vì bằng đường dẫn.

CREATE TABLE stored_files
(
    id              uuid PRIMARY KEY      DEFAULT uuidv7(),
    purpose         varchar(40)  NOT NULL,
    object_key      varchar(512) NOT NULL,
    original_name   varchar(255),
    content_type    varchar(100) NOT NULL,
    size_bytes      bigint       NOT NULL,
    checksum_sha256 varchar(64),
    status          varchar(20)  NOT NULL,
    owner_user_id   uuid,
    uploaded_at     timestamptz,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    created_by      uuid,
    updated_by      uuid,
    version         bigint       NOT NULL DEFAULT 0,
    CONSTRAINT uk_stored_files_object_key UNIQUE (object_key),
    CONSTRAINT ck_stored_files_status CHECK (status IN ('PENDING', 'ACTIVE', 'DELETED')),
    CONSTRAINT ck_stored_files_size CHECK (size_bytes > 0)
);

CREATE INDEX idx_stored_files_owner_user_id ON stored_files (owner_user_id);
-- Job dọn file PENDING quá hạn và file hết thời hạn lưu sẽ quét theo (status, created_at).
CREATE INDEX idx_stored_files_status_created_at ON stored_files (status, created_at);

-- Xem/tải file của người khác (HR xem ảnh chấm công, đính kèm đơn). Chủ file luôn xem được file của mình.
INSERT INTO permissions (code, name, description)
VALUES ('file:read-all', 'View all files', 'View and download files uploaded by any user');

-- QUY TẮC (V4): permission mới phải gán cho ADMIN. HR cần xem ảnh chấm công và đính kèm đơn.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code = 'file:read-all'
WHERE r.code IN ('ADMIN', 'HR');
