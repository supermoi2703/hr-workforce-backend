-- =====================================================================
-- Tạo USER MẪU để test (chạy THỦ CÔNG, Flyway không chạy file này)
-- CHỈ DÙNG CHO MÔI TRƯỜNG DEV / TEST — KHÔNG chạy trên production.
-- =====================================================================
-- Mật khẩu của MỌI user mẫu: Admin12345
-- (hash bên dưới là của mật khẩu test công khai này, không phải bí mật)
--
-- Chạy:
--      psql -U <db_user> -d hr_workforce -f scripts/sql/seed-sample-users.sql
-- Chạy lại nhiều lần không lỗi (ON CONFLICT DO NOTHING).
-- Xóa toàn bộ user mẫu: xem cuối file.
--
-- Kết quả:
--   1) 3 tài khoản có tên dễ nhớ:
--        hr@test.com        role HR        ACTIVE
--        manager@test.com   role MANAGER   ACTIVE
--        employee@test.com  role EMPLOYEE  ACTIVE
--   2) 50 tài khoản hàng loạt user001@test.com ... user050@test.com:
--        role:   001-005 HR | 006-015 MANAGER | 016-050 EMPLOYEE
--        status: số chia hết cho 10 → LOCKED, 17 → DISABLED, 13 → PENDING, còn lại ACTIVE
-- =====================================================================

BEGIN;

-- ---------- 1) Tài khoản có tên dễ nhớ ----------
INSERT INTO users (email, display_name, password_hash, status, email_verified_at, password_changed_at)
VALUES ('hr@test.com', 'Test HR',
        '{bcrypt}$2a$10$mOUJRls52A4F0SOqNy0xiOFecxhamUzKbUwPiX0.YZrvEDkAjveni', 'ACTIVE', now(), now()),
       ('manager@test.com', 'Test Manager',
        '{bcrypt}$2a$10$mOUJRls52A4F0SOqNy0xiOFecxhamUzKbUwPiX0.YZrvEDkAjveni', 'ACTIVE', now(), now()),
       ('employee@test.com', 'Test Employee',
        '{bcrypt}$2a$10$mOUJRls52A4F0SOqNy0xiOFecxhamUzKbUwPiX0.YZrvEDkAjveni', 'ACTIVE', now(), now())
ON CONFLICT (email) DO NOTHING;

INSERT INTO user_roles (user_id, role_id)
SELECT u.id, r.id
FROM users u
         JOIN roles r ON r.code = CASE u.email
                                      WHEN 'hr@test.com' THEN 'HR'
                                      WHEN 'manager@test.com' THEN 'MANAGER'
                                      WHEN 'employee@test.com' THEN 'EMPLOYEE' END
WHERE u.email IN ('hr@test.com', 'manager@test.com', 'employee@test.com')
ON CONFLICT DO NOTHING;

-- ---------- 2) 50 tài khoản hàng loạt ----------
INSERT INTO users (email, display_name, password_hash, status, email_verified_at, password_changed_at)
SELECT format('user%s@test.com', lpad(i::text, 3, '0')),
       format('Nhân viên %s', lpad(i::text, 3, '0')),
       '{bcrypt}$2a$10$mOUJRls52A4F0SOqNy0xiOFecxhamUzKbUwPiX0.YZrvEDkAjveni',
       CASE
           WHEN i % 10 = 0 THEN 'LOCKED'
           WHEN i % 17 = 0 THEN 'DISABLED'
           WHEN i % 13 = 0 THEN 'PENDING'
           ELSE 'ACTIVE' END,
       now(),
       now()
FROM generate_series(1, 50) AS i
ON CONFLICT (email) DO NOTHING;

INSERT INTO user_roles (user_id, role_id)
SELECT u.id, r.id
FROM users u
         JOIN roles r ON r.code = CASE
                                      WHEN substring(u.email FROM 5 FOR 3)::int <= 5 THEN 'HR'
                                      WHEN substring(u.email FROM 5 FOR 3)::int <= 15 THEN 'MANAGER'
                                      ELSE 'EMPLOYEE' END
WHERE u.email LIKE 'user___@test.com'
ON CONFLICT DO NOTHING;

COMMIT;

-- ---------- Kiểm tra ----------
SELECT r.code AS role, u.status, count(*) AS total
FROM users u
         JOIN user_roles ur ON ur.user_id = u.id
         JOIN roles r ON r.id = ur.role_id
WHERE u.email LIKE '%@test.com'
GROUP BY r.code, u.status
ORDER BY r.code, u.status;

-- ---------- Xóa toàn bộ user mẫu (bỏ comment rồi chạy riêng) ----------
-- user_roles, user_sessions tự xóa theo (ON DELETE CASCADE)
-- DELETE FROM users WHERE email LIKE '%@test.com';
