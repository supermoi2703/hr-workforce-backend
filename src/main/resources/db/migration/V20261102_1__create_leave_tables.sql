-- Nghỉ phép (2.4 quỹ phép, 2.5 đơn nghỉ). Luật: docs/policies/leave.md.
--
--  * leave_types: loại nghỉ (có lương không, có trừ quỹ phép năm không, có phải báo trước không, có được gửi sau
--    không). Mã cố định, giao diện dịch theo mã.
--  * leave_requests: đơn nghỉ (bản ghi gốc của yêu cầu duyệt LEAVE; hủy đơn đã duyệt là yêu cầu LEAVE_CANCEL cùng
--    ref_id). Nửa ngày chỉ cho đơn một ngày. days = số ngày làm việc thực (bỏ cuối tuần, ngày lễ của văn phòng).
--  * leave_balance_entries: sổ phép năm dạng bút toán, số dư = tổng days theo năm. Cộng tháng (ACCRUAL), tạm giữ khi
--    gửi (HOLD, âm), trả tạm giữ (RELEASE), trừ khi duyệt (DEDUCT, âm), hoàn khi hủy (REFUND), HR điều chỉnh
--    (ADJUSTMENT). Chỉ ghi thêm, không sửa.
--  * timesheet_days thêm buổi nghỉ và loại nghỉ; trạng thái thêm LEAVE_PAID, LEAVE_UNPAID.

CREATE TABLE leave_types
(
    code                 varchar(30) PRIMARY KEY,
    name                 varchar(100) NOT NULL,
    paid                 boolean      NOT NULL,
    deducts_balance      boolean      NOT NULL, -- trừ quỹ phép năm
    notice_required      boolean      NOT NULL, -- gửi muộn hơn leave.min_notice_days thì bị đánh dấu "gấp"
    backdate_allowed     boolean      NOT NULL, -- được gửi sau ngày nghỉ (nghỉ ốm)
    max_days_per_request numeric(4, 1),          -- null = không giới hạn riêng
    sort_order           integer      NOT NULL DEFAULT 0,
    active               boolean      NOT NULL DEFAULT true,
    created_at           timestamptz  NOT NULL DEFAULT now(),
    updated_at           timestamptz  NOT NULL DEFAULT now()
);

INSERT INTO leave_types (code, name, paid, deducts_balance, notice_required, backdate_allowed, max_days_per_request,
                         sort_order)
VALUES ('ANNUAL', 'Phép năm', true, true, true, false, NULL, 1),
       ('PERSONAL_PAID', 'Việc riêng có lương', true, false, true, false, 3, 2),
       ('SICK', 'Nghỉ ốm', false, false, false, true, NULL, 3),
       ('UNPAID', 'Nghỉ không lương', false, false, true, false, NULL, 4);

CREATE TABLE leave_requests
(
    id              uuid PRIMARY KEY      DEFAULT uuidv7(),
    employee_id     uuid         NOT NULL,
    leave_type_code varchar(30)  NOT NULL,
    start_date      date         NOT NULL,
    end_date        date         NOT NULL,
    part            varchar(10)  NOT NULL, -- FULL_DAY, MORNING, AFTERNOON
    days            numeric(4, 1) NOT NULL,
    reason          varchar(500) NOT NULL,
    short_notice    boolean      NOT NULL DEFAULT false,
    status          varchar(20)  NOT NULL,
    decided_at      timestamptz,
    cancel_status   varchar(20),           -- yêu cầu hủy đơn đã duyệt: PENDING, APPROVED, REJECTED, WITHDRAWN
    cancel_reason   varchar(500),
    created_at      timestamptz  NOT NULL DEFAULT now(),
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    created_by      uuid,
    updated_by      uuid,
    version         bigint       NOT NULL DEFAULT 0,
    CONSTRAINT fk_leave_requests_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT fk_leave_requests_type FOREIGN KEY (leave_type_code) REFERENCES leave_types (code),
    CONSTRAINT ck_leave_requests_range CHECK (end_date >= start_date),
    CONSTRAINT ck_leave_requests_part CHECK (part IN ('FULL_DAY', 'MORNING', 'AFTERNOON')
        AND (part = 'FULL_DAY' OR start_date = end_date)),
    CONSTRAINT ck_leave_requests_days CHECK (days > 0),
    CONSTRAINT ck_leave_requests_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'WITHDRAWN', 'CANCELLED')),
    CONSTRAINT ck_leave_requests_cancel_status CHECK (cancel_status IS NULL
        OR cancel_status IN ('PENDING', 'APPROVED', 'REJECTED', 'WITHDRAWN'))
);

