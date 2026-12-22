-- C1 + C2 | Dữ liệu demo HR Workforce cho staging.
-- Thứ tự: Flyway đến V20261201.2 → file này → demo-cloud-refresh.sql NGAY SAU (cùng ngày) → demo-cloud-payroll.ps1.
-- File này dựng phần cố định: tổ chức, hồ sơ vào / nghỉ 12 tháng, tài khoản, kỹ năng, dự án theo giai đoạn, thành viên,
-- chuỗi việc, phụ thuộc, hợp đồng, bảng tin. Phần đổi theo ngày (công, OT, KPI, trạng thái việc, lịch sử, worklog, đơn chờ)
-- chỉ nằm ở demo-cloud-refresh.sql để không viết logic hai lần. Có thể dán cả hai file vào cùng một lần Run.
-- Chạy lại không nhân đôi. Ngày tính theo giờ Việt Nam. Ngày dự án và việc là ngày tuyệt đối.
-- ID có dạng 00000000-0000-0000-XXXX-…; XXXX:
-- 00c1–00c5: văn phòng, phòng ban, team, chức vụ, hồ sơ gốc theo demo-org-chart.sql.
-- f001 hồ sơ mới, f002 tài khoản, f003 phòng ban, f004 team, f005 chức vụ,
-- f006 danh mục kỹ năng, f007 kỹ năng nhân viên, f008 dự án, f009 thành viên dự án,
-- f00a hợp đồng, f00b lương hợp đồng, f00c công ngày, f00d đơn phép, f00e đơn WFH, f00f kỳ công,
-- f010 OT, f011 kỳ KPI, f012 đánh giá KPI, f013 lượt chấm công, f014 công việc,
-- f015 lịch sử việc, f016 worklog, f017 yêu cầu duyệt, f018 bước duyệt, f019 người duyệt, f01a dòng thời gian duyệt,
-- f01b đơn phép chờ, f01c đơn WFH chờ, f01d OT chờ, f01e bảng tin, f01f việc trễ chặn việc khác, f020 phụ thuộc việc, f021 tài khoản của các hồ sơ còn lại,
-- f030–f03a ví dụ đủ trạng thái (demo-cloud-status-fill.sql): đơn phép, WFH, OT, đổi giờ, phân bổ, điều chuyển,
-- giải trình, sự cố, quyết định HR, điều chỉnh tay, thay đổi sau chốt kỳ, phản hồi phiếu lương (f03b), nhật ký mail phiếu (f03c).
--
-- DỌN SEED: sao chép khối A ở dưới và bỏ dấu comment. Dọn dữ liệu do người dùng/API
-- tạo trong buổi demo trước (ví dụ phiên đăng nhập, kỳ lương, phiếu lương, thông báo).
-- Khóa ngoại chặn xóa nếu còn bản ghi tham chiếu. Vùng lương đã điền được giữ lại.
-- Chỉ chạy thêm khối B trong cùng giao dịch nếu các dòng c-prefix do seed này tạo trên DB sạch.
-- Nếu từng chạy org-chart trước, giữ khối B ở dạng comment để bảo toàn cây đó.
--
-- A
-- BEGIN;
-- DELETE FROM announcements WHERE id::text LIKE '00000000-0000-0000-f03d-%';
-- DELETE FROM calendar_special_days WHERE id::text LIKE '00000000-0000-0000-f044-%';
-- DELETE FROM work_item_comments WHERE id::text LIKE '00000000-0000-0000-f041-%';
-- DELETE FROM payslip_feedback WHERE id::text LIKE '00000000-0000-0000-f03b-%';
-- DELETE FROM payroll_inputs WHERE id::text LIKE '00000000-0000-0000-f03b-%';
-- DELETE FROM payslip_mail_logs WHERE id::text LIKE '00000000-0000-0000-f03c-%';
-- DELETE FROM timesheet_late_changes WHERE id::text LIKE '00000000-0000-0000-f03a-%';
-- DELETE FROM attendance_explanations WHERE id::text LIKE '00000000-0000-0000-f036-%';
-- DELETE FROM approval_requests WHERE id::text LIKE '00000000-0000-0000-f017-%';
-- DELETE FROM employee_transfers WHERE id::text LIKE '00000000-0000-0000-f035-%';
-- DELETE FROM allocation_requests WHERE id::text LIKE '00000000-0000-0000-f034-%';
-- DELETE FROM employee_work_schedules WHERE id::text LIKE '00000000-0000-0000-f033-%';
-- DELETE FROM shift_change_requests WHERE id::text LIKE '00000000-0000-0000-f033-%';
-- DELETE FROM overtime_requests WHERE id::text LIKE '00000000-0000-0000-f032-%';
-- DELETE FROM remote_work_requests WHERE id::text LIKE '00000000-0000-0000-f031-%';
-- DELETE FROM leave_balance_entries WHERE id::text LIKE '00000000-0000-0000-f03e-%';
-- DELETE FROM leave_requests WHERE id::text LIKE '00000000-0000-0000-f030-%';
-- DELETE FROM project_members WHERE id::text LIKE '00000000-0000-0000-f034-%';
-- DELETE FROM project_members WHERE id::text LIKE '00000000-0000-0000-f043-%';
-- DELETE FROM projects WHERE id::text LIKE '00000000-0000-0000-f042-%';
-- DELETE FROM announcements WHERE id::text LIKE '00000000-0000-0000-f01e-%';
-- DELETE FROM kpi_project_ratings WHERE period_id IN (SELECT id FROM kpi_periods WHERE id::text LIKE '00000000-0000-0000-f011-%');
-- DELETE FROM kpi_reviews WHERE id::text LIKE '00000000-0000-0000-f012-%';
-- DELETE FROM kpi_periods WHERE id::text LIKE '00000000-0000-0000-f011-%';
-- DELETE FROM overtime_requests WHERE id::text LIKE '00000000-0000-0000-f010-%' OR id::text LIKE '00000000-0000-0000-f01d-%';
-- DELETE FROM timesheet_periods WHERE id::text LIKE '00000000-0000-0000-f00f-%';
-- DELETE FROM remote_work_requests WHERE id::text LIKE '00000000-0000-0000-f00e-%' OR id::text LIKE '00000000-0000-0000-f01c-%';
-- DELETE FROM leave_requests WHERE id::text LIKE '00000000-0000-0000-f00d-%' OR id::text LIKE '00000000-0000-0000-f01b-%';
-- DELETE FROM attendance_punches WHERE id::text LIKE '00000000-0000-0000-f013-%';
-- DELETE FROM timesheet_days WHERE id::text LIKE '00000000-0000-0000-f00c-%';
-- DELETE FROM timesheet_day_decisions WHERE id::text LIKE '00000000-0000-0000-f038-%';
-- DELETE FROM timesheet_manual_adjustments WHERE id::text LIKE '00000000-0000-0000-f039-%';
-- DELETE FROM attendance_incidents WHERE id::text LIKE '00000000-0000-0000-f037-%';
-- DELETE FROM contract_salaries WHERE id::text LIKE '00000000-0000-0000-f00b-%';
-- DELETE FROM employment_contracts WHERE id::text LIKE '00000000-0000-0000-f00a-%';
-- DELETE FROM worklogs WHERE work_item_id::text LIKE '00000000-0000-0000-f014-%';
-- DELETE FROM sprints WHERE id::text LIKE '00000000-0000-0000-f040-%';
-- DELETE FROM work_items WHERE id::text LIKE '00000000-0000-0000-f014-%';
-- DELETE FROM project_members WHERE id::text LIKE '00000000-0000-0000-f009-%';
-- DELETE FROM projects WHERE id::text LIKE '00000000-0000-0000-f008-%';
-- DELETE FROM work_category_skills WHERE skill_id::text LIKE '00000000-0000-0000-f006-%';
-- DELETE FROM employee_skills WHERE note = 'demo-skill-coverage';
-- DELETE FROM employee_skills WHERE id::text LIKE '00000000-0000-0000-f007-%';
-- DELETE FROM skills WHERE id::text LIKE '00000000-0000-0000-f006-%';
-- DELETE FROM user_roles WHERE user_id::text LIKE '00000000-0000-0000-f002-%' OR user_id::text LIKE '00000000-0000-0000-f021-%';
-- DELETE FROM users WHERE id::text LIKE '00000000-0000-0000-f002-%' OR id::text LIKE '00000000-0000-0000-f021-%';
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

