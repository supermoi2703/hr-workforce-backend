-- =====================================================================================================
-- Công ty mẫu để xem màn hình cây tổ chức (/organization). CHỈ DÙNG Ở DB LOCAL, không phải migration.
--
-- Chạy SAU khi app đã khởi động một lần (Flyway đã tạo bảng). Chạy lại không lỗi, không nhân đôi dữ liệu.
--   docker exec -i hr-postgres psql -U hr -d hr_workforce < scripts/dev/demo-org-chart.sql
--
-- Nội dung: 3 văn phòng (HN, ĐN, HCM), 5 phòng ban (có Ban Giám đốc), 6 team, 9 chức vụ, 40 hồ sơ
-- (39 đang làm việc, trong đó 1 người nghỉ dài hạn; 1 người đã nghỉ việc, không hiện trên cây).
-- Có sẵn các trường hợp: phòng chưa có trưởng (Kế toán), team chưa có trưởng (Mobile), nhân sự trực thuộc phòng (không thuộc team),
-- một team trải trên nhiều văn phòng.
--
-- Gắn tài khoản có sẵn (scripts/sql/seed-sample-users.sql) vào hồ sơ, chỉ khi tài khoản đó tồn tại và chưa gắn:
--   employee@test.com → Nguyễn Thị An (lập trình viên, team Backend, HN)
--   manager@test.com  → Trịnh Thanh Bình (trưởng team Backend)
--   hr@test.com       → Phạm Thu Hà (trưởng phòng Hành chính Nhân sự, HN)
-- Đổi hồ sơ của tài khoản có hiệu lực từ lần đăng nhập / làm mới token tiếp theo.
--
-- Id cố định dạng 00000000-0000-0000-00cX-...: c1 văn phòng, c2 phòng ban, c3 team, c4 chức vụ, c5 nhân viên.
-- Gán trưởng ghi thẳng bằng SQL nên không có lịch sử trưởng đơn vị (chấp nhận được với dữ liệu dev).
-- =====================================================================================================

SET client_encoding = 'UTF8';

BEGIN;

-- 1. Văn phòng
INSERT INTO offices (id, code, name, city, timezone, min_wage_region)
VALUES ('00000000-0000-0000-00c1-000000000001', 'HN', 'Hà Nội', 'Hà Nội', 'Asia/Ho_Chi_Minh', 'I'),
       ('00000000-0000-0000-00c1-000000000002', 'DN', 'Đà Nẵng', 'Đà Nẵng', 'Asia/Ho_Chi_Minh', 'II'),
       ('00000000-0000-0000-00c1-000000000003', 'HCM', 'Hồ Chí Minh', 'TP. Hồ Chí Minh', 'Asia/Ho_Chi_Minh', 'I')
ON CONFLICT DO NOTHING;

-- 2. Phòng ban. Ban Giám đốc chỉ đánh dấu executive nếu DB chưa có phòng nào là Ban Giám đốc (tối đa một phòng).
INSERT INTO departments (id, code, name, is_executive)
VALUES ('00000000-0000-0000-00c2-000000000001', 'BGD', 'Ban Giám đốc',
        NOT EXISTS (SELECT 1 FROM departments WHERE is_executive)),
       ('00000000-0000-0000-00c2-000000000002', 'HCNS', 'Phòng Hành chính Nhân sự', false),
       ('00000000-0000-0000-00c2-000000000003', 'KT', 'Phòng Kế toán', false),
       ('00000000-0000-0000-00c2-000000000004', 'PTPM', 'Phòng Phát triển phần mềm', false),
       ('00000000-0000-0000-00c2-000000000005', 'KD', 'Phòng Kinh doanh', false)
ON CONFLICT DO NOTHING;

