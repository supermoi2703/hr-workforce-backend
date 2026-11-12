-- Bảng tin: loại bài tạo được và ảnh bìa. Hướng dẫn: modules/announcement/README.md.
--
--  * Loại bài (Chính sách, Sự kiện...) trước đây cố định trong code; nay là bảng để HR_COMPANY / Admin tự thêm.
--    Mỗi loại có một tên và một màu nhạt chọn từ danh sách cố định (CHECK). Không xóa loại, chỉ ngừng dùng (active):
--    bài cũ vẫn giữ loại cũ.
--  * Ảnh bìa tham chiếu stored_files (module file); kho riêng tư nên không lưu URL, backend ký link khi trả bài.
--  * Migration riêng (không sửa V20261112_2) để DB đã chạy bản trước không lỗi checksum.

CREATE TABLE announcement_categories
(
    id         uuid PRIMARY KEY     DEFAULT uuidv7(),
    name       varchar(50) NOT NULL,
    color      varchar(20) NOT NULL,
    sort_order int         NOT NULL DEFAULT 0,
    active     boolean     NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    created_by uuid,
    updated_by uuid,
    version    bigint      NOT NULL DEFAULT 0,
    CONSTRAINT ck_announcement_categories_color CHECK (color IN ('SLATE', 'BLUE', 'GREEN', 'AMBER', 'ROSE', 'VIOLET')),
    CONSTRAINT ck_announcement_categories_name CHECK (char_length(btrim(name)) > 0)
);

-- Tên duy nhất, không phân biệt hoa thường
CREATE UNIQUE INDEX uk_announcement_categories_name ON announcement_categories (lower(name));

-- Bốn loại có sẵn (id cố định để script demo và test dùng lại)
INSERT INTO announcement_categories (id, name, color, sort_order)
VALUES ('00000000-0000-0000-0000-00000000c001', 'Chính sách', 'BLUE', 10),
       ('00000000-0000-0000-0000-00000000c002', 'Sự kiện', 'GREEN', 20),
       ('00000000-0000-0000-0000-00000000c003', 'Sức khỏe', 'AMBER', 30),
       ('00000000-0000-0000-0000-00000000c004', 'Khác', 'SLATE', 40);

-- Chuyển cột category (chữ) sang category_id
ALTER TABLE announcements
    ADD COLUMN category_id uuid;

UPDATE announcements
SET category_id = CASE category
                      WHEN 'POLICY' THEN '00000000-0000-0000-0000-00000000c001'::uuid
                      WHEN 'EVENT' THEN '00000000-0000-0000-0000-00000000c002'::uuid
                      WHEN 'HEALTH' THEN '00000000-0000-0000-0000-00000000c003'::uuid
                      ELSE '00000000-0000-0000-0000-00000000c004'::uuid
    END;

ALTER TABLE announcements
    ALTER COLUMN category_id SET NOT NULL,
    ADD CONSTRAINT fk_announcements_category FOREIGN KEY (category_id) REFERENCES announcement_categories (id),
    DROP CONSTRAINT ck_announcements_category,
    DROP COLUMN category;

CREATE INDEX idx_announcements_category ON announcements (category_id);

-- Ảnh bìa (không bắt buộc)
ALTER TABLE announcements
    ADD COLUMN cover_file_id uuid,
    ADD CONSTRAINT fk_announcements_cover_file FOREIGN KEY (cover_file_id) REFERENCES stored_files (id);
