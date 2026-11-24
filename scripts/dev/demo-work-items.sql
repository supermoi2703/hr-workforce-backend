-- =====================================================================================================
-- Việc mẫu cho dự án HRM và MINHLONG (3.11–3.13). CHỈ DÙNG Ở DB LOCAL, không phải migration.
--
-- Chạy SAU demo-projects.sql và sau khi app đã khởi động với V20261107_1.
-- Chạy lại không lỗi: id cố định, dòng đã có thì bỏ qua, riêng giờ log được ghi lại. Ngày tính theo hôm nay nên demo lúc nào cũng có việc đúng hạn.
--
-- Nội dung:
--   HRM dùng sprint (Scrum): 1 sprint đang chạy, 1 sprint kế hoạch, backlog, việc con, liên kết chặn, việc chung.
--   MINHLONG làm liên tục (Kanban).
--   Việc đã xong có sẵn lịch sử và giờ log nên tab Tổng quan có metric ngay.
--   Workload bước 1 (V20261123_1): mỗi việc có nhóm công việc và ngày. HRM-7, 8, 9 cố ý để trống ngày bắt đầu: lấy theo
--   sprint khi đọc. Việc chung (HRM-11) không có nhóm, không có ngày. Mức kỹ năng của nhóm: demo-work-categories.sql.
--
-- Xoá dữ liệu của file này (DELETE work_items kéo theo liên kết, kỹ năng, lịch sử, giờ log của việc mẫu):
--   DELETE FROM worklogs WHERE id::text LIKE '00000000-0000-0000-00cb-%';
--   DELETE FROM work_items WHERE id::text LIKE '00000000-0000-0000-00c9-%';
--   DELETE FROM sprints WHERE id::text LIKE '00000000-0000-0000-00c8-%';
-- =====================================================================================================

UPDATE projects SET sprint_enabled = true WHERE code = 'HRM';

INSERT INTO sprints (id, project_id, name, goal, status, start_date, end_date, committed_minutes)
SELECT ('00000000-0000-0000-00c8-' || lpad(s.n::text, 12, '0'))::uuid, p.id, s.name, s.goal, s.status,
       date_trunc('week', current_date)::date + s.start_offset, date_trunc('week', current_date)::date + s.end_offset,
       s.committed
FROM (VALUES
    (1, 'Sprint 12', 'Hoàn thiện chấm công và đơn từ', 'ACTIVE', -7, 6, 4320),
    (2, 'Sprint 13', 'Điều phối công việc', 'PLANNED', 7, 20, NULL::integer)
) AS s(n, name, goal, status, start_offset, end_offset, committed)
JOIN projects p ON p.code = 'HRM'
ON CONFLICT (id) DO NOTHING;

INSERT INTO work_items (id, project_id, number, task_key, parent_id, type, is_common, title, description, status, priority,
                        assignee_employee_id, reporter_employee_id, sprint_id, due_date, estimate_minutes,
                        remaining_minutes, logged_minutes, started_at, completed_at, created_at)
SELECT ('00000000-0000-0000-00c9-' || lpad(t.n::text, 12, '0'))::uuid, p.id, t.no, p.code || '-' || t.no, NULL, t.type, t.common,
       t.title, t.description, t.status, t.priority, a.id, r.id,
       CASE WHEN t.sprint IS NULL THEN NULL
            ELSE ('00000000-0000-0000-00c8-' || lpad(t.sprint::text, 12, '0'))::uuid END,
       CASE WHEN t.due_offset IS NULL THEN NULL ELSE current_date + t.due_offset END,
       t.estimate, t.remaining, t.logged,
       CASE WHEN t.started_ago IS NULL THEN NULL ELSE now() - make_interval(days => t.started_ago) END,
       CASE WHEN t.done_ago IS NULL THEN NULL ELSE now() - make_interval(days => t.done_ago) END,
       now() - make_interval(days => t.created_ago)
