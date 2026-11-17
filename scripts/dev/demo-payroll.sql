-- =====================================================================================================
-- Dữ liệu demo để chạy luồng lương (mở kỳ -> chốt -> tính -> gửi duyệt -> duyệt). CHỈ DÙNG Ở DB LOCAL.
--
-- !!! KHÔNG chạy trên staging / cloud: dùng tài khoản demo có mật khẩu công khai trong repo. !!!
--
-- Thứ tự: chạy app một lần (Flyway) -> demo-org.sql -> demo-accounts.sql -> file này.
--   psql: & "C:\Program Files\PostgreSQL\18\bin\psql.exe" -h localhost -U postgres -d hr_workforce -f scripts/dev/demo-payroll.sql
--   (nhập mật khẩu postgres trong application.yaml khi được hỏi; DBeaver: Execute Script cũng được)
-- Chạy lại nhiều lần không lỗi, không nhân đôi. Chỉ đụng tài khoản / hồ sơ @demo.local, văn phòng demo,
-- và kỳ công của THÁNG TRƯỚC (so với ngày chạy). Chạy lại sang tháng mới sẽ tạo thêm dữ liệu cho tháng mới.
--
-- Script tạo:
--   1. hr.company2@demo.local (HR + HR_COMPANY, mật khẩu Password123) có hồ sơ nhân viên; nếu hr.company@demo.local
--      chưa có thì tạo luôn (để có hai người HR toàn công ty: một gửi duyệt, một duyệt).
--   2. Vùng lương I cho văn phòng demo nếu đang trống.
--   3. Hợp đồng chính thức (INDEFINITE) bao trùm tháng trước + mức lương cho 5 người: employee, manager, hr,
--      hr.company, hr.company2 (người đã có hợp đồng bao trùm tháng trước thì giữ nguyên, chỉ bổ sung mức lương nếu thiếu).
--   4. Công tháng trước: mỗi ngày T2-T6 không phải ngày lễ, đủ 1 công (WORK, paid_units = 1).
--   5. Kỳ công tháng trước ở trạng thái LOCKED (khóa bởi hr.company@demo.local).
-- Không tạo người phụ thuộc (tax_dependents mặc định 0 khi không có hồ sơ nhạy cảm).
-- =====================================================================================================

-- 1. Hai tài khoản HR toàn công ty (hash = Password123, giống demo-accounts.sql)
INSERT INTO users (email, password_hash, display_name, status, email_verified_at, password_changed_at)
VALUES ('hr.company@demo.local', '{bcrypt}$2a$10$l.LnEouUSF4S/q5E4sNtW./KBPf6bDzUabEr5u7C5TdBvlsOgJA22',
        'Demo HR Company', 'ACTIVE', now(), now()),
       ('hr.company2@demo.local', '{bcrypt}$2a$10$l.LnEouUSF4S/q5E4sNtW./KBPf6bDzUabEr5u7C5TdBvlsOgJA22',
        'Demo HR Company 2', 'ACTIVE', now(), now())
ON CONFLICT (email) DO NOTHING;

INSERT INTO user_roles (user_id, role_id)
SELECT u.id, r.id
FROM (VALUES ('hr.company@demo.local', 'HR'),
             ('hr.company@demo.local', 'HR_COMPANY'),
             ('hr.company2@demo.local', 'HR'),
             ('hr.company2@demo.local', 'HR_COMPANY')) AS demo (email, role_code)
         JOIN users u ON u.email = demo.email
         JOIN roles r ON r.code = demo.role_code
ON CONFLICT DO NOTHING;

INSERT INTO employees (full_name, work_email, office_id, department_id, team_id, position_id,
                       level, employment_type, status, hire_date)
VALUES ('Demo HR Company', 'hr.company@demo.local', '00000000-0000-0000-0000-00000000d001',
        '00000000-0000-0000-0000-00000000d002', NULL, '00000000-0000-0000-0000-00000000d003', 'SENIOR', 'FULL_TIME',
        'ACTIVE', DATE '2025-01-06'),
       ('Demo HR Company 2', 'hr.company2@demo.local', '00000000-0000-0000-0000-00000000d001',
        '00000000-0000-0000-0000-00000000d002', NULL, '00000000-0000-0000-0000-00000000d003', 'SENIOR', 'FULL_TIME',
        'ACTIVE', DATE '2025-01-06')
ON CONFLICT (work_email) DO NOTHING;

UPDATE users u
SET employee_id = e.id,
    updated_at  = now()
FROM employees e
WHERE e.work_email = u.email
  AND u.email IN ('hr.company@demo.local', 'hr.company2@demo.local')
  AND u.employee_id IS NULL;

-- 2. Vùng lương của văn phòng demo (chỉ khi đang trống)
UPDATE offices
SET min_wage_region = 'I',
    updated_at      = now()
WHERE id = '00000000-0000-0000-0000-00000000d001'
  AND min_wage_region IS NULL;

