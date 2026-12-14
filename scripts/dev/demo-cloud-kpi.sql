-- KPI demo T-3, T-2, T-1. Chạy sau refresh và sau demo-cloud-two-level.sql nếu dùng.
BEGIN;
SET LOCAL TIME ZONE 'Asia/Ho_Chi_Minh';
SELECT pg_advisory_xact_lock(hashtext('demo-cloud.sql'));

CREATE TEMP TABLE demo_kpi_clock ON COMMIT DROP AS
SELECT coalesce(NULL::date, current_date) AS today;

CREATE TEMP TABLE demo_kpi_months ON COMMIT DROP AS
SELECT age, month_start, (month_start + interval '1 month')::date - 1 AS month_end
FROM demo_kpi_clock
CROSS JOIN generate_series(1, 3) AS series(age)
CROSS JOIN LATERAL (
    SELECT (date_trunc('month', today) - make_interval(months => age))::date AS month_start
) bounds;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM payroll_periods p JOIN demo_kpi_months m ON m.month_start = p.period_month
               WHERE m.age = 1) THEN
        RAISE NOTICE 'Kỳ lương T-1 đã tồn tại. Kết quả lương giữ nguyên cho tới khi đặt lại hoặc tính lại.';
    END IF;
END $$;

CREATE TEMP TABLE demo_kpi_actors ON COMMIT DROP AS
SELECT max(id::text) FILTER (WHERE email = 'hr.company@demo.local')::uuid AS hr_id,
       max(employee_id::text) FILTER (WHERE email = 'pm.hn@demo.local')::uuid AS pm_id,
       max(employee_id::text) FILTER (WHERE email = 'manager.hn@demo.local')::uuid AS manager_id,
       max(employee_id::text) FILTER (WHERE email = 'employee1.hn@demo.local')::uuid AS employee_id
FROM users
WHERE email IN ('hr.company@demo.local', 'pm.hn@demo.local', 'manager.hn@demo.local', 'employee1.hn@demo.local');

INSERT INTO kpi_periods (id, period_month)
SELECT ('00000000-0000-0000-f011-' || to_char(month_start, 'YYYYMMDD') || '0000')::uuid, month_start
FROM demo_kpi_months
ON CONFLICT (period_month) DO NOTHING;

-- Tuần tự với API KPI. Phạm vi hồ sơ demo giống refresh, kể cả người vào hoặc nghỉ giữa tháng.
SELECT p.id
FROM kpi_periods p JOIN demo_kpi_months m ON m.month_start = p.period_month
ORDER BY p.period_month FOR UPDATE OF p;

CREATE TEMP TABLE demo_kpi_people ON COMMIT DROP AS
SELECT p.id AS period_id, e.id AS employee_id, e.office_id, o.active AS office_active, m.*,
       greatest(e.hire_date, m.month_start) AS employed_from,
       least(e.termination_date, m.month_end) AS employed_to,
       right(e.id::text, 4)::integer
           + CASE WHEN e.id::text LIKE '00000000-0000-0000-f001-%' THEN 40 ELSE 0 END AS person_no,
       CASE WHEN e.id = director.id THEN NULL
            WHEN e.id = head.id THEN director.id
            ELSE coalesce(nullif(lead.id, e.id), head.id, director.id) END AS manager_id
FROM demo_kpi_months m
JOIN kpi_periods p ON p.period_month = m.month_start
JOIN employees e ON (e.hire_date IS NULL OR e.hire_date <= m.month_end)
               AND (e.termination_date IS NULL OR e.termination_date >= m.month_start)
JOIN offices o ON o.id = e.office_id AND o.code IN ('HN', 'HCM', 'DN')
LEFT JOIN departments d ON d.id = e.department_id
LEFT JOIN teams t ON t.id = e.team_id
LEFT JOIN employees head ON head.id = d.head_employee_id AND head.department_id = d.id AND head.status <> 'TERMINATED'
LEFT JOIN employees lead ON lead.id = t.lead_employee_id AND lead.team_id = t.id AND lead.status <> 'TERMINATED'
-- Như refresh, ưu tiên trưởng team rồi trưởng phòng. OrgQueryService dùng giám đốc khi thiếu cả hai.
LEFT JOIN (
    SELECT h.id FROM departments exec
    JOIN employees h ON h.id = exec.head_employee_id AND h.department_id = exec.id AND h.status <> 'TERMINATED'
    WHERE exec.is_executive ORDER BY exec.id LIMIT 1
) director ON true
WHERE e.id::text LIKE ANY (ARRAY['00000000-0000-0000-00c5-%', '00000000-0000-0000-f001-%']);

