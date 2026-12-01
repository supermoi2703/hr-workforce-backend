-- Ảnh đại diện của hồ sơ: chỉ lưu id file (stored_files), không lưu đường dẫn. Kho private nên link xem được ký mỗi
-- lần đọc (modules/file/README.md mục 2.4).
ALTER TABLE employees
    ADD COLUMN avatar_file_id uuid,
    ADD CONSTRAINT fk_employees_avatar_file FOREIGN KEY (avatar_file_id) REFERENCES stored_files (id);
