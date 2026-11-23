-- Giờ làm thêm ban đêm nối vào lương (docs/de-xuat/ot-kpi.md mục 1.4).

-- Giờ làm thêm ban đêm (22:00-06:00) theo loại ngày, tách dòng riêng trên phiếu.
ALTER TABLE payslips
    ADD COLUMN ot_hours_night_normal     numeric(7, 2) NOT NULL DEFAULT 0,
    ADD COLUMN ot_hours_night_weekly_off numeric(7, 2) NOT NULL DEFAULT 0,
    ADD COLUMN ot_hours_night_holiday    numeric(7, 2) NOT NULL DEFAULT 0;

-- Mã nhập tay giờ OT đêm (HR sửa ngoại lệ, thay giá trị hệ thống của người đó).
ALTER TABLE payroll_inputs
    DROP CONSTRAINT ck_payroll_inputs_code;
ALTER TABLE payroll_inputs
    ADD CONSTRAINT ck_payroll_inputs_code CHECK (code IN ('BONUS', 'KPI_BONUS', 'ADJUST', 'OT_HOURS_NORMAL',
                                                          'OT_HOURS_WEEKLY_OFF', 'OT_HOURS_HOLIDAY',
                                                          'OT_HOURS_NIGHT_NORMAL', 'OT_HOURS_NIGHT_WEEKLY_OFF',
                                                          'OT_HOURS_NIGHT_HOLIDAY', 'KPI_COEFFICIENT'));
ALTER TABLE payroll_inputs
    DROP CONSTRAINT ck_payroll_inputs_value;
ALTER TABLE payroll_inputs
    ADD CONSTRAINT ck_payroll_inputs_value CHECK (
        (code IN ('BONUS', 'KPI_BONUS') AND amount IS NOT NULL AND quantity IS NULL AND amount >= 0)
            OR (code = 'ADJUST' AND amount IS NOT NULL AND quantity IS NULL AND amount <> 0)
            OR (code IN ('OT_HOURS_NORMAL', 'OT_HOURS_WEEKLY_OFF', 'OT_HOURS_HOLIDAY', 'OT_HOURS_NIGHT_NORMAL',
                         'OT_HOURS_NIGHT_WEEKLY_OFF', 'OT_HOURS_NIGHT_HOLIDAY', 'KPI_COEFFICIENT')
            AND quantity IS NOT NULL AND amount IS NULL AND quantity >= 0));