CREATE TEMP TABLE cloud_clock ON COMMIT DROP AS
SELECT current_date AS today;

-- 12 tháng gần nhất (T-11..T-0): số người vào và nghỉ mỗi tháng. T-8 đợt fresher, T-2 đợt thực tập.
-- T-1 giữ đúng 4 người vào giữa tháng cho luật KPI_FIRST_MONTH.
CREATE TEMP TABLE cloud_month_plan ON COMMIT DROP AS
SELECT v.age, (date_trunc('month', clock.today) - make_interval(months => v.age))::date AS month_start,
       v.hires, v.leavers,
       coalesce(sum(v.hires) FILTER (WHERE v.age <> 1) OVER (ORDER BY v.age DESC
           ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING), 0) AS hires_before,
       coalesce(sum(v.leavers) OVER (ORDER BY v.age DESC
           ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING), 0) AS leavers_before
FROM (VALUES (11, 4, 1), (10, 3, 2), (9, 4, 2), (8, 7, 1), (7, 3, 2), (6, 3, 1),
             (5, 5, 3), (4, 3, 2), (3, 3, 2), (2, 6, 2), (1, 4, 2), (0, 3, 0)) AS v(age, hires, leavers)
CROSS JOIN cloud_clock clock;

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

-- 110 hồ sơ đang làm (số 1–110) và 17 hồ sơ đã nghỉ trong năm (số 111–127). Cùng chỉ số cho tên, email và ID.
CREATE TEMP TABLE cloud_roster ON COMMIT DROP AS
WITH offices_plan(code, first_no, headcount, sales_team) AS (
    VALUES ('HN', 1, 42, 'KD-MB'), ('HCM', 43, 42, 'KD-MN'), ('DN', 85, 26, 'KD-MT')
), roster AS (
    SELECT plan.code, plan.sales_team, seq.local_no, plan.first_no + seq.local_no - 1 AS n,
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
    SELECT r.code, r.local_no, r.n, r.department_code,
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
                         [1 + (r.local_no - 1) % 7] END AS level,
           r.local_no = 17 AS leaver
    FROM roster r
), leavers AS (
    SELECT (ARRAY['HN', 'HCM', 'DN'])[1 + i % 3] AS code, NULL::integer AS local_no, 110 + i AS n,
           CASE WHEN i % 5 = 0 THEN 'KD' ELSE 'PTPM' END AS department_code,
           CASE WHEN i % 5 = 0 THEN (ARRAY['KD-MB', 'KD-MN', 'KD-MT'])[1 + i % 3]
                ELSE (ARRAY['BACKEND', 'FRONTEND', 'MOBILE', 'QA'])[1 + i % 4] END AS team_code,
           CASE WHEN i % 5 = 0 THEN 'SALE' WHEN i % 4 = 3 THEN 'QA' ELSE 'DEV' END AS position_code,
           (ARRAY['JUNIOR', 'MIDDLE', 'SENIOR', 'FRESHER'])[1 + i % 4] AS level,
           true AS leaver
    FROM generate_series(1, 17) AS s(i)
)
SELECT * FROM profiles UNION ALL SELECT * FROM leavers;

