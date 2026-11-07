-- =====================================================================================================
-- Tài khoản để thử luồng tạo dự án. CHỈ DÙNG Ở DB LOCAL, không phải migration.
--
-- Chạy SAU demo-org-chart.sql. Chạy lại không lỗi. Mật khẩu: Admin12345 (hash công khai của create-admin.sql).
--
-- Vì sao cần: tạo dự án cần là giám đốc hoặc trưởng phòng theo sơ đồ tổ chức, nhưng 2 hồ sơ dưới đây chưa có
-- tài khoản nên không đăng nhập được để thử.
--   thanh.nv@demo-org.local → Nguyễn Văn Thành, trưởng Ban Giám đốc: tạo dự án cho mọi phòng
--   chi.dq@demo-org.local   → Đặng Quỳnh Chi, trưởng phòng Phát triển phần mềm: tạo dự án cho phòng mình
-- Role hệ thống là MANAGER. Quyền tạo dự án đến từ vị trí trên sơ đồ tổ chức, không đến từ role.
-- =====================================================================================================

BEGIN;

INSERT INTO users (email, display_name, password_hash, status, employee_id, email_verified_at, password_changed_at)
SELECT e.work_email, e.full_name,
       '{bcrypt}$2a$10$mOUJRls52A4F0SOqNy0xiOFecxhamUzKbUwPiX0.YZrvEDkAjveni',
       'ACTIVE', e.id, now(), now()
FROM employees e
WHERE e.work_email IN ('thanh.nv@demo-org.local', 'chi.dq@demo-org.local')
  AND NOT EXISTS (SELECT 1 FROM users other WHERE other.employee_id = e.id)
ON CONFLICT (email) DO NOTHING;

INSERT INTO user_roles (user_id, role_id)
SELECT u.id, r.id
FROM users u
         JOIN roles r ON r.code = 'MANAGER'
WHERE u.email IN ('thanh.nv@demo-org.local', 'chi.dq@demo-org.local')
ON CONFLICT DO NOTHING;

COMMIT;
