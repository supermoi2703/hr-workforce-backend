-- Dữ liệu hợp đồng, lương cơ bản, công 3 tháng, OT và KPI cho 1.000 người. CHỈ DÙNG Ở DB LOCAL.
-- Chạy theo thứ tự Flyway -> demo-org-chart.sql -> demo-1000-people.sql -> file này.
--   docker exec -i hr-postgres psql -X -v ON_ERROR_STOP=1 -U hr -d hr_workforce < scripts/dev/demo-1000-worktime.sql
-- T-3 đến T-1 tính theo ngày chạy. Chạy lại cùng tháng giữ dữ liệu đã có. Chạy tháng mới bổ sung kỳ còn thiếu.
-- Tài khoản demo HR công ty (giống demo-payroll.sql): hr.company@demo.local / Password123.
-- Id cố định: e101 hợp đồng, e102 lương, e103 công ngày, e104 phép, e105 WFH, e106 kỳ công,
-- e107 OT, e108 kỳ KPI, e109 đánh giá KPI, e10a tài khoản HR, e10b PM demo.
--
-- Dọn toàn bộ bản ghi do seed tạo trên DB local, trước khi xóa demo-1000-people.sql:
--   psql -X -v ON_ERROR_STOP=1 -U hr -d hr_workforce -c "BEGIN;
--     DELETE FROM kpi_reviews WHERE id::text LIKE '00000000-0000-0000-e109-%';
--     DELETE FROM kpi_periods WHERE id::text LIKE '00000000-0000-0000-e108-%';
--     DELETE FROM overtime_requests WHERE id::text LIKE '00000000-0000-0000-e107-%';
--     DELETE FROM timesheet_periods WHERE id::text LIKE '00000000-0000-0000-e106-%';
--     UPDATE timesheet_periods SET status = 'OPEN',
--       locked_at = (lock_summary->>'previous_locked_at')::timestamptz,
--       locked_by = (lock_summary->>'previous_locked_by')::uuid,
--       lock_summary = nullif(lock_summary->'previous_summary', 'null'::jsonb), updated_at = now()
--       WHERE lock_summary->>'source' = 'demo-1000-worktime.sql' AND lock_summary ? 'previous_summary';
--     DELETE FROM remote_work_requests WHERE id::text LIKE '00000000-0000-0000-e105-%';
--     DELETE FROM leave_requests WHERE id::text LIKE '00000000-0000-0000-e104-%';
--     DELETE FROM timesheet_days WHERE id::text LIKE '00000000-0000-0000-e103-%';
--     DELETE FROM contract_salaries WHERE id::text LIKE '00000000-0000-0000-e102-%';
--     DELETE FROM employment_contracts WHERE id::text LIKE '00000000-0000-0000-e101-%';
--     CREATE TEMP TABLE worktime_pm_cleanup ON COMMIT DROP AS
--       SELECT project_id, from_date FROM project_members WHERE id::text LIKE '00000000-0000-0000-e10b-%';
--     DELETE FROM project_members WHERE id::text LIKE '00000000-0000-0000-e10b-%';
--     UPDATE project_members pm SET to_date = NULL, updated_at = now()
--       FROM worktime_pm_cleanup c WHERE pm.project_id = c.project_id AND pm.role = 'PM'
--       AND pm.id::text LIKE '00000000-0000-0000-00d3-%' AND pm.to_date = c.from_date - 1
--       AND NOT EXISTS (SELECT 1 FROM project_members newer WHERE newer.project_id = c.project_id
--                       AND newer.role = 'PM' AND (newer.to_date IS NULL OR newer.from_date >= c.from_date));
--     DELETE FROM users WHERE id = '00000000-0000-0000-e10a-000000000001'; COMMIT;"
-- Sau khi demo API, dọn dữ liệu phát sinh trên DB demo trước khi chạy lệnh xóa. Vùng lương đã điền được giữ lại.

SET client_encoding = 'UTF8';

BEGIN;

