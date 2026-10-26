-- Nhật ký audit dùng chung cho mọi module: chỉ thêm (không sửa), job dọn dẹp xóa theo nhóm (category).
-- actor_email / target_label là snapshot tại thời điểm ghi; không FK tới users để bản ghi còn nguyên khi user đổi / bị xóa.

CREATE TABLE audit_logs
(
    id           uuid PRIMARY KEY      DEFAULT uuidv7(),
    action       varchar(64)  NOT NULL,
    category     varchar(32)  NOT NULL,
    outcome      varchar(16)  NOT NULL,
    actor_id     uuid,
    actor_email  varchar(254),
    target_type  varchar(32),
    target_id    varchar(64),
    target_label varchar(254),
    ip_address   varchar(45),
    user_agent   varchar(512),
    metadata     jsonb        NOT NULL DEFAULT '{}'::jsonb,
    created_at   timestamptz  NOT NULL DEFAULT now()
);

CREATE INDEX idx_audit_logs_created_at ON audit_logs (created_at);
CREATE INDEX idx_audit_logs_actor ON audit_logs (actor_id, created_at);
CREATE INDEX idx_audit_logs_target ON audit_logs (target_type, target_id, created_at);
CREATE INDEX idx_audit_logs_action ON audit_logs (action, created_at);
CREATE INDEX idx_audit_logs_category ON audit_logs (category, created_at);

-- Permission mới: theo quy tắc V4, phải gán cho ADMIN
INSERT INTO permissions (code, name, description)
VALUES ('audit:read', 'View audit logs', 'View the security and administration audit log');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code = 'audit:read'
WHERE r.code = 'ADMIN';
