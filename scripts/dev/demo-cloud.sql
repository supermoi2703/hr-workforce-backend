-- C1 | Dữ liệu demo HR Workforce cho staging.
-- Thứ tự: Flyway đến V20261201.2 → chạy toàn bộ file này. Có thể đã chạy demo-org-chart.sql.
-- Chạy lại cùng tháng giữ các dòng hiện có. Ngày báo cáo tính theo giờ Việt Nam.
-- ID có dạng 00000000-0000-0000-XXXX-…; XXXX:
-- 00c1–00c5: văn phòng, phòng ban, team, chức vụ, hồ sơ gốc theo demo-org-chart.sql.
-- f001 hồ sơ mới, f002 tài khoản, f003 phòng ban, f004 team, f005 chức vụ,
-- f006 danh mục kỹ năng, f007 kỹ năng nhân viên, f008 dự án, f009 thành viên dự án,
-- f00a hợp đồng, f00b lương hợp đồng, f00c công ngày, f00d đơn phép,
-- f00e đơn WFH, f00f kỳ công, f010 OT, f011 kỳ KPI, f012 đánh giá KPI,
-- f013 lượt chấm công, f014 công việc.
--
-- DỌN SEED: sao chép khối A ở dưới và bỏ dấu comment. Dọn dữ liệu do người dùng/API
-- tạo trong buổi demo trước (ví dụ phiên đăng nhập, kỳ lương, phiếu lương, thông báo).
-- Khóa ngoại chặn xóa nếu còn bản ghi tham chiếu. Vùng lương đã điền được giữ lại.
-- Chỉ chạy thêm khối B trong cùng giao dịch nếu các dòng c-prefix do seed này tạo trên DB sạch.
-- Nếu từng chạy org-chart trước, giữ khối B ở dạng comment để bảo toàn cây đó.
--
-- A
-- BEGIN;
-- DELETE FROM kpi_reviews WHERE id::text LIKE '00000000-0000-0000-f012-%';
-- DELETE FROM kpi_periods WHERE id::text LIKE '00000000-0000-0000-f011-%';
-- DELETE FROM overtime_requests WHERE id::text LIKE '00000000-0000-0000-f010-%';
-- DELETE FROM timesheet_periods WHERE id::text LIKE '00000000-0000-0000-f00f-%';
-- DELETE FROM remote_work_requests WHERE id::text LIKE '00000000-0000-0000-f00e-%';
-- DELETE FROM leave_requests WHERE id::text LIKE '00000000-0000-0000-f00d-%';
-- DELETE FROM attendance_punches WHERE id::text LIKE '00000000-0000-0000-f013-%';
-- DELETE FROM timesheet_days WHERE id::text LIKE '00000000-0000-0000-f00c-%';
-- DELETE FROM contract_salaries WHERE id::text LIKE '00000000-0000-0000-f00b-%';
-- DELETE FROM employment_contracts WHERE id::text LIKE '00000000-0000-0000-f00a-%';
-- DELETE FROM work_items WHERE id::text LIKE '00000000-0000-0000-f014-%';
-- DELETE FROM project_members WHERE id::text LIKE '00000000-0000-0000-f009-%';
-- DELETE FROM projects WHERE id::text LIKE '00000000-0000-0000-f008-%';
-- DELETE FROM employee_skills WHERE id::text LIKE '00000000-0000-0000-f007-%';
-- DELETE FROM skills WHERE id::text LIKE '00000000-0000-0000-f006-%';
-- DELETE FROM user_roles WHERE user_id::text LIKE '00000000-0000-0000-f002-%';
-- DELETE FROM users WHERE id::text LIKE '00000000-0000-0000-f002-%';
-- UPDATE departments SET head_employee_id = NULL
-- WHERE id::text LIKE '00000000-0000-0000-f003-%'
--   AND head_employee_id::text LIKE '00000000-0000-0000-f001-%';
-- UPDATE teams SET lead_employee_id = NULL
-- WHERE id::text LIKE '00000000-0000-0000-f004-%'
--   AND lead_employee_id::text LIKE '00000000-0000-0000-f001-%';
-- DELETE FROM employees WHERE id::text LIKE '00000000-0000-0000-f001-%';
-- DELETE FROM teams WHERE id::text LIKE '00000000-0000-0000-f004-%';
-- DELETE FROM departments WHERE id::text LIKE '00000000-0000-0000-f003-%';
-- DELETE FROM positions WHERE id::text LIKE '00000000-0000-0000-f005-%';
--
-- B
-- UPDATE departments SET head_employee_id = NULL
-- WHERE id::text LIKE '00000000-0000-0000-00c2-%'
--   AND head_employee_id::text LIKE '00000000-0000-0000-00c5-%';
-- UPDATE teams SET lead_employee_id = NULL
-- WHERE id::text LIKE '00000000-0000-0000-00c3-%'
--   AND lead_employee_id::text LIKE '00000000-0000-0000-00c5-%';
-- DELETE FROM employees WHERE id::text LIKE '00000000-0000-0000-00c5-%';
-- DELETE FROM teams WHERE id::text LIKE '00000000-0000-0000-00c3-%';
-- DELETE FROM departments WHERE id::text LIKE '00000000-0000-0000-00c2-%';
-- DELETE FROM positions WHERE id::text LIKE '00000000-0000-0000-00c4-%';
-- DELETE FROM offices WHERE id::text LIKE '00000000-0000-0000-00c1-%';
-- Kết thúc giao dịch dọn bằng COMMIT;

BEGIN;

-- ĐỔI HASH NÀY nếu đưa lên môi trường công khai. Có thể đổi riêng hash của ADMIN.
CREATE TEMP TABLE demo_pw ON COMMIT DROP AS
SELECT '{bcrypt}$2a$10$l.LnEouUSF4S/q5E4sNtW./KBPf6bDzUabEr5u7C5TdBvlsOgJA22'::text AS staff,
       '{bcrypt}$2a$10$l.LnEouUSF4S/q5E4sNtW./KBPf6bDzUabEr5u7C5TdBvlsOgJA22'::text AS admin;

SET LOCAL TIME ZONE 'Asia/Ho_Chi_Minh';

SELECT pg_advisory_xact_lock(hashtext('demo-cloud.sql'));

CREATE TEMP TABLE cloud_months ON COMMIT DROP AS
SELECT bounds.month_start, (bounds.month_start + interval '1 month')::date - 1 AS month_end, age
FROM generate_series(0, 3) AS ages(age)
CROSS JOIN LATERAL (
    SELECT (date_trunc('month', current_date) - make_interval(months => age))::date AS month_start
) bounds;

-- Chỉ gán trưởng đơn vị cho các dòng tổ chức được tạo trong lần chạy này.
CREATE TEMP TABLE cloud_new_departments (id uuid PRIMARY KEY) ON COMMIT DROP;
CREATE TEMP TABLE cloud_new_teams (id uuid PRIMARY KEY) ON COMMIT DROP;

-- Nền c1–c4 từ demo-org-chart.sql, tham chiếu bằng mã khi tạo quan hệ.
INSERT INTO offices (id, code, name, city, timezone, min_wage_region)
VALUES ('00000000-0000-0000-00c1-000000000001', 'HN', 'Hà Nội', 'Hà Nội', 'Asia/Ho_Chi_Minh', 'I'),
       ('00000000-0000-0000-00c1-000000000002', 'DN', 'Đà Nẵng', 'Đà Nẵng', 'Asia/Ho_Chi_Minh', 'II'),
       ('00000000-0000-0000-00c1-000000000003', 'HCM', 'Hồ Chí Minh', 'TP. Hồ Chí Minh', 'Asia/Ho_Chi_Minh', 'I')
ON CONFLICT DO NOTHING;

