-- Giải trình công, quyết định HR cho ngày MISSING_OUT, sự cố chấm công theo văn phòng, HR sửa công, vết ngày công.
-- Luồng: research_notes/luong-giai-trinh-cong.md (D2..D7); đặc tả: dac-ta-cham-cong-bang-cong-v2.md (Q2, Q6, Q9).
--
--  * D2..D5 không ghi đè: mỗi lần đổi là một dòng mới, dòng cũ is_current = false và superseded_by trỏ dòng thay thế.
--    Có cột version/updated_* như bảng thường (cùng BaseEntity) vì các dòng này vẫn bị cập nhật cờ.
--  * D6 timesheet_change_log chỉ thêm (như notifications): không updated_* / version.
--  * Chưa có timesheet_periods (việc 2.6) nên chưa có FK/cột kỳ ở đây.
--  * approval_request_id không có CHECK loại đơn: approval_requests.type không CHECK (thêm loại chỉ sửa enum).
--  * timesheet_days: paid_units NULL = chờ HR quyết (Q2); status thêm INCIDENT.

CREATE TABLE attendance_explanations
(
    id                  uuid PRIMARY KEY     DEFAULT uuidv7(),
    employee_id         uuid        NOT NULL,
    work_date           date        NOT NULL,
    claimed_in          timestamptz,
    claimed_out         timestamptz,
    reason              varchar(1000) NOT NULL,
    attachment_file_id  uuid,
    status              varchar(20) NOT NULL,
    approval_request_id uuid,                -- null nếu là MISSING_OUT do HR quyết (không qua ApprovalService)
    applied_as          varchar(20),         -- cách đã áp vào ngày công khi được duyệt (null nếu chưa áp)
    is_current          boolean     NOT NULL DEFAULT true,
    superseded_by       uuid,
    created_at          timestamptz NOT NULL DEFAULT now(),
    updated_at          timestamptz NOT NULL DEFAULT now(),
    created_by          uuid,
    updated_by          uuid,
    version             bigint      NOT NULL DEFAULT 0,
    CONSTRAINT fk_attendance_explanations_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT fk_attendance_explanations_file FOREIGN KEY (attachment_file_id) REFERENCES stored_files (id),
    CONSTRAINT fk_attendance_explanations_approval FOREIGN KEY (approval_request_id) REFERENCES approval_requests (id),
    CONSTRAINT fk_attendance_explanations_superseded FOREIGN KEY (superseded_by) REFERENCES attendance_explanations (id),
    CONSTRAINT ck_attendance_explanations_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'WITHDRAWN')),
    CONSTRAINT ck_attendance_explanations_range CHECK (claimed_in IS NULL OR claimed_out IS NULL
        OR claimed_out > claimed_in)
);

CREATE INDEX idx_attendance_explanations_employee_day ON attendance_explanations (employee_id, work_date);
-- Mỗi (nhân viên, ngày) chỉ một giải trình đang chờ (chặn cả hai lần bấm gửi gần như cùng lúc).
CREATE UNIQUE INDEX uk_attendance_explanations_pending ON attendance_explanations (employee_id, work_date)
    WHERE status = 'PENDING';

