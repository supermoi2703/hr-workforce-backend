-- Tên tiếng Anh tùy chọn cho loại bảng tin. Hướng dẫn: modules/announcement/README.md mục 4.1.
--
--  * Tên loại do HR nhập nên không dịch tự động được. Mỗi loại có thêm một tên tiếng Anh không bắt buộc: giao diện tiếng
--    Anh dùng tên đó, chưa có thì dùng tên tiếng Việt (name, vẫn bắt buộc và duy nhất).
--  * Tên tiếng Anh duy nhất khi có (không phân biệt hoa thường); trống (NULL) thì không ràng buộc.
--  * Migration riêng (không sửa V20261115_2) để DB đã chạy bản trước không lỗi checksum.

ALTER TABLE announcement_categories
    ADD COLUMN name_en varchar(50),
    ADD CONSTRAINT ck_announcement_categories_name_en CHECK (name_en IS NULL OR char_length(btrim(name_en)) > 0);

CREATE UNIQUE INDEX uk_announcement_categories_name_en ON announcement_categories (lower(name_en))
    WHERE name_en IS NOT NULL;

-- Bốn loại có sẵn (id cố định từ V20261115_2)
UPDATE announcement_categories
SET name_en = CASE id
                  WHEN '00000000-0000-0000-0000-00000000c001'::uuid THEN 'Policy'
                  WHEN '00000000-0000-0000-0000-00000000c002'::uuid THEN 'Event'
                  WHEN '00000000-0000-0000-0000-00000000c003'::uuid THEN 'Health'
                  WHEN '00000000-0000-0000-0000-00000000c004'::uuid THEN 'Other'
    END
WHERE id IN ('00000000-0000-0000-0000-00000000c001', '00000000-0000-0000-0000-00000000c002',
             '00000000-0000-0000-0000-00000000c003', '00000000-0000-0000-0000-00000000c004');