-- Ngày vào / nghỉ. Người có tài khoản, PM, trưởng đơn vị và bậc cao giữ ngày vào trước 12 tháng để đủ dữ liệu.
CREATE TEMP TABLE cloud_hr_plan ON COMMIT DROP AS
WITH pool AS (
    SELECT r.n, row_number() OVER (ORDER BY md5('hire' || r.n)) AS rank
    FROM cloud_roster r
    WHERE NOT r.leaver AND r.level IN ('INTERN', 'FRESHER', 'JUNIOR', 'MIDDLE', 'SENIOR')
      AND r.local_no NOT IN (11, 16) AND r.n <> 12
      AND r.n + 40 NOT IN (41, 42, 43, 44, 46, 47, 48, 49, 50, 62, 83, 84, 85, 86, 90, 91, 92,
                           125, 126, 127, 128, 130, 131, 132, 133, 134)
), out_pool AS (
    SELECT r.n, row_number() OVER (ORDER BY r.n) AS rank FROM cloud_roster r WHERE r.leaver
)
SELECT r.n,
       CASE WHEN r.local_no = 11 OR r.n = 12 THEN prior.month_start + 14 + r.n % 3
            WHEN hired.month_start IS NOT NULL
                THEN hired.month_start + CASE WHEN hired.age = 0 THEN 0 ELSE (r.n * 7) % 20 END
            WHEN quit.month_start IS NOT NULL THEN quit.month_start - 200 - (r.n * 13) % 500
            ELSE oldest.month_start - 20 - (r.n + 40) * 6 END AS hire_date,
       CASE WHEN quit.month_start IS NOT NULL THEN quit.month_start + 5 + (r.n * 3) % 18 END AS termination_date,
       CASE WHEN r.leaver THEN 'TERMINATED' WHEN r.local_no = 11 THEN 'ONBOARDING'
            WHEN r.local_no = 16 THEN 'ON_LEAVE' ELSE 'ACTIVE' END AS status
FROM cloud_roster r
JOIN cloud_month_plan prior ON prior.age = 1
JOIN cloud_month_plan oldest ON oldest.age = 11
LEFT JOIN pool ON pool.n = r.n
LEFT JOIN cloud_month_plan hired ON hired.age <> 1 AND pool.rank > hired.hires_before
    AND pool.rank <= hired.hires_before + hired.hires
LEFT JOIN out_pool ON out_pool.n = r.n
LEFT JOIN cloud_month_plan quit ON out_pool.rank > quit.leavers_before
    AND out_pool.rank <= quit.leavers_before + quit.leavers;

WITH names AS (
    SELECT ARRAY['Nguyễn', 'Trần', 'Lê', 'Phạm', 'Hoàng', 'Huỳnh', 'Phan', 'Vũ', 'Võ', 'Đặng', 'Bùi',
                 'Đỗ', 'Hồ', 'Ngô', 'Dương', 'Lý', 'Đinh', 'Trịnh', 'Mai'] AS surnames,
           ARRAY['nguyen', 'tran', 'le', 'pham', 'hoang', 'huynh', 'phan', 'vu', 'vo', 'dang', 'bui',
                 'do', 'ho', 'ngo', 'duong', 'ly', 'dinh', 'trinh', 'mai'] AS surname_slugs,
           ARRAY['Minh', 'Ngọc', 'Thanh', 'Gia', 'Khánh', 'Bảo', 'Hoài', 'Hải'] AS middles,
           ARRAY['An', 'Anh', 'Bình', 'Châu', 'Duy', 'Giang', 'Hà', 'Hân', 'Huy', 'Khôi', 'Lan', 'Linh',
                 'Mai', 'Nam', 'Như', 'Phúc', 'Quân', 'Quỳnh', 'Tâm', 'Thảo', 'Trang', 'Tuấn', 'Vy'] AS given_names,
           ARRAY['an', 'anh', 'binh', 'chau', 'duy', 'giang', 'ha', 'han', 'huy', 'khoi', 'lan', 'linh',
                 'mai', 'nam', 'nhu', 'phuc', 'quan', 'quynh', 'tam', 'thao', 'trang', 'tuan', 'vy'] AS given_slugs
)
INSERT INTO employees (id, full_name, work_email, office_id, department_id, team_id, position_id, level,
                       employment_type, status, hire_date, termination_date)
SELECT ('00000000-0000-0000-f001-' || lpad(p.n::text, 12, '0'))::uuid,
       concat_ws(' ', names.surnames[idx.surname], names.middles[idx.middle], names.given_names[idx.given_name]),
       concat_ws('.', names.surname_slugs[idx.surname], names.given_slugs[idx.given_name], p.n) || '@demo.local',
       o.id, d.id, t.id, pos.id, p.level, CASE WHEN p.level = 'INTERN' THEN 'INTERN' ELSE 'FULL_TIME' END,
       hr.status, hr.hire_date, hr.termination_date
FROM cloud_roster p
JOIN cloud_hr_plan hr ON hr.n = p.n
CROSS JOIN names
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

