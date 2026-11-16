-- Nhật ký gửi mail thông báo phiếu lương (M-L8): mỗi (kỳ, nhân viên) một dòng.
--  * masked_email: email đã che (n***@cty.vn), không lưu địa chỉ đầy đủ; địa chỉ thật lấy từ hồ sơ nhân viên lúc gửi.
--  * last_error: mã lỗi ngắn (NO_EMAIL, tên lớp lỗi SMTP), không chứa địa chỉ email.
--  * Mail chỉ thông báo kèm link, KHÔNG có số tiền; bảng này cũng không có số tiền.
-- Dùng lại quyền payroll:manage, không thêm quyền mới.

CREATE TABLE payslip_mail_logs
(
    id           uuid PRIMARY KEY     DEFAULT uuidv7(),
    period_id    uuid        NOT NULL,
    employee_id  uuid        NOT NULL,
    masked_email varchar(255) NOT NULL,
    status       varchar(10) NOT NULL DEFAULT 'PENDING',
    last_error   varchar(200),
    attempts     integer     NOT NULL DEFAULT 0,
    sent_at      timestamptz,
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now(),
    created_by   uuid,
    updated_by   uuid,
    version      bigint      NOT NULL DEFAULT 0,
    CONSTRAINT uk_payslip_mail_logs_period_employee UNIQUE (period_id, employee_id),
    CONSTRAINT fk_payslip_mail_logs_period FOREIGN KEY (period_id) REFERENCES payroll_periods (id),
    CONSTRAINT fk_payslip_mail_logs_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT ck_payslip_mail_logs_status CHECK (status IN ('PENDING', 'SENT', 'FAILED')),
    CONSTRAINT ck_payslip_mail_logs_attempts CHECK (attempts >= 0)
);

CREATE INDEX idx_payslip_mail_logs_period_status ON payslip_mail_logs (period_id, status);
