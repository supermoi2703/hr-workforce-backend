-- C2 | "Tua" dữ liệu demo tới hôm nay. Chạy ngay sau demo-cloud.sql và trước mỗi buổi (chụp báo cáo, bảo vệ).
-- Chạy nhiều lần an toàn: chỉ thêm dòng còn thiếu tới hôm qua và chỉ sửa dòng có tiền tố id của seed mà người dùng chưa
-- sửa (updated_by IS NULL). Việc người dùng đổi trong buổi demo được giữ nguyên.
-- Làm gì:
--   1. Công, lượt chấm, đơn phép / WFH đã duyệt, OT đã chốt cho mọi ngày làm việc còn thiếu từ đầu tháng T-3 tới hôm qua;
--      tạo kỳ công tháng mới nếu sang tháng. Ngày người dùng đã có đơn nghỉ / WFH được duyệt thì công theo đơn đó.
--   2. KPI: T-3, T-2 đã khóa; T-1 đang xem xét (như C1).
--   3. Trạng thái việc theo ngày: hết hạn trước hôm nay → DONE, đang trong khoảng → IN_PROGRESS (ngày hạn: IN_REVIEW),
--      sau hôm nay → TODO. Việc URGENT của dự án rủi ro giữ mở quá hạn. Thêm lịch sử và worklog còn thiếu.
--   4. Đơn chờ duyệt ở tuần này / tuần tới: phép, WFH, OT khai (chờ PM duyệt) và OT PM giao (chờ nhân viên nhận).
--      Đơn seed cũ đã qua ngày mà chưa ai xử lý thì rút.
-- ID mới theo bảng tiền tố ở đầu demo-cloud.sql.

BEGIN;

SET LOCAL TIME ZONE 'Asia/Ho_Chi_Minh';

SELECT pg_advisory_xact_lock(hashtext('demo-cloud.sql'));

-- NGÀY CHẠY. Mặc định hôm nay theo giờ Việt Nam. Giả lập ngày khác: thay NULL::date bằng ngày, ví dụ DATE '2026-12-27'.
CREATE TEMP TABLE cloud_clock ON COMMIT DROP AS
SELECT coalesce(NULL::date, current_date) AS today;

CREATE TEMP TABLE cloud_months ON COMMIT DROP AS
SELECT bounds.month_start, (bounds.month_start + interval '1 month')::date - 1 AS month_end, ages.age
FROM cloud_clock clock
CROSS JOIN generate_series(0, 3) AS ages(age)
CROSS JOIN LATERAL (
    SELECT (date_trunc('month', clock.today) - make_interval(months => ages.age))::date AS month_start
) bounds;

CREATE TEMP TABLE cloud_people ON COMMIT DROP AS
SELECT e.*, o.code AS office_code, o.timezone,
       right(e.id::text, 4)::integer
           + CASE WHEN e.id::text LIKE '00000000-0000-0000-f001-%' THEN 40 ELSE 0 END AS n
FROM employees e
JOIN offices o ON o.id = e.office_id AND o.code IN ('HN', 'HCM', 'DN')
WHERE e.id::text LIKE ANY (ARRAY['00000000-0000-0000-00c5-%', '00000000-0000-0000-f001-%']);

-- Lịch giống dịch vụ calendar. Bỏ EVENT khi xét ngày nghỉ, ưu tiên cấu hình riêng của văn phòng.
-- Phủ từ ngày dự án sớm nhất (worklog trước kỳ công) tới 3 tuần sau (ngày của đơn chờ).
CREATE TEMP TABLE cloud_calendar ON COMMIT DROP AS
SELECT o.id AS office_id, o.timezone, days.day::date AS work_date, policy.value::time AS starts_at
FROM offices o
CROSS JOIN cloud_clock clock
CROSS JOIN LATERAL generate_series(DATE '2026-06-01', clock.today + 21, interval '1 day') AS days(day)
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

CREATE TEMP TABLE cloud_period_actor ON COMMIT DROP AS
SELECT u.id
FROM users u
JOIN user_roles ur ON ur.user_id = u.id
JOIN roles r ON r.id = ur.role_id AND r.code = 'HR_COMPANY'
WHERE u.email IN ('hr.company@demo.local', 'hr.approver@demo.local') AND u.status = 'ACTIVE'
  AND u.id::text LIKE '00000000-0000-0000-f002-%'
ORDER BY u.email DESC
LIMIT 1;

-- ===== 0. Đơn seed chờ đã qua ngày mà chưa ai xử lý: rút như khi người gửi tự rút =====
CREATE TEMP TABLE cloud_stale ON COMMIT DROP AS
SELECT a.id AS request_id, a.type, a.ref_id
FROM approval_requests a
CROSS JOIN cloud_clock clock
WHERE a.id::text LIKE '00000000-0000-0000-f017-%' AND a.status = 'PENDING' AND a.updated_by IS NULL
  AND ((a.type = 'LEAVE' AND EXISTS (SELECT 1 FROM leave_requests l WHERE l.id = a.ref_id AND l.updated_by IS NULL
                                       AND l.status = 'PENDING' AND l.start_date < clock.today))
    OR (a.type = 'WFH' AND EXISTS (SELECT 1 FROM remote_work_requests r WHERE r.id = a.ref_id AND r.updated_by IS NULL
                                     AND r.status = 'PENDING' AND r.work_date < clock.today))
    OR (a.type = 'OVERTIME' AND EXISTS (SELECT 1 FROM overtime_requests o WHERE o.id = a.ref_id
                                          AND o.updated_by IS NULL AND o.status = 'WAIT_APPROVAL'
                                          AND o.work_date < clock.today - 10)));

UPDATE leave_requests SET status = 'WITHDRAWN', updated_at = now(), version = version + 1
WHERE id IN (SELECT ref_id FROM cloud_stale WHERE type = 'LEAVE');

UPDATE remote_work_requests SET status = 'WITHDRAWN', updated_at = now(), version = version + 1
WHERE id IN (SELECT ref_id FROM cloud_stale WHERE type = 'WFH');

