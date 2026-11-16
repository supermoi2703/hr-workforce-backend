-- Bảng lương (việc 2.7, 2.8, 2.9): kỳ lương, khoản nhập, phiếu lương, dòng phiếu, nhật ký trạng thái, phản hồi phiếu.
-- Nguồn: research_notes/dac-ta-luong-v1.md (mục 2 snapshot, 4 vòng đời, 5 phiếu, 7 lô và idempotent),
-- thiet-ke-giao-dien-luong.md (trường mỗi màn), docs/policies/payroll-formula.md.
--
--  * payroll_periods: một kỳ cho cả công ty theo tháng dương lịch, 6 trạng thái. "Chờ duyệt" KHÔNG là trạng thái kỳ:
--    đơn nằm ở approval_requests (approval_request_id), kỳ vẫn CALCULATED. calc_run_started_at là dấu "đang tính"
--    (mỗi kỳ chỉ một lần tính tại một thời điểm, như closing_started_at của timesheet_periods).
--    Không có đường LOCKED về OPEN; chỉ có APPROVED về CALCULATED (thu hồi duyệt, điểm mở 6), khi đó approved_* bị xóa
--    và vết nằm ở payroll_status_log.
--  * payroll_inputs: khoản HR nhập có mã và lý do. Sửa tạo dòng mới, dòng cũ is_current = false và superseded_by trỏ
--    dòng thay thế; xóa mềm là is_current = false kèm deleted_*. Số người phụ thuộc KHÔNG nằm ở đây: đọc từ
--    employee_sensitive_info.tax_dependents (đặc tả mục 10), kỳ cũ dựa snapshot trong payslips.
--  * payslips: một phiếu mỗi (kỳ, nhân viên), snapshot đủ để kỳ cũ không đổi khi hợp đồng hoặc tham số đổi.
--  * payslip_lines: các dòng phiếu (mã, cơ sở, tỷ lệ, số tiền, chuỗi giải thích); duy nhất (phiếu, mã dòng). Tính lại
--    thay toàn bộ phiếu của kỳ (xóa phiếu kéo theo dòng).
--  * payroll_status_log, payslip_feedback: chỉ thêm / không xóa; số tiền KHÔNG ghi vào audit_logs hay nhật ký này.
-- Tiền numeric(15,0) (đồng, mỗi dòng đã làm tròn một lần); đại lượng tỷ lệ, giờ, hệ số là numeric có phần thập phân.