CREATE INDEX idx_leave_requests_employee_range ON leave_requests (employee_id, start_date, end_date);
CREATE INDEX idx_leave_requests_range ON leave_requests (start_date, end_date) WHERE status = 'APPROVED';

CREATE TABLE leave_balance_entries
(
    id          uuid PRIMARY KEY      DEFAULT uuidv7(),
    employee_id uuid         NOT NULL,
    leave_year  integer      NOT NULL,
    kind        varchar(20)  NOT NULL,
    days        numeric(5, 2) NOT NULL, -- có dấu: cộng dương, trừ / tạm giữ âm
    request_id  uuid,
    period      date,                   -- ACCRUAL: ngày đầu tháng được cộng
    note        varchar(255),
    created_at  timestamptz  NOT NULL DEFAULT now(),
    updated_at  timestamptz  NOT NULL DEFAULT now(),
    created_by  uuid,
    updated_by  uuid,
    version     bigint       NOT NULL DEFAULT 0,
    CONSTRAINT fk_leave_balance_entries_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT fk_leave_balance_entries_request FOREIGN KEY (request_id) REFERENCES leave_requests (id),
    CONSTRAINT ck_leave_balance_entries_kind CHECK (kind IN ('ACCRUAL', 'HOLD', 'RELEASE', 'DEDUCT', 'REFUND',
                                                             'ADJUSTMENT')),
    CONSTRAINT ck_leave_balance_entries_accrual CHECK (kind <> 'ACCRUAL' OR period IS NOT NULL)
);

CREATE INDEX idx_leave_balance_entries_employee_year ON leave_balance_entries (employee_id, leave_year);
-- Mỗi tháng chỉ cộng một lần (hai lần đọc số dư cùng lúc không cộng hai lần).
CREATE UNIQUE INDEX uk_leave_balance_entries_accrual ON leave_balance_entries (employee_id, period)
    WHERE kind = 'ACCRUAL';

-- Bảng công: buổi nghỉ đã duyệt của ngày đó.
ALTER TABLE timesheet_days
    ADD COLUMN leave_part      varchar(10),
    ADD COLUMN leave_type_code varchar(30);

ALTER TABLE timesheet_days
    DROP CONSTRAINT ck_timesheet_days_status;
ALTER TABLE timesheet_days
    ADD CONSTRAINT ck_timesheet_days_status CHECK (status IN ('WORK', 'LATE', 'EARLY', 'LATE_EARLY', 'MISSING_OUT',
                                                              'IN_PROGRESS', 'ABSENT', 'UPCOMING', 'HOLIDAY', 'OFF',
                                                              'LEAVE_PAID', 'LEAVE_UNPAID'));

-- Tham số (docs/policies/leave.md).
INSERT INTO policy_definitions (key, value_type, description, owner_module, min_value, max_value, office_overridable)
VALUES ('leave.annual_days', 'INTEGER', 'Annual leave days for a full year of work, accrued monthly', 'leave', 0, 30,
        false),
       ('leave.min_notice_days', 'INTEGER',
        'Leave starting sooner than this many days after the request is marked as short notice', 'leave', 0, 30, true),
       ('leave.backdate_max_days', 'INTEGER', 'Leave types that can be sent afterwards: how many days back at most',
        'leave', 0, 62, false),
       ('leave.max_request_days', 'INTEGER', 'Longest leave request, in calendar days', 'leave', 1, 180, false);

INSERT INTO policy_values (policy_key, office_id, value, valid_from)
VALUES ('leave.annual_days', NULL, '12', DATE '2000-01-01'),
       ('leave.min_notice_days', NULL, '2', DATE '2000-01-01'),
       ('leave.backdate_max_days', NULL, '30', DATE '2000-01-01'),
       ('leave.max_request_days', NULL, '30', DATE '2000-01-01');