-- Phòng ban. Ban Giám đốc chỉ đánh dấu executive nếu DB chưa có phòng nào là Ban Giám đốc (tối đa một phòng).
WITH inserted AS (
    INSERT INTO departments (id, code, name, is_executive)
    VALUES ('00000000-0000-0000-00c2-000000000001', 'BGD', 'Ban Giám đốc',
            NOT EXISTS (SELECT 1 FROM departments WHERE is_executive)),
           ('00000000-0000-0000-00c2-000000000002', 'HCNS', 'Phòng Hành chính Nhân sự', false),
           ('00000000-0000-0000-00c2-000000000003', 'KT', 'Phòng Kế toán', false),
           ('00000000-0000-0000-00c2-000000000004', 'PTPM', 'Phòng Phát triển phần mềm', false),
           ('00000000-0000-0000-00c2-000000000005', 'KD', 'Phòng Kinh doanh', false),
           ('00000000-0000-0000-f003-000000000001', 'CL-OPS', 'Phòng Vận hành dịch vụ', false)
    ON CONFLICT DO NOTHING
    RETURNING id
)
INSERT INTO cloud_new_departments SELECT id FROM inserted;

UPDATE offices
SET min_wage_region = CASE code WHEN 'DN' THEN 'II' ELSE 'I' END
WHERE code IN ('HN', 'HCM', 'DN') AND min_wage_region IS NULL;

WITH inserted AS (
    INSERT INTO teams (id, code, name, department_id)
    SELECT v.id::uuid, v.code, v.name, d.id
    FROM (VALUES
        ('00000000-0000-0000-00c3-000000000001', 'BACKEND', 'Team Backend', 'PTPM'),
        ('00000000-0000-0000-00c3-000000000002', 'FRONTEND', 'Team Frontend', 'PTPM'),
        ('00000000-0000-0000-00c3-000000000003', 'MOBILE', 'Team Mobile', 'PTPM'),
        ('00000000-0000-0000-00c3-000000000004', 'QA', 'Team Kiểm thử', 'PTPM'),
        ('00000000-0000-0000-00c3-000000000005', 'KD-MB', 'Kinh doanh miền Bắc', 'KD'),
        ('00000000-0000-0000-00c3-000000000006', 'KD-MN', 'Kinh doanh miền Nam', 'KD'),
        ('00000000-0000-0000-f004-000000000001', 'KD-MT', 'Kinh doanh miền Trung', 'KD'),
        ('00000000-0000-0000-f004-000000000002', 'CL-OPS', 'Vận hành nền tảng', 'CL-OPS'),
        ('00000000-0000-0000-f004-000000000003', 'CL-FIN', 'Kế toán vận hành', 'KT')
    ) AS v(id, code, name, department_code)
    JOIN departments d ON d.code = v.department_code
    ON CONFLICT DO NOTHING
    RETURNING id
)
INSERT INTO cloud_new_teams SELECT id FROM inserted;

INSERT INTO positions (id, code, name)
VALUES ('00000000-0000-0000-00c4-000000000001', 'GD', 'Giám đốc'),
       ('00000000-0000-0000-00c4-000000000002', 'PGD', 'Phó giám đốc'),
       ('00000000-0000-0000-00c4-000000000003', 'TP', 'Trưởng phòng'),
       ('00000000-0000-0000-00c4-000000000004', 'TN', 'Trưởng team'),
       ('00000000-0000-0000-00c4-000000000005', 'DEV', 'Lập trình viên'),
       ('00000000-0000-0000-00c4-000000000006', 'QA', 'Kỹ sư kiểm thử'),
       ('00000000-0000-0000-00c4-000000000007', 'HR', 'Chuyên viên nhân sự'),
       ('00000000-0000-0000-00c4-000000000008', 'KTV', 'Kế toán viên'),
       ('00000000-0000-0000-00c4-000000000009', 'SALE', 'Nhân viên kinh doanh'),
       ('00000000-0000-0000-f005-000000000001', 'CL-PM', 'Quản lý dự án'),
       ('00000000-0000-0000-f005-000000000002', 'CL-OPS', 'Chuyên viên vận hành')
ON CONFLICT DO NOTHING;

-- Giữ nguyên hồ sơ c5 nếu đã có. Ba email của seed cũ được đổi khi tạo mới.
WITH original(n, full_name, work_email, office_code, department_code, team_code, position_code, level, status) AS (
VALUES (1, 'Nguyễn Văn Thành', 'thanh.nv@demo-org.local', 'HN', 'BGD', NULL, 'GD', 'PRINCIPAL', 'ACTIVE'),
       (2, 'Trần Thị Mai', 'mai.tt@demo-org.local', 'HN', 'BGD', NULL, 'PGD', 'PRINCIPAL', 'ACTIVE'),
       (3, 'Lê Hoàng Phúc', 'phuc.lh@demo-org.local', 'HCM', 'BGD', NULL, 'PGD', 'PRINCIPAL', 'ACTIVE'),
       -- Hành chính Nhân sự
       (4, 'Phạm Thu Hà', 'ha.pham@demo.local', 'HN', 'HCNS', NULL, 'TP', 'LEAD', 'ACTIVE'),
       (5, 'Đỗ Ngọc Ánh', 'anh.dn@demo-org.local', 'HN', 'HCNS', NULL, 'HR', 'MIDDLE', 'ACTIVE'),
       (6, 'Vũ Thị Nga', 'nga.vt@demo-org.local', 'DN', 'HCNS', NULL, 'HR', 'MIDDLE', 'ACTIVE'),
       (7, 'Bùi Minh Châu', 'chau.bm@demo-org.local', 'HCM', 'HCNS', NULL, 'HR', 'JUNIOR', 'ACTIVE'),
       -- Kế toán (chưa có trưởng phòng)
       (8, 'Hoàng Lan Anh', 'anh.hl@demo-org.local', 'HN', 'KT', NULL, 'KTV', 'SENIOR', 'ACTIVE'),
       (9, 'Ngô Bảo Ngọc', 'ngoc.nb@demo-org.local', 'HCM', 'KT', NULL, 'KTV', 'JUNIOR', 'ACTIVE'),
       -- Phát triển phần mềm
       (10, 'Đặng Quỳnh Chi', 'chi.dq@demo-org.local', 'HN', 'PTPM', NULL, 'TP', 'LEAD', 'ACTIVE'),
       (11, 'Lý Minh Đức', 'duc.lm@demo-org.local', 'DN', 'PTPM', NULL, 'DEV', 'SENIOR', 'ACTIVE'),
       (12, 'Trịnh Thanh Bình', 'binh.trinh@demo.local', 'HN', 'PTPM', 'BACKEND', 'TN', 'LEAD', 'ACTIVE'),
       (13, 'Nguyễn Thị An', 'an.nguyen@demo.local', 'HN', 'PTPM', 'BACKEND', 'DEV', 'JUNIOR', 'ACTIVE'),
       (14, 'Phan Văn Lâm', 'lam.pv@demo-org.local', 'DN', 'PTPM', 'BACKEND', 'DEV', 'MIDDLE', 'ACTIVE'),
       (15, 'Cao Thị Hương', 'huong.ct@demo-org.local', 'HN', 'PTPM', 'BACKEND', 'DEV', 'SENIOR', 'ACTIVE'),
       (16, 'Đinh Quang Huy', 'huy.dq@demo-org.local', 'HCM', 'PTPM', 'BACKEND', 'DEV', 'MIDDLE', 'ACTIVE'),
       (17, 'Mai Tuấn Kiệt', 'kiet.mt@demo-org.local', 'HN', 'PTPM', 'BACKEND', 'DEV', 'FRESHER', 'ACTIVE'),
       (18, 'Tạ Đức Anh', 'anh.td@demo-org.local', 'DN', 'PTPM', 'BACKEND', 'DEV', 'JUNIOR', 'ACTIVE'),
       (19, 'Lương Thùy Dung', 'dung.lt@demo-org.local', 'DN', 'PTPM', 'FRONTEND', 'TN', 'LEAD', 'ACTIVE'),
       (20, 'Hồ Gia Bảo', 'bao.hg@demo-org.local', 'DN', 'PTPM', 'FRONTEND', 'DEV', 'MIDDLE', 'ACTIVE'),
       (21, 'Kiều Minh Tâm', 'tam.km@demo-org.local', 'HN', 'PTPM', 'FRONTEND', 'DEV', 'JUNIOR', 'ACTIVE'),
       (22, 'Âu Dương Khánh', 'khanh.ad@demo-org.local', 'DN', 'PTPM', 'FRONTEND', 'DEV', 'SENIOR', 'ACTIVE'),
       (23, 'Dương Thị Yến', 'yen.dt@demo-org.local', 'HCM', 'PTPM', 'FRONTEND', 'DEV', 'MIDDLE', 'ON_LEAVE'),
       (24, 'Giang Văn Sơn', 'son.gv@demo-org.local', 'HCM', 'PTPM', 'MOBILE', 'DEV', 'SENIOR', 'ACTIVE'),
       (25, 'Ông Thị Lụa', 'lua.ot@demo-org.local', 'HCM', 'PTPM', 'MOBILE', 'DEV', 'JUNIOR', 'ACTIVE'),
       (26, 'Quách Minh Tú', 'tu.qm@demo-org.local', 'DN', 'PTPM', 'MOBILE', 'DEV', 'INTERN', 'ACTIVE'),
       (27, 'Tôn Nữ Hạnh', 'hanh.tn@demo-org.local', 'HN', 'PTPM', 'QA', 'TN', 'LEAD', 'ACTIVE'),
       (28, 'Lâm Văn Em', 'em.lv@demo-org.local', 'HN', 'PTPM', 'QA', 'QA', 'MIDDLE', 'ACTIVE'),
       (29, 'Thái Bảo Trâm', 'tram.tb@demo-org.local', 'DN', 'PTPM', 'QA', 'QA', 'JUNIOR', 'ACTIVE'),
       -- Kinh doanh
       (30, 'Võ Hoàng Nam', 'nam.vh@demo-org.local', 'HCM', 'KD', NULL, 'TP', 'LEAD', 'ACTIVE'),
       (31, 'Châu Ngọc Hân', 'han.cn@demo-org.local', 'HN', 'KD', 'KD-MB', 'TN', 'SENIOR', 'ACTIVE'),
       (32, 'Phùng Thế Vinh', 'vinh.pt@demo-org.local', 'HN', 'KD', 'KD-MB', 'SALE', 'MIDDLE', 'ACTIVE'),
       (33, 'Triệu Mỹ Linh', 'linh.tm@demo-org.local', 'HN', 'KD', 'KD-MB', 'SALE', 'JUNIOR', 'ACTIVE'),
       (34, 'Hà Quốc Toàn', 'toan.hq@demo-org.local', 'HN', 'KD', 'KD-MB', 'SALE', 'MIDDLE', 'ACTIVE'),
       (35, 'Diệp Thanh Tùng', 'tung.dt@demo-org.local', 'HCM', 'KD', 'KD-MN', 'TN', 'SENIOR', 'ACTIVE'),
       (36, 'La Thị Thảo', 'thao.lt@demo-org.local', 'HCM', 'KD', 'KD-MN', 'SALE', 'JUNIOR', 'ACTIVE'),
       (37, 'Văn Minh Khôi', 'khoi.vm@demo-org.local', 'HCM', 'KD', 'KD-MN', 'SALE', 'MIDDLE', 'ACTIVE'),
       (38, 'Ân Thị Huệ', 'hue.at@demo-org.local', 'HCM', 'KD', 'KD-MN', 'SALE', 'FRESHER', 'ACTIVE'),
       (39, 'Đoàn Văn Phú', 'phu.dv@demo-org.local', 'HCM', 'KD', 'KD-MN', 'SALE', 'MIDDLE', 'ACTIVE'),
       -- Đã nghỉ việc: không hiện trên cây, không được đếm
       (40, 'Kha Văn Cựu', 'cuu.kv@demo-org.local', 'HN', 'PTPM', 'BACKEND', 'DEV', 'MIDDLE', 'TERMINATED')
)
INSERT INTO employees (id, full_name, work_email, office_id, department_id, team_id, position_id,
                       level, employment_type, status, hire_date, termination_date)