-- KpiTaskReader: lấy lần DONE đầu, kể cả task đã mở lại. Quá tháng của hạn thì tính một lần ở tháng hạn,
-- cho người đang giữ việc. OfficeCalendarServiceImpl hiện dùng giờ Việt Nam cho mọi văn phòng.
CREATE TEMP TABLE demo_kpi_tasks ON COMMIT DROP AS
WITH source AS (
    SELECT t.id AS task_id, t.task_key, t.project_id, t.assignee_employee_id,
           coalesce(fd.done_at, t.completed_at) AS completed_at,
           CASE WHEN ad.found THEN ad.assignee ELSE t.assignee_employee_id END AS done_assignee,
           coalesce(t.baseline_due_date, t.due_date) AS due,
           t.baseline_set_at IS NULL AS no_baseline,
           CASE WHEN t.baseline_set_at IS NULL THEN t.estimate_minutes
                ELSE t.baseline_estimate_minutes END AS baseline_minutes
    FROM work_items t
    LEFT JOIN LATERAL (
        SELECT min(h.occurred_at) AS done_at FROM work_item_history h
        WHERE h.work_item_id = t.id AND h.kind = 'STATUS_CHANGED' AND h.to_value = 'DONE'
    ) fd ON true
    LEFT JOIN LATERAL (
        SELECT true AS found, h.to_value::uuid AS assignee FROM work_item_history h
        WHERE h.work_item_id = t.id AND h.kind = 'ASSIGNEE_CHANGED' AND h.occurred_at <= fd.done_at
        ORDER BY h.occurred_at DESC, h.id DESC LIMIT 1
    ) ad ON true
    WHERE NOT t.is_common AND t.status <> 'CANCELLED'
      AND coalesce(t.baseline_due_date, t.due_date) IS NOT NULL
      AND NOT EXISTS (SELECT 1 FROM work_items c WHERE c.parent_id = t.id)
), counted AS (
    SELECT s.*, completed_at::date AS done_day, date_trunc('month', due)::date AS due_month,
           date_trunc('month', completed_at)::date AS done_month
    FROM source s
)
SELECT p.period_id, p.employee_id, t.task_id, t.task_key, t.project_id, t.baseline_minutes, t.no_baseline,
       t.due, t.completed_at, coalesce(t.done_day <= t.due, false) AS on_time,
       t.done_month = p.month_start AS completed_in_month
FROM counted t
JOIN demo_kpi_people p ON p.month_start = least(t.done_month, t.due_month)
    AND p.employee_id = CASE WHEN t.done_month <= t.due_month THEN t.done_assignee ELSE t.assignee_employee_id END
CROSS JOIN demo_kpi_clock c
WHERE t.done_month <= t.due_month OR t.due < c.today;

CREATE TEMP TABLE demo_kpi_projects ON COMMIT DROP AS
SELECT period_id, employee_id, project_id, bool_or(completed_in_month) AS has_done_in_month,
       coalesce(sum(greatest(0, baseline_minutes)) FILTER (WHERE completed_at IS NOT NULL), 0) AS done_minutes
FROM demo_kpi_tasks GROUP BY period_id, employee_id, project_id;

-- Ưu tiên PM còn phụ trách vào cuối tháng. Dự án kết thúc giữa tháng vẫn có người chấm.
CREATE TEMP TABLE demo_kpi_pm ON COMMIT DROP AS
SELECT DISTINCT ON (period_id, pm.project_id) period_id, pm.project_id, pm.employee_id AS pm_id
FROM (SELECT DISTINCT period_id, month_start, month_end FROM demo_kpi_people) p
JOIN project_members pm ON pm.role = 'PM' AND pm.from_date <= p.month_end
    AND coalesce(pm.to_date, p.month_end) >= p.month_start
