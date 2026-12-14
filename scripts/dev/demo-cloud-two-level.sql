-- Tùy chọn cho buổi demo chốt công hai cấp. Chạy sau demo-cloud-refresh.sql trên DB demo.
BEGIN;

SET LOCAL TIME ZONE 'Asia/Ho_Chi_Minh';
SELECT pg_advisory_xact_lock(hashtext('demo-cloud.sql'));

-- Khi giả lập, dùng cùng ngày với demo-cloud-refresh.sql.
CREATE TEMP TABLE demo_two_level ON COMMIT DROP AS
SELECT p.period_month AS start_date, p.end_date, u.id AS actor
FROM timesheet_periods p
CROSS JOIN users u
WHERE p.period_month = (date_trunc('month', coalesce(NULL::date, current_date)) - interval '1 month')::date
  AND u.id::text LIKE '00000000-0000-0000-f002-%' AND u.email = 'hr.company@demo.local' AND u.status = 'ACTIVE';

CREATE TEMP TABLE demo_two_level_check (
    seeded boolean CONSTRAINT demo_two_level_requires_refresh CHECK (seeded),
    ready boolean CONSTRAINT demo_two_level_requires_three_missing_checkouts CHECK (ready)
) ON COMMIT DROP;
INSERT INTO demo_two_level_check (seeded) SELECT exists (SELECT 1 FROM demo_two_level);

SELECT p.id FROM timesheet_periods p JOIN demo_two_level d ON d.start_date = p.period_month FOR UPDATE OF p;

CREATE TEMP TABLE demo_two_level_staff ON COMMIT DROP AS
SELECT e.id, o.id AS office_id, o.code AS office_code
FROM employees e JOIN offices o ON o.id = e.office_id CROSS JOIN demo_two_level d
WHERE o.code IN ('HN', 'HCM', 'DN') AND e.hire_date <= d.end_date
  AND (e.termination_date IS NULL OR e.termination_date >= d.start_date);

-- Giữ ba ngày thiếu lượt ra của ba người Hà Nội để HR xử lý qua giao diện.
CREATE TEMP TABLE demo_two_level_missing ON COMMIT DROP AS
SELECT ranked.id, ranked.employee_id, row_number() OVER (ORDER BY ranked.employee_id) AS seq
FROM (
    SELECT DISTINCT ON (t.employee_id) t.id, t.employee_id
    FROM timesheet_days t JOIN demo_two_level_staff s ON s.id = t.employee_id CROSS JOIN demo_two_level d
    WHERE s.office_code = 'HN' AND t.work_date BETWEEN d.start_date AND d.end_date
      AND t.id::text LIKE '00000000-0000-0000-f00c-%' AND t.status = 'MISSING_OUT'
      AND t.current_adjustment_id IS NULL
    ORDER BY t.employee_id, t.work_date
) ranked
ORDER BY ranked.employee_id LIMIT 3;

INSERT INTO demo_two_level_check (ready) SELECT count(*) = 3 FROM demo_two_level_missing;

UPDATE timesheet_day_decisions k SET is_current = false, updated_at = now(), version = k.version + 1
FROM demo_two_level_missing m JOIN timesheet_days t ON t.id = m.id
WHERE k.employee_id = t.employee_id AND k.work_date = t.work_date AND k.is_current;
UPDATE timesheet_days t SET paid_units = NULL, paid_units_source = 'SCAN', decision_id = NULL
FROM demo_two_level_missing m WHERE t.id = m.id AND t.paid_units IS NOT NULL;

WITH decisions AS (
    INSERT INTO timesheet_day_decisions (employee_id, work_date, choice, paid_units, reason, no_explanation, created_by)
    SELECT t.employee_id, t.work_date, 'FULL', 1, 'Đã đối chiếu giờ ra trong dữ liệu demo', true, d.actor
    FROM timesheet_days t JOIN demo_two_level_staff s ON s.id = t.employee_id CROSS JOIN demo_two_level d
    WHERE t.work_date BETWEEN d.start_date AND d.end_date AND t.status = 'MISSING_OUT' AND t.paid_units IS NULL
      AND NOT EXISTS (SELECT 1 FROM demo_two_level_missing m WHERE m.id = t.id)
    ON CONFLICT DO NOTHING
    RETURNING id, employee_id, work_date, paid_units
)
UPDATE timesheet_days t
SET paid_units = k.paid_units, paid_units_source = 'HR_DECISION', decision_id = k.id
FROM decisions k WHERE t.employee_id = k.employee_id AND t.work_date = k.work_date;

