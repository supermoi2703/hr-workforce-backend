ALTER TABLE timesheet_manual_adjustments
    ADD COLUMN cleared boolean NOT NULL DEFAULT false,
    DROP CONSTRAINT ck_timesheet_manual_adjustments_units,
    DROP CONSTRAINT ck_timesheet_manual_adjustments_change,
    ADD CONSTRAINT ck_timesheet_manual_adjustments_units CHECK (new_paid_units BETWEEN 0 AND 1),
    ADD CONSTRAINT ck_timesheet_manual_adjustments_change CHECK
        (cleared OR new_paid_units IS NOT NULL OR new_in IS NOT NULL OR new_out IS NOT NULL);

ALTER TABLE attendance_incidents
    ADD COLUMN cancel_reason varchar(1000);

ALTER TABLE timesheet_days
    ADD COLUMN current_adjustment_id uuid REFERENCES timesheet_manual_adjustments (id);

UPDATE timesheet_days d
SET current_adjustment_id = a.id
FROM (
    SELECT DISTINCT ON (employee_id, work_date) id, employee_id, work_date
    FROM timesheet_manual_adjustments
    WHERE is_current AND superseded_by IS NULL
    ORDER BY employee_id, work_date, created_at DESC, id DESC
) a
WHERE a.employee_id = d.employee_id AND a.work_date = d.work_date;
