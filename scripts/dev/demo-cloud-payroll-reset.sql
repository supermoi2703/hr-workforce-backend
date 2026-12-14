-- Đặt lại lương demo trước khi tính lại bằng demo-cloud-payroll.ps1. Chỉ dùng trên DB demo.
BEGIN;
SET LOCAL TIME ZONE 'Asia/Ho_Chi_Minh';
SELECT pg_advisory_xact_lock(hashtext('demo-cloud.sql'));

CREATE TEMP TABLE demo_payroll_clock ON COMMIT DROP AS
SELECT coalesce(NULL::date, current_date) AS today;

CREATE TEMP TABLE demo_payroll_reset ON COMMIT DROP AS
SELECT p.id, p.period_month, p.approval_request_id,
       EXISTS (SELECT 1 FROM payroll_inputs i WHERE p.id IN (i.period_id, i.adjust_source_period_id)) AS keep_inputs
FROM payroll_periods p
JOIN (
    SELECT (date_trunc('month', today) - make_interval(months => age))::date AS period_month
    FROM demo_payroll_clock CROSS JOIN generate_series(1, 3) AS months(age)
) m USING (period_month)
ORDER BY p.period_month FOR UPDATE OF p;

DELETE FROM payslip_feedback f USING payslips s, demo_payroll_reset p
WHERE f.payslip_id = s.id AND s.period_id = p.id;
-- payslip_lines tự xóa theo phiếu. Khoản ADJUST do phản hồi tạo vẫn giữ để tính lại.
DELETE FROM payslips s USING demo_payroll_reset p WHERE s.period_id = p.id;
DELETE FROM payslip_mail_logs l USING demo_payroll_reset p WHERE l.period_id = p.id;
DELETE FROM payroll_status_log l USING demo_payroll_reset p WHERE l.period_id = p.id;
DELETE FROM notifications n USING demo_payroll_reset p
WHERE n.type = 'PAYSLIP_PUBLISHED' AND n.dedup_key = 'PAYSLIP_PUBLISHED:' || p.period_month::text;

DELETE FROM payroll_periods p USING demo_payroll_reset r WHERE p.id = r.id AND NOT r.keep_inputs;
-- Giữ khóa ngoại của khoản nhập (cả lịch sử sửa và ADJUST trỏ về kỳ gốc) bằng kỳ OPEN cùng ID.
UPDATE payroll_periods p
SET status = 'OPEN', locked_at = NULL, locked_by = NULL, calc_run_started_at = NULL, calc_run_started_by = NULL,
    calculated_at = NULL, calculated_by = NULL, submitted_at = NULL, submitted_by = NULL, approval_request_id = NULL,
    approved_at = NULL, approved_by = NULL, published_at = NULL, published_by = NULL,
    complaint_deadline = NULL, closed_at = NULL, closed_by = NULL, summary = NULL,
    updated_at = now(), version = p.version + 1
FROM demo_payroll_reset r
WHERE p.id = r.id AND r.keep_inputs
  AND (p.status <> 'OPEN' OR p.calc_run_started_at IS NOT NULL OR p.approval_request_id IS NOT NULL OR p.summary IS NOT NULL);

-- Xóa cả lượt gửi duyệt trước đó. Các bước, người theo dõi và lịch sử của đơn tự xóa theo khóa ngoại.
DELETE FROM approval_requests a
WHERE a.type = 'PAYROLL_APPROVAL'
  AND EXISTS (SELECT 1 FROM demo_payroll_reset r WHERE a.ref_id = r.id OR a.id = r.approval_request_id)
  AND NOT EXISTS (SELECT 1 FROM payroll_periods p WHERE p.approval_request_id = a.id)
  AND NOT EXISTS (SELECT 1 FROM attendance_explanations e WHERE e.approval_request_id = a.id);

DO $$
DECLARE
    deleted_periods int;
    reopened_periods int;
    retained_inputs int;
BEGIN
    SELECT count(*) FILTER (WHERE NOT keep_inputs), count(*) FILTER (WHERE keep_inputs)
    INTO deleted_periods, reopened_periods FROM demo_payroll_reset;
    SELECT count(*) INTO retained_inputs FROM payroll_inputs i
    WHERE EXISTS (SELECT 1 FROM demo_payroll_reset r WHERE r.id IN (i.period_id, i.adjust_source_period_id));
    RAISE NOTICE 'Lương demo: xóa % kỳ, giữ % kỳ OPEN để bảo toàn % dòng khoản nhập.',
        deleted_periods, reopened_periods, retained_inputs;
END $$;

COMMIT;
