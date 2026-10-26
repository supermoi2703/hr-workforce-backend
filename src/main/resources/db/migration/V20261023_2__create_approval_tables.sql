-- Bộ máy phê duyệt dùng chung (06 A3). Hướng dẫn: modules/approval/README.md.
--
--  * approval_requests: một yêu cầu duyệt gắn với bản ghi của module gốc (type + ref_id). title / summary là snapshot
--    để hiện ở hộp việc cần duyệt mà không join sang module khác.
--  * approval_steps: các bước tuần tự; mỗi bước tìm người theo quy tắc (rule), duyệt ALL (đủ mọi người) hoặc ANY.
--  * approval_step_approvers: người duyệt của bước, tạo khi bước BẮT ĐẦU (snapshot, đổi tổ chức sau đó không ảnh hưởng).
--    Lưu theo user_id vì người duyệt hành động qua tài khoản (Admin có thể không có hồ sơ nhân viên).
--  * approval_history: dòng thời gian, chỉ ghi thêm.

CREATE TABLE approval_requests
(
    id                    uuid PRIMARY KEY       DEFAULT uuidv7(),
    type                  varchar(40)   NOT NULL, -- không CHECK: thêm loại chỉ sửa enum ApprovalType (như audit action)
    ref_id                uuid          NOT NULL, -- id bản ghi ở module gốc (đơn nghỉ, phân bổ...)
    requester_user_id     uuid          NOT NULL,
    requester_employee_id uuid,
    office_id             uuid,                   -- văn phòng người tạo lúc gửi; uuid không FK (bảng offices của Quang)
    title                 varchar(200)  NOT NULL,
    summary               varchar(1000),
    status                varchar(20)   NOT NULL,
    current_step_no       int,
    submitted_at          timestamptz   NOT NULL,
    completed_at          timestamptz,
    created_at            timestamptz   NOT NULL DEFAULT now(),
    updated_at            timestamptz   NOT NULL DEFAULT now(),
    created_by            uuid,
    updated_by            uuid,
    version               bigint        NOT NULL DEFAULT 0,
    CONSTRAINT fk_approval_requests_requester FOREIGN KEY (requester_user_id) REFERENCES users (id),
    CONSTRAINT fk_approval_requests_employee FOREIGN KEY (requester_employee_id) REFERENCES employees (id),
    CONSTRAINT ck_approval_requests_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'WITHDRAWN'))
);

-- Mỗi bản ghi gốc chỉ có MỘT yêu cầu đang chờ (chặn gửi trùng / bấm gửi 2 lần)
CREATE UNIQUE INDEX uk_approval_requests_active ON approval_requests (type, ref_id) WHERE status = 'PENDING';
CREATE INDEX idx_approval_requests_ref ON approval_requests (type, ref_id, submitted_at DESC);
CREATE INDEX idx_approval_requests_requester ON approval_requests (requester_user_id, status);
CREATE INDEX idx_approval_requests_status ON approval_requests (status, type);

CREATE TABLE approval_steps
(
    id                           uuid PRIMARY KEY      DEFAULT uuidv7(),
    request_id                   uuid         NOT NULL,
    step_no                      int          NOT NULL,
    name                         varchar(100) NOT NULL,
    rule                         varchar(30)  NOT NULL,
    mode                         varchar(10)  NOT NULL,
    requester_counts_as_approval boolean      NOT NULL DEFAULT false,
    specific_employee_ids        uuid[],               -- chỉ cho rule SPECIFIC
    status                       varchar(20)  NOT NULL,
    started_at                   timestamptz,
    completed_at                 timestamptz,
    created_at                   timestamptz  NOT NULL DEFAULT now(),
    updated_at                   timestamptz  NOT NULL DEFAULT now(),
    created_by                   uuid,
    updated_by                   uuid,
    version                      bigint       NOT NULL DEFAULT 0,
    CONSTRAINT fk_approval_steps_request FOREIGN KEY (request_id) REFERENCES approval_requests (id) ON DELETE CASCADE,
    CONSTRAINT uk_approval_steps UNIQUE (request_id, step_no),
    CONSTRAINT ck_approval_steps_rule CHECK (rule IN ('DIRECT_MANAGER', 'DEPARTMENT_HEAD', 'OFFICE_HR', 'SPECIFIC')),
    CONSTRAINT ck_approval_steps_mode CHECK (mode IN ('ALL', 'ANY')),
    CONSTRAINT ck_approval_steps_status CHECK (status IN ('WAITING', 'IN_PROGRESS', 'APPROVED', 'REJECTED', 'CANCELLED'))
);