-- Khảo sát hồ sơ gốc trước khi ghi dữ liệu. HR và sếp ở đây là vai trò trong cây tổ chức.
SELECT o.code AS van_phong,
       count(e.id) AS so_nguoi,
       count(e.id) FILTER (WHERE e.id::text LIKE '00000000-0000-0000-00c5-%') AS ho_so_c5,
       count(DISTINCT e.department_id) AS phong_ban,
       (SELECT count(*) FROM projects p WHERE p.office_id = o.id) AS du_an,
       coalesce(bool_or(p.code = 'HR' AND e.id::text LIKE '00000000-0000-0000-00c5-%'
                        AND e.status = 'ACTIVE'), false) AS co_hr,
       coalesce(bool_or((d.head_employee_id = e.id OR t.lead_employee_id = e.id OR p.code IN ('GD', 'PGD'))
                        AND e.id::text LIKE '00000000-0000-0000-00c5-%'
                        AND e.status = 'ACTIVE'), false) AS co_sep,
       count(e.id) FILTER (WHERE e.id::text LIKE '00000000-0000-0000-00c5-%'
           AND EXISTS (SELECT 1 FROM project_members pm WHERE pm.employee_id = e.id
                       AND pm.role = 'PM' AND pm.from_date <= current_date
                       AND (pm.to_date IS NULL OR pm.to_date >= current_date))) AS pm_c5
FROM offices o
LEFT JOIN employees e ON e.office_id = o.id
    AND e.id::text LIKE ANY (ARRAY ['00000000-0000-0000-00c5-%', '00000000-0000-0000-00d1-%'])
LEFT JOIN positions p ON p.id = e.position_id
LEFT JOIN departments d ON d.id = e.department_id
LEFT JOIN teams t ON t.id = e.team_id
WHERE o.id::text LIKE '00000000-0000-0000-00c1-%'
GROUP BY o.id, o.code
ORDER BY o.code;

SELECT pg_advisory_xact_lock(hashtext('demo-1000-worktime'));

DO $$
BEGIN
    IF (SELECT count(*) FROM employees WHERE id::text LIKE '00000000-0000-0000-00c5-%') <> 40
       OR (SELECT count(*) FROM employees WHERE id::text LIKE '00000000-0000-0000-00d1-%') <> 960 THEN
        RAISE EXCEPTION 'Chạy demo-org-chart.sql và demo-1000-people.sql trước.';
    END IF;
END $$;

CREATE FUNCTION pg_temp.worktime_id(kind text, n integer, day date)
RETURNS uuid LANGUAGE sql IMMUTABLE AS $$
    SELECT ('00000000-0000-0000-e10' || kind || '-' || to_char(day, 'YYYYMMDD')
            || lpad(n::text, 4, '0'))::uuid
$$;

CREATE TEMP TABLE worktime_months ON COMMIT DROP AS
SELECT (bounds.this_month - make_interval(months => age))::date AS month_start,
       (bounds.this_month - make_interval(months => age - 1))::date - 1 AS month_end,
       age
FROM (SELECT date_trunc('month', current_date)::date AS this_month) bounds
CROSS JOIN generate_series(1, 3) AS age;

CREATE TEMP TABLE worktime_people ON COMMIT DROP AS
SELECT e.id AS employee_id, e.office_id, e.employment_type, e.termination_date,
       e.id::text LIKE '00000000-0000-0000-00c5-%' AS named_demo,
       right(e.id::text, 4)::integer
           + CASE WHEN e.id::text LIKE '00000000-0000-0000-00d1-%' THEN 40 ELSE 0 END AS n,
       e.level,
       greatest(e.hire_date, bounds.first_day) AS work_from,
       least(e.termination_date, bounds.last_day) AS work_until,
       coalesce(nullif(t.lead_employee_id, e.id), nullif(d.head_employee_id, e.id)) AS manager_id
FROM employees e
LEFT JOIN departments d ON d.id = e.department_id
LEFT JOIN teams t ON t.id = e.team_id
CROSS JOIN (SELECT min(month_start) AS first_day, max(month_end) AS last_day FROM worktime_months) AS bounds
WHERE e.id::text LIKE ANY (ARRAY ['00000000-0000-0000-00c5-%', '00000000-0000-0000-00d1-%'])
  AND greatest(e.hire_date, bounds.first_day) <= least(e.termination_date, bounds.last_day);

-- Dùng tài khoản HR có sẵn hoặc gắn tài khoản demo vào trưởng phòng HCNS nếu hồ sơ còn trống.
INSERT INTO users (id, email, password_hash, display_name, status, email_verified_at, password_changed_at, employee_id)
SELECT '00000000-0000-0000-e10a-000000000001', 'hr.company@demo.local',
       '{bcrypt}$2a$10$l.LnEouUSF4S/q5E4sNtW./KBPf6bDzUabEr5u7C5TdBvlsOgJA22',
       'Demo HR Company', 'ACTIVE', now(), now(),
       CASE WHEN NOT EXISTS (SELECT 1 FROM users u WHERE u.employee_id = e.id) THEN e.id END
