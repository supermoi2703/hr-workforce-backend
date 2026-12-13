-- Nhân viên xác nhận / thắc mắc bảng công tháng trước khi chốt (docs/06 B5 bước 3, docs/policies/attendance.md mục 9).
--
--  * Mỗi người một dòng mỗi tháng: trả lời lại thì ghi đè, chỉ giữ câu trả lời mới nhất.
--  * paid_units: tổng công lúc trả lời, để biết bảng công có đổi sau khi đã xác nhận không.
--  * handled_*: HR đã xử lý thắc mắc. Thắc mắc KHÔNG chặn chốt kỳ; kỳ đã chốt thì không trả lời được nữa.

CREATE TABLE timesheet_confirmations
(
    id            uuid PRIMARY KEY      DEFAULT uuidv7(),
    employee_id   uuid          NOT NULL,
    period_month  date          NOT NULL, -- ngày 1 của tháng
    kind          varchar(10)   NOT NULL, -- CONFIRM (Xác nhận) hoặc DISPUTE (Thắc mắc)
    note          varchar(1000),          -- bắt buộc khi DISPUTE
    paid_units    numeric(4, 1) NOT NULL,
    responded_at  timestamptz   NOT NULL DEFAULT now(),
    handled_note  varchar(1000),
    handled_by    uuid,
    handled_at    timestamptz,
    CONSTRAINT uk_timesheet_confirmations_employee_month UNIQUE (employee_id, period_month),
    CONSTRAINT fk_timesheet_confirmations_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT fk_timesheet_confirmations_handled_by FOREIGN KEY (handled_by) REFERENCES users (id),
    CONSTRAINT ck_timesheet_confirmations_month CHECK (period_month = date_trunc('month', period_month)::date),
    CONSTRAINT ck_timesheet_confirmations_kind CHECK (kind IN ('CONFIRM', 'DISPUTE')),
    CONSTRAINT ck_timesheet_confirmations_dispute_note CHECK (kind <> 'DISPUTE' OR length(btrim(coalesce(note, ''))) > 0),
    CONSTRAINT ck_timesheet_confirmations_handled CHECK (handled_at IS NULL
        OR (kind = 'DISPUTE' AND handled_by IS NOT NULL AND handled_note IS NOT NULL))
);

CREATE INDEX idx_timesheet_confirmations_month ON timesheet_confirmations (period_month);