CREATE TABLE payroll_periods
(
    id                  uuid PRIMARY KEY     DEFAULT uuidv7(),
    period_month        date        NOT NULL, -- ngày 1 của tháng
    start_date          date        NOT NULL,
    end_date            date        NOT NULL,
    status              varchar(10) NOT NULL DEFAULT 'OPEN',
    locked_at           timestamptz,          -- OPEN -> LOCKED (kỳ công của tháng đã LOCKED)
    locked_by           uuid,
    calc_run_started_at timestamptz,          -- dấu "đang tính", null khi không ai tính
    calc_run_started_by uuid,
    calculated_at       timestamptz,          -- lần tính gần nhất
    calculated_by       uuid,
    submitted_at        timestamptz,          -- lần gửi duyệt gần nhất (kỳ vẫn CALCULATED trong lúc chờ)
    submitted_by        uuid,
    approval_request_id uuid,
    approved_at         timestamptz,
    approved_by         uuid,
    published_at        timestamptz,
    published_by        uuid,
    complaint_deadline  date,                 -- hết ngày này không còn thắc mắc (payroll.complaint_days ngày làm việc)
    closed_at           timestamptz,
    closed_by           uuid,
    summary             jsonb,                -- tổng hợp lần tính gần nhất: số phiếu, số cảnh báo (không có tiền từng người)
    created_at          timestamptz NOT NULL DEFAULT now(),
    updated_at          timestamptz NOT NULL DEFAULT now(),
    created_by          uuid,
    updated_by          uuid,
    version             bigint      NOT NULL DEFAULT 0,
    CONSTRAINT uk_payroll_periods_month UNIQUE (period_month),
    CONSTRAINT fk_payroll_periods_locked_by FOREIGN KEY (locked_by) REFERENCES users (id),
    CONSTRAINT fk_payroll_periods_calc_by FOREIGN KEY (calc_run_started_by) REFERENCES users (id),
    CONSTRAINT fk_payroll_periods_calculated_by FOREIGN KEY (calculated_by) REFERENCES users (id),
    CONSTRAINT fk_payroll_periods_submitted_by FOREIGN KEY (submitted_by) REFERENCES users (id),
    CONSTRAINT fk_payroll_periods_approval FOREIGN KEY (approval_request_id) REFERENCES approval_requests (id),
    CONSTRAINT fk_payroll_periods_approved_by FOREIGN KEY (approved_by) REFERENCES users (id),
    CONSTRAINT fk_payroll_periods_published_by FOREIGN KEY (published_by) REFERENCES users (id),
    CONSTRAINT fk_payroll_periods_closed_by FOREIGN KEY (closed_by) REFERENCES users (id),
    CONSTRAINT ck_payroll_periods_status CHECK (status IN
                                                ('OPEN', 'LOCKED', 'CALCULATED', 'APPROVED', 'PUBLISHED', 'CLOSED')),
    CONSTRAINT ck_payroll_periods_month CHECK (period_month = start_date AND end_date >= start_date),
    CONSTRAINT ck_payroll_periods_locked CHECK (status = 'OPEN' OR (locked_at IS NOT NULL AND locked_by IS NOT NULL)),
    CONSTRAINT ck_payroll_periods_calculated CHECK (status IN ('OPEN', 'LOCKED')
        OR (calculated_at IS NOT NULL AND calculated_by IS NOT NULL)),
    CONSTRAINT ck_payroll_periods_approved CHECK (status NOT IN ('APPROVED', 'PUBLISHED', 'CLOSED')
        OR (approved_at IS NOT NULL AND approved_by IS NOT NULL)),
    CONSTRAINT ck_payroll_periods_published CHECK (status NOT IN ('PUBLISHED', 'CLOSED')
        OR (published_at IS NOT NULL AND published_by IS NOT NULL)),
    CONSTRAINT ck_payroll_periods_closed CHECK (status <> 'CLOSED' OR (closed_at IS NOT NULL AND closed_by IS NOT NULL))
);

CREATE INDEX idx_payroll_periods_status ON payroll_periods (status);
CREATE INDEX idx_payroll_periods_approval ON payroll_periods (approval_request_id) WHERE approval_request_id IS NOT NULL;

CREATE TABLE payroll_inputs
(
    id                      uuid PRIMARY KEY      DEFAULT uuidv7(),
    period_id               uuid          NOT NULL,
    employee_id             uuid          NOT NULL,
    code                    varchar(30)   NOT NULL,
    amount                  numeric(15, 0),          -- VND: BONUS, KPI_BONUS (>= 0), ADJUST (có dấu, khác 0)
    quantity                numeric(10, 4),          -- giờ OT (>= 0) hoặc hệ số KPI (0 đến trần, kiểm ở service)
    reason                  varchar(1000) NOT NULL,
    adjust_source_period_id uuid,                    -- ADJUST: kỳ gốc của khoản truy lĩnh / truy thu
    is_current              boolean       NOT NULL DEFAULT true,
    superseded_by           uuid,
    deleted_at              timestamptz,             -- xóa mềm: is_current = false, không có dòng thay thế
    deleted_by              uuid,
    delete_reason           varchar(1000),
    created_at              timestamptz   NOT NULL DEFAULT now(),
    updated_at              timestamptz   NOT NULL DEFAULT now(),
    created_by              uuid,
    updated_by              uuid,
    version                 bigint        NOT NULL DEFAULT 0,
    CONSTRAINT fk_payroll_inputs_period FOREIGN KEY (period_id) REFERENCES payroll_periods (id),
    CONSTRAINT fk_payroll_inputs_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT fk_payroll_inputs_source_period FOREIGN KEY (adjust_source_period_id) REFERENCES payroll_periods (id),
    CONSTRAINT fk_payroll_inputs_superseded FOREIGN KEY (superseded_by) REFERENCES payroll_inputs (id),
    CONSTRAINT fk_payroll_inputs_deleted_by FOREIGN KEY (deleted_by) REFERENCES users (id),
    CONSTRAINT ck_payroll_inputs_code CHECK (code IN ('BONUS', 'KPI_BONUS', 'ADJUST', 'OT_HOURS_NORMAL',
                                                      'OT_HOURS_WEEKLY_OFF', 'OT_HOURS_HOLIDAY', 'KPI_COEFFICIENT')),
    CONSTRAINT ck_payroll_inputs_value CHECK (
        (code IN ('BONUS', 'KPI_BONUS') AND amount IS NOT NULL AND quantity IS NULL AND amount >= 0)
            OR (code = 'ADJUST' AND amount IS NOT NULL AND quantity IS NULL AND amount <> 0)
            OR (code IN ('OT_HOURS_NORMAL', 'OT_HOURS_WEEKLY_OFF', 'OT_HOURS_HOLIDAY', 'KPI_COEFFICIENT')
            AND quantity IS NOT NULL AND amount IS NULL AND quantity >= 0)),
    CONSTRAINT ck_payroll_inputs_adjust_source CHECK ((code = 'ADJUST') = (adjust_source_period_id IS NOT NULL)
        AND (adjust_source_period_id IS NULL OR adjust_source_period_id <> period_id)),
    CONSTRAINT ck_payroll_inputs_reason CHECK (length(btrim(reason)) > 0),
    CONSTRAINT ck_payroll_inputs_deleted CHECK ((deleted_at IS NULL) = (deleted_by IS NULL)
        AND (deleted_at IS NULL) = (delete_reason IS NULL) AND (deleted_at IS NULL OR NOT is_current))
);