FROM employees e
WHERE e.id = '00000000-0000-0000-00c5-000000000004'
ON CONFLICT (email) DO NOTHING;

INSERT INTO user_roles (user_id, role_id)
SELECT u.id, r.id
FROM users u CROSS JOIN roles r
WHERE u.id = '00000000-0000-0000-e10a-000000000001'
  AND r.code IN ('HR', 'HR_COMPANY')
ON CONFLICT DO NOTHING;

-- Khôi phục cấu hình vùng như seed cây tổ chức cho văn phòng demo còn thiếu.
UPDATE offices
SET min_wage_region = CASE code WHEN 'DN' THEN 'II' ELSE 'I' END, updated_at = now()
WHERE id::text LIKE '00000000-0000-0000-00c1-%' AND min_wage_region IS NULL;

-- Một PM c5 mỗi văn phòng trên dự án PERF có sẵn. Kết thúc PM gốc như luồng đổi PM của ứng dụng.
WITH assignments AS (
    SELECT ('00000000-0000-0000-00d2-' || lpad(project_no::text, 12, '0'))::uuid AS project_id,
           ('00000000-0000-0000-00d3-' || lpad(project_no::text, 12, '0'))::uuid AS prior_pm_id,
           ('00000000-0000-0000-00c5-' || lpad(employee_no::text, 12, '0'))::uuid AS employee_id,
           ('00000000-0000-0000-e10b-' || lpad(project_no::text, 12, '0'))::uuid AS new_pm_id
    FROM (VALUES (1, 19), (2, 24), (3, 12)) selected(project_no, employee_no)
), transferred AS (
    UPDATE project_members pm SET to_date = current_date - 1, updated_at = now()
    FROM assignments a
    JOIN projects p ON p.id = a.project_id
    JOIN employees e ON e.id = a.employee_id AND e.office_id = p.office_id AND e.status = 'ACTIVE'
    WHERE pm.id = a.prior_pm_id AND pm.project_id = p.id AND pm.role = 'PM'
      AND pm.to_date IS NULL AND pm.from_date < current_date
      AND p.status = 'ACTIVE' AND p.start_date <= current_date AND (p.end_date IS NULL OR p.end_date >= current_date)
      AND NOT EXISTS (
          SELECT 1 FROM project_members existing WHERE existing.project_id = p.id
          AND (existing.id = a.new_pm_id OR (existing.employee_id = e.id
               AND (existing.to_date IS NULL OR existing.to_date >= current_date)))
      )
    RETURNING p.id AS project_id, e.id AS employee_id, a.new_pm_id, pm.allocation_percent
)
INSERT INTO project_members (id, project_id, employee_id, role, allocation_percent, from_date)
SELECT new_pm_id, project_id, employee_id, 'PM', allocation_percent, current_date
FROM transferred;

-- Lấp phần thời gian còn trống giữa các hợp đồng. Hợp đồng đang có giữ nguyên.
WITH coverage AS (
    SELECT p.*,
           datemultirange(daterange(p.work_from, p.work_until, '[]'))
               - coalesce(c.covered, '{}'::datemultirange) AS gaps
    FROM worktime_people p
    LEFT JOIN LATERAL (
        SELECT range_agg(daterange(c.start_date, c.end_date, '[]')) AS covered
        FROM employment_contracts c WHERE c.employee_id = p.employee_id
    ) c ON true
)
INSERT INTO employment_contracts (id, employee_id, contract_number, type, start_date, end_date, employment_synced)
SELECT pg_temp.worktime_id('1', p.n, lower(gap)), p.employee_id,
       'DEMO-WT-' || p.n || '-' || to_char(lower(gap), 'YYYYMMDD'),
       CASE WHEN p.employment_type = 'INTERN' THEN 'INTERNSHIP'
            WHEN ends.end_date IS NULL THEN 'INDEFINITE' ELSE 'FIXED_TERM' END,
       lower(gap), ends.end_date, true
FROM coverage p CROSS JOIN LATERAL unnest(p.gaps) AS gap
CROSS JOIN LATERAL (
    SELECT CASE WHEN upper(gap) <= p.work_until THEN upper(gap) - 1
                ELSE least(p.termination_date, (
                    SELECT min(c.start_date) - 1 FROM employment_contracts c
                    WHERE c.employee_id = p.employee_id AND c.start_date >= upper(gap)
                )) END AS end_date
) ends
ON CONFLICT DO NOTHING;