ORDER BY period_id, pm.project_id, (coalesce(pm.to_date, p.month_end) >= p.month_end) DESC,
         coalesce(pm.to_date, p.month_end) DESC, pm.employee_id;

-- Giữ ba người CLVINAPAY cho PM chấm trên giao diện. Nếu đã chấm qua UI, giữ điểm và nhường chỗ cho người khác.
CREATE TEMP TABLE demo_kpi_pm_pending ON COMMIT DROP AS
SELECT t.period_id, t.employee_id, t.project_id
FROM demo_kpi_projects t
JOIN demo_kpi_people p USING (period_id, employee_id)
JOIN projects j ON j.id = t.project_id AND j.code = 'CLVINAPAY'
JOIN demo_kpi_pm pm USING (period_id, project_id)
CROSS JOIN demo_kpi_actors a
WHERE p.age = 1 AND pm.pm_id = a.pm_id AND t.employee_id <> pm.pm_id AND t.has_done_in_month
  AND NOT EXISTS (
    SELECT 1 FROM kpi_project_ratings r WHERE (r.period_id, r.employee_id, r.project_id)
        = (t.period_id, t.employee_id, t.project_id)
      AND (r.created_by IS NOT NULL OR r.updated_by IS NOT NULL OR r.id::text NOT LIKE '00000000-0000-0000-f022-%')
  )
  AND NOT EXISTS (
    SELECT 1 FROM kpi_reviews r WHERE (r.period_id, r.employee_id) = (t.period_id, t.employee_id)
      AND r.status = 'LOCKED' AND (r.created_by IS NOT NULL OR r.updated_by IS NOT NULL)
  )
ORDER BY md5('pending:' || t.employee_id), t.employee_id
LIMIT 3;

CREATE TEMP TABLE demo_kpi_ratings ON COMMIT DROP AS
SELECT ('00000000-0000-0000-f022-' || left(hash.key, 12))::uuid AS id,
       t.period_id, t.employee_id, t.project_id, pm.pm_id,
       CASE WHEN bucket.n < 3 THEN 1 WHEN bucket.n < 13 THEN 2 WHEN bucket.n < 48 THEN 3
            WHEN bucket.n < 88 THEN 4 ELSE 5 END AS rating,
       ('x' || substr(hash.key, 21, 8))::bit(32)::bigint % 3 = 0 AS with_note,
       (p.month_end + 1 + time '14:00') AT TIME ZONE 'Asia/Ho_Chi_Minh' AS rated_at
FROM demo_kpi_projects t
JOIN demo_kpi_people p USING (period_id, employee_id)
JOIN demo_kpi_pm pm USING (period_id, project_id)
CROSS JOIN LATERAL (SELECT md5(p.month_start || ':' || t.employee_id || ':' || t.project_id) AS key) hash
CROSS JOIN LATERAL (SELECT ('x' || substr(hash.key, 13, 8))::bit(32)::bigint % 100 AS n) bucket
WHERE t.has_done_in_month AND t.employee_id <> pm.pm_id
  AND NOT EXISTS (
    SELECT 1 FROM demo_kpi_pm_pending pending WHERE (pending.period_id, pending.employee_id, pending.project_id)
        = (t.period_id, t.employee_id, t.project_id)
  );

DELETE FROM kpi_project_ratings r
USING demo_kpi_people p
WHERE (r.period_id, r.employee_id) = (p.period_id, p.employee_id)
  AND r.id::text LIKE '00000000-0000-0000-f022-%' AND r.created_by IS NULL AND r.updated_by IS NULL
  AND NOT EXISTS (SELECT 1 FROM demo_kpi_ratings expected WHERE expected.id = r.id);

INSERT INTO kpi_project_ratings (id, period_id, employee_id, project_id, rater_employee_id, rating, note,
                                 rated_at, created_at, updated_at)
