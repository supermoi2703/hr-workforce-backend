-- =====================================================================================================
-- Tài khoản demo cho các vai trò (docs/04 mục 4.4). CHỈ DÙNG Ở DB LOCAL.
--
-- !!! KHÔNG chạy trên staging / cloud: mật khẩu bên dưới đã công khai trong repo. !!!
--
-- Cách chạy (sau khi app đã khởi động ít nhất một lần để Flyway tạo bảng):
--   * DBeaver / IntelliJ: mở file, chọn kết nối DB local, Execute Script (Alt+X).
--   * psql:   psql -h localhost -U hrm -d hr_workforce -f scripts/dev/demo-accounts.sql
--   * Docker: docker compose exec -T postgres psql -U hrm -d hr_workforce < scripts/dev/demo-accounts.sql
--     (user / DB theo docker-compose.yml; đổi nếu application.yaml của bạn khác)
-- Chạy lại nhiều lần không lỗi: tài khoản / hồ sơ đã có thì bỏ qua.
--
-- | Email                | Role     | Hồ sơ nhân viên                              |
-- |----------------------|----------|----------------------------------------------|
-- | admin@demo.local     | ADMIN    | không có                                     |
-- | hr@demo.local        | HR       | văn phòng demo (HR văn phòng: chỉ thấy VP này)|
-- | hr.company@demo.local| HR + HR_COMPANY | văn phòng demo (thấy toàn công ty) |
-- | manager@demo.local   | MANAGER  | văn phòng demo, team demo                    |
-- | employee@demo.local  | EMPLOYEE | văn phòng demo, team demo (cùng team Manager)|
-- Mật khẩu chung: Password123 (đã ACTIVE, không cần OTP).
--
-- Văn phòng / phòng ban / chức vụ / team là uuid cố định (chưa có bảng tổ chức của Quang):
--   office      00000000-0000-0000-0000-00000000d001
--   department  00000000-0000-0000-0000-00000000d002
--   position    00000000-0000-0000-0000-00000000d003
--   team        00000000-0000-0000-0000-00000000d004
-- Đã có hồ sơ trùng work_email (vd từ seed của Trường) thì chỉ gắn tài khoản vào hồ sơ đó.
-- Test: DemoAccountsScriptTest (chạy script 2 lần, kiểm tra hash khớp Password123).
-- =====================================================================================================

-- 1. Tài khoản (hash = PasswordEncoderFactories.createDelegatingPasswordEncoder().encode("Password123"))
INSERT INTO users (email, password_hash, display_name, status, email_verified_at, password_changed_at)
VALUES ('admin@demo.local', '{bcrypt}$2a$10$l.LnEouUSF4S/q5E4sNtW./KBPf6bDzUabEr5u7C5TdBvlsOgJA22',
        'Demo Admin', 'ACTIVE', now(), now()),
       ('hr@demo.local', '{bcrypt}$2a$10$l.LnEouUSF4S/q5E4sNtW./KBPf6bDzUabEr5u7C5TdBvlsOgJA22',
        'Demo HR', 'ACTIVE', now(), now()),
       ('manager@demo.local', '{bcrypt}$2a$10$l.LnEouUSF4S/q5E4sNtW./KBPf6bDzUabEr5u7C5TdBvlsOgJA22',
        'Demo Manager', 'ACTIVE', now(), now()),
       ('employee@demo.local', '{bcrypt}$2a$10$l.LnEouUSF4S/q5E4sNtW./KBPf6bDzUabEr5u7C5TdBvlsOgJA22',
        'Demo Employee', 'ACTIVE', now(), now()),
       ('hr.company@demo.local', '{bcrypt}$2a$10$l.LnEouUSF4S/q5E4sNtW./KBPf6bDzUabEr5u7C5TdBvlsOgJA22',
        'Demo HR Company', 'ACTIVE', now(), now())
ON CONFLICT (email) DO NOTHING;

-- 2. Role (HR toàn công ty mang cả HR và HR_COMPANY)
INSERT INTO user_roles (user_id, role_id)
SELECT u.id, r.id
FROM (VALUES ('admin@demo.local', 'ADMIN'),
             ('hr@demo.local', 'HR'),
             ('manager@demo.local', 'MANAGER'),
             ('employee@demo.local', 'EMPLOYEE'),
             ('hr.company@demo.local', 'HR'),
             ('hr.company@demo.local', 'HR_COMPANY')) AS demo (email, role_code)
         JOIN users u ON u.email = demo.email
         JOIN roles r ON r.code = demo.role_code
ON CONFLICT DO NOTHING;

-- 3. Hồ sơ tối thiểu (Admin không có hồ sơ). employee_code do DB cấp.
INSERT INTO employees (full_name, work_email, office_id, department_id, team_id, position_id,
                       level, employment_type, status, hire_date)
VALUES ('Demo HR', 'hr@demo.local', '00000000-0000-0000-0000-00000000d001', '00000000-0000-0000-0000-00000000d002',
        NULL, '00000000-0000-0000-0000-00000000d003', 'MIDDLE', 'FULL_TIME', 'ACTIVE', DATE '2025-01-06'),
       ('Demo Manager', 'manager@demo.local', '00000000-0000-0000-0000-00000000d001',
        '00000000-0000-0000-0000-00000000d002', '00000000-0000-0000-0000-00000000d004',
        '00000000-0000-0000-0000-00000000d003', 'LEAD', 'FULL_TIME', 'ACTIVE', DATE '2025-01-06'),
       ('Demo Employee', 'employee@demo.local', '00000000-0000-0000-0000-00000000d001',
        '00000000-0000-0000-0000-00000000d002', '00000000-0000-0000-0000-00000000d004',
        '00000000-0000-0000-0000-00000000d003', 'JUNIOR', 'FULL_TIME', 'ACTIVE', DATE '2025-01-06'),
       ('Demo HR Company', 'hr.company@demo.local', '00000000-0000-0000-0000-00000000d001',
        '00000000-0000-0000-0000-00000000d002', NULL, '00000000-0000-0000-0000-00000000d003', 'SENIOR', 'FULL_TIME',
        'ACTIVE', DATE '2025-01-06')
ON CONFLICT (work_email) DO NOTHING;

-- 4. Gắn tài khoản với hồ sơ cùng email (chỉ khi tài khoản chưa gắn hồ sơ nào)
UPDATE users u
SET employee_id = e.id,
    updated_at  = now()
FROM employees e
WHERE e.work_email = u.email
  AND u.email IN ('hr@demo.local', 'hr.company@demo.local', 'manager@demo.local', 'employee@demo.local')
  AND u.employee_id IS NULL;