FROM (VALUES
    -- n, dự án, số, loại, chung, tiêu đề, mô tả, trạng thái, ưu tiên, người làm, người tạo, sprint, hạn, ước lượng, còn, đã log, bắt đầu, xong, tạo
    (1,  'HRM', 1,  'TASK',  false, 'Check-in khuôn mặt tại kiosk', 'Nhận diện 1:N, xác nhận khi khớp vừa.', 'DONE', 'HIGH', 'NV00013', 'NV00012', 1, -6, 960, 0, 1020, 12, 7, 14),
    (2,  'HRM', 2,  'TASK',  false, 'Bảng công theo tháng', NULL, 'DONE', 'HIGH', 'NV00015', 'NV00012', 1, -4, 720, 0, 660, 10, 5, 14),
    (3,  'HRM', 3,  'BUG',   false, 'Sai giờ chấm khi đổi múi giờ văn phòng', 'Xảy ra ở văn phòng Đà Nẵng.', 'DONE', 'URGENT', 'NV00017', 'NV00012', 1, -3, 240, 0, 300, 6, 4, 8),
    (4,  'HRM', 4,  'STORY', false, 'Đơn xin làm từ xa', 'Một ngày một đơn, tối đa theo chính sách.', 'IN_REVIEW', 'HIGH', 'NV00013', 'NV00012', 1, 1, 960, 120, 840, 6, NULL, 10),
    (5,  'HRM', 5,  'TASK',  false, 'Giải trình công', NULL, 'IN_PROGRESS', 'HIGH', 'NV00015', 'NV00012', 1, 2, 960, 600, 360, 4, NULL, 9),
    (6,  'HRM', 6,  'TASK',  false, 'Màn duyệt đơn cho quản lý', NULL, 'IN_PROGRESS', 'MEDIUM', 'NV00017', 'NV00012', 1, 3, 720, 480, 240, 3, NULL, 9),
    (7,  'HRM', 7,  'BUG',   false, 'Lỗi hiển thị lịch tháng trên điện thoại', NULL, 'TODO', 'MEDIUM', 'NV00021', 'NV00012', 1, 4, 480, 480, 0, NULL, NULL, 5),
    (8,  'HRM', 8,  'TASK',  false, 'Chốt công cuối tháng', 'Bị chặn bởi giải trình công.', 'TODO', 'HIGH', 'NV00021', 'NV00012', 2, 12, 1440, 1440, 0, NULL, NULL, 3),
    (9,  'HRM', 9,  'TASK',  false, 'Tính lương theo công', NULL, 'TODO', 'MEDIUM', NULL, 'NV00012', 2, 18, 1920, 1920, 0, NULL, NULL, 3),
    (10, 'HRM', 10, 'STORY', false, 'Phiếu lương cá nhân', NULL, 'TODO', 'LOW', NULL, 'NV00012', NULL, NULL, 960, 960, 0, NULL, NULL, 2),
    (11, 'HRM', 11, 'TASK',  true,  'Họp dự án', 'Việc chung: ai trong dự án cũng log được.', 'IN_PROGRESS', 'LOW', NULL, 'NV00012', NULL, NULL, NULL, NULL, 0, NULL, NULL, 20),
    (21, 'MINHLONG', 1, 'TASK', false, 'Trang giỏ hàng', NULL, 'DONE', 'HIGH', 'NV00014', 'NV00012', NULL, -5, 960, 0, 900, 9, 6, 12),
    (22, 'MINHLONG', 2, 'TASK', false, 'Cổng thanh toán', NULL, 'IN_PROGRESS', 'URGENT', 'NV00014', 'NV00012', NULL, 2, 1440, 840, 600, 5, NULL, 10),
    (23, 'MINHLONG', 3, 'BUG',  false, 'Sai tổng tiền khi có mã giảm giá', NULL, 'IN_REVIEW', 'HIGH', 'NV00016', 'NV00012', NULL, -1, 360, 60, 300, 4, NULL, 6),
    (24, 'MINHLONG', 4, 'TASK', false, 'Báo cáo doanh thu tuần', NULL, 'TODO', 'MEDIUM', 'NV00022', 'NV00012', NULL, 6, 720, 720, 0, NULL, NULL, 3),
    (25, 'MINHLONG', 5, 'TASK', false, 'Tối ưu tải trang chủ', NULL, 'TODO', 'LOW', NULL, 'NV00012', NULL, 14, 480, 480, 0, NULL, NULL, 2)
) AS t(n, code, no, type, common, title, description, status, priority, assignee, reporter, sprint, due_offset, estimate,
       remaining, logged, started_ago, done_ago, created_ago)