SELECT ('00000000-0000-0000-00c5-' || lpad(p.n::text, 12, '0'))::uuid,
       p.full_name, p.work_email, o.id, d.id, t.id, pos.id, p.level,
       CASE WHEN p.level = 'INTERN' THEN 'INTERN' ELSE 'FULL_TIME' END,
       p.status, DATE '2024-03-04' + p.n * 17,
       CASE WHEN p.status = 'TERMINATED' THEN DATE '2026-09-30' END
FROM original p
JOIN offices o ON o.code = p.office_code
JOIN departments d ON d.code = p.department_code
JOIN positions pos ON pos.code = p.position_code
LEFT JOIN teams t ON t.code = p.team_code AND t.department_id = d.id
WHERE NOT EXISTS (SELECT 1 FROM employees existing
                  WHERE existing.id = ('00000000-0000-0000-00c5-' || lpad(p.n::text, 12, '0'))::uuid)
ON CONFLICT DO NOTHING;


-- 110 hồ sơ mới. Dùng cùng chỉ số để tên, email và ID ổn định giữa các lần chạy.
WITH offices_plan(code, first_no, headcount, sales_team) AS (
    VALUES ('HN', 1, 42, 'KD-MB'), ('HCM', 43, 42, 'KD-MN'), ('DN', 85, 26, 'KD-MT')
), names AS (
    SELECT ARRAY['Nguyễn', 'Trần', 'Lê', 'Phạm', 'Hoàng', 'Huỳnh', 'Phan', 'Vũ', 'Võ', 'Đặng', 'Bùi',
                 'Đỗ', 'Hồ', 'Ngô', 'Dương', 'Lý', 'Đinh', 'Trịnh', 'Mai'] AS surnames,
           ARRAY['nguyen', 'tran', 'le', 'pham', 'hoang', 'huynh', 'phan', 'vu', 'vo', 'dang', 'bui',
                 'do', 'ho', 'ngo', 'duong', 'ly', 'dinh', 'trinh', 'mai'] AS surname_slugs,
           ARRAY['Minh', 'Ngọc', 'Thanh', 'Gia', 'Khánh', 'Bảo', 'Hoài', 'Hải'] AS middles,
           ARRAY['An', 'Anh', 'Bình', 'Châu', 'Duy', 'Giang', 'Hà', 'Hân', 'Huy', 'Khôi', 'Lan', 'Linh',
                 'Mai', 'Nam', 'Như', 'Phúc', 'Quân', 'Quỳnh', 'Tâm', 'Thảo', 'Trang', 'Tuấn', 'Vy'] AS given_names,
           ARRAY['an', 'anh', 'binh', 'chau', 'duy', 'giang', 'ha', 'han', 'huy', 'khoi', 'lan', 'linh',
                 'mai', 'nam', 'nhu', 'phuc', 'quan', 'quynh', 'tam', 'thao', 'trang', 'tuan', 'vy'] AS given_slugs
), roster AS (
    SELECT plan.*, seq.local_no, plan.first_no + seq.local_no - 1 AS n,
           CASE WHEN seq.local_no = 1 OR (plan.code = 'HN' AND seq.local_no IN (6, 7))
                     OR seq.local_no % 13 = 0 THEN 'HCNS'
                WHEN seq.local_no = 6 AND plan.code = 'DN' THEN 'CL-OPS'
                WHEN seq.local_no % 11 = 0 THEN 'KT'
                WHEN seq.local_no % 7 = 0 THEN 'KD'
                WHEN seq.local_no % 6 = 0 AND seq.local_no > 10 THEN 'CL-OPS'
                ELSE 'PTPM' END AS department_code
    FROM offices_plan plan
    CROSS JOIN LATERAL generate_series(1, plan.headcount) AS seq(local_no)
), profiles AS (
    SELECT r.*,
           CASE department_code WHEN 'KD' THEN sales_team WHEN 'CL-OPS' THEN 'CL-OPS'
                WHEN 'KT' THEN 'CL-FIN'
                WHEN 'PTPM' THEN (ARRAY['BACKEND', 'FRONTEND', 'MOBILE', 'QA'])[1 + r.local_no % 4] END AS team_code,
           CASE WHEN department_code = 'HCNS' THEN 'HR'
                WHEN r.n = 22 THEN 'TN'
                WHEN department_code = 'KT' THEN 'KTV'
                WHEN department_code = 'KD' THEN 'SALE'
                WHEN r.code = 'DN' AND r.local_no = 6 THEN 'TP'
                WHEN department_code = 'CL-OPS' THEN 'CL-OPS'
                WHEN r.local_no IN (2, 8, 9, 10) THEN 'CL-PM'
                WHEN r.local_no % 4 = 3 THEN 'QA'
                ELSE 'DEV' END AS position_code,
           CASE WHEN r.n = 22 OR r.local_no IN (1, 2, 6, 7, 8, 9, 10) THEN 'LEAD'
                WHEN r.local_no = 14 THEN 'INTERN'
                WHEN r.local_no = 15 THEN 'PRINCIPAL'
                ELSE (ARRAY['INTERN', 'FRESHER', 'JUNIOR', 'MIDDLE', 'SENIOR', 'LEAD', 'PRINCIPAL'])
                         [1 + (r.local_no - 1) % 7] END AS level
    FROM roster r
)
INSERT INTO employees (id, full_name, work_email, office_id, department_id, team_id, position_id, level,
                       employment_type, status, hire_date, termination_date)