INSERT INTO contract_salaries (id, contract_id, employee_id, effective_from, base_salary, insurance_salary, reason)
SELECT ('00000000-0000-0000-e102-' || left(md5(c.id::text), 12))::uuid,
       c.id, p.employee_id, c.start_date, pay.amount,
       CASE WHEN c.type IN ('INTERNSHIP', 'SERVICE') THEN 0 ELSE pay.amount END, 'Demo 1000 worktime'
FROM worktime_people p
JOIN employment_contracts c ON c.employee_id = p.employee_id
    AND daterange(c.start_date, c.end_date, '[]') && daterange(p.work_from, p.work_until, '[]')
CROSS JOIN LATERAL (
    SELECT round((CASE p.level WHEN 'INTERN' THEN 6000000 WHEN 'FRESHER' THEN 9000000
                WHEN 'JUNIOR' THEN 12000000 WHEN 'MIDDLE' THEN 20000000 WHEN 'SENIOR' THEN 30000000
                WHEN 'LEAD' THEN 40000000 WHEN 'PRINCIPAL' THEN 50000000 END)::numeric
                * (90 + p.n % 21) / 100.0) AS amount
) pay
WHERE NOT EXISTS (
    SELECT 1 FROM contract_salaries s WHERE s.contract_id = c.id
    AND s.effective_from <= greatest(c.start_date, p.work_from)
)
ON CONFLICT DO NOTHING;

-- Tính lịch theo chính sách văn phòng và bỏ ngày lễ chung hoặc ngày lễ của văn phòng.
CREATE TEMP TABLE worktime_calendar ON COMMIT DROP AS
SELECT o.id AS office_id, o.timezone, days.day::date AS work_date, m.month_start,
       policy.value::time AS starts_at
FROM offices o
CROSS JOIN worktime_months m
CROSS JOIN LATERAL generate_series(m.month_start, m.month_end, interval '1 day') AS days(day)
CROSS JOIN LATERAL (
    SELECT value FROM policy_values
    WHERE policy_key = 'calendar.work_start' AND valid_from <= days.day
      AND (office_id = o.id OR office_id IS NULL)
    ORDER BY (office_id IS NOT NULL) DESC, valid_from DESC
    LIMIT 1
) policy
WHERE o.id::text LIKE '00000000-0000-0000-00c1-%'
  AND extract(isodow FROM days.day) BETWEEN 1 AND 5
  AND NOT EXISTS (
      SELECT 1 FROM calendar_special_days h WHERE h.day = days.day::date AND h.kind = 'HOLIDAY'
      AND (h.office_id IS NULL OR h.office_id = o.id)
  );

CREATE TEMP TABLE worktime_days ON COMMIT DROP AS
WITH ranked AS (
    SELECT p.employee_id, p.n, p.named_demo, p.employment_type, c.office_id, c.timezone, c.work_date,
           c.month_start, coalesce(shift.start_time, c.starts_at) AS starts_at,
           (row_number() OVER worked_month - 1 + p.n * 11) % count(*) OVER worked_month AS demo_slot,
           (hashtext(p.employee_id::text || to_char(c.work_date, 'YYYYMMDD'))::bigint & 2147483647) % 100 AS perf_slot
    FROM worktime_people p
    JOIN worktime_calendar c ON c.office_id = p.office_id AND c.work_date BETWEEN p.work_from AND p.work_until
    LEFT JOIN LATERAL (
        SELECT s.start_time FROM employee_work_schedules s
        WHERE s.employee_id = p.employee_id AND s.office_id = c.office_id AND s.effective_from <= c.work_date
          AND (s.effective_to IS NULL OR s.effective_to > c.work_date)
        ORDER BY s.effective_from DESC LIMIT 1
    ) shift ON true
    WINDOW worked_month AS (PARTITION BY p.employee_id, c.month_start ORDER BY c.work_date
                            ROWS BETWEEN UNBOUNDED PRECEDING AND UNBOUNDED FOLLOWING)
)
SELECT r.*, pg_temp.worktime_id('3', n, work_date) AS day_id, starts_at + interval '9 hours' AS ends_at,
       CASE WHEN (named_demo AND demo_slot = 0) OR (NOT named_demo AND perf_slot < 5) THEN 'LATE'
            WHEN (named_demo AND demo_slot = 1) OR (NOT named_demo AND perf_slot < 7) THEN 'MISSING_OUT'
            WHEN (named_demo AND demo_slot = 2) OR (NOT named_demo AND perf_slot < 10)
                THEN CASE WHEN (n + extract(month FROM work_date)::integer) % 4 = 0
                          THEN 'LEAVE_UNPAID' ELSE 'LEAVE_PAID' END
            WHEN employment_type = 'FULL_TIME'
                 AND ((named_demo AND demo_slot = 3) OR (NOT named_demo AND perf_slot < 15)) THEN 'REMOTE'
            ELSE 'WORK' END AS status