-- Mọi hồ sơ đang làm còn lại cũng có tài khoản, cùng mật khẩu demo, email đăng nhập = email công việc (vd
-- bui.anh.10@demo.local). Vai trò: phòng Hành chính Nhân sự → HR; giám đốc, trưởng phòng, trưởng team, PM → MANAGER;
-- còn lại EMPLOYEE. Người đã có tài khoản (theo hồ sơ hoặc email) giữ nguyên. Người đã nghỉ việc không có tài khoản.
CREATE TEMP TABLE cloud_staff_accounts ON COMMIT DROP AS
SELECT ('00000000-0000-0000-f021-' || lpad(p.n::text, 12, '0'))::uuid AS id, lower(p.work_email) AS email,
       p.id AS employee_id, p.full_name,
       CASE WHEN p.department_code = 'HCNS' THEN 'HR'
            WHEN pos.code IN ('GD', 'PGD', 'TP', 'TN', 'CL-PM')
                 OR EXISTS (SELECT 1 FROM departments d WHERE d.head_employee_id = p.id)
                 OR EXISTS (SELECT 1 FROM teams t WHERE t.lead_employee_id = p.id) THEN 'MANAGER'
            ELSE 'EMPLOYEE' END AS role
FROM cloud_people p
JOIN positions pos ON pos.id = p.position_id
WHERE p.status IN ('ACTIVE', 'ONBOARDING', 'ON_LEAVE')
  AND NOT EXISTS (SELECT 1 FROM users u WHERE u.employee_id = p.id OR u.email = lower(p.work_email));

WITH inserted AS (
    INSERT INTO users (id, email, password_hash, display_name, status, email_verified_at, password_changed_at, employee_id)
    SELECT a.id, a.email, pw.staff, a.full_name, 'ACTIVE', now(), now(), a.employee_id
    FROM cloud_staff_accounts a CROSS JOIN demo_pw pw
    ON CONFLICT DO NOTHING
    RETURNING id
)
INSERT INTO user_roles (user_id, role_id)
SELECT u.id, r.id
FROM inserted u
JOIN cloud_staff_accounts a ON a.id = u.id
JOIN roles r ON r.code = a.role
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

-- 4 dự án/văn phòng ở các giai đoạn khác nhau, ngày tuyệt đối. PM là vai trò trong project_members,
-- tài khoản PM đăng nhập bằng MANAGER. Việc của dự án đang chạy kéo tới ít nhất 05/03/2027.
CREATE TEMP TABLE cloud_project_plan ON COMMIT DROP AS
SELECT ('00000000-0000-0000-f008-' || lpad(v.n::text, 12, '0'))::uuid AS id, v.*, o.id AS office_id,
       d.id AS department_id, lead.id AS pm_id, d.head_employee_id,
       CASE WHEN v.phase = 'CLOSED' THEN v.end_date ELSE greatest(v.end_date, DATE '2027-03-05') END AS chain_end
FROM (VALUES
    (1,  'CLVINAPAY', 'Cổng thanh toán VinaPay', 'HN', 'PRODUCT', 42, 'ON_TRACK',
         DATE '2026-08-03', DATE '2027-03-26', NULL::date),
    (2,  'CLKYC',     'Định danh khách hàng trực tuyến', 'HN', 'FIXED_PRICE', 48, 'AT_RISK',
         DATE '2026-09-07', DATE '2026-12-31', NULL),
    (3,  'CLHR',      'Cổng dịch vụ nhân sự nội bộ', 'HN', 'INTERNAL', 49, 'CLOSED',
         DATE '2026-06-01', DATE '2026-10-30', DATE '2026-10-30'),
    (4,  'CLLEDGER',  'Sổ đối soát giao dịch', 'HN', 'ODC', 50, 'ON_TRACK',
         DATE '2026-09-14', DATE '2027-03-12', NULL),
    (5,  'CLDELIVERY','Ứng dụng giao hàng nội bộ', 'HCM', 'INTERNAL', 84, 'ON_TRACK',
         DATE '2026-08-17', DATE '2027-03-05', NULL),
    (6,  'CLMARKET',  'Nền tảng bán lẻ đa kênh', 'HCM', 'PRODUCT', 90, 'ON_TRACK',
         DATE '2026-10-05', DATE '2027-03-31', NULL),
    (7,  'CLSTOCK',   'Quản lý tồn kho cửa hàng', 'HCM', 'FIXED_PRICE', 91, 'CLOSED',
         DATE '2026-07-06', DATE '2026-11-13', DATE '2026-11-13'),
    (8,  'CLLOYALTY', 'Chương trình khách hàng thân thiết', 'HCM', 'TIME_AND_MATERIAL', 92, 'NEW',
         DATE '2026-11-16', DATE '2027-04-16', NULL),
    (9,  'CLBOOKING', 'Cổng đặt lịch khám An Tâm', 'DN', 'PRODUCT', 126, 'ON_TRACK',
         DATE '2026-08-10', DATE '2027-03-12', NULL),
    (10, 'CLFLEET',   'Điều phối đội xe miền Trung', 'DN', 'FIXED_PRICE', 132, 'ON_TRACK',
         DATE '2026-10-12', DATE '2027-03-19', NULL),
    (11, 'CLENERGY',  'Giám sát năng lượng tòa nhà', 'DN', 'ODC', 133, 'AT_RISK',
         DATE '2026-09-21', DATE '2027-01-22', NULL),
    (12, 'CLSUPPORT', 'Trung tâm hỗ trợ khách hàng', 'DN', 'INTERNAL', 134, 'NEW',
         DATE '2026-12-01', DATE '2027-04-30', NULL)
) AS v(n, code, name, office_code, type, pm_no, phase, start_date, end_date, closed_on)
JOIN offices o ON o.code = v.office_code
JOIN departments d ON d.code = 'PTPM'
JOIN cloud_people lead ON lead.n = v.pm_no AND lead.office_id = o.id;

