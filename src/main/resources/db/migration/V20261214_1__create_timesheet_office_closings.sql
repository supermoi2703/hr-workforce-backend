CREATE TABLE timesheet_office_closings (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    period_month date NOT NULL REFERENCES timesheet_periods (period_month),
    office_id uuid NOT NULL REFERENCES offices (id),
    closed_by uuid NOT NULL REFERENCES users (id),
    closed_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    reopened_by uuid REFERENCES users (id),
    reopened_at timestamptz,
    reopen_reason varchar(1000),
    CONSTRAINT uk_timesheet_office_closing_month_id UNIQUE (period_month, id),
    CONSTRAINT ck_timesheet_office_closing_reopen CHECK (
        (reopened_at IS NULL AND reopened_by IS NULL AND reopen_reason IS NULL)
        OR (reopened_at IS NOT NULL AND reopened_by IS NOT NULL AND reopen_reason IS NOT NULL
            AND length(btrim(reopen_reason)) > 0)
    )
);

CREATE UNIQUE INDEX uk_timesheet_office_closing_active
    ON timesheet_office_closings (period_month, office_id) WHERE reopened_at IS NULL;
CREATE INDEX idx_timesheet_office_closing_history
    ON timesheet_office_closings (period_month, office_id, closed_at DESC);

CREATE TABLE timesheet_office_closing_employees (
    period_month date NOT NULL,
    employee_id uuid NOT NULL REFERENCES employees (id),
    closing_id uuid NOT NULL,
    PRIMARY KEY (period_month, employee_id),
    CONSTRAINT fk_timesheet_office_closing_employee_closing
        FOREIGN KEY (period_month, closing_id) REFERENCES timesheet_office_closings (period_month, id)
);

CREATE INDEX idx_timesheet_office_closing_employees_closing ON timesheet_office_closing_employees (closing_id);