SELECT ('00000000-0000-0000-f001-' || lpad(p.n::text, 12, '0'))::uuid,
       concat_ws(' ', names.surnames[idx.surname], names.middles[idx.middle], names.given_names[idx.given_name]),
       concat_ws('.', names.surname_slugs[idx.surname], names.given_slugs[idx.given_name], p.n) || '@demo.local',
       o.id, d.id, t.id, pos.id, p.level, CASE WHEN p.level = 'INTERN' THEN 'INTERN' ELSE 'FULL_TIME' END,
       CASE p.local_no WHEN 11 THEN 'ONBOARDING' WHEN 16 THEN 'ON_LEAVE' WHEN 17 THEN 'TERMINATED' ELSE 'ACTIVE' END,
       CASE WHEN p.local_no = 11 OR p.n = 12 THEN prior.month_start + 14 + p.n % 3
            ELSE prior.month_start - 150 - p.n * 5 END,
       CASE WHEN p.local_no = 17 THEN prior.month_start + 4 + p.n % 5 END
FROM profiles p
CROSS JOIN names
JOIN cloud_months prior ON prior.age = 1
CROSS JOIN LATERAL (
    SELECT 1 + p.n % 19 AS surname, 1 + (p.n / 3) % 8 AS middle, 1 + (p.n * 7) % 23 AS given_name
) idx
JOIN offices o ON o.code = p.code
JOIN departments d ON d.code = p.department_code
JOIN positions pos ON pos.code = p.position_code
LEFT JOIN teams t ON t.code = p.team_code AND t.department_id = d.id
WHERE NOT EXISTS (SELECT 1 FROM employees existing
                  WHERE existing.id = ('00000000-0000-0000-f001-' || lpad(p.n::text, 12, '0'))::uuid)
ON CONFLICT DO NOTHING;

CREATE TEMP TABLE cloud_people ON COMMIT DROP AS
SELECT e.*, o.code AS office_code, d.code AS department_code, t.code AS team_code,
       right(e.id::text, 4)::integer
           + CASE WHEN e.id::text LIKE '00000000-0000-0000-f001-%' THEN 40 ELSE 0 END AS n
FROM employees e
JOIN offices o ON o.id = e.office_id AND o.code IN ('HN', 'HCM', 'DN')
JOIN departments d ON d.id = e.department_id
LEFT JOIN teams t ON t.id = e.team_id
WHERE e.id::text LIKE ANY (ARRAY['00000000-0000-0000-00c5-%', '00000000-0000-0000-f001-%']);

-- Quản lý trực tiếp do ứng dụng suy ra từ trưởng team và trưởng phòng.
UPDATE departments d
SET head_employee_id = p.id
FROM (VALUES ('BGD', 1), ('HCNS', 4), ('PTPM', 10), ('KD', 30), ('CL-OPS', 130))
    AS leaders(code, n)
JOIN cloud_people p ON p.n = leaders.n
JOIN cloud_new_departments added ON true
WHERE d.id = added.id AND d.code = leaders.code AND p.department_id = d.id
  AND d.head_employee_id IS NULL AND d.id::text LIKE ANY (
      ARRAY['00000000-0000-0000-00c2-%', '00000000-0000-0000-f003-%']
  );

UPDATE teams t
SET lead_employee_id = p.id
FROM (VALUES ('BACKEND', 12), ('FRONTEND', 19), ('QA', 27), ('KD-MB', 31), ('KD-MN', 35),
             ('KD-MT', 131), ('CL-OPS', 130), ('CL-FIN', 62)) AS leaders(code, n)
JOIN cloud_people p ON p.n = leaders.n
JOIN cloud_new_teams added ON true
WHERE t.id = added.id AND t.code = leaders.code AND p.team_id = t.id
  AND t.lead_employee_id IS NULL AND t.id::text LIKE ANY (
      ARRAY['00000000-0000-0000-00c3-%', '00000000-0000-0000-f004-%']
  );

CREATE TEMP TABLE cloud_accounts ON COMMIT DROP AS
SELECT ('00000000-0000-0000-f002-' || lpad(a.n::text, 12, '0'))::uuid AS id, a.email,
       p.id AS employee_id, coalesce(p.full_name, 'Quản trị hệ thống') AS display_name, a.roles
FROM (VALUES
    ( 1, 'hr.hn@demo.local',             41, ARRAY['HR']),
    ( 2, 'manager.hn@demo.local',        10, ARRAY['MANAGER']),
    ( 3, 'pm.hn@demo.local',             42, ARRAY['MANAGER']),
    ( 4, 'employee1.hn@demo.local',      43, ARRAY['EMPLOYEE']),
    ( 5, 'employee2.hn@demo.local',      44, ARRAY['EMPLOYEE']),
    ( 6, 'hr.hcm@demo.local',            83, ARRAY['HR']),
    ( 7, 'manager.hcm@demo.local',       30, ARRAY['MANAGER']),
    ( 8, 'pm.hcm@demo.local',            84, ARRAY['MANAGER']),
    ( 9, 'employee1.hcm@demo.local',     85, ARRAY['EMPLOYEE']),
    (10, 'employee2.hcm@demo.local',     86, ARRAY['EMPLOYEE']),
    (11, 'hr.dn@demo.local',            125, ARRAY['HR']),
    (12, 'manager.dn@demo.local',       130, ARRAY['MANAGER']),
    (13, 'pm.dn@demo.local',            126, ARRAY['MANAGER']),
    (14, 'employee1.dn@demo.local',     127, ARRAY['EMPLOYEE']),
    (15, 'employee2.dn@demo.local',     128, ARRAY['EMPLOYEE']),
    (16, 'hr.company@demo.local',        46, ARRAY['HR', 'HR_COMPANY']),
    (17, 'hr.approver@demo.local',       47, ARRAY['HR', 'HR_COMPANY']),
    (18, 'admin@demo.local',           NULL, ARRAY['ADMIN'])
) AS a(n, email, person_no, roles)
LEFT JOIN cloud_people p ON p.n = a.person_no
WHERE a.person_no IS NULL OR p.id IS NOT NULL;

-- Chỉ cấp vai trò cho tài khoản vừa tạo để giữ nguyên những quyền đã chỉnh sau lần seed trước.
WITH inserted AS (
    INSERT INTO users (id, email, password_hash, display_name, status, email_verified_at, password_changed_at, employee_id)
    SELECT a.id, a.email, CASE WHEN a.roles = ARRAY['ADMIN'] THEN pw.admin ELSE pw.staff END,
           a.display_name, 'ACTIVE', now(), now(), a.employee_id
    FROM cloud_accounts a CROSS JOIN demo_pw pw
    ON CONFLICT DO NOTHING
    RETURNING id
)
INSERT INTO user_roles (user_id, role_id)
SELECT u.id, r.id
FROM inserted u
JOIN cloud_accounts a ON a.id = u.id
JOIN roles r ON r.code = ANY (a.roles)
ON CONFLICT DO NOTHING;