-- Đọc khoản hiện hành theo kỳ và nhân viên (đọc theo lô khi tính lương).
CREATE INDEX idx_payroll_inputs_period_employee ON payroll_inputs (period_id, employee_id) WHERE is_current;
CREATE INDEX idx_payroll_inputs_employee ON payroll_inputs (employee_id, period_id);
-- Giờ OT và hệ số KPI chỉ một dòng hiện hành mỗi (kỳ, nhân viên, mã); thưởng và ADJUST được nhiều dòng.
CREATE UNIQUE INDEX uk_payroll_inputs_single_current ON payroll_inputs (period_id, employee_id, code)
    WHERE is_current AND code NOT IN ('BONUS', 'KPI_BONUS', 'ADJUST');

CREATE TABLE payslips
(
    id                 uuid PRIMARY KEY       DEFAULT uuidv7(),
    period_id          uuid          NOT NULL,
    employee_id        uuid          NOT NULL,
    office_id          uuid,                    -- văn phòng lúc tính (cắt phạm vi HR văn phòng)
    contract_type      varchar(30),
    standard_days      numeric(5, 2) NOT NULL,  -- N theo lịch văn phòng của nhân viên
    paid_days          numeric(6, 1) NOT NULL,  -- W = tổng paid_units của kỳ công đã chốt
    base_salary        numeric(15, 0) NOT NULL DEFAULT 0,
    lunch_allowance    numeric(15, 0) NOT NULL DEFAULT 0,
    other_allowance    numeric(15, 0) NOT NULL DEFAULT 0,
    performance_salary numeric(15, 0) NOT NULL DEFAULT 0, -- lương hiệu suất tiềm năng V (chưa nhân hệ số KPI)
    insurance_salary   numeric(15, 0) NOT NULL DEFAULT 0,
    dependents         int           NOT NULL DEFAULT 0,
    kpi_coefficient    numeric(7, 4),           -- hệ số KPI đã dùng; null = không có lương hiệu suất
    ot_hours_normal    numeric(7, 2) NOT NULL DEFAULT 0,
    ot_hours_weekly_off numeric(7, 2) NOT NULL DEFAULT 0,
    ot_hours_holiday   numeric(7, 2) NOT NULL DEFAULT 0,
    salary_segments    jsonb         NOT NULL DEFAULT '[]', -- các đoạn lương trong tháng
    params             jsonb         NOT NULL DEFAULT '{}', -- tham số đã resolve theo ngày cuối kỳ
    inputs_snapshot    jsonb         NOT NULL DEFAULT '[]', -- khoản nhập hiện hành lúc tính
    block_a            numeric(15, 0) NOT NULL DEFAULT 0,    -- lương cơ bản theo công + phụ cấp + lương hiệu suất
    block_b            numeric(15, 0) NOT NULL DEFAULT 0,    -- thưởng + thưởng vượt KPI + OT
    adjust_total       numeric(15, 0) NOT NULL DEFAULT 0,
    gross              numeric(15, 0) NOT NULL DEFAULT 0,
    si_employee        numeric(15, 0) NOT NULL DEFAULT 0,
    taxable_income     numeric(15, 0) NOT NULL DEFAULT 0,    -- thu nhập chịu thuế
    assessable_income  numeric(15, 0) NOT NULL DEFAULT 0,    -- thu nhập tính thuế (sau giảm trừ)
    pit                numeric(15, 0) NOT NULL DEFAULT 0,
    net                numeric(15, 0) NOT NULL DEFAULT 0,    -- có thể âm: cảnh báo, không chặn
    non_deductible     boolean       NOT NULL DEFAULT false, -- thực tập / HĐ dịch vụ: Net = Gross, "không khấu trừ"
    warnings           jsonb         NOT NULL DEFAULT '[]',
    ack_status         varchar(10)   NOT NULL DEFAULT 'PENDING',
    ack_at             timestamptz,
    calculated_at      timestamptz   NOT NULL DEFAULT now(),
    created_at         timestamptz   NOT NULL DEFAULT now(),
    updated_at         timestamptz   NOT NULL DEFAULT now(),
    created_by         uuid,
    updated_by         uuid,
    version            bigint        NOT NULL DEFAULT 0,
    CONSTRAINT uk_payslips_period_employee UNIQUE (period_id, employee_id),
    CONSTRAINT fk_payslips_period FOREIGN KEY (period_id) REFERENCES payroll_periods (id),
    CONSTRAINT fk_payslips_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT ck_payslips_ack CHECK (ack_status IN ('PENDING', 'CONFIRMED', 'DISPUTED')),
    CONSTRAINT ck_payslips_days CHECK (standard_days > 0 AND paid_days >= 0),
    CONSTRAINT ck_payslips_dependents CHECK (dependents >= 0)
);