CREATE TABLE timesheet_day_decisions
(
    id             uuid PRIMARY KEY      DEFAULT uuidv7(),
    employee_id    uuid          NOT NULL,
    work_date      date          NOT NULL,
    choice         varchar(10)   NOT NULL,
    paid_units     numeric(2, 1) NOT NULL, -- 1, 0.5 hoặc 0 theo choice
    reason         varchar(1000) NOT NULL,
    no_explanation boolean       NOT NULL DEFAULT false, -- quyết khi nhân viên chưa giải trình
    explanation_id uuid,
    is_current     boolean       NOT NULL DEFAULT true,
    superseded_by  uuid,
    created_at     timestamptz   NOT NULL DEFAULT now(),
    updated_at     timestamptz   NOT NULL DEFAULT now(),
    created_by     uuid,
    updated_by     uuid,
    version        bigint        NOT NULL DEFAULT 0,
    CONSTRAINT fk_timesheet_day_decisions_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT fk_timesheet_day_decisions_explanation FOREIGN KEY (explanation_id) REFERENCES attendance_explanations (id),
    CONSTRAINT fk_timesheet_day_decisions_superseded FOREIGN KEY (superseded_by) REFERENCES timesheet_day_decisions (id),
    CONSTRAINT ck_timesheet_day_decisions_choice CHECK (choice IN ('FULL', 'HALF', 'ZERO')),
    CONSTRAINT ck_timesheet_day_decisions_units CHECK (paid_units IN (0, 0.5, 1)
        AND ((choice = 'FULL' AND paid_units = 1) OR (choice = 'HALF' AND paid_units = 0.5)
            OR (choice = 'ZERO' AND paid_units = 0)))
);

CREATE INDEX idx_timesheet_day_decisions_employee_day ON timesheet_day_decisions (employee_id, work_date);
-- Mỗi (nhân viên, ngày) một quyết định hiện hành.
CREATE UNIQUE INDEX uk_timesheet_day_decisions_current ON timesheet_day_decisions (employee_id, work_date)
    WHERE is_current;

CREATE TABLE attendance_incidents
(
    id            uuid PRIMARY KEY     DEFAULT uuidv7(),
    office_id     uuid          NOT NULL,
    start_at      timestamptz   NOT NULL,
    end_at        timestamptz   NOT NULL,
    reason        varchar(1000) NOT NULL,
    status        varchar(20)   NOT NULL DEFAULT 'ACTIVE',
    is_current    boolean       NOT NULL DEFAULT true,
    superseded_by uuid,
    created_at    timestamptz   NOT NULL DEFAULT now(),
    updated_at    timestamptz   NOT NULL DEFAULT now(),
    created_by    uuid,
    updated_by    uuid,
    version       bigint        NOT NULL DEFAULT 0,
    CONSTRAINT fk_attendance_incidents_office FOREIGN KEY (office_id) REFERENCES offices (id),
    CONSTRAINT fk_attendance_incidents_superseded FOREIGN KEY (superseded_by) REFERENCES attendance_incidents (id),
    CONSTRAINT ck_attendance_incidents_status CHECK (status IN ('ACTIVE', 'CANCELLED')),
    CONSTRAINT ck_attendance_incidents_range CHECK (end_at > start_at)
);

CREATE INDEX idx_attendance_incidents_office ON attendance_incidents (office_id, start_at);

CREATE TABLE timesheet_manual_adjustments
(
    id            uuid PRIMARY KEY      DEFAULT uuidv7(),
    employee_id   uuid          NOT NULL,
    work_date     date          NOT NULL,
    new_paid_units numeric(2, 1),
    new_in        timestamptz,
    new_out       timestamptz,
    reason        varchar(1000) NOT NULL,
    is_current    boolean       NOT NULL DEFAULT true,
    superseded_by uuid,
    created_at    timestamptz   NOT NULL DEFAULT now(),
    updated_at    timestamptz   NOT NULL DEFAULT now(),
    created_by    uuid,
    updated_by    uuid,
    version       bigint        NOT NULL DEFAULT 0,
    CONSTRAINT fk_timesheet_manual_adjustments_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT fk_timesheet_manual_adjustments_superseded FOREIGN KEY (superseded_by) REFERENCES timesheet_manual_adjustments (id),
    CONSTRAINT ck_timesheet_manual_adjustments_units CHECK (new_paid_units IS NULL OR new_paid_units IN (0, 0.5, 1)),
    CONSTRAINT ck_timesheet_manual_adjustments_change CHECK (new_paid_units IS NOT NULL OR new_in IS NOT NULL
        OR new_out IS NOT NULL)
);