-- 3. Team
INSERT INTO teams (id, code, name, department_id)
VALUES ('00000000-0000-0000-00c3-000000000001', 'BACKEND', 'Team Backend', '00000000-0000-0000-00c2-000000000004'),
       ('00000000-0000-0000-00c3-000000000002', 'FRONTEND', 'Team Frontend', '00000000-0000-0000-00c2-000000000004'),
       ('00000000-0000-0000-00c3-000000000003', 'MOBILE', 'Team Mobile', '00000000-0000-0000-00c2-000000000004'),
       ('00000000-0000-0000-00c3-000000000004', 'QA', 'Team Kiểm thử', '00000000-0000-0000-00c2-000000000004'),
       ('00000000-0000-0000-00c3-000000000005', 'KD-MB', 'Kinh doanh miền Bắc', '00000000-0000-0000-00c2-000000000005'),
       ('00000000-0000-0000-00c3-000000000006', 'KD-MN', 'Kinh doanh miền Nam', '00000000-0000-0000-00c2-000000000005')
ON CONFLICT DO NOTHING;

-- 4. Chức vụ
INSERT INTO positions (id, code, name)
VALUES ('00000000-0000-0000-00c4-000000000001', 'GD', 'Giám đốc'),
       ('00000000-0000-0000-00c4-000000000002', 'PGD', 'Phó giám đốc'),
       ('00000000-0000-0000-00c4-000000000003', 'TP', 'Trưởng phòng'),
       ('00000000-0000-0000-00c4-000000000004', 'TN', 'Trưởng team'),
       ('00000000-0000-0000-00c4-000000000005', 'DEV', 'Lập trình viên'),
       ('00000000-0000-0000-00c4-000000000006', 'QA', 'Kỹ sư kiểm thử'),
       ('00000000-0000-0000-00c4-000000000007', 'HR', 'Chuyên viên nhân sự'),
       ('00000000-0000-0000-00c4-000000000008', 'KTV', 'Kế toán viên'),
       ('00000000-0000-0000-00c4-000000000009', 'SALE', 'Nhân viên kinh doanh')
ON CONFLICT (id) DO UPDATE SET name = EXCLUDED.name; -- chạy lại thì cập nhật tên chức vụ theo script

-- 5. Hồ sơ nhân viên. Viết tắt id trong bảng tạm rồi nối ra id đầy đủ cho dễ đọc.
DROP TABLE IF EXISTS demo_people; -- chạy lại trong cùng phiên (vd test) không lỗi
CREATE TEMP TABLE demo_people
(
    n          int,          -- số cuối của id nhân viên
    full_name  text,
    work_email text,
    office     int,
    department int,
    team       int,          -- null = không thuộc team
    position   int,
    level      text,
    status     text DEFAULT 'ACTIVE'
) ON COMMIT DROP;

