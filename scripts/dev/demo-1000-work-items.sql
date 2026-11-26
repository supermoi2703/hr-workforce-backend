-- =====================================================================================================
-- Việc và kỹ năng cho 1.000 người (dự án PERF01..PERF60) để chạy thử phân bổ theo workload trên seed lớn: tải ba vùng,
-- gợi ý người trong + ngoài dự án, lịch tải cả nhóm, trợ lý phân bổ AI. CHỈ DÙNG Ở DB LOCAL, không phải migration.
--
-- Chạy theo thứ tự: app khởi động (Flyway) -> demo-org-chart.sql -> demo-skills.sql -> demo-work-categories.sql
-- -> demo-1000-people.sql -> file này. Ngày tính theo hôm nay. Chạy lại không lỗi, không nhân đôi (id cố định).
--   docker exec -i hr-postgres psql -X -v ON_ERROR_STOP=1 -U hr -d hr_workforce < scripts/dev/demo-1000-work-items.sql
--
-- Nội dung (n = số của người trong demo-1000-people.sql, p = số dự án):
--   - Kỹ năng: mỗi dự án có 3 kỹ năng "công nghệ" (lấy vòng trong 30 kỹ năng đầu theo mã). Mỗi thành viên có 2 kỹ năng
--     của dự án chính (mức 2–5, đã xác nhận) + 1 kỹ năng khác; người đã có kỹ năng thì giữ nguyên.
--   - Chỉ giao việc cho người đang làm (ACTIVE); người nghỉ dài hạn không có năng lực nên giao là đỏ.
--   - Chỉ dùng dự án chưa kết thúc và dòng thành viên còn hiệu lực hôm nay. Ngày trong demo-1000-people.sql tính theo
--     ngày chạy file đó, nên dự án PERF04, 08, ... (1/4 số dự án) có thể đã kết thúc: không có việc.
--   - Việc ở dự án chính: 3 việc nối nhau, mỗi việc 2 tuần làm việc (việc đầu từ hôm nay, đang làm). Giờ theo (n / 60) % 10
--     (thành viên một dự án có n cách nhau 60, nên mỗi dự án có đủ ba vùng):
--       0–5 xanh (khoảng 60% năng lực), 6–7 vàng (khoảng 110%), 8 đỏ (khoảng 145%), 9 nhẹ (khoảng 25%).
--     Việc cần 1 kỹ năng của dự án, mức tối thiểu 2 hoặc 3; nhóm công việc lấy vòng trong 10 nhóm.
--   - Dự án thứ hai (cứ 5 người): 1 việc nhỏ (khoảng 30%) tới thứ Sáu tuần sau; cộng với dự án chính có thể đổi vùng.
--   - Mỗi dự án: 1 việc quá hạn đang làm, 1 việc chưa có người bắt đầu sau 3 ngày (cho câu "Rủi ro" của trợ lý).
--
-- Id cố định: d4 việc, d5 kỹ năng của việc, d6 kỹ năng của người.
-- Xoá dữ liệu của file này:
--   docker exec hr-postgres psql -U hr -d hr_workforce -c "DELETE FROM work_items WHERE id::text LIKE '00000000-0000-0000-00d4-%'; DELETE FROM employee_skills WHERE id::text LIKE '00000000-0000-0000-00d6-%';"
-- =====================================================================================================

SET client_encoding = 'UTF8';

BEGIN;

CREATE TEMP TABLE perf_skill ON COMMIT DROP AS
SELECT id, row_number() OVER (ORDER BY code) AS rn
FROM skills
WHERE active;

CREATE TEMP TABLE perf_category ON COMMIT DROP AS
SELECT id, row_number() OVER (ORDER BY sort_order, code) AS rn
FROM work_categories
WHERE active;

-- Thành viên đang làm ở các dự án PERF (không gồm PM và người quan sát). m = số trong id dòng thành viên (1000 + n là dự
-- án chính, 2000 + n là dự án thứ hai).
CREATE TEMP TABLE perf_member ON COMMIT DROP AS
SELECT pm.employee_id,
       pm.project_id,
       right(pm.id::text, 12)::int                     AS m,
       right(pm.id::text, 12)::int % 1000              AS n,
       right(pm.project_id::text, 12)::int             AS p,
       right(pm.id::text, 12)::int < 2000              AS main_project