UPDATE overtime_requests SET status = 'CANCELLED', close_reason = 'WITHDRAWN', responded_at = now(),
                             updated_at = now(), version = version + 1
WHERE id IN (SELECT ref_id FROM cloud_stale WHERE type = 'OVERTIME');

UPDATE approval_step_approvers SET decision = 'NOT_REQUIRED', updated_at = now(), version = version + 1
WHERE decision = 'PENDING' AND step_id IN (
    SELECT s.id FROM approval_steps s JOIN cloud_stale st ON st.request_id = s.request_id);

UPDATE approval_steps SET status = 'CANCELLED', updated_at = now(), version = version + 1
WHERE status IN ('WAITING', 'IN_PROGRESS') AND request_id IN (SELECT request_id FROM cloud_stale);

UPDATE approval_requests SET status = 'WITHDRAWN', completed_at = now(), updated_at = now(), version = version + 1
WHERE id IN (SELECT request_id FROM cloud_stale);

INSERT INTO approval_history (id, request_id, step_no, action, actor_user_id, comment, metadata, created_at)
SELECT ('00000000-0000-0000-f01a-' || left(md5(st.request_id::text || ':' || ev.action), 12))::uuid,
       st.request_id, ev.step_no, ev.action, a.requester_user_id, ev.comment, ev.metadata::jsonb, now()
FROM cloud_stale st
JOIN approval_requests a ON a.id = st.request_id
CROSS JOIN LATERAL (VALUES ('WITHDRAWN', 1, 'Đã qua ngày, tự rút', '{}'),
                           ('COMPLETED', NULL, NULL, '{"status":"WITHDRAWN"}')) AS ev(action, step_no, comment, metadata)
ON CONFLICT DO NOTHING;

-- PM giao OT mà nhân viên chưa nhận trước giờ bắt đầu: hết hạn.
UPDATE overtime_requests o
SET status = 'EXPIRED', updated_at = now(), version = version + 1
FROM cloud_clock clock
WHERE o.id::text LIKE '00000000-0000-0000-f01d-%' AND o.updated_by IS NULL AND o.status = 'WAIT_EMPLOYEE'
  AND o.work_date < clock.today;

-- ===== 1. Công tới hôm qua =====
-- Chỉ ngày chưa có dòng công. Đơn nghỉ / WFH cả ngày đã duyệt (kể cả do người dùng duyệt) quyết định trạng thái ngày.
CREATE TEMP TABLE cloud_days ON COMMIT DROP AS
SELECT p.id AS employee_id, p.n, p.employment_type, c.office_id, c.timezone, c.work_date, m.month_start, m.age,
       coalesce(shift.start_time, c.starts_at) AS starts_at,
       coalesce(shift.start_time, c.starts_at) + interval '9 hours' AS ends_at,
       to_char(c.work_date, 'YYYYMMDD') || lpad(p.n::text, 4, '0') AS day_key,
       CASE WHEN approved_leave.paid IS NOT NULL
                THEN CASE WHEN approved_leave.paid THEN 'LEAVE_PAID' ELSE 'LEAVE_UNPAID' END
            WHEN approved_wfh.id IS NOT NULL THEN 'REMOTE'
            WHEN mix.slot < 5 THEN 'LATE'
            WHEN mix.slot < 7 THEN 'MISSING_OUT'
            WHEN mix.slot < 10 THEN CASE WHEN p.n % 4 = 0 THEN 'LEAVE_UNPAID' ELSE 'LEAVE_PAID' END
            WHEN mix.slot < 15 AND p.employment_type = 'FULL_TIME' THEN 'REMOTE'
            ELSE 'WORK' END AS status,
       coalesce(approved_leave.code,
                CASE WHEN mix.slot >= 7 AND mix.slot < 10
                     THEN CASE WHEN p.n % 4 = 0 THEN 'UNPAID' ELSE 'PERSONAL_PAID' END END) AS leave_type_code
FROM cloud_people p
CROSS JOIN cloud_clock clock
JOIN cloud_calendar c ON c.office_id = p.office_id AND c.work_date >= p.hire_date
    AND (p.termination_date IS NULL OR c.work_date <= p.termination_date)
JOIN cloud_months m ON c.work_date BETWEEN m.month_start AND m.month_end
LEFT JOIN LATERAL (
    SELECT s.start_time FROM employee_work_schedules s
    WHERE s.employee_id = p.id AND s.office_id = c.office_id AND s.effective_from <= c.work_date
      AND (s.effective_to IS NULL OR s.effective_to > c.work_date)
    ORDER BY s.effective_from DESC LIMIT 1
) shift ON true
LEFT JOIN LATERAL (
    SELECT l.leave_type_code AS code, lt.paid FROM leave_requests l JOIN leave_types lt ON lt.code = l.leave_type_code
    WHERE l.employee_id = p.id AND l.status = 'APPROVED' AND l.part = 'FULL_DAY'
      AND c.work_date BETWEEN l.start_date AND l.end_date
    LIMIT 1
) approved_leave ON true
LEFT JOIN LATERAL (
    SELECT r.id FROM remote_work_requests r
    WHERE r.employee_id = p.id AND r.status = 'APPROVED' AND r.part = 'FULL_DAY' AND r.work_date = c.work_date
    LIMIT 1
) approved_wfh ON true
CROSS JOIN LATERAL (
    SELECT (hashtext(p.id::text || to_char(c.work_date, 'YYYYMMDD'))::bigint & 2147483647) % 100 AS slot
) mix
WHERE c.work_date < clock.today
  AND NOT EXISTS (SELECT 1 FROM timesheet_days t WHERE t.employee_id = p.id AND t.work_date = c.work_date);