JOIN projects p ON p.code = t.code
LEFT JOIN employees a ON a.employee_code = t.assignee
LEFT JOIN employees r ON r.employee_code = t.reporter
ON CONFLICT (id) DO NOTHING;

-- Nhóm công việc và ngày bắt đầu (workload bước 1). UPDATE riêng để DB đã chạy file này trước đây cũng có.
-- Ngày bắt đầu = hạn trừ số ngày làm (lead), nên luôn không sau hạn dù DB được seed từ hôm nào. HRM-10 (backlog) chưa có
-- hạn nên được thêm hạn. Mọi việc (trừ việc chung) đều có ngày, trực tiếp hoặc qua sprint.
UPDATE work_items w
SET work_category_id   = c.id,
    due_date           = coalesce(w.due_date, current_date + x.due_offset),
    planned_start_date = CASE WHEN x.lead_days IS NULL THEN NULL
                              ELSE coalesce(w.due_date, current_date + x.due_offset) - x.lead_days END
FROM (VALUES
    (1,  'INTEGRATION', 6,    NULL::integer),
    (2,  'REPORT',      6,    NULL),
    (3,  'BUG_FIX',     3,    NULL),
    (4,  'API',         7,    NULL),
    (5,  'API',         6,    NULL),
    (6,  'SCREEN',      6,    NULL),
    (7,  'BUG_FIX',     NULL, NULL),
    (8,  'API',         NULL, NULL),
    (9,  'API',         NULL, NULL),
    (10, 'SCREEN',      9,    30),
    (21, 'SCREEN',      4,    NULL),
    (22, 'INTEGRATION', 7,    NULL),
    (23, 'BUG_FIX',     3,    NULL),
    (24, 'REPORT',      4,    NULL),
    (25, 'SCREEN',      6,    NULL)
) AS x(n, category, lead_days, due_offset)
JOIN work_categories c ON c.code = x.category
WHERE w.id = ('00000000-0000-0000-00c9-' || lpad(x.n::text, 12, '0'))::uuid
  AND w.work_category_id IS NULL;

-- Việc con
UPDATE work_items SET parent_id = '00000000-0000-0000-00c9-000000000004'::uuid
WHERE id = '00000000-0000-0000-00c9-000000000006'::uuid AND parent_id IS NULL;

-- Giải trình công (HRM-5) chặn Chốt công (HRM-8)
INSERT INTO work_item_links (id, blocker_work_item_id, blocked_work_item_id)
VALUES ('00000000-0000-0000-00cc-000000000001', '00000000-0000-0000-00c9-000000000005',
        '00000000-0000-0000-00c9-000000000008')
ON CONFLICT DO NOTHING;

-- Lịch sử để tab Tổng quan có metric. Id tính từ số việc nên chạy lại không nhân đôi.
INSERT INTO work_item_history (id, work_item_id, project_id, actor_employee_id, kind, from_value, to_value, occurred_at)
SELECT ('00000000-0000-0000-00ca-' || lpad((seq * 100 + right(w.id::text, 3)::int)::text, 12, '0'))::uuid, w.id, w.project_id,
       w.reporter_employee_id, e.kind, e.from_value, e.to_value, e.occurred_at
FROM work_items w
CROSS JOIN LATERAL (VALUES
    (1, 'CREATED', NULL, 'TODO', w.created_at),
    (2, 'STATUS_CHANGED', 'TODO', 'IN_PROGRESS', w.started_at),
    (3, 'STATUS_CHANGED', 'IN_PROGRESS', w.status, w.completed_at)
) AS e(seq, kind, from_value, to_value, occurred_at)
WHERE w.id::text LIKE '00000000-0000-0000-00c9-%' AND e.occurred_at IS NOT NULL
ON CONFLICT (id) DO NOTHING;

-- Giờ đã log chia thành phần 4 giờ, mỗi người mỗi ngày một phần, lùi dần theo ngày làm việc: đúng trần 8 giờ một ngày.
-- Ngày tính theo hôm nay nên xoá dòng cũ của file này rồi ghi lại.
DELETE FROM worklogs WHERE id::text LIKE '00000000-0000-0000-00cb-%';