INSERT INTO projects (id, code, name, type, billable, owner_department_id, office_id, start_date, end_date, status,
                      closed_on, appointed_by_employee_id, next_task_no, created_at)
SELECT id, code, name, type, type IN ('FIXED_PRICE', 'ODC', 'TIME_AND_MATERIAL'),
       department_id, office_id, start_date, end_date, CASE WHEN phase = 'CLOSED' THEN 'CLOSED' ELSE 'ACTIVE' END,
       closed_on, head_employee_id, 0, (start_date - 14 + time '10:00') AT TIME ZONE 'Asia/Ho_Chi_Minh'
FROM cloud_project_plan
ON CONFLICT DO NOTHING;

-- Thành viên vào ra ở các thời điểm khác nhau: người của dự án đã đóng chuyển sang dự án khác, người của dự án mới
-- làm ở dự án cũ tới trước ngày mở, người nghỉ việc rời dự án đúng ngày nghỉ. Ba nhân viên có tài khoản được xếp vào
-- dự án của PM có tài khoản để PM duyệt được OT. Intensity = tỉ lệ ngày làm dành cho việc ở dự án đó.
CREATE TEMP TABLE cloud_member_plan ON COMMIT DROP AS
WITH people AS (
    SELECT p.id, p.n, p.hire_date, p.termination_date, coalesce(ov.project_no, home.n) AS home_no
    FROM cloud_people p
    LEFT JOIN (VALUES (43, 1), (85, 5), (127, 9)) AS ov(person_no, project_no) ON ov.person_no = p.n
    LEFT JOIN cloud_project_plan home ON home.office_id = p.office_id AND (home.n - 1) % 4 = p.n % 4
    WHERE p.status IN ('ACTIVE', 'ON_LEAVE', 'TERMINATED') AND p.n % 11 <> 0
      AND NOT EXISTS (SELECT 1 FROM cloud_project_plan pm WHERE pm.pm_id = p.id)
), stints AS (
    SELECT p.id AS employee_id, p.n, p.hire_date, p.termination_date, h.n AS project_no, 'MEMBER' AS role,
           h.start_date + 7 * CASE WHEN h.phase = 'NEW' THEN p.n % 3 ELSE p.n % 5 END AS from_date,
           h.closed_on AS to_date, 30 + 5 * (p.n % 15) AS allocation_percent,
           CASE WHEN p.n % 13 = 5 THEN 1.10 ELSE 0.60 + 0.05 * (p.n % 7) END AS intensity
    FROM people p JOIN cloud_project_plan h ON h.n = p.home_no

    UNION ALL

    SELECT p.id, p.n, p.hire_date, p.termination_date, s.n, 'MEMBER', h.closed_on + 3, NULL,
           30 + 5 * (p.n % 15), CASE WHEN p.n % 13 = 5 THEN 1.10 ELSE 0.60 + 0.05 * (p.n % 7) END
    FROM people p
    JOIN cloud_project_plan h ON h.n = p.home_no AND h.phase = 'CLOSED'
    JOIN cloud_project_plan s ON s.n = CASE WHEN h.n = 3 THEN 4 WHEN p.n % 2 = 0 THEN 8 ELSE 5 END

    UNION ALL

    SELECT p.id, p.n, p.hire_date, p.termination_date, q.n, 'MEMBER', q.start_date + 7 * (p.n % 5),
           h.start_date - 3, 30 + 5 * (p.n % 15),
           CASE WHEN p.n % 13 = 5 THEN 1.10 ELSE 0.60 + 0.05 * (p.n % 7) END
    FROM people p
    JOIN cloud_project_plan h ON h.n = p.home_no AND h.phase = 'NEW'
    JOIN cloud_project_plan q ON q.n = CASE WHEN h.n = 8 THEN 5 + p.n % 2 ELSE 9 + p.n % 2 END

    UNION ALL

    SELECT p.id, p.n, p.hire_date, p.termination_date, plan.n, 'PM', plan.start_date, plan.closed_on, 50,
           CASE WHEN p.n IN (42, 84) THEN 0.70 ELSE 0.50 END
    FROM cloud_project_plan plan JOIN cloud_people p ON p.id = plan.pm_id

    UNION ALL

    -- Hai PM nhận thêm việc ở dự án thứ hai: tải vượt 130% (vùng đỏ) như C1.
    SELECT p.id, p.n, p.hire_date, p.termination_date, plan.n, 'MEMBER', plan.start_date, NULL, 70, 0.70
    FROM (VALUES (2, 42), (6, 84)) AS extra(project_no, person_no)
    JOIN cloud_project_plan plan ON plan.n = extra.project_no
    JOIN cloud_people p ON p.n = extra.person_no
)
SELECT ('00000000-0000-0000-f009-' || left(md5(plan.id::text || s.employee_id::text || s.from_date), 12))::uuid
           AS member_id,
       plan.id AS project_id, s.employee_id, s.n, s.project_no, s.role, s.allocation_percent, s.intensity,
       greatest(s.from_date, s.hire_date) AS from_date,
       CASE WHEN s.termination_date IS NOT NULL AND (s.to_date IS NULL OR s.termination_date < s.to_date)
            THEN s.termination_date ELSE s.to_date END AS to_date
FROM stints s
JOIN cloud_project_plan plan ON plan.n = s.project_no
WHERE greatest(s.from_date, s.hire_date) <= coalesce(least(s.to_date, s.termination_date), DATE '9999-12-31');