INSERT INTO demo_people (n, full_name, work_email, office, department, team, position, level, status)
VALUES (1, 'Nguyễn Văn Thành', 'thanh.nv@demo-org.local', 1, 1, NULL, 1, 'PRINCIPAL', 'ACTIVE'),
       (2, 'Trần Thị Mai', 'mai.tt@demo-org.local', 1, 1, NULL, 2, 'PRINCIPAL', 'ACTIVE'),
       (3, 'Lê Hoàng Phúc', 'phuc.lh@demo-org.local', 3, 1, NULL, 2, 'PRINCIPAL', 'ACTIVE'),
       -- Hành chính Nhân sự
       (4, 'Phạm Thu Hà', 'hr@test.com', 1, 2, NULL, 3, 'LEAD', 'ACTIVE'),
       (5, 'Đỗ Ngọc Ánh', 'anh.dn@demo-org.local', 1, 2, NULL, 7, 'MIDDLE', 'ACTIVE'),
       (6, 'Vũ Thị Nga', 'nga.vt@demo-org.local', 2, 2, NULL, 7, 'MIDDLE', 'ACTIVE'),
       (7, 'Bùi Minh Châu', 'chau.bm@demo-org.local', 3, 2, NULL, 7, 'JUNIOR', 'ACTIVE'),
       -- Kế toán (chưa có trưởng phòng)
       (8, 'Hoàng Lan Anh', 'anh.hl@demo-org.local', 1, 3, NULL, 8, 'SENIOR', 'ACTIVE'),
       (9, 'Ngô Bảo Ngọc', 'ngoc.nb@demo-org.local', 3, 3, NULL, 8, 'JUNIOR', 'ACTIVE'),
       -- Phát triển phần mềm
       (10, 'Đặng Quỳnh Chi', 'chi.dq@demo-org.local', 1, 4, NULL, 3, 'LEAD', 'ACTIVE'),
       (11, 'Lý Minh Đức', 'duc.lm@demo-org.local', 2, 4, NULL, 5, 'SENIOR', 'ACTIVE'),
       (12, 'Trịnh Thanh Bình', 'manager@test.com', 1, 4, 1, 4, 'LEAD', 'ACTIVE'),
       (13, 'Nguyễn Thị An', 'employee@test.com', 1, 4, 1, 5, 'JUNIOR', 'ACTIVE'),
       (14, 'Phan Văn Lâm', 'lam.pv@demo-org.local', 2, 4, 1, 5, 'MIDDLE', 'ACTIVE'),
       (15, 'Cao Thị Hương', 'huong.ct@demo-org.local', 1, 4, 1, 5, 'SENIOR', 'ACTIVE'),
       (16, 'Đinh Quang Huy', 'huy.dq@demo-org.local', 3, 4, 1, 5, 'MIDDLE', 'ACTIVE'),
       (17, 'Mai Tuấn Kiệt', 'kiet.mt@demo-org.local', 1, 4, 1, 5, 'FRESHER', 'ACTIVE'),
       (18, 'Tạ Đức Anh', 'anh.td@demo-org.local', 2, 4, 1, 5, 'JUNIOR', 'ACTIVE'),
       (19, 'Lương Thùy Dung', 'dung.lt@demo-org.local', 2, 4, 2, 4, 'LEAD', 'ACTIVE'),
       (20, 'Hồ Gia Bảo', 'bao.hg@demo-org.local', 2, 4, 2, 5, 'MIDDLE', 'ACTIVE'),
       (21, 'Kiều Minh Tâm', 'tam.km@demo-org.local', 1, 4, 2, 5, 'JUNIOR', 'ACTIVE'),
       (22, 'Âu Dương Khánh', 'khanh.ad@demo-org.local', 2, 4, 2, 5, 'SENIOR', 'ACTIVE'),
       (23, 'Dương Thị Yến', 'yen.dt@demo-org.local', 3, 4, 2, 5, 'MIDDLE', 'ON_LEAVE'),
       (24, 'Giang Văn Sơn', 'son.gv@demo-org.local', 3, 4, 3, 5, 'SENIOR', 'ACTIVE'),
       (25, 'Ông Thị Lụa', 'lua.ot@demo-org.local', 3, 4, 3, 5, 'JUNIOR', 'ACTIVE'),
       (26, 'Quách Minh Tú', 'tu.qm@demo-org.local', 2, 4, 3, 5, 'INTERN', 'ACTIVE'),
       (27, 'Tôn Nữ Hạnh', 'hanh.tn@demo-org.local', 1, 4, 4, 4, 'LEAD', 'ACTIVE'),
       (28, 'Lâm Văn Em', 'em.lv@demo-org.local', 1, 4, 4, 6, 'MIDDLE', 'ACTIVE'),
       (29, 'Thái Bảo Trâm', 'tram.tb@demo-org.local', 2, 4, 4, 6, 'JUNIOR', 'ACTIVE'),
       -- Kinh doanh
       (30, 'Võ Hoàng Nam', 'nam.vh@demo-org.local', 3, 5, NULL, 3, 'LEAD', 'ACTIVE'),
       (31, 'Châu Ngọc Hân', 'han.cn@demo-org.local', 1, 5, 5, 4, 'SENIOR', 'ACTIVE'),
       (32, 'Phùng Thế Vinh', 'vinh.pt@demo-org.local', 1, 5, 5, 9, 'MIDDLE', 'ACTIVE'),
       (33, 'Triệu Mỹ Linh', 'linh.tm@demo-org.local', 1, 5, 5, 9, 'JUNIOR', 'ACTIVE'),
       (34, 'Hà Quốc Toàn', 'toan.hq@demo-org.local', 1, 5, 5, 9, 'MIDDLE', 'ACTIVE'),
       (35, 'Diệp Thanh Tùng', 'tung.dt@demo-org.local', 3, 5, 6, 4, 'SENIOR', 'ACTIVE'),
       (36, 'La Thị Thảo', 'thao.lt@demo-org.local', 3, 5, 6, 9, 'JUNIOR', 'ACTIVE'),
       (37, 'Văn Minh Khôi', 'khoi.vm@demo-org.local', 3, 5, 6, 9, 'MIDDLE', 'ACTIVE'),
       (38, 'Ân Thị Huệ', 'hue.at@demo-org.local', 3, 5, 6, 9, 'FRESHER', 'ACTIVE'),
       (39, 'Đoàn Văn Phú', 'phu.dv@demo-org.local', 3, 5, 6, 9, 'MIDDLE', 'ACTIVE'),
       -- Đã nghỉ việc: không hiện trên cây, không được đếm
       (40, 'Kha Văn Cựu', 'cuu.kv@demo-org.local', 1, 4, 1, 5, 'MIDDLE', 'TERMINATED');

