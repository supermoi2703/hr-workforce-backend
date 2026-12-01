-- T2: file đính kèm của task. Nội dung file ở kho object (module file, loại TASK_ATTACHMENT); bảng này chỉ nối task với
-- stored_files và chép tên / loại / dung lượng để hiện danh sách mà không đọc chéo bảng của module file.
-- Mỗi file chỉ gắn vào một task. Xóa task (chỉ task vừa tạo nhầm) thì xóa luôn liên kết.

CREATE TABLE work_item_attachments
(
    id                      uuid PRIMARY KEY      DEFAULT uuidv7(),
    work_item_id            uuid         NOT NULL,
    file_id                 uuid         NOT NULL,
    uploaded_by_employee_id uuid,
    file_name               varchar(255) NOT NULL,
    content_type            varchar(100) NOT NULL,
    size_bytes              bigint       NOT NULL,
    created_at              timestamptz  NOT NULL DEFAULT now(),
    updated_at              timestamptz  NOT NULL DEFAULT now(),
    created_by              uuid,
    updated_by              uuid,
    version                 bigint       NOT NULL DEFAULT 0,
    CONSTRAINT fk_work_item_attachments_item FOREIGN KEY (work_item_id) REFERENCES work_items (id) ON DELETE CASCADE,
    CONSTRAINT fk_work_item_attachments_file FOREIGN KEY (file_id) REFERENCES stored_files (id),
    CONSTRAINT fk_work_item_attachments_uploader FOREIGN KEY (uploaded_by_employee_id) REFERENCES employees (id),
    CONSTRAINT uk_work_item_attachments_file UNIQUE (file_id)
);

CREATE INDEX idx_work_item_attachments_item ON work_item_attachments (work_item_id, created_at);
