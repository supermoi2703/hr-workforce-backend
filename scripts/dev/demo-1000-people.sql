-- =====================================================================================================
-- Seed 1.000 người để đo dashboard 3.6 ("dashboard HR dưới 2 giây trên 1.000 người"). CHỈ DÙNG Ở DB LOCAL.
--
-- Chạy SAU demo-org-chart.sql (dùng văn phòng c1, phòng c2, chức vụ c4 và 40 hồ sơ c5 của công ty mẫu): thêm 960 hồ sơ,
-- tổng 1.000. Chạy lại không lỗi, không nhân đôi dữ liệu.
--   docker exec -i hr-postgres psql -U hr -d hr_workforce < scripts/dev/demo-1000-people.sql
-- Xóa toàn bộ dữ liệu của file này:
--   docker exec hr-postgres psql -U hr -d hr_workforce -c "DELETE FROM employment_contracts WHERE contract_number LIKE 'PERF-HD-%'; DELETE FROM employee_skills WHERE employee_id::text LIKE '00000000-0000-0000-00d1-%'; DELETE FROM project_members WHERE project_id::text LIKE '00000000-0000-0000-00d2-%' OR employee_id::text LIKE '00000000-0000-0000-00d1-%'; DELETE FROM projects WHERE id::text LIKE '00000000-0000-0000-00d2-%'; DELETE FROM employees WHERE id::text LIKE '00000000-0000-0000-00d1-%';"
--
-- Nội dung (n = 1..960):
--   - Hồ sơ: chia đều 3 văn phòng, 4 phòng (không vào Ban Giám đốc), không team. Cứ 50 người có 1 người đã nghỉ việc trong
--     12 tháng qua, cứ 40 người có 1 người nghỉ dài hạn, cứ 30 người có 1 người mới vào trong năm.
--   - 60 dự án PERF01..PERF60, 2/3 tính phí, PM là người n = 16, 32, ... (40%); 1/4 số dự án kết thúc trong 2 tháng tới.
--   - Phân bổ: cứ 7 người có 1 người chưa có dự án (bench, kèm 2 kỹ năng); còn lại 50–100% ở một dự án; cứ 5 người có 1 người
--     thêm 30% ở dự án thứ hai, nên có người vượt trần (ghi thẳng, bỏ qua kiểm tra trần như dữ liệu cũ).
--   - Cứ 25 người có 1 hợp đồng xác định thời hạn hết hạn trong 60 ngày tới.
--
-- Id cố định: d1 hồ sơ, d2 dự án, d3 dòng phân bổ.
-- =====================================================================================================

SET client_encoding = 'UTF8';

BEGIN;

-- 1. Hồ sơ
INSERT INTO employees (id, full_name, work_email, office_id, department_id, team_id, position_id, level,
                       employment_type, status, hire_date, termination_date)
SELECT ('00000000-0000-0000-00d1-' || lpad(n::text, 12, '0'))::uuid,
       'Nhân viên thử ' || lpad(n::text, 4, '0'),
       'perf' || n || '@perf.local',
       ('00000000-0000-0000-00c1-' || lpad((1 + n % 3)::text, 12, '0'))::uuid,
       ('00000000-0000-0000-00c2-' || lpad((2 + n % 4)::text, 12, '0'))::uuid,
       NULL,
       ('00000000-0000-0000-00c4-' || lpad((1 + n % 9)::text, 12, '0'))::uuid,
       (ARRAY ['JUNIOR', 'MIDDLE', 'SENIOR', 'LEAD'])[1 + n % 4],
       'FULL_TIME',
       CASE WHEN n % 50 = 0 THEN 'TERMINATED' WHEN n % 40 = 1 THEN 'ON_LEAVE' ELSE 'ACTIVE' END,
       CASE WHEN n % 30 = 0 AND n % 50 <> 0 THEN current_date - (n % 300) ELSE DATE '2023-01-02' + (n % 600) END,
       CASE WHEN n % 50 = 0 THEN current_date - (n % 330) END
FROM generate_series(1, 960) AS n
ON CONFLICT (id) DO NOTHING;

-- 2. Dự án
INSERT INTO projects (id, code, name, description, type, billable, owner_department_id, office_id, start_date, end_date,
                      status)
SELECT ('00000000-0000-0000-00d2-' || lpad(p::text, 12, '0'))::uuid,
       'PERF' || lpad(p::text, 2, '0'),
       'Dự án thử ' || p,
       NULL,
       CASE WHEN p % 3 = 0 THEN 'INTERNAL' ELSE 'TIME_AND_MATERIAL' END,
       p % 3 <> 0,
       ('00000000-0000-0000-00c2-' || lpad((2 + p % 4)::text, 12, '0'))::uuid,
       ('00000000-0000-0000-00c1-' || lpad((1 + p % 3)::text, 12, '0'))::uuid,
       current_date - 120,
       CASE WHEN p % 4 = 0 THEN current_date + p END,
       'ACTIVE'
