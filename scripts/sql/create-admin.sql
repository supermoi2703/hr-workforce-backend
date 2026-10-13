-- =====================================================================
-- Tạo tài khoản ADMIN MẪU để test (chạy THỦ CÔNG, Flyway không chạy file này)
-- CHỈ DÙNG CHO MÔI TRƯỜNG DEV / TEST — KHÔNG chạy trên production.
-- =====================================================================
-- Mật khẩu của cả 2 admin: Admin12345
-- (hash bên dưới là của mật khẩu test công khai này, không phải bí mật)
--
-- Chạy (sau khi app đã khởi động ít nhất 1 lần để Flyway tạo bảng + seed role):
--      psql -U <db_user> -d hr_workforce -f scripts/sql/create-admin.sql
-- Chạy lại nhiều lần không lỗi (ON CONFLICT DO NOTHING).
--
-- Kết quả:
--      admin@test.com    role ADMIN   ACTIVE
--      admin2@test.com   role ADMIN   ACTIVE   (để test admin thao tác lên admin khác)
--
-- Admin THẬT cho production: KHÔNG dùng hash mẫu này. Tạo hash riêng
--      PowerShell: docker run --rm httpd:2.4-alpine htpasswd -nbBC 10 '' 'MatKhauRieng'
--      CMD:        docker run --rm httpd:2.4-alpine htpasswd -nbBC 10 "" MatKhauRieng
-- bỏ dấu ':' ở đầu kết quả, ghi '{bcrypt}<hash>' và chạy trên một bản sao file KHÔNG commit.
-- =====================================================================

BEGIN;

INSERT INTO users (email, display_name, password_hash, status, email_verified_at, password_changed_at)
VALUES ('admin@test.com', 'Test Admin',
        '{bcrypt}$2a$10$mOUJRls52A4F0SOqNy0xiOFecxhamUzKbUwPiX0.YZrvEDkAjveni', 'ACTIVE', now(), now()),
       ('admin2@test.com', 'Test Admin 2',
        '{bcrypt}$2a$10$mOUJRls52A4F0SOqNy0xiOFecxhamUzKbUwPiX0.YZrvEDkAjveni', 'ACTIVE', now(), now())
ON CONFLICT (email) DO NOTHING;

INSERT INTO user_roles (user_id, role_id)
SELECT u.id, r.id
FROM users u
         JOIN roles r ON r.code = 'ADMIN'
WHERE u.email IN ('admin@test.com', 'admin2@test.com')
ON CONFLICT DO NOTHING;

COMMIT;

-- ---------- Kiểm tra ----------
SELECT u.email, u.display_name, u.status, r.code AS role
FROM users u
         JOIN user_roles ur ON ur.user_id = u.id
         JOIN roles r ON r.id = ur.role_id
WHERE r.code = 'ADMIN'
ORDER BY u.email;

-- ---------- Xóa 2 admin mẫu (bỏ comment rồi chạy riêng) ----------
-- DELETE FROM users WHERE email IN ('admin@test.com', 'admin2@test.com');