-- 3. Hợp đồng bao trùm tháng trước. Bỏ qua người đã có hợp đồng giao với tháng trước.
INSERT INTO employment_contracts (employee_id, contract_number, type, start_date, end_date, employment_synced)
SELECT e.id, demo.contract_number, 'INDEFINITE', e.hire_date, NULL, true
FROM (VALUES ('employee@demo.local', 'DEMO-PAY-EMP'),
             ('manager@demo.local', 'DEMO-PAY-MGR'),
             ('hr@demo.local', 'DEMO-PAY-HR'),
             ('hr.company@demo.local', 'DEMO-PAY-HRC'),
             ('hr.company2@demo.local', 'DEMO-PAY-HRC2')) AS demo (email, contract_number)
         JOIN employees e ON e.work_email = demo.email
WHERE e.hire_date <= (date_trunc('month', current_date) - interval '1 month')::date
  AND NOT EXISTS (SELECT 1
                  FROM employment_contracts c
                  WHERE c.employee_id = e.id
                    AND c.start_date <= (date_trunc('month', current_date) - interval '1 day')::date
                    AND (c.end_date IS NULL
                      OR c.end_date >= (date_trunc('month', current_date) - interval '1 month')::date))
ON CONFLICT (contract_number) DO NOTHING;

-- Mức lương cho hợp đồng của 5 người demo đang bao trùm tháng trước mà chưa có mức nào.
INSERT INTO contract_salaries (contract_id, employee_id, effective_from, base_salary, lunch_allowance, other_allowance,
                               insurance_salary, reason)
SELECT c.id, c.employee_id, c.start_date, demo.base_salary, 730000, 0, demo.base_salary, 'Demo payroll'
FROM (VALUES ('employee@demo.local', 15000000),
             ('manager@demo.local', 25000000),
             ('hr@demo.local', 18000000),
             ('hr.company@demo.local', 20000000),
             ('hr.company2@demo.local', 22000000)) AS demo (email, base_salary)
         JOIN employees e ON e.work_email = demo.email
         JOIN employment_contracts c ON c.employee_id = e.id
WHERE c.start_date <= (date_trunc('month', current_date) - interval '1 day')::date
  AND (c.end_date IS NULL OR c.end_date >= (date_trunc('month', current_date) - interval '1 month')::date)
  AND NOT EXISTS (SELECT 1 FROM contract_salaries s WHERE s.contract_id = c.id);

-- 4. Công tháng trước: T2-T6, bỏ ngày lễ (calendar_special_days HOLIDAY chung hoặc của văn phòng người đó).
INSERT INTO timesheet_days (employee_id, work_date, office_id, day_type, status, scheduled_start, scheduled_end,
                            first_in, last_out, worked_minutes, paid_units, paid_units_source, computed_at)
SELECT e.id,
       d::date,
       e.office_id,
       'WORKING_DAY',
       'WORK',
       TIME '08:30',
       TIME '17:30',
       (d::date + TIME '08:30') AT TIME ZONE 'Asia/Ho_Chi_Minh',
       (d::date + TIME '17:30') AT TIME ZONE 'Asia/Ho_Chi_Minh',
       480,
       1,
       'SCAN',
       now()
FROM employees e
         CROSS JOIN generate_series((date_trunc('month', current_date) - interval '1 month')::date,
                                    (date_trunc('month', current_date) - interval '1 day')::date,
                                    interval '1 day') AS d
WHERE e.work_email IN ('employee@demo.local', 'manager@demo.local', 'hr@demo.local', 'hr.company@demo.local',
                       'hr.company2@demo.local')
  AND extract(isodow FROM d) BETWEEN 1 AND 5
  AND d::date >= e.hire_date
  AND NOT EXISTS (SELECT 1
                  FROM calendar_special_days h
                  WHERE h.day = d::date
                    AND h.kind = 'HOLIDAY'
                    AND (h.office_id IS NULL OR h.office_id = e.office_id))
ON CONFLICT (employee_id, work_date) DO NOTHING;

-- 5. Kỳ công tháng trước LOCKED (chưa có dòng thì tạo; đang OPEN thì khóa; đã LOCKED thì giữ nguyên)
INSERT INTO timesheet_periods (period_month, start_date, end_date, status, locked_at, locked_by, lock_summary)
SELECT (date_trunc('month', current_date) - interval '1 month')::date,
       (date_trunc('month', current_date) - interval '1 month')::date,
       (date_trunc('month', current_date) - interval '1 day')::date,
       'LOCKED',
       now(),
       u.id,
       '{"source": "demo-payroll.sql"}'::jsonb
FROM users u
WHERE u.email = 'hr.company@demo.local'
ON CONFLICT (period_month) DO UPDATE
    SET status       = 'LOCKED',
        locked_at    = now(),
        locked_by    = EXCLUDED.locked_by,
        lock_summary = EXCLUDED.lock_summary,
        updated_at   = now()
    WHERE timesheet_periods.status = 'OPEN';