-- Phiếu của tôi theo nhân viên; bảng lương theo kỳ và văn phòng.
CREATE INDEX idx_payslips_employee ON payslips (employee_id, period_id);
CREATE INDEX idx_payslips_period_office ON payslips (period_id, office_id);

CREATE TABLE payslip_lines
(
    id          uuid PRIMARY KEY      DEFAULT uuidv7(),
    payslip_id  uuid           NOT NULL,
    line_code   varchar(30)    NOT NULL, -- BASIC, ALLOWANCE_LUNCH, ALLOWANCE_OTHER, PERFORMANCE, OT_NORMAL, BONUS, SI_EMP...
    line_group  varchar(10)    NOT NULL, -- INCOME_A, INCOME_B, ADJUST, DEDUCTION, INFO
    name        varchar(100)   NOT NULL,
    base_amount numeric(18, 4),          -- cơ sở tính (lương, giờ, thu nhập tính thuế...), không làm tròn
    rate        numeric(14, 10),         -- tỷ lệ (W/N, hệ số, thuế suất), không làm tròn
    amount      numeric(15, 0) NOT NULL, -- đã làm tròn một lần
    explanation varchar(500),            -- chuỗi "cách tính" để phiếu hiện mà không tính lại
    sort_order  int            NOT NULL DEFAULT 0,
    CONSTRAINT uk_payslip_lines_code UNIQUE (payslip_id, line_code),
    CONSTRAINT fk_payslip_lines_payslip FOREIGN KEY (payslip_id) REFERENCES payslips (id) ON DELETE CASCADE,
    CONSTRAINT ck_payslip_lines_group CHECK (line_group IN ('INCOME_A', 'INCOME_B', 'ADJUST', 'DEDUCTION', 'INFO'))
);