INSERT INTO employees (id, full_name, work_email, office_id, department_id, team_id, position_id, level,
                       employment_type, status, hire_date, termination_date)
SELECT ('00000000-0000-0000-00c5-' || lpad(p.n::text, 12, '0'))::uuid,
       p.full_name,
       p.work_email,
       ('00000000-0000-0000-00c1-' || lpad(p.office::text, 12, '0'))::uuid,
       ('00000000-0000-0000-00c2-' || lpad(p.department::text, 12, '0'))::uuid,
       CASE WHEN p.team IS NULL THEN NULL ELSE ('00000000-0000-0000-00c3-' || lpad(p.team::text, 12, '0'))::uuid END,
       ('00000000-0000-0000-00c4-' || lpad(p.position::text, 12, '0'))::uuid,
       p.level,
       CASE WHEN p.level = 'INTERN' THEN 'INTERN' ELSE 'FULL_TIME' END,
       p.status,
       DATE '2024-03-04' + (p.n * 17),
       CASE WHEN p.status = 'TERMINATED' THEN DATE '2026-09-30' END
FROM demo_people p
ON CONFLICT DO NOTHING;

-- 6. Trưởng đơn vị (chỉ gán khi đang trống, để không ghi đè lựa chọn đã làm qua giao diện)
UPDATE departments d
SET head_employee_id = ('00000000-0000-0000-00c5-' || lpad(h.n::text, 12, '0'))::uuid,
    updated_at       = now()
FROM (VALUES (1, 1), (2, 4), (4, 10), (5, 30)) AS h (department, n)
WHERE d.id = ('00000000-0000-0000-00c2-' || lpad(h.department::text, 12, '0'))::uuid
  AND d.head_employee_id IS NULL;

UPDATE teams t
SET lead_employee_id = ('00000000-0000-0000-00c5-' || lpad(l.n::text, 12, '0'))::uuid,
    updated_at       = now()
FROM (VALUES (1, 12), (2, 19), (4, 27), (5, 31), (6, 35)) AS l (team, n)
WHERE t.id = ('00000000-0000-0000-00c3-' || lpad(l.team::text, 12, '0'))::uuid
  AND t.lead_employee_id IS NULL;

-- 7. Gắn tài khoản có sẵn với hồ sơ cùng email (chỉ khi tài khoản chưa gắn và hồ sơ chưa có ai gắn)
UPDATE users u
SET employee_id = e.id,
    updated_at  = now()
FROM employees e
WHERE e.work_email = u.email
  AND u.email IN ('employee@test.com', 'manager@test.com', 'hr@test.com')
  AND u.employee_id IS NULL
  AND NOT EXISTS (SELECT 1 FROM users other WHERE other.employee_id = e.id);

COMMIT;