CREATE TEMP TABLE demo_two_level_withdraw ON COMMIT DROP AS
SELECT a.id
FROM approval_requests a CROSS JOIN demo_two_level d
WHERE a.status = 'PENDING' AND (
    a.id IN (SELECT p.approval_request_id FROM payroll_periods p WHERE p.period_month = d.start_date)
    OR a.id IN (
        SELECT r.approval_request_id FROM overtime_requests r JOIN demo_two_level_staff s ON r.employee_id = s.id
        WHERE s.office_code <> 'HN' AND r.work_date BETWEEN d.start_date AND d.end_date AND r.status = 'WAIT_APPROVAL'
    )
);

UPDATE approval_step_approvers SET decision = 'NOT_REQUIRED', updated_at = now(), version = version + 1
WHERE decision = 'PENDING' AND step_id IN (
    SELECT s.id FROM approval_steps s JOIN demo_two_level_withdraw w ON w.id = s.request_id
);
UPDATE approval_steps SET status = 'CANCELLED', updated_at = now(), version = version + 1
WHERE status IN ('WAITING', 'IN_PROGRESS') AND request_id IN (SELECT id FROM demo_two_level_withdraw);
UPDATE approval_requests SET status = 'WITHDRAWN', completed_at = now(), updated_at = now(), version = version + 1
WHERE id IN (SELECT id FROM demo_two_level_withdraw);

UPDATE overtime_requests r SET status = 'EXPIRED', updated_at = now(), version = version + 1
FROM demo_two_level_staff s, demo_two_level d
WHERE s.id = r.employee_id AND s.office_code <> 'HN' AND r.work_date BETWEEN d.start_date AND d.end_date
  AND r.status = 'WAIT_EMPLOYEE';
UPDATE overtime_requests r SET status = 'CANCELLED', close_reason = 'WITHDRAWN', responded_at = now(),
    updated_at = now(), version = version + 1
FROM demo_two_level_staff s, demo_two_level d
WHERE s.id = r.employee_id AND s.office_code <> 'HN' AND r.work_date BETWEEN d.start_date AND d.end_date
  AND r.status = 'WAIT_APPROVAL';

UPDATE timesheet_confirmations c
SET handled_note = 'Đã đối chiếu và trả lời trong dữ liệu demo', handled_at = now(), handled_by = d.actor
FROM demo_two_level d, demo_two_level_staff s
WHERE c.period_month = d.start_date AND c.employee_id = s.id AND c.kind = 'DISPUTE' AND c.handled_at IS NULL
  AND NOT EXISTS (SELECT 1 FROM demo_two_level_missing m WHERE m.employee_id = c.employee_id);

INSERT INTO timesheet_confirmations (employee_id, period_month, kind, note, paid_units)
SELECT r.employee_id, d.start_date, 'DISPUTE',
       CASE r.seq
           WHEN 1 THEN 'Máy chấm công không lưu lượt ra, nhờ HR kiểm tra lại.'
           WHEN 2 THEN 'Tôi về lúc 17:30 nhưng bảng công chưa hiện giờ ra.'
           WHEN 3 THEN 'Ngày này tôi làm đủ ca, nhờ HR đối chiếu với quản lý.'
       END,
       coalesce((SELECT sum(t.paid_units) FROM timesheet_days t WHERE t.employee_id = r.employee_id
                 AND t.work_date BETWEEN d.start_date AND d.end_date), 0)
FROM demo_two_level_missing r CROSS JOIN demo_two_level d
ON CONFLICT (employee_id, period_month) DO UPDATE
SET kind = excluded.kind, note = excluded.note, paid_units = excluded.paid_units,
    handled_at = NULL, handled_note = NULL, handled_by = NULL
WHERE timesheet_confirmations.kind <> excluded.kind OR timesheet_confirmations.note IS DISTINCT FROM excluded.note
   OR timesheet_confirmations.paid_units <> excluded.paid_units OR timesheet_confirmations.handled_at IS NOT NULL;