SELECT id, period_id, employee_id, project_id, pm_id, rating,
       CASE WHEN with_note THEN (ARRAY['Cần hỗ trợ để hoàn tất các đầu việc được giao.',
           'Cần chủ động báo vướng mắc và theo sát tiến độ hơn.', 'Hoàn thành các đầu việc theo yêu cầu.',
           'Bàn giao rõ ràng và chủ động phối hợp với nhóm.', 'Chủ động tháo gỡ vướng mắc, bàn giao chất lượng cao.'])[rating] END,
       rated_at, rated_at, rated_at
FROM demo_kpi_ratings
ON CONFLICT (period_id, employee_id, project_id) DO UPDATE
SET rater_employee_id = excluded.rater_employee_id, rating = excluded.rating, note = excluded.note,
    rated_at = excluded.rated_at, updated_at = now(), version = kpi_project_ratings.version + 1
WHERE kpi_project_ratings.id = excluded.id
  AND kpi_project_ratings.created_by IS NULL AND kpi_project_ratings.updated_by IS NULL
  AND (kpi_project_ratings.rater_employee_id, kpi_project_ratings.rating, kpi_project_ratings.note,
       kpi_project_ratings.rated_at)
      IS DISTINCT FROM (excluded.rater_employee_id, excluded.rating, excluded.note, excluded.rated_at);

-- KpiParamsProvider: đọc theo cuối tháng, chỉ hai mức đạt có ghi đè theo văn phòng.
CREATE TEMP TABLE demo_kpi_params ON COMMIT DROP AS
SELECT p.period_id, p.office_id, jsonb_object_agg(d.key, v.value::numeric) AS settings
FROM (SELECT DISTINCT period_id, month_end, office_id FROM demo_kpi_people) p
CROSS JOIN policy_definitions d
LEFT JOIN LATERAL (
    SELECT pv.value FROM policy_values pv
    WHERE pv.policy_key = d.key AND pv.valid_from <= p.month_end
      AND (pv.office_id IS NULL OR (d.office_overridable AND pv.office_id = p.office_id
           AND d.key IN ('kpi.target_on_time', 'kpi.target_attendance')))
    ORDER BY (pv.office_id IS NOT NULL) DESC, pv.valid_from DESC LIMIT 1
) v ON true
WHERE d.key IN ('kpi.weight_on_time', 'kpi.weight_attendance', 'kpi.weight_rating', 'kpi.target_on_time',
    'kpi.target_attendance', 'kpi.criterion_cap', 'payroll.kpi_cap', 'payroll.kpi_min_threshold',
    'kpi.rating_factor_1', 'kpi.rating_factor_2', 'kpi.rating_factor_3', 'kpi.rating_factor_4', 'kpi.rating_factor_5')
GROUP BY p.period_id, p.office_id;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM demo_kpi_params WHERE
        (SELECT count(value) FROM jsonb_each_text(settings)) <> 13) THEN
        RAISE EXCEPTION 'Thiếu tham số KPI có hiệu lực vào ngày cuối tháng.';
    END IF;
END $$;

-- KpiCalculator dùng DECIMAL64 (16 chữ số có nghĩa, HALF_EVEN) ở mỗi phép chia và phép nhân trọng số.
CREATE FUNCTION pg_temp.demo_kpi_decimal64(numerator numeric, denominator numeric) RETURNS numeric
LANGUAGE sql IMMUTABLE STRICT AS $$
    WITH guess AS (
        SELECT abs(numerator) AS n, abs(denominator) AS d,
               15 - floor(log(10::numeric, nullif(abs(numerator) / abs(denominator), 0)))::int AS places
    ), corrected AS (
        SELECT n, d, places + CASE WHEN n * ('1e' || places)::numeric < d * 1e15 THEN 1
                                   WHEN n * ('1e' || places)::numeric >= d * 1e16 THEN -1 ELSE 0 END AS places
        FROM guess
    ), divided AS (
        SELECT div(n * ('1e' || places)::numeric, d) AS q, mod(n * ('1e' || places)::numeric, d) AS r, d, places
        FROM corrected
    )
    SELECT CASE WHEN numerator = 0 THEN 0 ELSE sign(numerator) * sign(denominator)
        * (q + CASE WHEN 2 * r > d OR (2 * r = d AND mod(q, 2) = 1) THEN 1 ELSE 0 END)
        * ('1e' || -places)::numeric END
    FROM divided