FROM project_members pm
         JOIN employees e ON e.id = pm.employee_id AND e.status = 'ACTIVE'
         JOIN projects p ON p.id = pm.project_id AND (p.end_date IS NULL OR p.end_date >= current_date)
WHERE pm.id::text LIKE '00000000-0000-0000-00d3-%'
  AND pm.role = 'MEMBER'
  AND (pm.to_date IS NULL OR pm.to_date >= current_date);

-- 1. Kỹ năng của người: 2 kỹ năng của dự án chính + 1 kỹ năng khác
INSERT INTO employee_skills (id, employee_id, skill_id, self_level, confirmed_level, years_experience, confirmed_at)
SELECT ('00000000-0000-0000-00d6-' || lpad((m.n * 10 + k.k)::text, 12, '0'))::uuid,
       m.employee_id, s.id, 3, 2 + (m.n + k.k) % 4, 1 + (m.n % 6), now()
FROM perf_member m
         CROSS JOIN (VALUES (0), (1), (2)) AS k(k)
         JOIN perf_skill s ON s.rn = CASE k.k
                                         WHEN 0 THEN 1 + (m.p * 3) % 30
                                         WHEN 1 THEN 1 + (m.p * 3 + 1) % 30
                                         ELSE 1 + (m.n * 7) % (SELECT count(*) FROM perf_skill) END
WHERE m.main_project
ON CONFLICT DO NOTHING;

-- 2. Việc của thành viên. Mỗi việc dài 2 tuần làm việc, nối nhau từ thứ Hai tuần sau (việc đầu bắt đầu hôm nay); việc
-- ở dự án thứ hai hết vào thứ Sáu tuần sau. Giờ = hệ số x số ngày thứ Hai–thứ Sáu trong khoảng x 8 giờ (không trừ lễ).
CREATE TEMP TABLE perf_window ON COMMIT DROP AS
SELECT i.i,
       CASE WHEN i.i = 0 THEN current_date ELSE w.next_monday + 14 * i.i END AS start_date,
       w.next_monday + 14 * i.i + 11                                         AS due_date
FROM generate_series(0, 2) AS i(i)
         CROSS JOIN (SELECT date_trunc('week', current_date)::date + 7 AS next_monday) AS w;

CREATE TEMP TABLE perf_task ON COMMIT DROP AS
SELECT m.m * 10 + w.i                                                         AS t,
       m.project_id, m.p, m.n, m.employee_id, w.i, m.main_project,
       w.start_date,
       CASE WHEN m.main_project THEN w.due_date ELSE w.due_date - 7 END       AS due_date,
       CASE WHEN NOT m.main_project THEN 0.30
            WHEN (m.n / 60) % 10 <= 5 THEN 0.60
            WHEN (m.n / 60) % 10 <= 7 THEN 1.10
            WHEN (m.n / 60) % 10 = 8 THEN 1.45
            ELSE 0.25 END * 8 * 60
           * (SELECT count(*) FROM generate_series(w.start_date,
                                                   CASE WHEN m.main_project THEN w.due_date ELSE w.due_date - 7 END,
                                                   interval '1 day') AS d(d)
              WHERE extract(isodow FROM d.d) < 6)                             AS minutes
FROM perf_member m
         JOIN perf_window w ON m.main_project OR w.i = 0;

INSERT INTO work_items (id, project_id, number, task_key, type, title, description, status, priority,
                        assignee_employee_id, due_date, planned_start_date, estimate_minutes, remaining_minutes,
                        logged_minutes, started_at, work_category_id, created_at)