INSERT INTO project_members (id, project_id, employee_id, role, allocation_percent, from_date, to_date)
SELECT m.member_id, m.project_id, m.employee_id, m.role, m.allocation_percent, m.from_date, m.to_date
FROM cloud_member_plan m
JOIN projects p ON p.id = m.project_id
ON CONFLICT DO NOTHING;

-- Chuỗi việc nối nhau của từng dòng thành viên: mỗi việc 1–2 tuần, bắt đầu cùng thứ trong tuần (theo người) để có việc
-- xong ở mọi ngày. Ước lượng = intensity × 8 giờ × số ngày làm. Trạng thái để TODO, demo-cloud-refresh.sql tính theo ngày.
CREATE TEMP TABLE cloud_task_plan ON COMMIT DROP AS
WITH rows AS (
    SELECT m.*, plan.code, plan.phase, plan.pm_id,
           least(coalesce(m.to_date, DATE '9999-12-31'), plan.chain_end) AS chain_end,
           1 + m.n % 5 AS wd,
           m.from_date + ((1 + m.n % 5) - extract(isodow FROM m.from_date)::integer + 7) % 7 AS c0
    FROM cloud_member_plan m
    JOIN cloud_project_plan plan ON plan.n = m.project_no
    JOIN cloud_people p ON p.id = m.employee_id AND p.status <> 'ON_LEAVE'
), seq AS (
    SELECT r.*, i.i, CASE WHEN abs(hashtext(r.member_id::text || ':' || i.i)) % 2 = 0 THEN 1 ELSE 2 END AS weeks
    FROM rows r CROSS JOIN generate_series(0, 50) AS i(i)
), cum AS (
    SELECT s.*, coalesce(sum(s.weeks) OVER (PARTITION BY s.member_id ORDER BY s.i
               ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING), 0)::integer AS weeks_before
    FROM seq s
), dated AS (
    SELECT c.*, c.c0 + 7 * c.weeks_before AS s,
           c.c0 + 7 * (c.weeks_before + c.weeks) - CASE WHEN c.wd = 1 THEN 3 ELSE 1 END AS due
    FROM cum c
)
SELECT ('00000000-0000-0000-f014-' || left(md5(d.member_id::text || ':' || d.i), 12))::uuid AS id,
       d.project_id, d.project_no, d.code, d.phase, d.pm_id, d.employee_id, d.n, d.role, d.i, d.s, d.due,
       (round(d.intensity * 480 * 5 * d.weeks / 30) * 30)::integer AS estimate,
       abs(hashtext(d.member_id::text || ':' || d.i || ':title')) AS pick
FROM dated d
WHERE d.due <= d.chain_end;

-- Việc cha (STORY) theo tháng của mỗi dự án, giao cho PM; việc lá là con của đợt có ngày bắt đầu.
CREATE TEMP TABLE cloud_story_plan ON COMMIT DROP AS
SELECT ('00000000-0000-0000-f014-' || left(md5(t.project_id::text || ':story:' || month), 12))::uuid AS id,
       t.project_id, t.code, t.pm_id, month, min(t.s) AS s, max(t.due) AS due
FROM (SELECT t.*, date_trunc('month', t.s)::date AS month FROM cloud_task_plan t) t
GROUP BY t.project_id, t.code, t.pm_id, month;

CREATE TEMP TABLE cloud_items ON COMMIT DROP AS
WITH leaf AS (
    SELECT t.id, t.project_id, t.code, t.pm_id, t.employee_id AS assignee, t.s, t.due, t.estimate, t.n, t.i,
           story.id AS parent_id, 2 AS kind_rank,
           CASE WHEN t.role = 'PM' THEN 'REQUIREMENT'
                ELSE (ARRAY['REQUIREMENT', 'UI_DESIGN', 'TECH_DESIGN', 'API', 'SCREEN', 'REPORT', 'INTEGRATION',
                            'TESTING', 'BUG_FIX', 'DEPLOYMENT'])[1 + t.pick % 10] END AS category,
           CASE WHEN t.role = 'PM'
                THEN (ARRAY['Lập kế hoạch đợt', 'Rà soát yêu cầu với khách hàng', 'Báo cáo tiến độ tuần',
                            'Họp nghiệm thu', 'Quản lý rủi ro dự án'])[1 + t.pick % 5]
                ELSE (ARRAY['Phân tích yêu cầu', 'Thiết kế giao diện', 'Thiết kế kỹ thuật', 'API', 'Màn hình',
                            'Báo cáo', 'Tích hợp', 'Kiểm thử', 'Sửa lỗi', 'Triển khai'])[1 + t.pick % 10] END
               || ': ' || (ARRAY['đăng nhập', 'thanh toán', 'đối soát', 'thông báo', 'báo cáo doanh thu',
                                 'quản lý người dùng', 'tra cứu giao dịch', 'phân quyền', 'nhập liệu Excel',
                                 'lịch hẹn', 'cấu hình hệ thống', 'xuất hóa đơn'])[1 + (t.pick / 10) % 12] AS title,
           (ARRAY['LOW', 'MEDIUM', 'MEDIUM', 'HIGH'])[1 + (t.pick / 7) % 4] AS priority
    FROM cloud_task_plan t
    JOIN cloud_story_plan story ON story.project_id = t.project_id AND story.month = date_trunc('month', t.s)::date
), story AS (
    SELECT s.id, s.project_id, s.code, s.pm_id, s.pm_id, s.s, s.due, NULL::integer, 0, 0, NULL::uuid, 1, 'REQUIREMENT',
           'Đợt ' || to_char(s.month, 'MM/YYYY') || ': ' || (ARRAY['khảo sát và thiết kế', 'xây dựng chức năng chính',
               'hoàn thiện và tích hợp', 'kiểm thử và bàn giao'])[1 + extract(month FROM s.month)::integer % 4],
           'MEDIUM'
    FROM cloud_story_plan s
), loose AS (
    -- Mỗi dự án còn chạy có một việc chưa giao người.
    SELECT ('00000000-0000-0000-f014-' || left(md5(p.id::text || ':unassigned'), 12))::uuid, p.id, p.code, p.pm_id,
           NULL::uuid, DATE '2027-01-11', DATE '2027-01-22', 960, 0, 0, NULL::uuid, 3, 'DEPLOYMENT',
           'Chuẩn bị tài liệu hướng dẫn sử dụng', 'MEDIUM'
    FROM cloud_project_plan p WHERE p.phase <> 'CLOSED'
)
SELECT x.*, row_number() OVER (PARTITION BY x.project_id ORDER BY x.s, x.kind_rank, x.n, x.i, x.id) AS number
FROM (SELECT * FROM story UNION ALL SELECT * FROM leaf UNION ALL SELECT * FROM loose)
    AS x(id, project_id, code, pm_id, assignee, s, due, estimate, n, i, parent_id, kind_rank, category, title, priority);