FROM generate_series(1, 60) AS p
ON CONFLICT (id) DO NOTHING;

-- 3. PM: người n = 16p, 40%, không có ngày kết thúc (tính tới ngày kết thúc dự kiến của dự án)
INSERT INTO project_members (id, project_id, employee_id, role, allocation_percent, from_date, to_date)
SELECT ('00000000-0000-0000-00d3-' || lpad(p::text, 12, '0'))::uuid,
       ('00000000-0000-0000-00d2-' || lpad(p::text, 12, '0'))::uuid,
       ('00000000-0000-0000-00d1-' || lpad((16 * p)::text, 12, '0'))::uuid,
       'PM', 40, current_date - 120, NULL
FROM generate_series(1, 60) AS p
ON CONFLICT (id) DO NOTHING;

-- 4. Thành viên: dự án chính và (cứ 5 người) dự án thứ hai. Không gồm PM, bench, người đã nghỉ việc.
INSERT INTO project_members (id, project_id, employee_id, role, allocation_percent, from_date, to_date)
SELECT ('00000000-0000-0000-00d3-' || lpad((1000 + n)::text, 12, '0'))::uuid,
       ('00000000-0000-0000-00d2-' || lpad((1 + n % 60)::text, 12, '0'))::uuid,
       ('00000000-0000-0000-00d1-' || lpad(n::text, 12, '0'))::uuid,
       'MEMBER', (ARRAY [50, 60, 80, 100])[1 + n % 4], current_date - 60,
       CASE WHEN (1 + n % 60) % 4 = 0 THEN current_date + (1 + n % 60) END
FROM generate_series(1, 960) AS n
WHERE n % 16 <> 0 AND n % 7 <> 0 AND n % 50 <> 0
ON CONFLICT (id) DO NOTHING;

INSERT INTO project_members (id, project_id, employee_id, role, allocation_percent, from_date, to_date)
SELECT ('00000000-0000-0000-00d3-' || lpad((2000 + n)::text, 12, '0'))::uuid,
       ('00000000-0000-0000-00d2-' || lpad((1 + (n + 17) % 60)::text, 12, '0'))::uuid,
       ('00000000-0000-0000-00d1-' || lpad(n::text, 12, '0'))::uuid,
       'MEMBER', 30, current_date - 30,
       CASE WHEN (1 + (n + 17) % 60) % 4 = 0 THEN current_date + (1 + (n + 17) % 60) END
FROM generate_series(1, 960) AS n
WHERE n % 5 = 0 AND n % 16 <> 0 AND n % 7 <> 0 AND n % 50 <> 0
ON CONFLICT (id) DO NOTHING;

-- 5. Kỹ năng của người bench: 2 kỹ năng có sẵn (demo-skills.sql), đã xác nhận
INSERT INTO employee_skills (employee_id, skill_id, self_level, confirmed_level, years_experience, confirmed_at)
SELECT e.id, s.id, 3, 1 + (e.n + s.rn) % 5, 2, now()
FROM (SELECT ('00000000-0000-0000-00d1-' || lpad(n::text, 12, '0'))::uuid AS id, n
      FROM generate_series(1, 960) AS n
      WHERE n % 7 = 0 AND n % 50 <> 0) AS e
         JOIN (SELECT id, row_number() OVER (ORDER BY code) AS rn FROM skills) AS s
              ON s.rn IN (1 + e.n % 20, 21 + e.n % 20)
ON CONFLICT (employee_id, skill_id) DO NOTHING;

-- 6. Hợp đồng sắp hết hạn
INSERT INTO employment_contracts (employee_id, contract_number, type, start_date, end_date, employment_synced)
SELECT ('00000000-0000-0000-00d1-' || lpad(n::text, 12, '0'))::uuid, 'PERF-HD-' || n, 'FIXED_TERM',
       current_date - 365, current_date + (n % 60), true
FROM generate_series(1, 960) AS n
WHERE n % 25 = 0 AND n % 50 <> 0
ON CONFLICT (contract_number) DO NOTHING;

COMMIT;

SELECT (SELECT count(*) FROM employees)                                            AS employees,
       (SELECT count(*) FROM employees WHERE status = 'ACTIVE')                     AS active,
       (SELECT count(*) FROM project_members WHERE project_id::text LIKE '00000000-0000-0000-00d2-%') AS allocations;