$$;

CREATE TEMP TABLE demo_kpi_results ON COMMIT DROP AS
WITH task_totals AS (
    SELECT period_id, employee_id, sum(greatest(baseline_minutes, 0))::int AS task_minutes,
           sum(CASE WHEN on_time THEN greatest(baseline_minutes, 0) ELSE 0 END)::int AS on_time_minutes,
           count(*) FILTER (WHERE no_baseline)::int AS no_baseline_tasks
    FROM demo_kpi_tasks GROUP BY period_id, employee_id
), rating_totals AS (
    SELECT j.period_id, j.employee_id, count(*)::int AS rating_projects, count(r.id)::int AS rated_projects,
           CASE WHEN sum(j.done_minutes) FILTER (WHERE r.id IS NOT NULL) = 0
                THEN pg_temp.demo_kpi_decimal64(sum(f.factor), count(r.id))
                ELSE pg_temp.demo_kpi_decimal64(sum(f.factor * j.done_minutes),
                     sum(j.done_minutes) FILTER (WHERE r.id IS NOT NULL)) END AS rating_score
    FROM demo_kpi_projects j
    JOIN demo_kpi_people p USING (period_id, employee_id)
    JOIN demo_kpi_params k USING (period_id, office_id)
    LEFT JOIN kpi_project_ratings r USING (period_id, employee_id, project_id)
    CROSS JOIN LATERAL (SELECT (k.settings ->> ('kpi.rating_factor_' || r.rating))::numeric AS factor) f
    GROUP BY j.period_id, j.employee_id
), inputs AS (
    SELECT p.*, k.settings, coalesce(t.task_minutes, 0) AS task_minutes,
           coalesce(t.on_time_minutes, 0) AS on_time_minutes, coalesce(t.no_baseline_tasks, 0) AS no_baseline_tasks,
           worked.paid_units, calendar.standard_days,
           coalesce(j.rating_projects, 0) AS rating_projects, coalesce(j.rated_projects, 0) AS rated_projects,
           j.rating_score, pg_temp.demo_kpi_decimal64(t.on_time_minutes, nullif(t.task_minutes, 0)) AS on_time_ratio,
           pg_temp.demo_kpi_decimal64(worked.paid_units, nullif(calendar.standard_days, 0)) AS attendance_ratio
    FROM demo_kpi_people p
    JOIN demo_kpi_params k USING (period_id, office_id)
    LEFT JOIN task_totals t USING (period_id, employee_id)
    LEFT JOIN rating_totals j USING (period_id, employee_id)
    -- TimesheetQueryService lấy mọi paid_units đã lưu trong thời gian làm việc, kể cả ngày ngoài lịch chuẩn.
    CROSS JOIN LATERAL (
        SELECT coalesce(sum(d.paid_units), 0) AS paid_units FROM timesheet_days d
        WHERE d.employee_id = p.employee_id AND d.work_date BETWEEN p.employed_from AND p.employed_to
    ) worked
    CROSS JOIN LATERAL (
        SELECT count(*)::int AS standard_days
        FROM generate_series(0, p.employed_to - p.employed_from) AS days(n)
        LEFT JOIN LATERAL (
            SELECT s.kind FROM calendar_special_days s
            WHERE s.day = p.employed_from + days.n AND s.kind IN ('HOLIDAY', 'WORKDAY')
              AND ((p.office_active AND s.office_id = p.office_id) OR s.office_id IS NULL)
            ORDER BY (s.office_id IS NOT NULL) DESC LIMIT 1
        ) special ON true
        WHERE coalesce(special.kind = 'WORKDAY', extract(isodow FROM p.employed_from + days.n) BETWEEN 1 AND 5)
    ) calendar
), scores AS (
    SELECT i.*,
           CASE WHEN on_time_ratio IS NOT NULL THEN least(
                pg_temp.demo_kpi_decimal64(on_time_ratio, (settings ->> 'kpi.target_on_time')::numeric),
                (settings ->> 'kpi.criterion_cap')::numeric) END AS on_time_score,
           CASE WHEN attendance_ratio IS NOT NULL THEN least(
                pg_temp.demo_kpi_decimal64(attendance_ratio, (settings ->> 'kpi.target_attendance')::numeric),
                (settings ->> 'kpi.criterion_cap')::numeric) END AS attendance_score
    FROM inputs i
)
SELECT s.*, CASE WHEN weighted.coefficient < (settings ->> 'payroll.kpi_min_threshold')::numeric THEN 0
                 ELSE weighted.coefficient END AS machine_coefficient