WITH chunks AS (
    SELECT w.id, w.project_id, w.assignee_employee_id, c.n,
           least(240, w.logged_minutes - (c.n - 1) * 240) AS minutes,
           row_number() OVER (PARTITION BY w.assignee_employee_id ORDER BY w.id, c.n) AS turn
    FROM work_items w
             CROSS JOIN LATERAL generate_series(1, ceil(w.logged_minutes / 240.0)::int) AS c(n)
    WHERE w.id::text LIKE '00000000-0000-0000-00c9-%' AND w.logged_minutes > 0 AND w.assignee_employee_id IS NOT NULL
), workdays AS (
    SELECT d::date AS day, row_number() OVER (ORDER BY d DESC) AS turn
    FROM generate_series(current_date - 1, current_date - 60, interval '-1 day') AS d
    WHERE extract(isodow FROM d) < 6
)
INSERT INTO worklogs (id, work_item_id, project_id, employee_id, work_date, minutes, note)
SELECT ('00000000-0000-0000-00cb-' || lpad((c.n * 1000 + right(c.id::text, 3)::int)::text, 12, '0'))::uuid,
       c.id, c.project_id, c.assignee_employee_id, d.day, c.minutes, 'Dữ liệu mẫu'
FROM chunks c
         JOIN workdays d ON d.turn = c.turn
ON CONFLICT (id) DO NOTHING;

-- Cấp số việc tiếp theo cho đúng, tránh trùng mã khi tạo việc mới trên giao diện.
UPDATE projects p
SET next_task_no = (SELECT coalesce(max(w.number), 0) FROM work_items w WHERE w.project_id = p.id)
WHERE p.code IN ('HRM', 'MINHLONG') AND p.next_task_no < (SELECT coalesce(max(w.number), 0) FROM work_items w WHERE w.project_id = p.id);

-- Mốc cho KPI (bước K0): cùng câu với migration V20261127_2, chỉ đụng việc đã bắt đầu mà chưa có mốc.
WITH starts AS (
    SELECT w.id,
           coalesce((SELECT min(h.occurred_at)
                     FROM work_item_history h
                     WHERE h.work_item_id = w.id AND h.kind = 'STATUS_CHANGED' AND h.to_value = 'IN_PROGRESS'),
                    w.started_at) AS t
    FROM work_items w
    WHERE w.baseline_set_at IS NULL
), resolved AS (
    SELECT s.id, s.t,
           CASE WHEN eb.found THEN eb.val WHEN ea.found THEN ea.val ELSE w.estimate_minutes::text END AS estimate,
           CASE WHEN db.found THEN db.val WHEN da.found THEN da.val ELSE w.due_date::text END AS due
    FROM starts s
    JOIN work_items w ON w.id = s.id
    LEFT JOIN LATERAL (SELECT true AS found, h.to_value AS val
                       FROM work_item_history h
                       WHERE h.work_item_id = s.id AND h.kind = 'ESTIMATE_CHANGED' AND h.occurred_at <= s.t
                       ORDER BY h.occurred_at DESC, h.id DESC
                       LIMIT 1) eb ON true
    LEFT JOIN LATERAL (SELECT true AS found, h.from_value AS val
                       FROM work_item_history h
                       WHERE h.work_item_id = s.id AND h.kind = 'ESTIMATE_CHANGED' AND h.occurred_at > s.t
                       ORDER BY h.occurred_at, h.id
                       LIMIT 1) ea ON true
    LEFT JOIN LATERAL (SELECT true AS found, h.to_value AS val
                       FROM work_item_history h
                       WHERE h.work_item_id = s.id AND h.kind = 'DUE_CHANGED' AND h.occurred_at <= s.t
                       ORDER BY h.occurred_at DESC, h.id DESC
                       LIMIT 1) db ON true
    LEFT JOIN LATERAL (SELECT true AS found, h.from_value AS val
                       FROM work_item_history h
                       WHERE h.work_item_id = s.id AND h.kind = 'DUE_CHANGED' AND h.occurred_at > s.t
                       ORDER BY h.occurred_at, h.id
                       LIMIT 1) da ON true
    WHERE s.t IS NOT NULL
)
UPDATE work_items w
SET baseline_estimate_minutes = r.estimate::integer,
    baseline_due_date         = r.due::date,
    baseline_set_at           = r.t
FROM resolved r
WHERE w.id = r.id;