-- OT: 1–3 ngày mỗi tháng đã qua cho nhóm làm thêm (gồm tài khoản chính), chốt SETTLED. Thêm một ngày gần nhất của ba
-- nhân viên có PM có tài khoản để tạo OT khai chờ PM duyệt (mục 4).
CREATE TEMP TABLE cloud_overtime ON COMMIT DROP AS
WITH settled AS (
    SELECT d.*, row_number() OVER (PARTITION BY d.employee_id, d.month_start ORDER BY md5(d.day_key)) AS day_rank
    FROM cloud_days d
    WHERE d.age >= 1 AND d.status = 'WORK' AND (d.n % 9 = 0 OR d.n IN (10, 42, 43, 46, 47))
), claimed AS (
    SELECT d.*, row_number() OVER (PARTITION BY d.employee_id ORDER BY d.work_date DESC) AS day_rank
    FROM cloud_days d CROSS JOIN cloud_clock clock
    WHERE d.age = 0 AND d.status = 'WORK' AND d.n IN (43, 85, 127) AND d.work_date >= clock.today - 7
      AND NOT EXISTS (SELECT 1 FROM overtime_requests o WHERE o.employee_id = d.employee_id
                        AND o.status = 'WAIT_APPROVAL' AND o.work_date >= clock.today - 7)
), picked AS (
    SELECT s.*, false AS pending FROM settled s WHERE s.day_rank <= 1 + (s.n / 9) % 3
    UNION ALL
    SELECT c.*, true FROM claimed c WHERE c.day_rank = 1
)
SELECT c.day_key, c.employee_id, c.n, c.work_date, c.pending, c.timezone, hours.minutes,
       (c.work_date + c.ends_at) AT TIME ZONE c.timezone AS start_at,
       (c.work_date + c.ends_at + make_interval(mins => hours.minutes)) AT TIME ZONE c.timezone AS end_at
FROM picked c
CROSS JOIN LATERAL (SELECT 60 + 30 * ((c.n + c.day_rank)::integer % 3) AS minutes) hours;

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
       CASE WHEN d.status IN ('LEAVE_PAID', 'LEAVE_UNPAID') THEN d.leave_type_code END,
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

-- Schema có một kỳ công chung cho mỗi tháng. Chỉ thêm tháng chưa có; kỳ đã có giữ nguyên trạng thái.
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
WHERE NOT ot.pending
  AND NOT EXISTS (
    SELECT 1 FROM overtime_requests existing WHERE existing.employee_id = ot.employee_id
      AND existing.work_date = ot.work_date
)
ON CONFLICT DO NOTHING;

-- ===== 2. KPI: T-3, T-2 đã khóa; T-1 đang xem xét, 60% đã khóa, 10% chưa có =====
INSERT INTO kpi_periods (id, period_month, status, review_started_at, review_started_by, computed_at,
                         locked_at, locked_by)
SELECT ('00000000-0000-0000-f011-' || to_char(m.month_start, 'YYYYMMDD') || '0000')::uuid,
       m.month_start, CASE WHEN m.age = 1 THEN 'REVIEW' ELSE 'LOCKED' END,
       (m.month_end + 3 + time '09:00') AT TIME ZONE 'Asia/Ho_Chi_Minh', actor.id,
       (m.month_end + 2 + time '18:00') AT TIME ZONE 'Asia/Ho_Chi_Minh',
       CASE WHEN m.age > 1 THEN (m.month_end + 6 + time '17:00') AT TIME ZONE 'Asia/Ho_Chi_Minh' END,
       CASE WHEN m.age > 1 THEN actor.id END
FROM cloud_months m CROSS JOIN cloud_period_actor actor
WHERE m.age BETWEEN 1 AND 3
ON CONFLICT DO NOTHING;

WITH attendance AS (
    SELECT p.id, p.n, p.office_id, m.month_start, m.month_end, m.age, p.hire_date >= m.month_start AS first_month,
           sum(t.paid_units) AS paid_units,
           (SELECT count(*) FROM cloud_calendar c WHERE c.office_id = p.office_id
              AND c.work_date BETWEEN m.month_start AND m.month_end) AS standard_days,
           coalesce(nullif(tl.lead_employee_id, p.id), nullif(dp.head_employee_id, p.id)) AS manager_id
    FROM cloud_people p
    JOIN cloud_months m ON m.age BETWEEN 1 AND 3
    JOIN timesheet_days t ON t.employee_id = p.id AND t.work_date BETWEEN m.month_start AND m.month_end
        AND t.day_type = 'WORKING_DAY'
    JOIN departments dp ON dp.id = p.department_id
    LEFT JOIN teams tl ON tl.id = p.team_id
    GROUP BY p.id, p.n, p.office_id, p.hire_date, m.month_start, m.month_end, m.age,
             tl.lead_employee_id, dp.head_employee_id
), ranked AS (
    SELECT a.*,
           row_number() OVER (PARTITION BY office_id, month_start ORDER BY first_month, md5('kpi' || id::text))
               AS kpi_rank,
           count(*) OVER (PARTITION BY office_id, month_start) AS office_size
    FROM attendance a
)
INSERT INTO kpi_reviews (id, period_id, employee_id, office_id, status, paid_units, standard_days, attendance_ratio,
                         machine_coefficient, computed_at, locked_by_employee_id, locked_at)
SELECT ('00000000-0000-0000-f012-' || to_char(p.month_start, 'YYYYMMDD') || lpad(p.n::text, 4, '0'))::uuid,
       k.id, p.id, p.office_id, CASE WHEN flags.locked THEN 'LOCKED' ELSE 'IN_REVIEW' END,
       coalesce(p.paid_units, 0), p.standard_days, coalesce(p.paid_units, 0) / nullif(p.standard_days, 0),
       (80 + (p.n * 17 + p.age) % 41) / 100.0, (p.month_end + 2 + time '18:00') AT TIME ZONE 'Asia/Ho_Chi_Minh',
       CASE WHEN flags.locked THEN p.manager_id END,
       CASE WHEN flags.locked THEN (p.month_end + 5 + time '16:00') AT TIME ZONE 'Asia/Ho_Chi_Minh' END
FROM ranked p
JOIN kpi_periods k ON k.period_month = p.month_start
    AND k.id = ('00000000-0000-0000-f011-' || to_char(p.month_start, 'YYYYMMDD') || '0000')::uuid