-- Danh mục từ demo-skills.sql. Chỉ tạo mã chưa có.
WITH catalog(code, name, category) AS (
VALUES ('JAVA', 'Java', 'PROGRAMMING_LANGUAGE'),
       ('KOTLIN', 'Kotlin', 'PROGRAMMING_LANGUAGE'),
       ('JAVASCRIPT', 'JavaScript', 'PROGRAMMING_LANGUAGE'),
       ('TYPESCRIPT', 'TypeScript', 'PROGRAMMING_LANGUAGE'),
       ('PYTHON', 'Python', 'PROGRAMMING_LANGUAGE'),
       ('CSHARP', 'C#', 'PROGRAMMING_LANGUAGE'),
       ('GO', 'Go', 'PROGRAMMING_LANGUAGE'),
       ('PHP', 'PHP', 'PROGRAMMING_LANGUAGE'),
       ('SWIFT', 'Swift', 'PROGRAMMING_LANGUAGE'),
       ('DART', 'Dart', 'PROGRAMMING_LANGUAGE'),
       ('SPRING_BOOT', 'Spring Boot', 'FRAMEWORK'),
       ('HIBERNATE', 'Hibernate / JPA', 'FRAMEWORK'),
       ('REACT', 'React', 'FRAMEWORK'),
       ('NEXTJS', 'Next.js', 'FRAMEWORK'),
       ('ANGULAR', 'Angular', 'FRAMEWORK'),
       ('VUE', 'Vue.js', 'FRAMEWORK'),
       ('NODEJS', 'Node.js', 'FRAMEWORK'),
       ('DOTNET', '.NET', 'FRAMEWORK'),
       ('DJANGO', 'Django', 'FRAMEWORK'),
       ('FLUTTER', 'Flutter', 'FRAMEWORK'),
       ('REACT_NATIVE', 'React Native', 'FRAMEWORK'),
       ('SQL', 'SQL', 'DATABASE'),
       ('POSTGRESQL', 'PostgreSQL', 'DATABASE'),
       ('MYSQL', 'MySQL', 'DATABASE'),
       ('ORACLE_DB', 'Oracle Database', 'DATABASE'),
       ('MONGODB', 'MongoDB', 'DATABASE'),
       ('REDIS', 'Redis', 'DATABASE'),
       ('DOCKER', 'Docker', 'CLOUD_DEVOPS'),
       ('KUBERNETES', 'Kubernetes', 'CLOUD_DEVOPS'),
       ('AWS', 'AWS', 'CLOUD_DEVOPS'),
       ('AZURE', 'Azure', 'CLOUD_DEVOPS'),
       ('GCP', 'Google Cloud', 'CLOUD_DEVOPS'),
       ('CI_CD', 'CI/CD', 'CLOUD_DEVOPS'),
       ('LINUX', 'Linux', 'CLOUD_DEVOPS'),
       ('MANUAL_TESTING', 'Kiểm thử thủ công', 'TESTING'),
       ('AUTOMATION_TESTING', 'Kiểm thử tự động', 'TESTING'),
       ('SELENIUM', 'Selenium', 'TESTING'),
       ('PERFORMANCE_TESTING', 'Kiểm thử hiệu năng', 'TESTING'),
       ('ENGLISH', 'Tiếng Anh', 'FOREIGN_LANGUAGE'),
       ('JAPANESE', 'Tiếng Nhật', 'FOREIGN_LANGUAGE'),
       ('KOREAN', 'Tiếng Hàn', 'FOREIGN_LANGUAGE'),
       ('COMMUNICATION', 'Giao tiếp', 'SOFT_SKILL'),
       ('TEAMWORK', 'Làm việc nhóm', 'SOFT_SKILL'),
       ('LEADERSHIP', 'Lãnh đạo', 'SOFT_SKILL'),
       ('PRESENTATION', 'Thuyết trình', 'SOFT_SKILL'),
       ('BANKING', 'Ngân hàng - tài chính', 'DOMAIN'),
       ('ECOMMERCE', 'Thương mại điện tử', 'DOMAIN'),
       ('HEALTHCARE', 'Y tế', 'DOMAIN'),
       ('AGILE_SCRUM', 'Agile / Scrum', 'OTHER'),
       ('BUSINESS_ANALYSIS', 'Phân tích nghiệp vụ', 'OTHER'),
       ('UI_UX', 'Thiết kế UI/UX', 'OTHER')
)
INSERT INTO skills (id, code, name, category)
SELECT entry.id, c.code, c.name, c.category
FROM catalog c
CROSS JOIN LATERAL (SELECT ('00000000-0000-0000-f006-' || left(md5(c.code), 12))::uuid AS id) entry
WHERE NOT EXISTS (SELECT 1 FROM skills s WHERE s.id = entry.id)
ON CONFLICT (code) DO NOTHING;

INSERT INTO employee_skills (id, employee_id, skill_id, self_level)
SELECT ('00000000-0000-0000-f007-' || left(md5(p.id::text || s.code), 12))::uuid,
       p.id, s.id, 1 + (p.n + chosen.ordinality)::integer % 5
FROM cloud_people p
CROSS JOIN LATERAL unnest(
    CASE p.team_code
        WHEN 'BACKEND' THEN ARRAY['JAVA', 'SPRING_BOOT', 'POSTGRESQL', 'DOCKER']
        WHEN 'FRONTEND' THEN ARRAY['TYPESCRIPT', 'REACT', 'UI_UX', 'NEXTJS']
        WHEN 'MOBILE' THEN ARRAY['KOTLIN', 'FLUTTER', 'SWIFT', 'UI_UX']
        WHEN 'QA' THEN ARRAY['MANUAL_TESTING', 'AUTOMATION_TESTING', 'SELENIUM', 'PERFORMANCE_TESTING']
        WHEN 'CL-OPS' THEN ARRAY['LINUX', 'DOCKER', 'CI_CD', 'KUBERNETES']
        ELSE CASE p.department_code
            WHEN 'PTPM' THEN ARRAY['AGILE_SCRUM', 'BUSINESS_ANALYSIS', 'TEAMWORK', 'LEADERSHIP']
            WHEN 'KT' THEN ARRAY['SQL', 'BANKING', 'ENGLISH', 'TEAMWORK']
            ELSE ARRAY['COMMUNICATION', 'ENGLISH', 'PRESENTATION', 'TEAMWORK'] END
    END
) WITH ORDINALITY AS chosen(code, ordinality)
JOIN skills s ON s.code = chosen.code
WHERE chosen.ordinality <= 2 + p.n % 3
ON CONFLICT DO NOTHING;

-- 4 dự án/văn phòng. PM là vai trò trong project_members, tài khoản PM đăng nhập bằng MANAGER.
CREATE TEMP TABLE cloud_project_plan ON COMMIT DROP AS
SELECT ('00000000-0000-0000-f008-' || lpad(v.n::text, 12, '0'))::uuid AS id, v.*, o.id AS office_id,
       d.id AS department_id, lead.id AS pm_id, d.head_employee_id,
       bounds.month_start AS start_date