FROM scores s
CROSS JOIN LATERAL (
    -- KpiCalculator chia lại trọng số theo điểm có mặt. Làm tròn hệ số trước khi so ngưỡng dưới.
    SELECT CASE WHEN count(*) > 0 THEN round(least(
        sum(pg_temp.demo_kpi_decimal64(pg_temp.demo_kpi_decimal64(score * weight, 1), total)),
        (settings ->> 'payroll.kpi_cap')::numeric), 3) END AS coefficient
    FROM (
        SELECT score, weight, sum(weight) OVER () AS total
        FROM (VALUES (s.on_time_score, (settings ->> 'kpi.weight_on_time')::numeric),
                     (s.attendance_score, (settings ->> 'kpi.weight_attendance')::numeric),
                     (s.rating_score, (settings ->> 'kpi.weight_rating')::numeric)) AS parts(score, weight)
        WHERE score IS NOT NULL
    ) present
    WHERE total > 0
) weighted;

CREATE TEMP TABLE demo_kpi_review_plan ON COMMIT DROP AS
WITH manager_pending AS (
    SELECT r.employee_id
    FROM demo_kpi_results r CROSS JOIN demo_kpi_actors a
    WHERE r.age = 1 AND r.manager_id = a.manager_id AND r.employee_id IS DISTINCT FROM a.employee_id
      AND r.rated_projects = r.rating_projects AND r.rated_projects > 0
      AND NOT EXISTS (
        SELECT 1 FROM kpi_reviews k WHERE (k.period_id, k.employee_id) = (r.period_id, r.employee_id)
          AND k.status = 'LOCKED' AND (k.created_by IS NOT NULL OR k.updated_by IS NOT NULL)
      )
    ORDER BY md5('manager:' || r.employee_id), r.employee_id LIMIT 4
), ranked AS (
    SELECT r.*, r.age = 1 AND (coalesce(r.employee_id = a.employee_id, false)
                              OR mp.employee_id IS NOT NULL OR pm.employee_id IS NOT NULL)
               AS demo_pending, md5('lock:' || r.month_start || ':' || r.employee_id) AS lock_hash
    FROM demo_kpi_results r
    CROSS JOIN demo_kpi_actors a
    LEFT JOIN manager_pending mp ON mp.employee_id = r.employee_id
    LEFT JOIN demo_kpi_pm_pending pm ON (pm.period_id, pm.employee_id) = (r.period_id, r.employee_id)
), flags AS (
    SELECT r.*, age > 1 OR (NOT demo_pending AND row_number() OVER (
        PARTITION BY period_id ORDER BY demo_pending, lock_hash, employee_id
    ) <= round(count(*) OVER (PARTITION BY period_id) * 0.6)) AS locked
    FROM ranked r
)
SELECT f.*, (month_end + 2 + time '18:00') AT TIME ZONE 'Asia/Ho_Chi_Minh' AS computed_at,
       CASE WHEN locked THEN (month_end + 5 + time '16:00') AT TIME ZONE 'Asia/Ho_Chi_Minh' END AS locked_at,
       CASE WHEN age > 1 AND manager_id IS NOT NULL AND machine_coefficient IS NOT NULL
                  AND ('x' || substr(lock_hash, 1, 8))::bit(32)::bigint % 20 = 0
                  AND machine_coefficient NOT IN (0, (settings ->> 'payroll.kpi_cap')::numeric)
            THEN least((settings ->> 'payroll.kpi_cap')::numeric, machine_coefficient + 0.05) END AS adjusted