CROSS JOIN LATERAL (SELECT p.age > 1 OR p.kpi_rank <= round(p.office_size * 0.6) AS locked) flags
WHERE NOT p.first_month AND (p.age > 1 OR p.kpi_rank <= round(p.office_size * 0.9))
ON CONFLICT DO NOTHING;

-- ===== 3. Việc theo ngày =====
-- e = ngày xong dự kiến: việc URGENT (trễ) xong sau hạn 45 ngày, 1/5 việc xong sớm một ngày, còn lại đúng hạn.
-- Người có tài khoản demo không xong sớm, để ngày làm việc nào cũng có việc đang làm hoặc chờ review.
CREATE TEMP TABLE cloud_task_state ON COMMIT DROP AS
SELECT w.id, w.project_id, w.assignee_employee_id AS assignee, w.reporter_employee_id AS reporter,
       w.planned_start_date AS s, w.due_date AS due, w.estimate_minutes AS estimate, w.created_at,
       w.priority = 'URGENT' AS late, finish.e,
       CASE WHEN w.assignee_employee_id IS NULL THEN 'TODO'
            WHEN finish.e < clock.today THEN 'DONE'
            WHEN finish.e = clock.today THEN 'IN_REVIEW'
            WHEN w.planned_start_date <= clock.today THEN 'IN_PROGRESS'
            ELSE 'TODO' END AS status,
       w.estimate_minutes::numeric / (5 * greatest(1, round((w.due_date - w.planned_start_date + 1) / 7.0)))
           AS daily_minutes
FROM work_items w
CROSS JOIN cloud_clock clock
CROSS JOIN LATERAL (
    SELECT CASE WHEN w.priority = 'URGENT' THEN w.due_date + 45
                WHEN abs(hashtext(w.id::text)) % 5 = 0 AND w.due_date - 1 >= w.planned_start_date
                     AND NOT EXISTS (SELECT 1 FROM users u
                                     WHERE u.employee_id = w.assignee_employee_id
                                       AND u.id::text LIKE '00000000-0000-0000-f002-%') THEN w.due_date - 1
                ELSE w.due_date END AS e
) finish
WHERE w.id::text LIKE '00000000-0000-0000-f014-%' AND w.updated_by IS NULL AND w.type <> 'STORY'
  AND w.planned_start_date IS NOT NULL AND w.due_date IS NOT NULL;

-- Worklog theo ngày đã làm của việc: chỉ ngày có công đi làm (không phép, không thiếu giờ ra); trước kỳ công đầu
-- tiên thì theo lịch làm việc. Một người một ngày tối đa giờ công thực tế và không quá 8 giờ.
CREATE TEMP TABLE cloud_task_days ON COMMIT DROP AS
SELECT t.id AS work_item_id, t.project_id, t.assignee AS employee_id, d.day::date AS work_date, t.daily_minutes,
       least(480, coalesce(ts.worked_minutes, 480)) AS cap
FROM cloud_task_state t
CROSS JOIN cloud_clock clock
JOIN cloud_people p ON p.id = t.assignee
CROSS JOIN LATERAL generate_series(t.s, least(t.e, clock.today - 1), interval '1 day') AS d(day)
LEFT JOIN timesheet_days ts ON ts.employee_id = t.assignee AND ts.work_date = d.day::date
LEFT JOIN cloud_calendar c ON c.office_id = p.office_id AND c.work_date = d.day::date
WHERE t.status <> 'TODO' AND t.estimate > 0
  AND d.day::date >= p.hire_date AND (p.termination_date IS NULL OR d.day::date <= p.termination_date)
  AND CASE WHEN ts.id IS NOT NULL THEN ts.status IN ('WORK', 'LATE', 'REMOTE') AND ts.worked_minutes > 0
           ELSE c.work_date IS NOT NULL AND d.day::date < (SELECT min(month_start) FROM cloud_months) END;

INSERT INTO worklogs (id, work_item_id, project_id, employee_id, work_date, minutes, note, created_at)
SELECT ('00000000-0000-0000-f016-' || left(md5(d.work_item_id::text || to_char(d.work_date, 'YYYYMMDD')), 12))::uuid,
       d.work_item_id, d.project_id, d.employee_id, d.work_date,
       greatest(15, floor(d.daily_minutes * least(1, d.cap / day_total.total) / 15) * 15)::integer,
       'Cập nhật tiến độ', (d.work_date + time '17:45') AT TIME ZONE 'Asia/Ho_Chi_Minh'
FROM cloud_task_days d
CROSS JOIN LATERAL (
    SELECT sum(x.daily_minutes) AS total FROM cloud_task_days x
    WHERE x.employee_id = d.employee_id AND x.work_date = d.work_date
) day_total
ON CONFLICT DO NOTHING;

CREATE TEMP TABLE cloud_task_next ON COMMIT DROP AS
SELECT t.*, coalesce(l.minutes, 0) AS logged,
       CASE WHEN t.status = 'TODO' THEN NULL
            ELSE (t.s + time '09:00') AT TIME ZONE 'Asia/Ho_Chi_Minh' END AS started_at,
       CASE WHEN t.status = 'DONE' THEN (t.e + time '17:30') AT TIME ZONE 'Asia/Ho_Chi_Minh' END AS completed_at,
       CASE t.status WHEN 'DONE' THEN 0 WHEN 'TODO' THEN t.estimate
            ELSE greatest(t.estimate - coalesce(l.minutes, 0), CASE WHEN t.late THEN 480 ELSE 60 END) END AS remaining
FROM cloud_task_state t
LEFT JOIN (SELECT work_item_id, sum(minutes)::integer AS minutes FROM worklogs GROUP BY work_item_id) l
    ON l.work_item_id = t.id;

UPDATE work_items w
SET status = n.status, started_at = n.started_at, completed_at = n.completed_at,
    logged_minutes = n.logged, remaining_minutes = n.remaining,
    baseline_estimate_minutes = CASE WHEN n.status <> 'TODO' THEN n.estimate END,
    baseline_due_date = CASE WHEN n.status <> 'TODO' THEN n.due END,
    baseline_set_at = n.started_at,
    updated_at = now(), version = w.version + 1