FROM (VALUES
    (1,  'CLVINAPAY', 'Cổng thanh toán VinaPay', 'HN', 'PRODUCT', 42),
    (2,  'CLKYC',     'Định danh khách hàng trực tuyến', 'HN', 'FIXED_PRICE', 48),
    (3,  'CLHR',      'Cổng dịch vụ nhân sự nội bộ', 'HN', 'INTERNAL', 49),
    (4,  'CLLEDGER',  'Sổ đối soát giao dịch', 'HN', 'ODC', 50),
    (5,  'CLDELIVERY','Ứng dụng giao hàng nội bộ', 'HCM', 'INTERNAL', 84),
    (6,  'CLMARKET',  'Nền tảng bán lẻ đa kênh', 'HCM', 'PRODUCT', 90),
    (7,  'CLSTOCK',   'Quản lý tồn kho cửa hàng', 'HCM', 'FIXED_PRICE', 91),
    (8,  'CLLOYALTY', 'Chương trình khách hàng thân thiết', 'HCM', 'TIME_AND_MATERIAL', 92),
    (9,  'CLBOOKING', 'Cổng đặt lịch khám An Tâm', 'DN', 'PRODUCT', 126),
    (10, 'CLFLEET',   'Điều phối đội xe miền Trung', 'DN', 'FIXED_PRICE', 132),
    (11, 'CLENERGY',  'Giám sát năng lượng tòa nhà', 'DN', 'ODC', 133),
    (12, 'CLSUPPORT', 'Trung tâm hỗ trợ khách hàng', 'DN', 'INTERNAL', 134)
) AS v(n, code, name, office_code, type, pm_no)
JOIN offices o ON o.code = v.office_code
JOIN departments d ON d.code = 'PTPM'
JOIN cloud_people lead ON lead.n = v.pm_no AND lead.office_id = o.id
JOIN cloud_months bounds ON bounds.age = 3;

INSERT INTO projects (id, code, name, type, billable, owner_department_id, office_id, start_date, appointed_by_employee_id, next_task_no)
SELECT id, code, name, type, type IN ('FIXED_PRICE', 'ODC', 'TIME_AND_MATERIAL'),
       department_id, office_id, start_date, head_employee_id, 150
FROM cloud_project_plan
ON CONFLICT DO NOTHING;

WITH assignments AS (
    SELECT plan.id AS project_id, p.id AS employee_id, 'PM' AS role,
           50 AS allocation_percent, greatest(plan.start_date, p.hire_date) AS from_date
    FROM cloud_project_plan plan JOIN cloud_people p ON p.id = plan.pm_id

    UNION ALL

    SELECT plan.id, p.id, 'MEMBER', 30 + 5 * (p.n % 15), greatest(plan.start_date, p.hire_date)
    FROM cloud_people p
    JOIN cloud_project_plan plan ON plan.office_id = p.office_id AND (plan.n - 1) % 4 = p.n % 4
    WHERE p.status IN ('ACTIVE', 'ON_LEAVE') AND p.n % 11 <> 0
      AND NOT EXISTS (SELECT 1 FROM cloud_project_plan pm WHERE pm.pm_id = p.id)

    UNION ALL

    -- Hai PM có thêm phân bổ 70% để màn hình nguồn lực có ca vượt 100%.
    SELECT plan.id, p.id, 'MEMBER', 70, greatest(plan.start_date, p.hire_date)
    FROM (VALUES (2, 42), (6, 84)) AS extra(project_no, person_no)
    JOIN cloud_project_plan plan ON plan.n = extra.project_no
    JOIN cloud_people p ON p.n = extra.person_no
)
INSERT INTO project_members (id, project_id, employee_id, role, allocation_percent, from_date)
SELECT ('00000000-0000-0000-f009-' || left(md5(a.project_id::text || a.employee_id::text), 12))::uuid,
       a.project_id, a.employee_id, a.role, a.allocation_percent, a.from_date
FROM assignments a
JOIN cloud_project_plan plan ON plan.id = a.project_id
JOIN projects p ON p.id = plan.id AND p.code = plan.code
ON CONFLICT DO NOTHING;

-- Dashboard nguồn lực tính từ việc còn lại. Giữ số task seed dưới next_task_no của dự án.
INSERT INTO work_items (id, project_id, number, task_key, title, status, assignee_employee_id,
                        reporter_employee_id, planned_start_date, due_date, estimate_minutes, remaining_minutes,
                        work_category_id)
SELECT ('00000000-0000-0000-f014-' || left(md5(pm.id::text), 12))::uuid,
       plan.id, p.n, plan.code || '-' || p.n,
       CASE WHEN load.overbooked THEN 'Tích hợp và chạy thử luồng nghiệp vụ'
            WHEN pm.role = 'PM' THEN 'Rà soát yêu cầu và kế hoạch bàn giao'
            ELSE (ARRAY['Rà soát luồng nghiệp vụ', 'Bổ sung API báo cáo', 'Chuẩn hóa màn hình tra cứu',
                        'Kiểm thử luồng bàn giao'])[1 + p.n % 4] END,
       'TODO', p.id, plan.pm_id, week.monday,
       week.monday + CASE WHEN load.overbooked THEN 0 ELSE 4 END, load.minutes, load.minutes, category.id
FROM cloud_project_plan plan
JOIN project_members pm ON pm.project_id = plan.id AND pm.id::text LIKE '00000000-0000-0000-f009-%'
JOIN cloud_people p ON p.id = pm.employee_id AND p.status = 'ACTIVE'
CROSS JOIN LATERAL (SELECT date_trunc('week', current_date)::date + 7 AS monday) week
CROSS JOIN LATERAL (
    SELECT p.n IN (42, 84) AS overbooked, CASE WHEN p.n IN (42, 84) THEN 600 ELSE 240 + 30 * (p.n % 10) END AS minutes
) load
LEFT JOIN work_categories category ON category.code = CASE WHEN pm.role = 'PM' THEN 'REQUIREMENT' ELSE 'API' END
ON CONFLICT DO NOTHING;

-- Phủ các khoảng làm việc chưa có hợp đồng. Hợp đồng đã có giữ nguyên.
WITH coverage AS (
    SELECT p.*, daterange(p.hire_date, p.termination_date, '[]') AS employed,
           coalesce((SELECT range_agg(daterange(c.start_date, c.end_date, '[]'))
                     FROM employment_contracts c WHERE c.employee_id = p.id), '{}'::datemultirange) AS covered
    FROM cloud_people p
)
INSERT INTO employment_contracts (id, employee_id, contract_number, type, start_date, end_date, employment_synced)
SELECT ('00000000-0000-0000-f00a-' || to_char(lower(gap), 'YYYYMMDD') || lpad(p.n::text, 4, '0'))::uuid,
       p.id, 'CL-' || p.n || '-' || to_char(lower(gap), 'YYYYMMDD'),
       CASE WHEN p.employment_type = 'INTERN' THEN 'INTERNSHIP'
            WHEN upper_inf(gap) THEN 'INDEFINITE' ELSE 'FIXED_TERM' END,
       lower(gap), upper(gap) - 1, true
FROM coverage p
CROSS JOIN LATERAL unnest(datemultirange(p.employed) - p.covered) AS gaps(gap)
ON CONFLICT DO NOTHING;

INSERT INTO contract_salaries (id, contract_id, employee_id, effective_from, base_salary, insurance_salary, reason)
SELECT ('00000000-0000-0000-f00b-' || left(md5(c.id::text), 12))::uuid,
       c.id, p.id, c.start_date, pay.amount,
       CASE WHEN c.type = 'INTERNSHIP' THEN 0 ELSE pay.amount END, 'Lương hợp đồng demo theo bậc'
FROM cloud_people p JOIN employment_contracts c ON c.employee_id = p.id
CROSS JOIN LATERAL (
    SELECT round((CASE p.level WHEN 'INTERN' THEN 6000000 WHEN 'FRESHER' THEN 9000000
                WHEN 'JUNIOR' THEN 12000000 WHEN 'MIDDLE' THEN 20000000 WHEN 'SENIOR' THEN 30000000
                WHEN 'LEAD' THEN 40000000 WHEN 'PRINCIPAL' THEN 50000000 END)::numeric
                * (90 + p.n % 21) / 100.0) AS amount
) pay
WHERE c.id::text LIKE '00000000-0000-0000-f00a-%'
  AND NOT EXISTS (SELECT 1 FROM contract_salaries s WHERE s.contract_id = c.id)
ON CONFLICT DO NOTHING;