CREATE TABLE payroll_status_log
(
    id             uuid PRIMARY KEY       DEFAULT uuidv7(),
    period_id      uuid          NOT NULL,
    from_status    varchar(10),                 -- null = tạo kỳ
    to_status      varchar(10)   NOT NULL,
    actor_user_id  uuid          NOT NULL,
    reason         varchar(1000),               -- bắt buộc khi thu hồi duyệt
    created_at     timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT fk_payroll_status_log_period FOREIGN KEY (period_id) REFERENCES payroll_periods (id),
    CONSTRAINT fk_payroll_status_log_actor FOREIGN KEY (actor_user_id) REFERENCES users (id),
    CONSTRAINT ck_payroll_status_log_to CHECK (to_status IN
                                               ('OPEN', 'LOCKED', 'CALCULATED', 'APPROVED', 'PUBLISHED', 'CLOSED')),
    CONSTRAINT ck_payroll_status_log_from CHECK (from_status IS NULL OR from_status IN
                                                 ('OPEN', 'LOCKED', 'CALCULATED', 'APPROVED', 'PUBLISHED', 'CLOSED'))
);

CREATE INDEX idx_payroll_status_log_period ON payroll_status_log (period_id, created_at);

CREATE TABLE payslip_feedback
(
    id              uuid PRIMARY KEY       DEFAULT uuidv7(),
    payslip_id      uuid          NOT NULL,
    kind            varchar(10)   NOT NULL,      -- CONFIRM (Đúng) hoặc DISPUTE (Thắc mắc)
    note            varchar(1000),               -- bắt buộc khi DISPUTE
    status          varchar(10)   NOT NULL,      -- OPEN: thắc mắc chờ HR; RESOLVED: đã xử lý (CONFIRM luôn RESOLVED)
    decision        varchar(10),                 -- ACCEPTED (HR tạo ADJUST kỳ sau) hoặc REJECTED
    decision_reason varchar(1000),               -- bắt buộc khi REJECTED
    handled_by      uuid,
    handled_at      timestamptz,
    adjust_input_id uuid,                        -- khoản ADJUST kỳ sau sinh ra khi ACCEPTED
    created_at      timestamptz   NOT NULL DEFAULT now(),
    updated_at      timestamptz   NOT NULL DEFAULT now(),
    created_by      uuid,
    updated_by      uuid,
    version         bigint        NOT NULL DEFAULT 0,
    CONSTRAINT uk_payslip_feedback_payslip UNIQUE (payslip_id),
    CONSTRAINT fk_payslip_feedback_payslip FOREIGN KEY (payslip_id) REFERENCES payslips (id),
    CONSTRAINT fk_payslip_feedback_handled_by FOREIGN KEY (handled_by) REFERENCES users (id),
    CONSTRAINT fk_payslip_feedback_adjust FOREIGN KEY (adjust_input_id) REFERENCES payroll_inputs (id),
    CONSTRAINT ck_payslip_feedback_kind CHECK (kind IN ('CONFIRM', 'DISPUTE')),
    CONSTRAINT ck_payslip_feedback_status CHECK (status IN ('OPEN', 'RESOLVED')),
    CONSTRAINT ck_payslip_feedback_decision CHECK (decision IS NULL OR decision IN ('ACCEPTED', 'REJECTED')),
    CONSTRAINT ck_payslip_feedback_dispute_note CHECK (kind <> 'DISPUTE' OR length(btrim(coalesce(note, ''))) > 0),
    CONSTRAINT ck_payslip_feedback_shape CHECK (
        (kind = 'CONFIRM' AND status = 'RESOLVED' AND decision IS NULL)
            OR (kind = 'DISPUTE' AND status = 'OPEN' AND decision IS NULL AND handled_at IS NULL)
            OR (kind = 'DISPUTE' AND status = 'RESOLVED' AND decision IS NOT NULL AND handled_by IS NOT NULL
            AND handled_at IS NOT NULL
            AND (decision <> 'REJECTED' OR length(btrim(coalesce(decision_reason, ''))) > 0)))
);

-- Hộp thắc mắc chưa xử lý của kỳ (chặn đóng kỳ).
CREATE INDEX idx_payslip_feedback_open ON payslip_feedback (payslip_id) WHERE status = 'OPEN';