FROM cloud_task_next n
WHERE w.id = n.id AND w.updated_by IS NULL
  AND (w.status, w.started_at, w.completed_at, w.logged_minutes, w.remaining_minutes)
      IS DISTINCT FROM (n.status, n.started_at, n.completed_at, n.logged, n.remaining);

-- Lịch sử: tạo, giao người, bắt đầu (kèm chụp mốc), chờ duyệt, xong. Chỉ các mốc đã tới theo ngày chạy.
INSERT INTO work_item_history (id, work_item_id, project_id, actor_employee_id, kind, from_value, to_value,
                               occurred_at, created_at)
SELECT ('00000000-0000-0000-f015-' || left(md5(n.id::text || ':' || ev.step), 12))::uuid,
       n.id, n.project_id, ev.actor, ev.kind, ev.from_value, ev.to_value, ev.at, ev.at
FROM cloud_task_next n
CROSS JOIN LATERAL (VALUES
    ('created', 0, 'CREATED', NULL, 'TODO', n.created_at, n.reporter),
    ('assigned', 0, 'ASSIGNEE_CHANGED', NULL, n.assignee::text, n.created_at, n.reporter),
    ('start', 1, 'STATUS_CHANGED', 'TODO', 'IN_PROGRESS', n.started_at, n.assignee),
    ('baseline', 1, 'BASELINE_SET', NULL, n.estimate::text || '|' || n.due::text, n.started_at, n.assignee),
    ('review', 2, 'STATUS_CHANGED', 'IN_PROGRESS', 'IN_REVIEW',
        (n.e + time '09:00') AT TIME ZONE 'Asia/Ho_Chi_Minh', n.assignee),
    ('done', 3, 'STATUS_CHANGED', 'IN_REVIEW', 'DONE', n.completed_at, n.reporter)
) AS ev(step, needed, kind, from_value, to_value, at, actor)
WHERE ev.needed <= CASE n.status WHEN 'TODO' THEN 0 WHEN 'IN_PROGRESS' THEN 1 WHEN 'IN_REVIEW' THEN 2 ELSE 3 END
  AND (ev.step <> 'assigned' OR n.assignee IS NOT NULL)
ON CONFLICT DO NOTHING;

-- Việc cha (STORY) theo con: mọi con xong → DONE, có con đã bắt đầu → IN_PROGRESS, còn lại TODO.
CREATE TEMP TABLE cloud_story_next ON COMMIT DROP AS
SELECT s.id, s.project_id, s.reporter_employee_id AS reporter, s.created_at,
       CASE WHEN bool_and(c.status IN ('DONE', 'CANCELLED')) THEN 'DONE'
            WHEN bool_or(c.status <> 'TODO') THEN 'IN_PROGRESS' ELSE 'TODO' END AS status,
       min(c.started_at) AS started_at, max(c.completed_at) AS completed_at
FROM work_items s
JOIN work_items c ON c.parent_id = s.id
WHERE s.id::text LIKE '00000000-0000-0000-f014-%' AND s.type = 'STORY' AND s.updated_by IS NULL
GROUP BY s.id, s.project_id, s.reporter_employee_id, s.created_at;

UPDATE work_items w
SET status = n.status,
    started_at = CASE WHEN n.status <> 'TODO' THEN n.started_at END,
    completed_at = CASE WHEN n.status = 'DONE' THEN n.completed_at END,
    updated_at = now(), version = w.version + 1
FROM cloud_story_next n
WHERE w.id = n.id AND w.updated_by IS NULL
  AND (w.status, w.started_at, w.completed_at) IS DISTINCT FROM
      (n.status, CASE WHEN n.status <> 'TODO' THEN n.started_at END,
       CASE WHEN n.status = 'DONE' THEN n.completed_at END);

INSERT INTO work_item_history (id, work_item_id, project_id, actor_employee_id, kind, from_value, to_value,
                               occurred_at, created_at)
SELECT ('00000000-0000-0000-f015-' || left(md5(n.id::text || ':' || ev.step), 12))::uuid,
       n.id, n.project_id, n.reporter, ev.kind, ev.from_value, ev.to_value, ev.at, ev.at
FROM cloud_story_next n
CROSS JOIN LATERAL (VALUES
    ('created', 0, 'CREATED', NULL, 'TODO', n.created_at),
    ('start', 1, 'STATUS_CHANGED', 'TODO', 'IN_PROGRESS', n.started_at),
    ('done', 2, 'STATUS_CHANGED', 'IN_PROGRESS', 'DONE', n.completed_at)
) AS ev(step, needed, kind, from_value, to_value, at)
WHERE ev.needed <= CASE n.status WHEN 'TODO' THEN 0 WHEN 'IN_PROGRESS' THEN 1 ELSE 2 END
ON CONFLICT DO NOTHING;

-- ===== 4. Đơn chờ duyệt ở tuần này / tuần tới =====
-- Người duyệt tìm như ApproverResolver: quản lý trực tiếp có tài khoản thì nhận (RULE); không có thì đẩy lên mức đầu
-- tiên có người: trưởng phòng → HR văn phòng → HR bất kỳ → ADMIN (ESCALATED_NO_APPROVER). OT khai: PM dự án (SPECIFIC).
CREATE TEMP TABLE cloud_requesters ON COMMIT DROP AS
SELECT v.email, v.kind, v.slot, u.id AS user_id, e.id AS employee_id, e.full_name, e.office_id,
       right(e.id::text, 4)::integer + 40 AS n
FROM (VALUES ('employee1.hn@demo.local', 'LEAVE', 1), ('employee2.hn@demo.local', 'WFH', 0),
             ('pm.hn@demo.local', 'WFH', 2), ('hr.company@demo.local', 'WFH', 3),
             ('employee1.hcm@demo.local', 'LEAVE', 1), ('employee2.hcm@demo.local', 'WFH', 0),
             ('pm.hcm@demo.local', 'LEAVE', 3),
             ('employee1.dn@demo.local', 'LEAVE', 2), ('employee2.dn@demo.local', 'WFH', 0),
             ('pm.dn@demo.local', 'WFH', 4)) AS v(email, kind, slot)
