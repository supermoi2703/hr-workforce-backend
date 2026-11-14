-- Kỳ công (việc 2.6, PR 3): trạng thái kỳ mức công OPEN / LOCKED, cờ thay đổi muộn sau khi chốt, tham số chốt.
-- Luồng: research_notes/kich-ban-chot-ky.md (mục 2, 3). Kỳ một cho cả công ty, theo tháng dương lịch.
--
--  * timesheet_periods tạo lười (insert ... on conflict do nothing khi mở danh sách kỳ, chốt hoặc ghi vào kỳ): kỳ
--    chưa có dòng được tính là OPEN. Không seed, không job.
--  * closing_started_at / closing_started_by chỉ là dấu "đang có người chốt" (claim), không phải trạng thái kỳ.
--  * Không có thao tác mở lại kỳ (TS-49): không có cột hay đường nào đổi LOCKED về OPEN.
--  * timesheet_days không có period_id: kỳ suy ra từ work_date.
--  * timesheet_late_changes chỉ ghi nhận cờ để lương tạo ADJUST kỳ sau; không sửa số liệu công của kỳ đã khóa.

CREATE TABLE timesheet_periods
(
    id                 uuid PRIMARY KEY     DEFAULT uuidv7(),
    period_month       date        NOT NULL, -- ngày 1 của tháng
    start_date         date        NOT NULL,
    end_date           date        NOT NULL,
    status             varchar(10) NOT NULL DEFAULT 'OPEN',
    closing_started_at timestamptz,
    closing_started_by uuid,
    locked_at          timestamptz,
    locked_by          uuid,
    lock_summary       jsonb,
    created_at         timestamptz NOT NULL DEFAULT now(),
    updated_at         timestamptz NOT NULL DEFAULT now(),
    created_by         uuid,
    updated_by         uuid,
    version            bigint      NOT NULL DEFAULT 0,
    CONSTRAINT uk_timesheet_periods_month UNIQUE (period_month),
    CONSTRAINT fk_timesheet_periods_closing_by FOREIGN KEY (closing_started_by) REFERENCES users (id),
    CONSTRAINT fk_timesheet_periods_locked_by FOREIGN KEY (locked_by) REFERENCES users (id),
    CONSTRAINT ck_timesheet_periods_status CHECK (status IN ('OPEN', 'LOCKED')),
    CONSTRAINT ck_timesheet_periods_month_start CHECK (period_month = start_date AND end_date >= start_date),
    CONSTRAINT ck_timesheet_periods_locked CHECK (status <> 'LOCKED' OR (locked_at IS NOT NULL AND locked_by IS NOT NULL))
);

CREATE TABLE timesheet_late_changes
(
    id                       uuid PRIMARY KEY      DEFAULT uuidv7(),
    employee_id              uuid          NOT NULL,
    work_date                date          NOT NULL,
    period_id                uuid          NOT NULL, -- kỳ đã LOCKED chứa work_date
    source                   varchar(30)   NOT NULL,
    ref_type                 varchar(40),
    ref_id                   uuid,
    proposed_paid_units      numeric(2, 1),
    reason                   varchar(1000) NOT NULL,
    created_by               uuid,                   -- null = hệ thống (listener)
    created_at               timestamptz   NOT NULL DEFAULT now(),
    consumed_payroll_period  date,                   -- lương gán khi đã tạo ADJUST (ngày 1 của kỳ lương nhận)
    CONSTRAINT fk_timesheet_late_changes_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT fk_timesheet_late_changes_period FOREIGN KEY (period_id) REFERENCES timesheet_periods (id),
    CONSTRAINT fk_timesheet_late_changes_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT ck_timesheet_late_changes_source CHECK (source IN ('EXPLANATION_APPROVED', 'LEAVE_APPROVED',
                                                                  'WFH_APPROVED', 'INCIDENT', 'HR_REQUEST')),
    CONSTRAINT ck_timesheet_late_changes_units CHECK (proposed_paid_units IS NULL
        OR (proposed_paid_units >= 0 AND proposed_paid_units <= 1))
);

CREATE INDEX idx_timesheet_late_changes_period ON timesheet_late_changes (period_id, employee_id, work_date);
-- Lương đọc các cờ chưa dùng.
CREATE INDEX idx_timesheet_late_changes_unconsumed ON timesheet_late_changes (period_id) WHERE consumed_payroll_period IS NULL;

-- Kiểm chặn chốt nhanh: ngày MISSING_OUT chưa quyết (paid_units null) của mọi nhân viên trong kỳ.
CREATE INDEX idx_timesheet_days_missing_undecided ON timesheet_days (work_date)
    WHERE status = 'MISSING_OUT' AND paid_units IS NULL;

-- Vết riêng ngày công thêm hành động ghi nhận thay đổi muộn.
ALTER TABLE timesheet_change_log
    DROP CONSTRAINT ck_timesheet_change_log_action;
ALTER TABLE timesheet_change_log
    ADD CONSTRAINT ck_timesheet_change_log_action CHECK (action IN ('EXPLAIN_SUBMIT', 'EXPLAIN_APPROVED',
                                                                    'EXPLAIN_REJECTED', 'EXPLAIN_WITHDRAWN',
                                                                    'DECISION_SET', 'DECISION_CHANGED',
                                                                    'INCIDENT_CREATE', 'INCIDENT_CANCEL',
                                                                    'MANUAL_ADJUST', 'ADJUST_NEXT_PERIOD',
                                                                    'LATE_CHANGE_RECORDED'));

-- Tham số chốt kỳ (G15): cỡ lô tính lại và thời gian coi một lần claim là chết.
INSERT INTO policy_definitions (key, value_type, description, owner_module, min_value, max_value, office_overridable)
VALUES ('attendance.period_lock_batch_size', 'INTEGER',
        'Employees recomputed per transaction while closing a timesheet period', 'attendance', 1, 1000, false),
       ('attendance.period_lock_claim_timeout_minutes', 'INTEGER',
        'A closing claim older than this many minutes is treated as dead and can be taken over', 'attendance', 1, 240,
        false);

INSERT INTO policy_values (policy_key, office_id, value, valid_from)
VALUES ('attendance.period_lock_batch_size', NULL, '100', DATE '2000-01-01'),
       ('attendance.period_lock_claim_timeout_minutes', NULL, '10', DATE '2000-01-01');
