-- =====================================================================
-- Tạo tài khoản Admin đầu tiên (chạy THỦ CÔNG, Flyway không chạy file này)
-- =====================================================================
-- 1. Chạy app ít nhất 1 lần để Flyway tạo bảng và seed role (V2-V4).
-- 2. Tạo BCrypt hash cho mật khẩu (8-72 ký tự, có chữ cái và chữ số):
--      docker run --rm httpd:2.4-alpine htpasswd -nbBC 10 "" "MatKhau123" | tr -d ':\n'
--    Kết quả dạng $2y$10$...  (Spring Security chấp nhận $2a$, $2b$, $2y$)
-- 3. Thay <EMAIL>, <TEN_HIEN_THI>, <BCRYPT_HASH> bên dưới.
--    Giữ nguyên tiền tố {bcrypt} trước hash. Email được lower() tự động (bảng có CHECK email = lower(email)).
-- 4. Chạy:
--      psql -U <db_user> -d hr_workforce -f scripts/sql/create-admin.sql
--
-- KHÔNG commit file này sau khi đã điền hash thật.
-- =====================================================================

BEGIN;

INSERT INTO users (email, display_name, password_hash, status, email_verified_at, password_changed_at)
VALUES (lower('<EMAIL>'), '<TEN_HIEN_THI>', '{bcrypt}<BCRYPT_HASH>', 'ACTIVE', now(), now());

INSERT INTO user_roles (user_id, role_id)
SELECT u.id, r.id
FROM users u
         JOIN roles r ON r.code = 'ADMIN'
WHERE u.email = lower('<EMAIL>');

COMMIT;