JOIN users u ON u.email = v.email AND u.status = 'ACTIVE' AND u.id::text LIKE '00000000-0000-0000-f002-%'
JOIN employees e ON e.id = u.employee_id AND e.status = 'ACTIVE' AND e.id::text LIKE '00000000-0000-0000-f001-%';

CREATE TEMP TABLE cloud_new_requests (
    request_id uuid PRIMARY KEY, type varchar(40), ref_id uuid, requester_user_id uuid, requester_employee_id uuid,
    office_id uuid, title varchar(200), summary varchar(1000), submitted_at timestamptz, step_name varchar(100),
    rule varchar(30), mode varchar(10), specific_ids uuid[], work_date date, kind varchar(10)
) ON COMMIT DROP;

-- Phép / WFH: slot 0 là ngày làm việc kế tiếp, slot k là ngày làm việc thứ k của tuần sau.
INSERT INTO cloud_new_requests
SELECT ('00000000-0000-0000-f017-' || left(md5(ref.id::text), 12))::uuid,
       r.kind, ref.id, r.user_id, r.employee_id, r.office_id,
       CASE WHEN target.work_date - clock.today < 3 THEN '[Gấp] ' ELSE '' END || r.full_name || ' · '
           || CASE WHEN r.kind = 'LEAVE' THEN 'Việc riêng có lương ' ELSE 'Làm từ xa ' END
           || to_char(target.work_date, 'DD/MM/YYYY'),
       CASE WHEN r.kind = 'LEAVE' THEN 'Giải quyết việc gia đình'
            ELSE 'Gia đình (chủ động): Chăm người nhà ốm, vẫn online đủ giờ.' END,
       (clock.today - 1 + time '16:00' + make_interval(mins => r.n)) AT TIME ZONE 'Asia/Ho_Chi_Minh',
       'Quản lý trực tiếp', 'DIRECT_MANAGER', 'ANY', NULL, target.work_date, r.kind
FROM cloud_requesters r
CROSS JOIN cloud_clock clock
CROSS JOIN LATERAL (
    SELECT c.work_date FROM cloud_calendar c
    WHERE c.office_id = r.office_id AND c.work_date > clock.today
      AND (r.slot = 0 OR c.work_date >= date_trunc('week', clock.today)::date + 7)
    ORDER BY c.work_date OFFSET greatest(r.slot - 1, 0) LIMIT 1
) target
CROSS JOIN LATERAL (
    SELECT ('00000000-0000-0000-' || CASE WHEN r.kind = 'LEAVE' THEN 'f01b' ELSE 'f01c' END || '-'
            || to_char(target.work_date, 'YYYYMMDD') || lpad(r.n::text, 4, '0'))::uuid AS id
) ref
WHERE NOT EXISTS (SELECT 1 FROM leave_requests l WHERE l.employee_id = r.employee_id AND l.status = 'PENDING'
                    AND l.end_date >= clock.today AND r.kind = 'LEAVE')
  AND NOT EXISTS (SELECT 1 FROM remote_work_requests w WHERE w.employee_id = r.employee_id AND w.status = 'PENDING'
                    AND w.work_date >= clock.today AND r.kind = 'WFH')
  AND NOT EXISTS (SELECT 1 FROM leave_requests l WHERE l.employee_id = r.employee_id
                    AND l.status IN ('PENDING', 'APPROVED') AND target.work_date BETWEEN l.start_date AND l.end_date)
  AND NOT EXISTS (SELECT 1 FROM remote_work_requests w WHERE w.employee_id = r.employee_id
                    AND w.status IN ('PENDING', 'APPROVED') AND w.work_date = target.work_date)
  AND NOT EXISTS (SELECT 1 FROM approval_requests a WHERE a.ref_id = ref.id);

-- OT khai cho ngày vừa làm thêm (đã có công và lượt chấm ra muộn), chờ PM dự án duyệt.
INSERT INTO cloud_new_requests
SELECT ('00000000-0000-0000-f017-' || left(md5(ref.id::text), 12))::uuid, 'OVERTIME', ref.id, u.id, ot.employee_id,
       p.office_id,
       p.full_name || ' · Làm thêm giờ ' || to_char(ot.work_date, 'DD/MM/YYYY') || ' '
           || to_char(ot.start_at AT TIME ZONE ot.timezone, 'HH24:MI') || '–'
           || to_char(ot.end_at AT TIME ZONE ot.timezone, 'HH24:MI') || ' · ' || task.task_key,
       'Hoàn tất ' || task.title || ' kịp hạn bàn giao',
       (ot.work_date + 1 + time '08:30') AT TIME ZONE 'Asia/Ho_Chi_Minh',
       'PM dự án', 'SPECIFIC', 'ANY', ARRAY[pm.employee_id], ot.work_date, 'CLAIM'
FROM cloud_overtime ot
JOIN timesheet_days t ON t.id = ('00000000-0000-0000-f00c-' || ot.day_key)::uuid AND t.last_out = ot.end_at
JOIN cloud_people p ON p.id = ot.employee_id
JOIN users u ON u.employee_id = ot.employee_id AND u.status = 'ACTIVE'
CROSS JOIN LATERAL (
    SELECT w.id, w.task_key, w.title, w.project_id FROM work_items w
    WHERE w.assignee_employee_id = ot.employee_id AND w.id::text LIKE '00000000-0000-0000-f014-%'
      AND ot.work_date BETWEEN w.planned_start_date AND w.due_date AND w.type <> 'STORY'
    ORDER BY w.planned_start_date DESC LIMIT 1
) task
JOIN project_members pm ON pm.project_id = task.project_id AND pm.role = 'PM' AND pm.to_date IS NULL
CROSS JOIN LATERAL (
    SELECT ('00000000-0000-0000-f01d-' || left(md5('claim' || ot.employee_id::text || ot.work_date), 12))::uuid AS id
) ref
WHERE ot.pending AND pm.employee_id <> ot.employee_id
  AND NOT EXISTS (SELECT 1 FROM overtime_requests o WHERE o.employee_id = ot.employee_id
                    AND o.work_date = ot.work_date);