CREATE INDEX idx_timesheet_manual_adjustments_employee_day ON timesheet_manual_adjustments (employee_id, work_date);

-- Vết chung (TS-42), chỉ thêm. actor_user_id null = hệ thống/job. ref_type/ref_id trỏ D2..D5 hoặc approval_requests
-- nên không FK. before_json/after_json: status, paid_units, first_in, last_out, late_minutes trước và sau.
CREATE TABLE timesheet_change_log
(
    id                 uuid PRIMARY KEY     DEFAULT uuidv7(),
    employee_id        uuid        NOT NULL,
    work_date          date        NOT NULL,
    office_id          uuid,
    action             varchar(30) NOT NULL,
    actor_user_id      uuid,
    before_json        jsonb,
    after_json         jsonb,
    time_source_before varchar(20),
    time_source_after  varchar(20),
    reason             varchar(1000),
    ref_type           varchar(40),
    ref_id             uuid,
    created_at         timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT fk_timesheet_change_log_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT fk_timesheet_change_log_actor FOREIGN KEY (actor_user_id) REFERENCES users (id),
    CONSTRAINT ck_timesheet_change_log_action CHECK (action IN ('EXPLAIN_SUBMIT', 'EXPLAIN_APPROVED',
                                                                'EXPLAIN_REJECTED', 'EXPLAIN_WITHDRAWN',
                                                                'DECISION_SET', 'DECISION_CHANGED',
                                                                'INCIDENT_CREATE', 'INCIDENT_CANCEL',
                                                                'MANUAL_ADJUST', 'ADJUST_NEXT_PERIOD')),
    CONSTRAINT ck_timesheet_change_log_source_before CHECK (time_source_before IS NULL OR time_source_before IN
        ('SCAN', 'EXPLANATION', 'HR_DECISION', 'HR_ADJUST', 'INCIDENT')),
    CONSTRAINT ck_timesheet_change_log_source_after CHECK (time_source_after IS NULL OR time_source_after IN
        ('SCAN', 'EXPLANATION', 'HR_DECISION', 'HR_ADJUST', 'INCIDENT'))
);

CREATE INDEX idx_timesheet_change_log_employee_day ON timesheet_change_log (employee_id, work_date, created_at);
CREATE INDEX idx_timesheet_change_log_ref ON timesheet_change_log (ref_type, ref_id);

-- timesheet_days (D7). decision_id / incident_id có FK vì bảng đích vừa tạo ở trên. Giữ DEFAULT 0 của paid_units.
ALTER TABLE timesheet_days
    ALTER COLUMN paid_units DROP NOT NULL;
ALTER TABLE timesheet_days
    ADD COLUMN paid_units_source varchar(20) NOT NULL DEFAULT 'SCAN',
    ADD COLUMN decision_id       uuid,
    ADD COLUMN incident_id       uuid,
    ADD CONSTRAINT ck_timesheet_days_paid_units_source CHECK (paid_units_source IN ('SCAN', 'EXPLANATION',
                                                                                    'HR_DECISION', 'HR_ADJUST',
                                                                                    'INCIDENT')),
    ADD CONSTRAINT fk_timesheet_days_decision FOREIGN KEY (decision_id) REFERENCES timesheet_day_decisions (id),
    ADD CONSTRAINT fk_timesheet_days_incident FOREIGN KEY (incident_id) REFERENCES attendance_incidents (id);

ALTER TABLE timesheet_days
    DROP CONSTRAINT ck_timesheet_days_status;
ALTER TABLE timesheet_days
    ADD CONSTRAINT ck_timesheet_days_status CHECK (status IN ('WORK', 'LATE', 'EARLY', 'LATE_EARLY', 'MISSING_OUT',
                                                              'IN_PROGRESS', 'ABSENT', 'UPCOMING', 'HOLIDAY', 'OFF',
                                                              'LEAVE_PAID', 'LEAVE_UNPAID', 'REMOTE', 'INCIDENT'));