FROM flags f;

INSERT INTO kpi_reviews (id, period_id, employee_id, office_id, status, task_minutes, on_time_minutes,
                         no_baseline_tasks, on_time_ratio, on_time_score, paid_units, standard_days,
                         attendance_ratio, attendance_score, rating_projects, rated_projects, rating_score,
                         machine_coefficient, computed_at, locked_by_employee_id, locked_at, adjusted_coefficient,
                         adjust_reason, adjusted_at, adjusted_by_employee_id)
SELECT ('00000000-0000-0000-f012-' || to_char(month_start, 'YYYYMMDD') || lpad(person_no::text, 4, '0'))::uuid,
       period_id, employee_id, office_id, CASE WHEN locked THEN 'LOCKED' ELSE 'IN_REVIEW' END,
       task_minutes, on_time_minutes, no_baseline_tasks, round(on_time_ratio, 4), round(on_time_score, 4),
       paid_units, standard_days, round(attendance_ratio, 4), round(attendance_score, 4), rating_projects,
       rated_projects, round(rating_score, 4), machine_coefficient, computed_at,
       CASE WHEN locked THEN manager_id END, locked_at, adjusted,
       CASE WHEN adjusted IS NOT NULL THEN 'Ghi nhận hỗ trợ bàn giao và hướng dẫn đồng đội ngoài các việc được giao.' END,
       CASE WHEN adjusted IS NOT NULL THEN locked_at END, CASE WHEN adjusted IS NOT NULL THEN manager_id END
FROM demo_kpi_review_plan
ON CONFLICT (period_id, employee_id) DO UPDATE
SET (office_id, status, task_minutes, on_time_minutes, no_baseline_tasks, on_time_ratio, on_time_score,
     paid_units, standard_days, attendance_ratio, attendance_score, rating_projects, rated_projects, rating_score,
     machine_coefficient, computed_at, locked_by_employee_id, locked_at, adjusted_coefficient, adjust_reason,
     adjusted_at, adjusted_by_employee_id)
    = (excluded.office_id, excluded.status, excluded.task_minutes, excluded.on_time_minutes, excluded.no_baseline_tasks,
       excluded.on_time_ratio, excluded.on_time_score, excluded.paid_units, excluded.standard_days,
       excluded.attendance_ratio, excluded.attendance_score, excluded.rating_projects, excluded.rated_projects,
       excluded.rating_score, excluded.machine_coefficient, excluded.computed_at, excluded.locked_by_employee_id,
       excluded.locked_at, excluded.adjusted_coefficient, excluded.adjust_reason, excluded.adjusted_at,
       excluded.adjusted_by_employee_id),
    updated_at = now(), version = kpi_reviews.version + 1
WHERE kpi_reviews.created_by IS NULL AND kpi_reviews.updated_by IS NULL
  AND (kpi_reviews.office_id, kpi_reviews.status, kpi_reviews.task_minutes, kpi_reviews.on_time_minutes,
       kpi_reviews.no_baseline_tasks, kpi_reviews.on_time_ratio, kpi_reviews.on_time_score, kpi_reviews.paid_units,
       kpi_reviews.standard_days, kpi_reviews.attendance_ratio, kpi_reviews.attendance_score, kpi_reviews.rating_projects,
       kpi_reviews.rated_projects, kpi_reviews.rating_score, kpi_reviews.machine_coefficient, kpi_reviews.computed_at,
       kpi_reviews.locked_by_employee_id, kpi_reviews.locked_at, kpi_reviews.adjusted_coefficient, kpi_reviews.adjust_reason,
       kpi_reviews.adjusted_at, kpi_reviews.adjusted_by_employee_id)
      IS DISTINCT FROM
      (excluded.office_id, excluded.status, excluded.task_minutes, excluded.on_time_minutes, excluded.no_baseline_tasks,
       excluded.on_time_ratio, excluded.on_time_score, excluded.paid_units, excluded.standard_days,
       excluded.attendance_ratio, excluded.attendance_score, excluded.rating_projects, excluded.rated_projects,
       excluded.rating_score, excluded.machine_coefficient, excluded.computed_at, excluded.locked_by_employee_id,
       excluded.locked_at, excluded.adjusted_coefficient, excluded.adjust_reason, excluded.adjusted_at,
       excluded.adjusted_by_employee_id);