FROM ranked r;

-- Chọn theo từng văn phòng và nhóm hồ sơ để nơi nào cũng có OT và đủ ba nhóm KPI.
CREATE TEMP TABLE worktime_last_month ON COMMIT DROP AS
SELECT p.*, m.month_start, m.month_end,
       row_number() OVER (office_group ORDER BY md5('ot' || p.employee_id::text)) AS ot_rank,
       row_number() OVER (office_group ORDER BY md5('kpi' || p.employee_id::text)) AS kpi_rank,
       count(*) OVER office_group AS group_size
FROM worktime_people p JOIN worktime_months m ON m.age = 1 AND p.work_until >= m.month_start
WINDOW office_group AS (PARTITION BY p.office_id, p.named_demo);

CREATE TEMP TABLE worktime_overtime ON COMMIT DROP AS
WITH ranked AS (
    SELECT d.day_id, p.employee_id, p.n, d.work_date, d.timezone, d.ends_at,
           row_number() OVER (PARTITION BY p.employee_id ORDER BY d.work_date) AS day_rank
    FROM worktime_last_month p
    JOIN worktime_days d ON d.employee_id = p.employee_id AND d.month_start = p.month_start
    WHERE p.ot_rank <= greatest(1, round(p.group_size * 0.1)) AND d.status = 'WORK'
)
SELECT r.day_id, r.employee_id, r.n, r.work_date, hours.minutes,
       (r.work_date + r.ends_at) AT TIME ZONE r.timezone AS start_at,
       (r.work_date + r.ends_at + make_interval(mins => hours.minutes)) AT TIME ZONE r.timezone AS end_at
FROM ranked r
CROSS JOIN LATERAL (SELECT 60 + 30 * ((r.n + r.day_rank)::integer % 3) AS minutes) hours
WHERE r.day_rank <= 1 + r.n % 3;

INSERT INTO timesheet_days (id, employee_id, work_date, office_id, day_type, status, scheduled_start, scheduled_end,
                            first_in, last_out, late_minutes, worked_minutes, paid_units, paid_units_source,
                            computed_at, leave_part, leave_type_code, remote_part, outside_office)
SELECT d.day_id, d.employee_id, d.work_date, d.office_id, 'WORKING_DAY', d.status,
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
       CASE WHEN d.status = 'REMOTE' THEN 'FULL_DAY' END, d.status = 'REMOTE'
FROM worktime_days d
LEFT JOIN worktime_overtime ot ON ot.day_id = d.day_id
CROSS JOIN LATERAL (
    SELECT CASE WHEN d.status = 'LATE' THEN 5 + (d.n + extract(day FROM d.work_date)::integer) % 41 ELSE 0 END
           AS minutes
) late
ON CONFLICT DO NOTHING;

INSERT INTO leave_requests (id, employee_id, leave_type_code, start_date, end_date, part, days, reason,
                            status, decided_at, created_at)
SELECT pg_temp.worktime_id('4', d.n, d.work_date), t.employee_id, t.leave_type_code,
       t.work_date, t.work_date, 'FULL_DAY', 1, 'Việc cá nhân', 'APPROVED',
       (t.work_date - 1 + time '15:00') AT TIME ZONE d.timezone,
       (t.work_date - 3 + time '09:00') AT TIME ZONE d.timezone
FROM worktime_days d JOIN timesheet_days t ON t.id = d.day_id
WHERE t.status IN ('LEAVE_PAID', 'LEAVE_UNPAID')
  AND NOT EXISTS (
      SELECT 1 FROM leave_requests l WHERE l.employee_id = t.employee_id AND l.status = 'APPROVED'
      AND t.work_date BETWEEN l.start_date AND l.end_date
  )
ON CONFLICT DO NOTHING;

INSERT INTO remote_work_requests (id, employee_id, work_date, part, reason_code, detail, status, decided_at, created_at)
SELECT pg_temp.worktime_id('5', d.n, d.work_date), t.employee_id, t.work_date, 'FULL_DAY', 'WORK_REQUIRED',
       'Làm việc từ xa theo kế hoạch của nhóm', 'APPROVED',
       (t.work_date - 1 + time '15:00') AT TIME ZONE d.timezone,
       (t.work_date - 3 + time '09:00') AT TIME ZONE d.timezone