-- Lịch giống dịch vụ calendar. Bỏ EVENT khi xét ngày nghỉ, ưu tiên cấu hình riêng của văn phòng.
CREATE TEMP TABLE cloud_calendar ON COMMIT DROP AS
SELECT o.id AS office_id, o.timezone, days.day::date AS work_date, m.month_start, m.age,
       policy.value::time AS starts_at
FROM offices o
CROSS JOIN cloud_months m
CROSS JOIN LATERAL generate_series(m.month_start, m.month_end, interval '1 day') AS days(day)
CROSS JOIN LATERAL (
    SELECT value FROM policy_values
    WHERE policy_key = 'calendar.work_start' AND valid_from <= days.day::date
      AND (office_id = o.id OR office_id IS NULL)
    ORDER BY (office_id IS NOT NULL) DESC, valid_from DESC
    LIMIT 1
) policy
LEFT JOIN LATERAL (
    SELECT kind FROM calendar_special_days
    WHERE day = days.day::date AND kind IN ('HOLIDAY', 'WORKDAY')
      AND (office_id = o.id OR office_id IS NULL)
    ORDER BY (office_id IS NOT NULL) DESC
    LIMIT 1
) special ON true
WHERE o.code IN ('HN', 'HCM', 'DN')
  AND coalesce(special.kind = 'WORKDAY', extract(isodow FROM days.day) BETWEEN 1 AND 5);

CREATE TEMP TABLE cloud_days ON COMMIT DROP AS
SELECT p.id AS employee_id, p.n, c.office_id, c.timezone, c.work_date, c.month_start, c.age,
       coalesce(shift.start_time, c.starts_at) AS starts_at,
       coalesce(shift.start_time, c.starts_at) + interval '9 hours' AS ends_at,
       to_char(c.work_date, 'YYYYMMDD') || lpad(p.n::text, 4, '0') AS day_key,
       CASE WHEN mix.slot < 5 THEN 'LATE'
            WHEN mix.slot < 7 THEN 'MISSING_OUT'
            WHEN mix.slot < 10 THEN CASE WHEN p.n % 4 = 0 THEN 'LEAVE_UNPAID' ELSE 'LEAVE_PAID' END
            WHEN mix.slot < 15 AND p.employment_type = 'FULL_TIME' THEN 'REMOTE'
            ELSE 'WORK' END AS status
FROM cloud_people p
JOIN cloud_calendar c ON c.office_id = p.office_id AND c.work_date >= p.hire_date
    AND (p.termination_date IS NULL OR c.work_date <= p.termination_date)
LEFT JOIN LATERAL (
    SELECT s.start_time FROM employee_work_schedules s
    WHERE s.employee_id = p.id AND s.office_id = c.office_id AND s.effective_from <= c.work_date
      AND (s.effective_to IS NULL OR s.effective_to > c.work_date)
    ORDER BY s.effective_from DESC LIMIT 1
) shift ON true
CROSS JOIN LATERAL (
    SELECT (hashtext(p.id::text || to_char(c.work_date, 'YYYYMMDD'))::bigint & 2147483647) % 100 AS slot
) mix
WHERE c.work_date < current_date;

CREATE TEMP TABLE cloud_overtime ON COMMIT DROP AS
WITH candidates AS (
    SELECT d.*, row_number() OVER (PARTITION BY d.employee_id ORDER BY d.work_date) AS day_rank
    FROM cloud_days d WHERE d.age = 1 AND d.status = 'WORK' AND d.n % 9 = 0
)
SELECT c.day_key, c.employee_id, c.work_date, hours.minutes,
       (c.work_date + c.ends_at) AT TIME ZONE c.timezone AS start_at,
       (c.work_date + c.ends_at + make_interval(mins => hours.minutes)) AT TIME ZONE c.timezone AS end_at
FROM candidates c
CROSS JOIN LATERAL (SELECT 60 + 30 * ((c.n + c.day_rank)::integer % 3) AS minutes) hours
WHERE c.day_rank <= 1 + (c.n / 9) % 3;

INSERT INTO timesheet_days (id, employee_id, work_date, office_id, day_type, status, scheduled_start, scheduled_end,
                            first_in, last_out, late_minutes, worked_minutes, paid_units, paid_units_source,
                            computed_at, leave_part, leave_type_code, remote_part, outside_office)
SELECT ('00000000-0000-0000-f00c-' || d.day_key)::uuid, d.employee_id, d.work_date,
       d.office_id, 'WORKING_DAY', d.status,
       CASE WHEN d.status NOT IN ('LEAVE_PAID', 'LEAVE_UNPAID') THEN d.starts_at END,
       CASE WHEN d.status NOT IN ('LEAVE_PAID', 'LEAVE_UNPAID') THEN d.ends_at END,
       CASE WHEN d.status NOT IN ('LEAVE_PAID', 'LEAVE_UNPAID')
            THEN (d.work_date + d.starts_at + make_interval(mins => late.minutes)) AT TIME ZONE d.timezone END,
       CASE WHEN d.status IN ('WORK', 'LATE', 'REMOTE')
            THEN coalesce(ot.end_at, (d.work_date + d.ends_at) AT TIME ZONE d.timezone) END,
       late.minutes,
       CASE WHEN d.status IN ('WORK', 'LATE', 'REMOTE') THEN 480 - late.minutes + coalesce(ot.minutes, 0) ELSE 0 END,
       CASE d.status WHEN 'MISSING_OUT' THEN NULL WHEN 'LEAVE_UNPAID' THEN 0
            WHEN 'LATE' THEN round((480 - late.minutes) / 480.0, 1) ELSE 1 END,
       'SCAN', now(),
       CASE WHEN d.status IN ('LEAVE_PAID', 'LEAVE_UNPAID') THEN 'FULL_DAY' END,
       CASE d.status WHEN 'LEAVE_PAID' THEN 'PERSONAL_PAID' WHEN 'LEAVE_UNPAID' THEN 'UNPAID' END,
       CASE WHEN d.status = 'REMOTE' THEN 'FULL_DAY' END, false
FROM cloud_days d
LEFT JOIN cloud_overtime ot ON ot.day_key = d.day_key
CROSS JOIN LATERAL (
    SELECT CASE WHEN d.status = 'LATE' THEN 5 + (d.n + extract(day FROM d.work_date)::integer) % 41 ELSE 0 END
           AS minutes
) late
ON CONFLICT DO NOTHING;

-- Kỳ OPEN tính lại công từ lượt quét và đơn đã duyệt khi mở giao diện.
INSERT INTO attendance_punches (id, employee_id, office_id, work_date, punched_at, source, created_at)
SELECT ('00000000-0000-0000-f013-' || left(md5(t.id::text || punch.slot), 12))::uuid,
       t.employee_id, t.office_id, t.work_date, punch.occurred_at,
       CASE WHEN t.status = 'REMOTE' THEN 'WEB' ELSE 'KIOSK' END, punch.occurred_at
FROM cloud_days d JOIN timesheet_days t ON t.id = ('00000000-0000-0000-f00c-' || d.day_key)::uuid
CROSS JOIN LATERAL (VALUES ('IN', t.first_in), ('OUT', t.last_out)) AS punch(slot, occurred_at)
WHERE punch.occurred_at IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM attendance_punches existing
                  WHERE existing.employee_id = t.employee_id AND existing.work_date = t.work_date
                    AND existing.id::text NOT LIKE '00000000-0000-0000-f013-%')
ON CONFLICT DO NOTHING;

INSERT INTO leave_requests (id, employee_id, leave_type_code, start_date, end_date, part, days, reason,
                            status, decided_at, created_at)
SELECT ('00000000-0000-0000-f00d-' || d.day_key)::uuid, t.employee_id, t.leave_type_code,
       t.work_date, t.work_date, 'FULL_DAY', 1, 'Việc cá nhân', 'APPROVED',
       (t.work_date - 1 + time '15:00') AT TIME ZONE d.timezone,
       (t.work_date - 3 + time '09:00') AT TIME ZONE d.timezone