INSERT INTO leave_requests (id, employee_id, leave_type_code, start_date, end_date, part, days, reason, short_notice,
                            status, created_at)
SELECT n.ref_id, n.requester_employee_id, 'PERSONAL_PAID', n.work_date, n.work_date, 'FULL_DAY', 1, n.summary,
       n.title LIKE '[Gấp]%', 'PENDING', n.submitted_at
FROM cloud_new_requests n WHERE n.kind = 'LEAVE'
ON CONFLICT DO NOTHING;

INSERT INTO remote_work_requests (id, employee_id, work_date, part, reason_code, detail, short_notice, status,
                                  created_at)
SELECT n.ref_id, n.requester_employee_id, n.work_date, 'FULL_DAY', 'FAMILY', 'Chăm người nhà ốm, vẫn online đủ giờ.',
       n.title LIKE '[Gấp]%', 'PENDING', n.submitted_at
FROM cloud_new_requests n WHERE n.kind = 'WFH'
ON CONFLICT DO NOTHING;

INSERT INTO overtime_requests (id, employee_id, project_id, task_id, task_key, task_title, work_date, start_at, end_at,
                               kind, status, reason, requested_by_employee_id, approval_request_id, day_type,
                               created_at)
SELECT n.ref_id, n.requester_employee_id, task.project_id, task.id, task.task_key, task.title, ot.work_date,
       ot.start_at, ot.end_at, 'CLAIMED', 'WAIT_APPROVAL', n.summary, n.requester_employee_id, n.request_id,
       'WORKING_DAY', n.submitted_at
FROM cloud_new_requests n
JOIN cloud_overtime ot ON ot.employee_id = n.requester_employee_id AND ot.work_date = n.work_date AND ot.pending
CROSS JOIN LATERAL (
    SELECT w.id, w.task_key, w.title, w.project_id FROM work_items w
    WHERE w.assignee_employee_id = ot.employee_id AND w.id::text LIKE '00000000-0000-0000-f014-%'
      AND ot.work_date BETWEEN w.planned_start_date AND w.due_date AND w.type <> 'STORY'
    ORDER BY w.planned_start_date DESC LIMIT 1
) task
WHERE n.kind = 'CLAIM'
ON CONFLICT DO NOTHING;

CREATE TEMP TABLE cloud_org ON COMMIT DROP AS
WITH heads AS (
    SELECT d.id AS department_id, h.id AS head_id
    FROM departments d JOIN employees h ON h.id = d.head_employee_id AND h.department_id = d.id
        AND h.status = 'ACTIVE'
), leads AS (
    SELECT t.id AS team_id, l.id AS lead_id
    FROM teams t JOIN employees l ON l.id = t.lead_employee_id AND l.team_id = t.id AND l.status = 'ACTIVE'
), director AS (
    SELECT h.head_id FROM departments d JOIN heads h ON h.department_id = d.id WHERE d.is_executive LIMIT 1
)
SELECT e.id AS employee_id, e.office_id,
       CASE WHEN e.id = dir.head_id THEN NULL
            WHEN e.id = hd.head_id THEN dir.head_id
            WHEN ld.lead_id IS NOT NULL AND ld.lead_id <> e.id THEN ld.lead_id
            ELSE coalesce(hd.head_id, dir.head_id) END AS manager_id,
       CASE WHEN hd.head_id <> e.id THEN hd.head_id END AS head_id
FROM employees e
LEFT JOIN leads ld ON ld.team_id = e.team_id
LEFT JOIN heads hd ON hd.department_id = e.department_id
LEFT JOIN director dir ON true
WHERE e.id IN (SELECT requester_employee_id FROM cloud_new_requests);

CREATE TEMP TABLE cloud_new_approvers ON COMMIT DROP AS
WITH accounts AS (
    SELECT u.id AS user_id, u.employee_id, e.office_id,
           EXISTS (SELECT 1 FROM user_roles ur JOIN roles r ON r.id = ur.role_id AND r.code = 'HR'
                   WHERE ur.user_id = u.id) AS hr,
           EXISTS (SELECT 1 FROM user_roles ur JOIN roles r ON r.id = ur.role_id AND r.code = 'ADMIN'
                   WHERE ur.user_id = u.id) AS admin
    FROM users u LEFT JOIN employees e ON e.id = u.employee_id
    WHERE u.status = 'ACTIVE'
), candidates AS (
    SELECT n.request_id, 0 AS level, a.user_id, a.employee_id
    FROM cloud_new_requests n JOIN cloud_org o ON o.employee_id = n.requester_employee_id
    JOIN accounts a ON (n.rule = 'DIRECT_MANAGER' AND a.employee_id = o.manager_id)
                    OR (n.rule = 'SPECIFIC' AND a.employee_id = ANY (n.specific_ids))
    UNION ALL
    SELECT n.request_id, lvl.level, a.user_id, a.employee_id
    FROM cloud_new_requests n JOIN cloud_org o ON o.employee_id = n.requester_employee_id
    CROSS JOIN (VALUES (1), (2), (3), (4), (5)) AS lvl(level)
    JOIN accounts a ON CASE lvl.level WHEN 1 THEN a.employee_id = o.manager_id
                                      WHEN 2 THEN a.employee_id = o.head_id
                                      WHEN 3 THEN a.hr AND a.office_id = o.office_id
                                      WHEN 4 THEN a.hr
                                      ELSE a.admin END
), allowed AS (
    SELECT c.* FROM candidates c JOIN cloud_new_requests n ON n.request_id = c.request_id
    WHERE c.user_id <> n.requester_user_id
      AND (c.employee_id IS NULL OR c.employee_id <> n.requester_employee_id)
)
SELECT DISTINCT a.request_id, a.user_id, a.employee_id,
       CASE WHEN a.level = 0 THEN 'RULE' ELSE 'ESCALATED_NO_APPROVER' END AS assignment