FROM worktime_days d JOIN timesheet_days t ON t.id = d.day_id
WHERE t.status = 'REMOTE'
  AND NOT EXISTS (
      SELECT 1 FROM remote_work_requests r WHERE r.employee_id = t.employee_id AND r.work_date = t.work_date
      AND r.status = 'APPROVED'
  )
ON CONFLICT DO NOTHING;

INSERT INTO timesheet_periods (id, period_month, start_date, end_date, status, locked_at, locked_by, lock_summary)
SELECT pg_temp.worktime_id('6', 0, m.month_start), m.month_start, m.month_start, m.month_end,
       'LOCKED', now(), u.id, '{"source":"demo-1000-worktime.sql"}'::jsonb
FROM worktime_months m CROSS JOIN users u
WHERE u.email = 'hr.company@demo.local'
ON CONFLICT (period_month) DO UPDATE
    SET status = 'LOCKED', locked_at = EXCLUDED.locked_at, locked_by = EXCLUDED.locked_by,
        lock_summary = EXCLUDED.lock_summary || jsonb_build_object(
            'previous_summary', timesheet_periods.lock_summary,
            'previous_locked_at', timesheet_periods.locked_at,
            'previous_locked_by', timesheet_periods.locked_by
        ),
        updated_at = now()
    WHERE timesheet_periods.status = 'OPEN';

-- SETTLED là phiếu đã chốt phút được trả. Giờ ra trên bảng công bao gồm giờ OT.
INSERT INTO overtime_requests (id, employee_id, work_date, start_at, end_at, kind, status, reason,
                               requested_by_employee_id, responded_at, paid_minutes_normal,
                               day_type, settled_at, created_at)
SELECT pg_temp.worktime_id('7', ot.n, ot.work_date), ot.employee_id, ot.work_date,
       ot.start_at, ot.end_at, 'CLAIMED', 'SETTLED', 'Hoàn tất công việc theo kế hoạch',
       ot.employee_id, ot.end_at + interval '30 minutes', ot.minutes,
       'WORKING_DAY', ot.end_at + interval '1 hour', ot.end_at
FROM worktime_overtime ot JOIN timesheet_days t ON t.id = ot.day_id AND t.last_out = ot.end_at
ON CONFLICT DO NOTHING;

INSERT INTO kpi_periods (id, period_month, status, review_started_at, review_started_by, computed_at)
SELECT pg_temp.worktime_id('8', 0, m.month_start), m.month_start, 'REVIEW', now(), u.id, now()
FROM worktime_months m CROSS JOIN users u
WHERE m.age = 1 AND u.email = 'hr.company@demo.local'
ON CONFLICT (period_month) DO NOTHING;

WITH attendance AS (
    SELECT t.employee_id, count(*) AS standard_days, coalesce(sum(t.paid_units), 0) AS paid_units
    FROM timesheet_days t JOIN worktime_last_month p ON p.employee_id = t.employee_id
        AND t.work_date BETWEEN p.month_start AND p.month_end
    WHERE t.day_type = 'WORKING_DAY'
    GROUP BY t.employee_id
)
INSERT INTO kpi_reviews (id, period_id, employee_id, office_id, status, paid_units, standard_days, attendance_ratio,
                         machine_coefficient, computed_at, locked_by_employee_id, locked_at)
SELECT pg_temp.worktime_id('9', p.n, p.month_start), k.id, p.employee_id, p.office_id,
       CASE WHEN flags.locked THEN 'LOCKED' ELSE 'IN_REVIEW' END,
       a.paid_units, a.standard_days, a.paid_units / nullif(a.standard_days, 0),
       (80 + (p.n * 17) % 41) / 100.0, now(),
       CASE WHEN flags.locked THEN p.manager_id END, CASE WHEN flags.locked THEN now() END
FROM worktime_last_month p
JOIN kpi_periods k ON k.period_month = p.month_start
LEFT JOIN attendance a ON a.employee_id = p.employee_id
CROSS JOIN LATERAL (SELECT p.kpi_rank <= round(p.group_size * 0.6) AS locked) flags
WHERE p.kpi_rank <= round(p.group_size * 0.9)
ON CONFLICT DO NOTHING;

DROP FUNCTION pg_temp.worktime_id(text, integer, date);

COMMIT;