CREATE TABLE approval_step_approvers
(
    id                   uuid PRIMARY KEY     DEFAULT uuidv7(),
    step_id              uuid        NOT NULL,
    approver_user_id     uuid        NOT NULL,
    approver_employee_id uuid,
    decision             varchar(20) NOT NULL,
    assignment           varchar(40) NOT NULL,
    comment              varchar(1000),
    decided_at           timestamptz,
    created_at           timestamptz NOT NULL DEFAULT now(),
    updated_at           timestamptz NOT NULL DEFAULT now(),
    created_by           uuid,
    updated_by           uuid,
    version              bigint      NOT NULL DEFAULT 0,
    CONSTRAINT fk_approval_step_approvers_step FOREIGN KEY (step_id) REFERENCES approval_steps (id) ON DELETE CASCADE,
    CONSTRAINT fk_approval_step_approvers_user FOREIGN KEY (approver_user_id) REFERENCES users (id),
    CONSTRAINT uk_approval_step_approvers UNIQUE (step_id, approver_user_id),
    CONSTRAINT ck_approval_step_approvers_decision CHECK (decision IN ('PENDING', 'APPROVED', 'REJECTED', 'NOT_REQUIRED')),
    CONSTRAINT ck_approval_step_approvers_assignment CHECK (assignment IN
        ('RULE', 'ESCALATED_REQUESTER_IS_APPROVER', 'ESCALATED_NO_APPROVER', 'REQUESTER_PRE_APPROVED'))
);

-- Hộp việc cần duyệt: "các dòng PENDING của tôi"
CREATE INDEX idx_approval_step_approvers_inbox ON approval_step_approvers (approver_user_id, decision);

CREATE TABLE approval_watchers
(
    id         uuid PRIMARY KEY     DEFAULT uuidv7(),
    request_id uuid        NOT NULL,
    user_id    uuid        NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    created_by uuid,
    updated_by uuid,
    version    bigint      NOT NULL DEFAULT 0,
    CONSTRAINT fk_approval_watchers_request FOREIGN KEY (request_id) REFERENCES approval_requests (id) ON DELETE CASCADE,
    CONSTRAINT fk_approval_watchers_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT uk_approval_watchers UNIQUE (request_id, user_id)
);

CREATE INDEX idx_approval_watchers_user ON approval_watchers (user_id);

CREATE TABLE approval_history
(
    id            uuid PRIMARY KEY     DEFAULT uuidv7(),
    request_id    uuid        NOT NULL,
    step_no       int,
    action        varchar(30) NOT NULL,
    actor_user_id uuid,                -- null = hệ thống (vd đẩy lên cấp trên)
    comment       varchar(1000),
    metadata      jsonb       NOT NULL DEFAULT '{}'::jsonb,
    created_at    timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT fk_approval_history_request FOREIGN KEY (request_id) REFERENCES approval_requests (id) ON DELETE CASCADE,
    CONSTRAINT ck_approval_history_action CHECK (action IN ('SUBMITTED', 'STEP_STARTED', 'ESCALATED', 'APPROVED',
                                                            'REJECTED', 'STEP_COMPLETED', 'WITHDRAWN', 'COMPLETED'))
);

CREATE INDEX idx_approval_history_request ON approval_history (request_id, created_at);

-- Xem mọi yêu cầu duyệt (quy tắc V4: gán ADMIN; HR theo dõi đơn từ toàn công ty)
INSERT INTO permissions (code, name, description)
VALUES ('approval:read-all', 'View all approvals', 'View every approval request, not only those you are involved in');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code = 'approval:read-all'
WHERE r.code IN ('ADMIN', 'HR');
