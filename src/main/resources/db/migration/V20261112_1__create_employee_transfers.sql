-- Điều chuyển nhân sự (1.9, 06 A7). Hướng dẫn: modules/transfer/README.md.
--
--  * employee_transfers là đề xuất điều chuyển VÀ lịch sử công tác (00 yêu cầu): dòng APPLIED giữ vĩnh viễn, không nằm
--    trong audit_logs (audit chỉ giữ 365 ngày).
--  * from_* là ảnh chụp lúc tạo, to_* là trạng thái đích đầy đủ (đơn vị không đổi thì bằng from_*). Không FK tới đơn vị:
--    ảnh chụp phải còn nguyên khi đơn vị đổi tên / ngừng dùng, như audit_logs.
--  * Hồ sơ chỉ đổi khi tới effective_date (job hằng ngày), nên APPROVED = đã duyệt, chờ tới ngày.
--  * Mỗi nhân viên chỉ một đề xuất đang chạy (PENDING hoặc APPROVED): chặn bằng index duy nhất một phần.

CREATE TABLE employee_transfers
(
    id                 uuid PRIMARY KEY      DEFAULT uuidv7(),
    employee_id        uuid         NOT NULL,
    from_office_id     uuid         NOT NULL,
    from_department_id uuid         NOT NULL,
    from_team_id       uuid,
    from_position_id   uuid         NOT NULL,
    to_office_id       uuid         NOT NULL,
    to_department_id   uuid         NOT NULL,
    to_team_id         uuid,
    to_position_id     uuid         NOT NULL,
    effective_date     date         NOT NULL,
    reason             varchar(500) NOT NULL,
    status             varchar(20)  NOT NULL,
    applied_on         date,
    cancel_reason      varchar(500),
    created_at         timestamptz  NOT NULL DEFAULT now(),
    updated_at         timestamptz  NOT NULL DEFAULT now(),
    created_by         uuid,
    updated_by         uuid,
    version            bigint       NOT NULL DEFAULT 0,
    CONSTRAINT fk_employee_transfers_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT ck_employee_transfers_status CHECK (status IN
                                                   ('PENDING', 'APPROVED', 'APPLIED', 'REJECTED', 'WITHDRAWN',
                                                    'CANCELLED'))
);

CREATE UNIQUE INDEX uk_employee_transfers_open ON employee_transfers (employee_id)
    WHERE status IN ('PENDING', 'APPROVED');
CREATE INDEX idx_employee_transfers_employee ON employee_transfers (employee_id, created_at DESC);
CREATE INDEX idx_employee_transfers_due ON employee_transfers (effective_date) WHERE status = 'APPROVED';

INSERT INTO permissions (code, name, description)
VALUES ('employee:transfer', 'Propose employee transfers',
        'Propose moving an employee to another office, department, team or position, within the data scope');

-- QUY TẮC: permission mới gán ADMIN (V4); gán HR thì gán cả HR_COMPANY (1.2). Manager đề xuất cho người trong đội.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code = 'employee:transfer'
WHERE r.code IN ('ADMIN', 'HR', 'HR_COMPANY', 'MANAGER');
