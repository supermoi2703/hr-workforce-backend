-- Đơn làm từ xa (WFH) và phần bảng công liên quan. Luật: docs/policies/remote-work.md, attendance.md mục 7.
--  * remote_work_requests: mỗi đơn một ngày (cả ngày / sáng / chiều). Trạng thái giống đơn nghỉ. Hủy đơn đã duyệt là
--    yêu cầu WFH_CANCEL cùng id đơn.
--  * timesheet_days: thêm trạng thái REMOTE, buổi WFH đã duyệt, và cờ "chấm ngoài văn phòng".
CREATE TABLE remote_work_requests
(
    id            uuid PRIMARY KEY      DEFAULT uuidv7(),
    employee_id   uuid         NOT NULL,
    work_date     date         NOT NULL,
    part          varchar(10)  NOT NULL, -- FULL_DAY, MORNING, AFTERNOON
    reason_code   varchar(30)  NOT NULL,
    detail        varchar(300) NOT NULL,
    short_notice  boolean      NOT NULL DEFAULT false,
    status        varchar(20)  NOT NULL,
    decided_at    timestamptz,
    cancel_status varchar(20),           -- yêu cầu hủy đơn đã duyệt: PENDING, APPROVED, REJECTED, WITHDRAWN
    cancel_reason varchar(500),
    created_at    timestamptz  NOT NULL DEFAULT now(),
    updated_at    timestamptz  NOT NULL DEFAULT now(),
    created_by    uuid,
    updated_by    uuid,
    version       bigint       NOT NULL DEFAULT 0,
    CONSTRAINT fk_remote_work_requests_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT ck_remote_work_requests_part CHECK (part IN ('FULL_DAY', 'MORNING', 'AFTERNOON')),
    CONSTRAINT ck_remote_work_requests_reason CHECK (reason_code IN ('HEALTH', 'FAMILY', 'PERSONAL_TRAVEL', 'DISASTER',
                                                                     'OFFICE_INCIDENT', 'WORK_REQUIRED')),
    CONSTRAINT ck_remote_work_requests_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'WITHDRAWN',
                                                                'CANCELLED'))
);

CREATE INDEX ix_remote_work_requests_employee_date ON remote_work_requests (employee_id, work_date);

ALTER TABLE timesheet_days
    DROP CONSTRAINT ck_timesheet_days_status;
ALTER TABLE timesheet_days
    ADD CONSTRAINT ck_timesheet_days_status CHECK (status IN ('WORK', 'LATE', 'EARLY', 'LATE_EARLY', 'MISSING_OUT',
                                                              'IN_PROGRESS', 'ABSENT', 'UPCOMING', 'HOLIDAY', 'OFF',
                                                              'LEAVE_PAID', 'LEAVE_UNPAID', 'REMOTE'));
ALTER TABLE timesheet_days
    ADD COLUMN remote_part    varchar(10),
    ADD COLUMN outside_office boolean NOT NULL DEFAULT false;

-- Tham số (docs/policies/remote-work.md).
INSERT INTO policy_definitions (key, value_type, description, owner_module, min_value, max_value, office_overridable)
VALUES ('remote.max_personal_days_per_week', 'INTEGER', 'Most personal WFH days in one week (Monday to Sunday)', 'leave',
        0, 5, true),
       ('remote.max_personal_days_per_month', 'INTEGER', 'Most personal WFH days in one calendar month', 'leave', 0, 23,
        true),
       ('remote.min_notice_days', 'INTEGER', 'Personal WFH sooner than this many days ahead is marked as short notice',
        'leave', 0, 30, true),
       ('remote.allow_probation', 'BOOLEAN', 'Probation employees can request WFH', 'leave', NULL, NULL, false),
       ('remote.allow_intern', 'BOOLEAN', 'Interns can request WFH', 'leave', NULL, NULL, false),
       ('attendance.remote_requires_punch', 'BOOLEAN', 'A WFH day needs a personal face punch in and out to count',
        'attendance', NULL, NULL, false),
       ('attendance.remote_min_span_percent', 'INTEGER',
        'On a WFH day, in and out must be at least this percent of the required hours apart', 'attendance', 0, 100,
        false);

INSERT INTO policy_values (policy_key, office_id, value, valid_from)
VALUES ('remote.max_personal_days_per_week', NULL, '1', DATE '2000-01-01'),
       ('remote.max_personal_days_per_month', NULL, '2', DATE '2000-01-01'),
       ('remote.min_notice_days', NULL, '1', DATE '2000-01-01'),
       ('remote.allow_probation', NULL, 'false', DATE '2000-01-01'),
       ('remote.allow_intern', NULL, 'false', DATE '2000-01-01'),
       ('attendance.remote_requires_punch', NULL, 'true', DATE '2000-01-01'),
       ('attendance.remote_min_span_percent', NULL, '50', DATE '2000-01-01');
