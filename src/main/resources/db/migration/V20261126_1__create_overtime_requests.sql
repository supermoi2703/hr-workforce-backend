-- =====================================================================================================
-- Phiếu làm thêm giờ trong dự án (docs/de-xuat/ot-kpi.md mục 1). Một bảng, hai loại:
--  ASSIGNED: PM giao, nhân viên đồng ý / từ chối (trạng thái của module, không qua Phê duyệt);
--  CLAIMED: nhân viên khai, PM duyệt qua module Phê duyệt (approval_request_id).
-- project_id / task_id cho phép null để sau này mở làm thêm không gắn dự án (mục 7 câu 8).
-- Kết quả tính từ lần chấm: paid_minutes_normal / paid_minutes_night, day_type, punch_issue, settled_at.
-- =====================================================================================================
CREATE TABLE overtime_requests
(
    id                       uuid PRIMARY KEY      DEFAULT uuidv7(),
    employee_id              uuid         NOT NULL,
    project_id               uuid,
    task_id                  uuid,
    task_key                 varchar(24),           -- bản chụp để hiện danh sách không phải đọc module dự án
    task_title               varchar(300),
    work_date                date         NOT NULL, -- cả phiếu tính cho ngày này, kể cả phần qua nửa đêm
    start_at                 timestamptz  NOT NULL,
    end_at                   timestamptz  NOT NULL,
    kind                     varchar(10)  NOT NULL,
    status                   varchar(15)  NOT NULL,
    reason                   varchar(500),
    requested_by_employee_id uuid         NOT NULL, -- PM giao (ASSIGNED) hoặc chính người khai (CLAIMED)
    approval_request_id      uuid,
    responded_at             timestamptz,
    response_note            varchar(500),          -- lý do từ chối / hủy
    close_reason             varchar(20),           -- vì sao CANCELLED
    paid_minutes_normal      int          NOT NULL DEFAULT 0,
    paid_minutes_night       int          NOT NULL DEFAULT 0,
    day_type                 varchar(12),
    punch_issue              varchar(20),
    settled_at               timestamptz,
    created_at               timestamptz  NOT NULL DEFAULT now(),
    updated_at               timestamptz  NOT NULL DEFAULT now(),
    created_by               uuid,
    updated_by               uuid,
    version                  bigint       NOT NULL DEFAULT 0,
    CONSTRAINT fk_overtime_requests_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT fk_overtime_requests_requested_by FOREIGN KEY (requested_by_employee_id) REFERENCES employees (id),
    CONSTRAINT fk_overtime_requests_project FOREIGN KEY (project_id) REFERENCES projects (id),
    CONSTRAINT fk_overtime_requests_task FOREIGN KEY (task_id) REFERENCES work_items (id),
    CONSTRAINT ck_overtime_requests_kind CHECK (kind IN ('ASSIGNED', 'CLAIMED')),
    CONSTRAINT ck_overtime_requests_status CHECK (status IN ('WAIT_EMPLOYEE', 'WAIT_APPROVAL', 'ACTIVE', 'REJECTED',
                                                             'CANCELLED', 'EXPIRED', 'SETTLED')),
    CONSTRAINT ck_overtime_requests_kind_status CHECK ((kind = 'ASSIGNED' AND status <> 'WAIT_APPROVAL')
        OR (kind = 'CLAIMED' AND status NOT IN ('WAIT_EMPLOYEE', 'EXPIRED'))),
    CONSTRAINT ck_overtime_requests_window CHECK (end_at > start_at),
    CONSTRAINT ck_overtime_requests_minutes CHECK (paid_minutes_normal >= 0 AND paid_minutes_night >= 0),
    CONSTRAINT ck_overtime_requests_day_type CHECK (day_type IS NULL OR day_type IN ('WORKING_DAY', 'WEEKLY_OFF', 'HOLIDAY')),
    CONSTRAINT ck_overtime_requests_punch_issue CHECK (punch_issue IS NULL OR punch_issue IN ('ODD_PUNCHES', 'NO_PUNCHES')),
    CONSTRAINT ck_overtime_requests_close_reason CHECK (close_reason IS NULL
        OR close_reason IN ('PM_CANCELLED', 'WITHDRAWN', 'LEAVE_APPROVED'))
);

CREATE INDEX ix_overtime_requests_employee_date ON overtime_requests (employee_id, work_date);
CREATE INDEX ix_overtime_requests_project_date ON overtime_requests (project_id, work_date);
CREATE INDEX ix_overtime_requests_status ON overtime_requests (status);

-- Quyền HR xem phiếu làm thêm giờ của mọi người trong phạm vi dữ liệu. PM và nhân viên không cần quyền này
-- (xét bằng vai trò trong dự án / chính chủ). Gán như attendance:manage: ADMIN, HR, HR_COMPANY.
INSERT INTO permissions (code, name, description)
VALUES ('overtime:read', 'Read overtime',
        'View overtime requests and results of employees within the data scope (HR report)');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code = 'overtime:read'
WHERE r.code IN ('ADMIN', 'HR', 'HR_COMPANY');