SELECT ('00000000-0000-0000-00d4-' || lpad(t.t::text, 12, '0'))::uuid,
       t.project_id,
       100 + row_number() OVER (PARTITION BY t.project_id ORDER BY t.t),
       'PERF' || lpad(t.p::text, 2, '0') || '-' || (100 + row_number() OVER (PARTITION BY t.project_id ORDER BY t.t)),
       'TASK',
       (ARRAY ['Phân tích yêu cầu', 'Thiết kế màn hình', 'Thiết kế kỹ thuật', 'API', 'Màn hình', 'Báo cáo',
               'Tích hợp', 'Kiểm thử', 'Sửa lỗi', 'Triển khai'])[c.rn] || ' – phần ' || (t.n % 97) || '.' || t.i,
       NULL,
       CASE WHEN t.i = 0 THEN 'IN_PROGRESS' ELSE 'TODO' END,
       (ARRAY ['LOW', 'MEDIUM', 'MEDIUM', 'HIGH'])[1 + t.n % 4],
       t.employee_id, t.due_date, t.start_date, t.minutes::int, t.minutes::int, 0,
       CASE WHEN t.i = 0 THEN now() END,
       c.id,
       now() - interval '7 days'
FROM perf_task t
         JOIN perf_category c ON c.rn = 1 + (t.n + t.i) % 10
ON CONFLICT (id) DO NOTHING;

-- Việc rủi ro của mỗi dự án: 1 quá hạn đang làm (người đầu tiên của dự án), 1 chưa có người bắt đầu sau 3 ngày
INSERT INTO work_items (id, project_id, number, task_key, type, title, status, priority, assignee_employee_id, due_date,
                        planned_start_date, estimate_minutes, remaining_minutes, logged_minutes, started_at,
                        work_category_id, created_at)
SELECT ('00000000-0000-0000-00d4-' || lpad((900000 + p.p * 10 + r.r)::text, 12, '0'))::uuid,
       ('00000000-0000-0000-00d2-' || lpad(p.p::text, 12, '0'))::uuid,
       90 + r.r,
       'PERF' || lpad(p.p::text, 2, '0') || '-' || (90 + r.r),
       'TASK',
       CASE r.r WHEN 0 THEN 'Sửa lỗi đồng bộ dữ liệu' ELSE 'Kiểm thử tích hợp đợt 2' END,
       CASE r.r WHEN 0 THEN 'IN_PROGRESS' ELSE 'TODO' END,
       'HIGH',
       CASE r.r WHEN 0 THEN (SELECT m.employee_id FROM perf_member m
                             WHERE m.p = p.p AND m.main_project ORDER BY m.n LIMIT 1) END,
       CASE r.r WHEN 0 THEN current_date - 3 ELSE current_date + 10 END,
       CASE r.r WHEN 0 THEN current_date - 10 ELSE current_date + 3 END,
       960, 480, 480,
       CASE r.r WHEN 0 THEN now() - interval '10 days' END,
       (SELECT id FROM perf_category WHERE rn = CASE r.r WHEN 0 THEN 9 ELSE 8 END),
       now() - interval '14 days'
FROM generate_series(1, 60) AS p(p)
         CROSS JOIN (VALUES (0), (1)) AS r(r)
WHERE EXISTS (SELECT 1 FROM perf_member m WHERE m.p = p.p AND m.main_project)
ON CONFLICT (id) DO NOTHING;

-- 3. Kỹ năng việc cần: 1 kỹ năng của dự án, mức 2 hoặc 3
INSERT INTO work_item_skills (id, work_item_id, skill_id, min_level)
SELECT ('00000000-0000-0000-00d5-' || lpad(t.t::text, 12, '0'))::uuid,
       ('00000000-0000-0000-00d4-' || lpad(t.t::text, 12, '0'))::uuid,
       s.id, 2 + t.i % 2
FROM perf_task t
         JOIN perf_skill s ON s.rn = 1 + (t.p * 3 + t.i % 2) % 30
WHERE EXISTS (SELECT 1 FROM work_items w WHERE w.id = ('00000000-0000-0000-00d4-' || lpad(t.t::text, 12, '0'))::uuid)
ON CONFLICT DO NOTHING;

COMMIT;

SELECT (SELECT count(*) FROM work_items WHERE id::text LIKE '00000000-0000-0000-00d4-%')      AS work_items,
       (SELECT count(*) FROM work_item_skills WHERE id::text LIKE '00000000-0000-0000-00d5-%') AS work_item_skills,
       (SELECT count(*) FROM employee_skills WHERE id::text LIKE '00000000-0000-0000-00d6-%')  AS employee_skills;