-- Việc trễ của dự án rủi ro: priority URGENT là dấu hiệu demo-cloud-refresh.sql đọc để giữ việc mở quá hạn.
UPDATE cloud_items i
SET priority = 'URGENT'
FROM (
    SELECT t.id, row_number() OVER (PARTITION BY t.project_id ORDER BY md5(t.id::text)) AS rank
    FROM cloud_items t JOIN cloud_project_plan p ON p.id = t.project_id AND p.phase = 'AT_RISK'
    WHERE t.kind_rank = 2 AND t.due BETWEEN DATE '2026-11-23' AND DATE '2026-12-01'
) late
WHERE late.id = i.id AND late.rank <= 2;

INSERT INTO work_items (id, project_id, number, task_key, parent_id, type, title, description, status, priority,
                        assignee_employee_id, reporter_employee_id, planned_start_date, due_date, estimate_minutes,
                        remaining_minutes, logged_minutes, work_category_id, created_at)
SELECT i.id, i.project_id, i.number, i.code || '-' || i.number, i.parent_id,
       CASE WHEN i.kind_rank = 1 THEN 'STORY' WHEN i.category = 'BUG_FIX' THEN 'BUG' ELSE 'TASK' END,
       i.title,
       CASE WHEN i.priority = 'URGENT' THEN 'Đang chờ khách hàng gửi dữ liệu kiểm thử, việc đã quá hạn.' END,
       'TODO', i.priority, i.assignee, i.pm_id, i.s, i.due, i.estimate, i.estimate, 0,
       CASE WHEN i.kind_rank = 1 THEN NULL ELSE category.id END,
       (greatest(i.s - 7, p.start_date - 2) + time '10:00') AT TIME ZONE 'Asia/Ho_Chi_Minh'
FROM cloud_items i
JOIN cloud_project_plan p ON p.id = i.project_id
LEFT JOIN work_categories category ON category.code = i.category
ORDER BY i.kind_rank
ON CONFLICT DO NOTHING;

UPDATE projects p
SET next_task_no = used.max_no + 1
FROM (SELECT project_id, max(number) AS max_no FROM work_items GROUP BY project_id) used
WHERE p.id = used.project_id AND p.id::text LIKE '00000000-0000-0000-f008-%' AND p.next_task_no <= used.max_no;

-- Việc trễ chặn việc kế tiếp của người khác trong dự án (một cặp mỗi dự án rủi ro).
INSERT INTO work_item_links (id, blocker_work_item_id, blocked_work_item_id, created_at)
SELECT ('00000000-0000-0000-f01f-' || left(md5(pair.blocker::text || pair.blocked::text), 12))::uuid,
       pair.blocker, pair.blocked, now()
FROM (
    SELECT late.id AS blocker, next.id AS blocked,
           row_number() OVER (PARTITION BY late.project_id ORDER BY md5(late.id::text)) AS rank
    FROM cloud_items late
    CROSS JOIN LATERAL (
        SELECT t.id FROM cloud_items t
        WHERE t.project_id = late.project_id AND t.kind_rank = 2 AND t.assignee <> late.assignee
          AND t.s BETWEEN late.due + 1 AND late.due + 21
        ORDER BY t.s, t.id LIMIT 1
    ) next
    WHERE late.priority = 'URGENT'
) pair
JOIN work_items blocker ON blocker.id = pair.blocker
JOIN work_items blocked ON blocked.id = pair.blocked
WHERE pair.rank = 1
ON CONFLICT DO NOTHING;

-- Phụ thuộc đã xong trong quá khứ: trong mỗi đợt, việc đầu chặn việc cuối của người khác (chỉ các đợt trước 11/2026).
INSERT INTO work_item_links (id, blocker_work_item_id, blocked_work_item_id, created_at)
SELECT ('00000000-0000-0000-f020-' || left(md5(pair.blocker::text || pair.blocked::text), 12))::uuid,
       pair.blocker, pair.blocked, now()
FROM (
    SELECT (array_agg(t.id ORDER BY t.s, t.id))[1] AS blocker,
           (array_agg(t.id ORDER BY t.s DESC, t.id))[1] AS blocked,
           (array_agg(t.assignee ORDER BY t.s, t.id))[1] AS first_person,
           (array_agg(t.assignee ORDER BY t.s DESC, t.id))[1] AS last_person,
           (array_agg(t.due ORDER BY t.s, t.id))[1] AS first_due,
           max(t.s) AS last_start
    FROM cloud_items t
    WHERE t.kind_rank = 2 AND t.s < DATE '2026-11-01'
    GROUP BY t.parent_id
) pair
JOIN work_items blocker ON blocker.id = pair.blocker
JOIN work_items blocked ON blocked.id = pair.blocked
WHERE pair.first_person <> pair.last_person AND pair.first_due < pair.last_start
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

