-- Giờ làm (lịch văn phòng + đăng ký giờ riêng) và bảng công ngày. Luật: docs/policies/attendance.md, flexible-hours.md.
--
--  * Giờ bắt đầu mặc định của văn phòng là tham số calendar.work_start (policy_settings: theo văn phòng, có ngày hiệu
--    lực), không có bảng riêng. Nghỉ trưa cố định 12:00-13:00, một ngày 8 giờ → chỉ cần lưu giờ bắt đầu.
--  * calendar_special_days: ngày lễ / nghỉ bù (HOLIDAY) và ngày làm bù (WORKDAY), HR nhập tay. office_id null = mọi văn
--    phòng; dòng của một văn phòng đè dòng chung cùng ngày.
--  * employee_work_schedules: giờ riêng ĐÃ duyệt, theo khoảng hiệu lực [effective_from, effective_to).
--  * shift_change_requests: đơn đăng ký giờ riêng (bản ghi gốc của yêu cầu duyệt SHIFT_CHANGE).
--  * timesheet_days: kết quả công từng ngày, tính lại được cho tới khi khóa kỳ (2.6).

CREATE TABLE calendar_special_days
(
    id         uuid PRIMARY KEY     DEFAULT uuidv7(),
    office_id  uuid,
    day        date         NOT NULL,
    kind       varchar(20)  NOT NULL,
    name       varchar(100) NOT NULL,
    created_at timestamptz  NOT NULL DEFAULT now(),
    updated_at timestamptz  NOT NULL DEFAULT now(),
    created_by uuid,
    updated_by uuid,
    version    bigint       NOT NULL DEFAULT 0,
    CONSTRAINT ck_calendar_special_days_kind CHECK (kind IN ('HOLIDAY', 'WORKDAY'))
);

-- Một ngày chỉ có một dòng cho mỗi phạm vi (một văn phòng, hoặc chung).
CREATE UNIQUE INDEX uk_calendar_special_days_scope_day
    ON calendar_special_days (COALESCE(office_id, '00000000-0000-0000-0000-000000000000'::uuid), day);
CREATE INDEX idx_calendar_special_days_day ON calendar_special_days (day);

CREATE TABLE shift_change_requests
(
    id             uuid PRIMARY KEY     DEFAULT uuidv7(),
    employee_id    uuid        NOT NULL,
    start_time     time,                 -- null = quay về giờ của văn phòng
    reason         varchar(500),
    status         varchar(20) NOT NULL,
    effective_from date,                 -- ghi khi được duyệt
    decided_at     timestamptz,
    created_at     timestamptz NOT NULL DEFAULT now(),
    updated_at     timestamptz NOT NULL DEFAULT now(),
    created_by     uuid,
    updated_by     uuid,
    version        bigint      NOT NULL DEFAULT 0,
    CONSTRAINT fk_shift_change_requests_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT ck_shift_change_requests_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'WITHDRAWN'))
);

CREATE INDEX idx_shift_change_requests_employee ON shift_change_requests (employee_id, created_at);
-- Mỗi người chỉ một đơn đang chờ (chặn cả hai lần bấm gửi gần như cùng lúc).
CREATE UNIQUE INDEX uk_shift_change_requests_pending ON shift_change_requests (employee_id) WHERE status = 'PENDING';

CREATE TABLE employee_work_schedules
(
    id             uuid PRIMARY KEY     DEFAULT uuidv7(),
    employee_id    uuid        NOT NULL,
    office_id      uuid,                 -- văn phòng lúc duyệt: chuyển văn phòng thì giờ riêng hết tác dụng
    start_time     time        NOT NULL,
    effective_from date        NOT NULL,
    effective_to   date,                 -- không gồm ngày này; null = đang dùng
    request_id     uuid,
    created_at     timestamptz NOT NULL DEFAULT now(),
    updated_at     timestamptz NOT NULL DEFAULT now(),
    created_by     uuid,
    updated_by     uuid,
    version        bigint      NOT NULL DEFAULT 0,
    CONSTRAINT fk_employee_work_schedules_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT fk_employee_work_schedules_request FOREIGN KEY (request_id) REFERENCES shift_change_requests (id),
    CONSTRAINT ck_employee_work_schedules_range CHECK (effective_to IS NULL OR effective_to > effective_from)
);