CREATE TEMP TABLE demo_kpi_reviews ON COMMIT DROP AS
SELECT r.id AS review_id, r.period_id, r.employee_id
FROM kpi_reviews r JOIN demo_kpi_people p USING (period_id, employee_id)
WHERE r.created_by IS NULL AND r.updated_by IS NULL;

DELETE FROM kpi_review_tasks s USING demo_kpi_reviews r
WHERE s.review_id = r.review_id AND NOT EXISTS (
    SELECT 1 FROM demo_kpi_tasks t
    WHERE (t.period_id, t.employee_id, t.task_id) = (r.period_id, r.employee_id, s.task_id)
);

INSERT INTO kpi_review_tasks (review_id, task_id, task_key, project_id, baseline_minutes, no_baseline,
                              baseline_due_date, completed_at, on_time)
SELECT r.review_id, t.task_id, t.task_key, t.project_id, t.baseline_minutes, t.no_baseline, t.due,
       t.completed_at, t.on_time
FROM demo_kpi_tasks t JOIN demo_kpi_reviews r USING (period_id, employee_id)
ON CONFLICT (review_id, task_id) DO UPDATE
SET (task_key, project_id, baseline_minutes, no_baseline, baseline_due_date, completed_at, on_time)
    = (excluded.task_key, excluded.project_id, excluded.baseline_minutes, excluded.no_baseline,
       excluded.baseline_due_date, excluded.completed_at, excluded.on_time),
    updated_at = now(), version = kpi_review_tasks.version + 1
WHERE (kpi_review_tasks.task_key, kpi_review_tasks.project_id, kpi_review_tasks.baseline_minutes,
       kpi_review_tasks.no_baseline, kpi_review_tasks.baseline_due_date, kpi_review_tasks.completed_at, kpi_review_tasks.on_time)
      IS DISTINCT FROM (excluded.task_key, excluded.project_id, excluded.baseline_minutes, excluded.no_baseline,
                        excluded.baseline_due_date, excluded.completed_at, excluded.on_time);

UPDATE kpi_periods p
SET (status, rating_started_at, rating_started_by, review_started_at, review_started_by, computed_at, locked_at, locked_by)
    = (dates.status, dates.rating_started, a.hr_id, dates.review_started, a.hr_id, dates.computed_at,
       dates.locked_at, CASE WHEN dates.locked_at IS NOT NULL THEN a.hr_id END),
    updated_at = now(), version = p.version + 1
FROM demo_kpi_months m CROSS JOIN demo_kpi_actors a
CROSS JOIN LATERAL (
    SELECT CASE WHEN m.age = 1 THEN 'REVIEW' ELSE 'LOCKED' END AS status,
           (m.month_end + 1 + time '09:00') AT TIME ZONE 'Asia/Ho_Chi_Minh' AS rating_started,
           (m.month_end + 3 + time '09:00') AT TIME ZONE 'Asia/Ho_Chi_Minh' AS review_started,
           (m.month_end + 2 + time '18:00') AT TIME ZONE 'Asia/Ho_Chi_Minh' AS computed_at,
           CASE WHEN m.age > 1 THEN (m.month_end + 6 + time '17:00') AT TIME ZONE 'Asia/Ho_Chi_Minh' END AS locked_at
) dates
WHERE p.period_month = m.month_start
  AND (p.status, p.rating_started_at, p.rating_started_by, p.review_started_at, p.review_started_by,
       p.computed_at, p.locked_at, p.locked_by)
      IS DISTINCT FROM (dates.status, dates.rating_started, a.hr_id, dates.review_started, a.hr_id,
                        dates.computed_at, dates.locked_at, CASE WHEN dates.locked_at IS NOT NULL THEN a.hr_id END);

DROP FUNCTION pg_temp.demo_kpi_decimal64(numeric, numeric);
COMMIT;