FROM allowed a
WHERE a.level = (SELECT min(x.level) FROM allowed x WHERE x.request_id = a.request_id);

INSERT INTO approval_requests (id, type, ref_id, requester_user_id, requester_employee_id, subject_employee_id,
                               office_id, title, summary, status, current_step_no, submitted_at, created_at)
SELECT n.request_id, n.type, n.ref_id, n.requester_user_id, n.requester_employee_id, n.requester_employee_id,
       n.office_id, n.title, n.summary, 'PENDING', 1, n.submitted_at, n.submitted_at
FROM cloud_new_requests n
WHERE EXISTS (SELECT 1 FROM cloud_new_approvers a WHERE a.request_id = n.request_id)
  AND (EXISTS (SELECT 1 FROM leave_requests l WHERE l.id = n.ref_id)
    OR EXISTS (SELECT 1 FROM remote_work_requests r WHERE r.id = n.ref_id)
    OR EXISTS (SELECT 1 FROM overtime_requests o WHERE o.id = n.ref_id))
ON CONFLICT DO NOTHING;

INSERT INTO approval_steps (id, request_id, step_no, name, rule, mode, specific_employee_ids, status, started_at,
                            created_at)
SELECT ('00000000-0000-0000-f018-' || left(md5(n.request_id::text || ':1'), 12))::uuid, n.request_id, 1,
       n.step_name, n.rule, n.mode, n.specific_ids, 'IN_PROGRESS', n.submitted_at, n.submitted_at
FROM cloud_new_requests n JOIN approval_requests a ON a.id = n.request_id
ON CONFLICT DO NOTHING;

INSERT INTO approval_step_approvers (id, step_id, approver_user_id, approver_employee_id, decision, assignment,
                                     created_at)
SELECT ('00000000-0000-0000-f019-' || left(md5(s.id::text || a.user_id::text), 12))::uuid, s.id, a.user_id,
       a.employee_id, 'PENDING', a.assignment, n.submitted_at
FROM cloud_new_approvers a
JOIN cloud_new_requests n ON n.request_id = a.request_id
JOIN approval_steps s ON s.request_id = a.request_id AND s.step_no = 1
ON CONFLICT DO NOTHING;

INSERT INTO approval_history (id, request_id, step_no, action, actor_user_id, comment, metadata, created_at)
SELECT ('00000000-0000-0000-f01a-' || left(md5(n.request_id::text || ':' || ev.action), 12))::uuid,
       n.request_id, ev.step_no, ev.action, ev.actor, ev.comment, ev.metadata::jsonb, n.submitted_at + ev.lag
FROM cloud_new_requests n
JOIN approval_requests a ON a.id = n.request_id
CROSS JOIN LATERAL (VALUES
    ('SUBMITTED', NULL, n.requester_user_id, n.summary, '{"steps":1}', interval '0'),
    ('STEP_STARTED', 1, NULL, NULL, '{}', interval '1 millisecond')
) AS ev(action, step_no, actor, comment, metadata, lag)
ON CONFLICT DO NOTHING;

-- PM giao OT cho nhân viên vào ngày làm việc thứ hai của tuần sau, chờ nhân viên nhận (không qua bộ duyệt).
INSERT INTO overtime_requests (id, employee_id, project_id, task_id, task_key, task_title, work_date, start_at, end_at,
                               kind, status, reason, requested_by_employee_id, day_type, created_at)
SELECT ('00000000-0000-0000-f01d-' || left(md5('assign' || e.id::text || target.work_date), 12))::uuid,
       e.id, task.project_id, task.id, task.task_key, task.title, target.work_date,
       (target.work_date + time '18:00') AT TIME ZONE 'Asia/Ho_Chi_Minh',
       (target.work_date + time '20:00') AT TIME ZONE 'Asia/Ho_Chi_Minh',
       'ASSIGNED', 'WAIT_EMPLOYEE', 'Hỗ trợ kiểm thử trước đợt bàn giao', pm.employee_id, 'WORKING_DAY',
       (clock.today - 1 + time '17:00') AT TIME ZONE 'Asia/Ho_Chi_Minh'
FROM (VALUES ('employee1.hn@demo.local'), ('employee1.hcm@demo.local'), ('employee1.dn@demo.local')) AS v(email)
CROSS JOIN cloud_clock clock
JOIN users u ON u.email = v.email AND u.id::text LIKE '00000000-0000-0000-f002-%'
JOIN employees e ON e.id = u.employee_id AND e.status = 'ACTIVE'
CROSS JOIN LATERAL (
    SELECT c.work_date FROM cloud_calendar c
    WHERE c.office_id = e.office_id AND c.work_date >= date_trunc('week', clock.today)::date + 7
    ORDER BY c.work_date OFFSET 1 LIMIT 1
) target
CROSS JOIN LATERAL (
    SELECT w.id, w.task_key, w.title, w.project_id FROM work_items w
    WHERE w.assignee_employee_id = e.id AND w.id::text LIKE '00000000-0000-0000-f014-%'
      AND target.work_date BETWEEN w.planned_start_date AND w.due_date AND w.type <> 'STORY'
    ORDER BY w.planned_start_date DESC LIMIT 1
) task
JOIN project_members pm ON pm.project_id = task.project_id AND pm.role = 'PM' AND pm.to_date IS NULL
WHERE pm.employee_id <> e.id
  AND NOT EXISTS (SELECT 1 FROM overtime_requests o WHERE o.employee_id = e.id AND o.status = 'WAIT_EMPLOYEE'
                    AND o.work_date >= clock.today)
  AND NOT EXISTS (SELECT 1 FROM overtime_requests o WHERE o.employee_id = e.id AND o.work_date = target.work_date)
ON CONFLICT DO NOTHING;

COMMIT;