-- Bảng tin (theo demo-announcements.sql): rải trong 3 tháng, đủ đối tượng, 1 bài ghim, 1 bài nháp.
INSERT INTO announcements (id, title, content, category_id, status, pinned, audience_type, office_id, department_id,
                           published_at, published_by, created_at)
SELECT ('00000000-0000-0000-f01e-' || lpad(v.n::text, 12, '0'))::uuid, v.title, v.content,
       CASE v.category
           WHEN 'POLICY' THEN '00000000-0000-0000-0000-00000000c001'::uuid
           WHEN 'EVENT' THEN '00000000-0000-0000-0000-00000000c002'::uuid
           WHEN 'HEALTH' THEN '00000000-0000-0000-0000-00000000c003'::uuid
           ELSE '00000000-0000-0000-0000-00000000c004'::uuid END,
       v.status, v.pinned, v.audience_type, o.id, d.id,
       CASE WHEN v.status = 'PUBLISHED' THEN (clock.today - v.age + time '09:30') AT TIME ZONE 'Asia/Ho_Chi_Minh' END,
       CASE WHEN v.status = 'PUBLISHED' THEN publisher.id END,
       (clock.today - v.age + time '09:00') AT TIME ZONE 'Asia/Ho_Chi_Minh'
FROM (VALUES
    (1, 'Lịch nghỉ Tết Dương lịch 2027',
        E'Công ty nghỉ Tết Dương lịch từ **01/01/2027 đến 03/01/2027**.\n\n- Ngày 04/01/2027 làm việc bình thường.\n- Đơn phép nối kỳ nghỉ gửi trước 25/12.',
        'POLICY', 'PUBLISHED', true, 'COMPANY', NULL, NULL, 4),
    (2, 'Tiệc tất niên 2026',
        E'Tiệc tất niên toàn công ty tổ chức tối **thứ Sáu cuối tháng 12** tại từng văn phòng.\n\nĐăng ký món ăn với HR văn phòng trước ngày 20/12.',
        'EVENT', 'PUBLISHED', false, 'COMPANY', NULL, NULL, 11),
    (3, 'Kết quả khảo sát gắn kết quý III',
        E'Cảm ơn 92% nhân viên đã tham gia khảo sát. Điểm gắn kết đạt **4,1/5**, tăng 0,3 so với quý trước.',
        'OTHER', 'PUBLISHED', false, 'COMPANY', NULL, NULL, 38),
    (4, 'Khám sức khỏe định kỳ văn phòng Hà Nội',
        E'Văn phòng Hà Nội khám sức khỏe định kỳ vào sáng thứ Bảy tuần sau.\n\n1. Nhịn ăn từ 22h hôm trước.\n2. Mang theo CCCD.',
        'HEALTH', 'PUBLISHED', false, 'OFFICE', 'HN', NULL, 19),
    (5, 'Team building văn phòng Hồ Chí Minh',
        E'Chuyến team building Vũng Tàu dành cho văn phòng Hồ Chí Minh. Xe khởi hành 6h30 tại sảnh tòa nhà.',
        'EVENT', 'PUBLISHED', false, 'OFFICE', 'HCM', NULL, 54),
    (6, 'Bảo trì điện tòa nhà Đà Nẵng',
        E'Tòa nhà cắt điện từ 13h đến 15h thứ Bảy. Đề nghị tắt máy tính và thiết bị trước khi về.',
        'OTHER', 'PUBLISHED', false, 'OFFICE', 'DN', NULL, 7),
    (7, 'Quy trình review code mới',
        E'Từ tuần sau mỗi pull request cần **hai người duyệt**, trong đó một người khác team.\n\nTrưởng team cập nhật danh sách người duyệt trên repo.',
        'POLICY', 'PUBLISHED', false, 'DEPARTMENT', NULL, 'PTPM', 29),
    (8, 'Chỉ tiêu kinh doanh quý IV',
        E'Phòng Kinh doanh họp chốt chỉ tiêu quý IV vào 9h sáng thứ Hai. Mỗi miền chuẩn bị báo cáo pipeline.',
        'OTHER', 'PUBLISHED', false, 'DEPARTMENT', NULL, 'KD', 73),
    (9, 'Cập nhật quy chế chấm công bằng khuôn mặt',
        E'Từ tháng này chấm công tại kiosk bằng khuôn mặt. Ảnh chấm công được giữ theo chính sách lưu trữ của công ty.',
        'POLICY', 'PUBLISHED', false, 'COMPANY', NULL, NULL, 84),
    (10, 'Chính sách làm việc từ xa 2027',
        E'Bản nháp: số ngày làm từ xa mỗi tháng và quy trình xin duyệt năm 2027.',
        'POLICY', 'DRAFT', false, 'COMPANY', NULL, NULL, 1)
) AS v(n, title, content, category, status, pinned, audience_type, office_code, department_code, age)
CROSS JOIN cloud_clock clock
LEFT JOIN offices o ON o.code = v.office_code
LEFT JOIN departments d ON d.code = v.department_code
LEFT JOIN users publisher ON publisher.email = 'hr.company@demo.local'
WHERE (v.office_code IS NULL OR o.id IS NOT NULL) AND (v.department_code IS NULL OR d.id IS NOT NULL)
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