CREATE INDEX idx_employee_work_schedules_employee ON employee_work_schedules (employee_id, effective_from);

CREATE TABLE timesheet_days
(
    id              uuid PRIMARY KEY     DEFAULT uuidv7(),
    employee_id     uuid         NOT NULL,
    work_date       date         NOT NULL,
    office_id       uuid,
    day_type        varchar(20)  NOT NULL, -- WORKING_DAY, WEEKLY_OFF, HOLIDAY
    status          varchar(20)  NOT NULL,
    scheduled_start time,
    scheduled_end   time,
    first_in        timestamptz,
    last_out        timestamptz,
    late_minutes    integer      NOT NULL DEFAULT 0,
    early_minutes   integer      NOT NULL DEFAULT 0,
    worked_minutes  integer      NOT NULL DEFAULT 0,
    paid_units      numeric(2, 1) NOT NULL DEFAULT 0, -- số công hưởng lương: 0, 0.5, 1
    computed_at     timestamptz  NOT NULL,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    created_by      uuid,
    updated_by      uuid,
    version         bigint       NOT NULL DEFAULT 0,
    CONSTRAINT fk_timesheet_days_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT uk_timesheet_days_employee_day UNIQUE (employee_id, work_date),
    CONSTRAINT ck_timesheet_days_status CHECK (status IN ('WORK', 'LATE', 'EARLY', 'LATE_EARLY', 'MISSING_OUT',
                                                          'IN_PROGRESS', 'ABSENT', 'UPCOMING', 'HOLIDAY', 'OFF'))
);

CREATE INDEX idx_timesheet_days_day ON timesheet_days (work_date);

-- Permission (quy tắc V4: gán ADMIN).
INSERT INTO permissions (code, name, description)
VALUES ('calendar:manage', 'Manage office calendar', 'Add or remove holidays and make-up working days');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code = 'calendar:manage'
WHERE r.code IN ('ADMIN', 'HR');

-- Tham số. Giờ dạng HH:mm. Đổi giờ mặc định của một văn phòng = thêm giá trị theo văn phòng có ngày hiệu lực.
INSERT INTO policy_definitions (key, value_type, description, owner_module, min_value, max_value, office_overridable)
VALUES ('calendar.work_start', 'STRING', 'Default start of the working day (HH:mm); the day ends 9 hours later',
        'calendar', NULL, NULL, true),
       ('schedule.start_earliest', 'STRING', 'Earliest start time an employee can register (HH:mm)',
        'timesheet', NULL, NULL, false),
       ('schedule.start_latest', 'STRING', 'Latest start time an employee can register (HH:mm)',
        'timesheet', NULL, NULL, false),
       ('schedule.start_step_minutes', 'INTEGER', 'Registered start times must be a multiple of this many minutes',
        'timesheet', 5, 60, false),
       ('schedule.effective_delay_days', 'INTEGER', 'A registered schedule applies this many days after approval',
        'timesheet', 1, 30, false),
       ('schedule.max_changes_per_month', 'INTEGER', 'Approved schedule changes allowed per month',
        'timesheet', 1, 31, false);

INSERT INTO policy_values (policy_key, office_id, value, valid_from)
VALUES ('calendar.work_start', NULL, '08:30', DATE '2000-01-01'),
       ('schedule.start_earliest', NULL, '07:30', DATE '2000-01-01'),
       ('schedule.start_latest', NULL, '09:30', DATE '2000-01-01'),
       ('schedule.start_step_minutes', NULL, '30', DATE '2000-01-01'),
       ('schedule.effective_delay_days', NULL, '1', DATE '2000-01-01'),
       ('schedule.max_changes_per_month', NULL, '1', DATE '2000-01-01');