FROM cloud_days d JOIN timesheet_days t ON t.id = ('00000000-0000-0000-f00c-' || d.day_key)::uuid
WHERE t.status IN ('LEAVE_PAID', 'LEAVE_UNPAID')
  AND NOT EXISTS (
      SELECT 1 FROM leave_requests l WHERE l.employee_id = t.employee_id AND l.status = 'APPROVED'
      AND t.work_date BETWEEN l.start_date AND l.end_date
  )
ON CONFLICT DO NOTHING;

INSERT INTO remote_work_requests (id, employee_id, work_date, part, reason_code, detail, status, decided_at, created_at)
SELECT ('00000000-0000-0000-f00e-' || d.day_key)::uuid, t.employee_id, t.work_date, 'FULL_DAY', 'WORK_REQUIRED',
       'Làm việc từ xa theo kế hoạch của nhóm', 'APPROVED',
       (t.work_date - 1 + time '15:00') AT TIME ZONE d.timezone,
       (t.work_date - 3 + time '09:00') AT TIME ZONE d.timezone
FROM cloud_days d JOIN timesheet_days t ON t.id = ('00000000-0000-0000-f00c-' || d.day_key)::uuid
WHERE t.status = 'REMOTE'
  AND NOT EXISTS (
      SELECT 1 FROM remote_work_requests r WHERE r.employee_id = t.employee_id AND r.work_date = t.work_date
      AND r.status = 'APPROVED'
  )
ON CONFLICT DO NOTHING;

-- Schema có một kỳ công chung cho mỗi tháng. Chỉ thêm tháng chưa có.
CREATE TEMP TABLE cloud_period_actor ON COMMIT DROP AS
SELECT u.id
FROM cloud_accounts a
JOIN users u ON u.id = a.id AND u.email = a.email AND u.employee_id = a.employee_id
JOIN user_roles ur ON ur.user_id = u.id
JOIN roles r ON r.id = ur.role_id AND r.code = 'HR_COMPANY'
WHERE a.email IN ('hr.company@demo.local', 'hr.approver@demo.local') AND u.status = 'ACTIVE'
ORDER BY a.id
LIMIT 1;

INSERT INTO timesheet_periods (id, period_month, start_date, end_date, status, locked_at, locked_by, lock_summary)
SELECT ('00000000-0000-0000-f00f-' || to_char(m.month_start, 'YYYYMMDD') || '0000')::uuid,
       m.month_start, m.month_start, m.month_end,
       CASE WHEN m.age = 0 THEN 'OPEN' ELSE 'LOCKED' END,
       CASE WHEN m.age <> 0 THEN now() END, CASE WHEN m.age <> 0 THEN actor.id END,
       CASE WHEN m.age <> 0 THEN '{"source":"demo-cloud.sql"}'::jsonb END
FROM cloud_months m
LEFT JOIN cloud_period_actor actor ON true
WHERE m.age = 0 OR actor.id IS NOT NULL
ON CONFLICT DO NOTHING;

-- SETTLED là OT đã duyệt và chốt phút được trả, dùng được khi tính lương.
INSERT INTO overtime_requests (id, employee_id, work_date, start_at, end_at, kind, status, reason,
                               requested_by_employee_id, responded_at, paid_minutes_normal,
                               day_type, settled_at, created_at)
SELECT ('00000000-0000-0000-f010-' || ot.day_key)::uuid, ot.employee_id, ot.work_date,
       ot.start_at, ot.end_at, 'CLAIMED', 'SETTLED', 'Hoàn tất công việc theo tiến độ dự án',
       ot.employee_id, ot.end_at + interval '30 minutes', ot.minutes,
       'WORKING_DAY', ot.end_at + interval '1 hour', ot.end_at
FROM cloud_overtime ot
JOIN timesheet_days t ON t.id = ('00000000-0000-0000-f00c-' || ot.day_key)::uuid AND t.last_out = ot.end_at
WHERE NOT EXISTS (
    SELECT 1 FROM overtime_requests existing WHERE existing.employee_id = ot.employee_id
      AND existing.work_date = ot.work_date
)
ON CONFLICT DO NOTHING;

INSERT INTO kpi_periods (id, period_month, status, review_started_at, review_started_by, computed_at)
SELECT ('00000000-0000-0000-f011-' || to_char(m.month_start, 'YYYYMMDD') || '0000')::uuid,
       m.month_start, 'REVIEW', now(), actor.id, now()
FROM cloud_months m CROSS JOIN cloud_period_actor actor
WHERE m.age = 1
ON CONFLICT DO NOTHING;

WITH attendance AS (
    SELECT p.id, p.n, p.office_id, m.month_start, p.hire_date >= m.month_start AS first_month,
           sum(t.paid_units) AS paid_units,
           (SELECT count(*) FROM cloud_calendar c WHERE c.office_id = p.office_id AND c.age = 1) AS standard_days,
           coalesce(nullif(tl.lead_employee_id, p.id), nullif(dp.head_employee_id, p.id)) AS manager_id
    FROM cloud_people p
    JOIN cloud_months m ON m.age = 1
    JOIN timesheet_days t ON t.employee_id = p.id AND t.work_date BETWEEN m.month_start AND m.month_end
        AND t.day_type = 'WORKING_DAY'
    JOIN departments dp ON dp.id = p.department_id
    LEFT JOIN teams tl ON tl.id = p.team_id
    GROUP BY p.id, p.n, p.office_id, p.hire_date, m.month_start, tl.lead_employee_id, dp.head_employee_id
), ranked AS (
    SELECT a.*,
           row_number() OVER (PARTITION BY office_id ORDER BY first_month, md5('kpi' || id::text)) AS kpi_rank,
           count(*) OVER (PARTITION BY office_id) AS office_size
    FROM attendance a
)
INSERT INTO kpi_reviews (id, period_id, employee_id, office_id, status, paid_units, standard_days, attendance_ratio,
                         machine_coefficient, computed_at, locked_by_employee_id, locked_at)
SELECT ('00000000-0000-0000-f012-' || to_char(p.month_start, 'YYYYMMDD') || lpad(p.n::text, 4, '0'))::uuid,
       k.id, p.id, p.office_id, CASE WHEN flags.locked THEN 'LOCKED' ELSE 'IN_REVIEW' END,
       coalesce(p.paid_units, 0), p.standard_days, coalesce(p.paid_units, 0) / nullif(p.standard_days, 0),
       (80 + (p.n * 17) % 41) / 100.0, now(),
       CASE WHEN flags.locked THEN p.manager_id END, CASE WHEN flags.locked THEN now() END
FROM ranked p
JOIN kpi_periods k ON k.period_month = p.month_start
    AND k.id = ('00000000-0000-0000-f011-' || to_char(p.month_start, 'YYYYMMDD') || '0000')::uuid
CROSS JOIN LATERAL (SELECT p.kpi_rank <= round(p.office_size * 0.6) AS locked) flags
WHERE NOT p.first_month AND p.kpi_rank <= round(p.office_size * 0.9)
ON CONFLICT DO NOTHING;

COMMIT;

-- Tài khoản demo (mật khẩu trong README-demo-cloud.md)
-- | Phạm vi | HR | Trưởng phòng (MANAGER) | PM (MANAGER) | EMPLOYEE |
-- | HN | hr.hn@demo.local | manager.hn@demo.local | pm.hn@demo.local | employee1.hn@demo.local, employee2.hn@demo.local |
-- | HCM | hr.hcm@demo.local | manager.hcm@demo.local | pm.hcm@demo.local | employee1.hcm@demo.local, employee2.hcm@demo.local |
-- | ĐN | hr.dn@demo.local | manager.dn@demo.local | pm.dn@demo.local | employee1.dn@demo.local, employee2.dn@demo.local |
-- | Phạm vi | Tài khoản | Vai trò |
-- | Công ty | hr.company@demo.local | HR, HR_COMPANY (lập và gửi kỳ lương) |
-- | Công ty | hr.approver@demo.local | HR, HR_COMPANY (duyệt kỳ lương do HR khác gửi) |
-- | Hệ thống | admin@demo.local | ADMIN (tài khoản không có hồ sơ) |