INSERT INTO timesheet_confirmations (employee_id, period_month, kind, paid_units)
SELECT s.id, d.start_date, 'CONFIRM', coalesce(sum(t.paid_units), 0)
FROM demo_two_level_staff s CROSS JOIN demo_two_level d
LEFT JOIN timesheet_days t ON t.employee_id = s.id AND t.work_date BETWEEN d.start_date AND d.end_date
WHERE s.office_code = 'HN' AND NOT EXISTS (
    SELECT 1 FROM timesheet_confirmations c WHERE c.employee_id = s.id AND c.period_month = d.start_date
)
AND NOT EXISTS (SELECT 1 FROM timesheet_confirmations c JOIN demo_two_level_staff h ON c.employee_id = h.id
                WHERE c.period_month = d.start_date AND c.kind = 'CONFIRM' AND h.office_code = 'HN')
GROUP BY s.id, d.start_date ORDER BY s.id LIMIT 1
ON CONFLICT DO NOTHING;

-- Xóa kết quả tính/phát hành của tháng demo, giữ khoản nhập để có thể tính lại sau khi chốt công.
CREATE TEMP TABLE demo_two_level_payroll ON COMMIT DROP AS
SELECT p.id, p.period_month FROM payroll_periods p JOIN demo_two_level d ON p.period_month = d.start_date;
DELETE FROM payslip_feedback f USING payslips s, demo_two_level_payroll p
WHERE f.payslip_id = s.id AND s.period_id = p.id;
DELETE FROM payslips s USING demo_two_level_payroll p WHERE s.period_id = p.id;
DELETE FROM payslip_mail_logs l USING demo_two_level_payroll p WHERE l.period_id = p.id;
DELETE FROM payroll_status_log l USING demo_two_level_payroll p WHERE l.period_id = p.id;
DELETE FROM notifications n USING demo_two_level_payroll p
WHERE n.type = 'PAYSLIP_PUBLISHED' AND n.dedup_key = 'PAYSLIP_PUBLISHED:' || p.period_month::text;
UPDATE timesheet_late_changes l SET consumed_payroll_period = NULL
FROM demo_two_level_payroll p WHERE l.consumed_payroll_period = p.period_month;
UPDATE payroll_periods p
SET status = 'OPEN', locked_at = NULL, locked_by = NULL, calc_run_started_at = NULL, calc_run_started_by = NULL,
    calculated_at = NULL, calculated_by = NULL, submitted_at = NULL, submitted_by = NULL, approval_request_id = NULL,
    approved_at = NULL, approved_by = NULL, published_at = NULL, published_by = NULL,
    complaint_deadline = NULL, closed_at = NULL, closed_by = NULL, summary = NULL,
    updated_at = now(), version = p.version + 1
FROM demo_two_level_payroll f WHERE f.id = p.id AND
    (p.status <> 'OPEN' OR p.calc_run_started_at IS NOT NULL OR p.approval_request_id IS NOT NULL);

UPDATE timesheet_periods p
SET status = 'OPEN', locked_at = NULL, locked_by = NULL, lock_summary = NULL,
    closing_started_at = NULL, closing_started_by = NULL, updated_at = now(), version = p.version + 1
FROM demo_two_level d WHERE d.start_date = p.period_month
    AND (p.status <> 'OPEN' OR p.closing_started_at IS NOT NULL);

DELETE FROM timesheet_office_closing_employees f USING timesheet_office_closings c, offices o, demo_two_level d
WHERE f.closing_id = c.id AND c.period_month = d.start_date AND c.office_id = o.id AND o.code = 'HN';
UPDATE timesheet_office_closings c
SET reopened_at = now(), reopened_by = d.actor, reopen_reason = 'Đặt lại kịch bản demo'
FROM offices o, demo_two_level d
WHERE c.period_month = d.start_date AND c.office_id = o.id AND o.code = 'HN' AND c.reopened_at IS NULL;

INSERT INTO timesheet_office_closings (period_month, office_id, closed_by)
SELECT d.start_date, o.id, d.actor FROM offices o CROSS JOIN demo_two_level d WHERE o.code IN ('HCM', 'DN')
ON CONFLICT (period_month, office_id) WHERE reopened_at IS NULL DO NOTHING;

INSERT INTO timesheet_office_closing_employees (period_month, employee_id, closing_id)
SELECT d.start_date, s.id, c.id
FROM demo_two_level_staff s CROSS JOIN demo_two_level d
JOIN timesheet_office_closings c ON c.period_month = d.start_date AND c.reopened_at IS NULL
WHERE s.office_code IN ('HCM', 'DN') AND s.office_id = c.office_id
ON CONFLICT (period_month, employee_id) DO NOTHING;

COMMIT;
