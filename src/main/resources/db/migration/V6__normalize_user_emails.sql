-- Email luôn lưu dạng chữ thường: so sánh citext với tham số varchar từ Hibernate là PHÂN BIỆT hoa thường,
-- nên ứng dụng chuẩn hóa email về chữ thường khi lưu và khi tra cứu. CHECK đảm bảo dữ liệu insert tay cũng đúng.
UPDATE users
SET email = lower(email)
WHERE email <> lower(email);

ALTER TABLE users
    ADD CONSTRAINT ck_users_email_lowercase CHECK (email = lower(email));
