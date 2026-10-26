-- Tham số chính sách dùng chung (06 A8): quy tắc nghiệp vụ là tham số, có NGÀY HIỆU LỰC, không ghi đè bản cũ.
-- Hướng dẫn và ranh giới (không chứa tham số pháp lý lương B6, giờ làm / lễ / IP văn phòng C2): modules/policy/README.md.
--
--  * policy_definitions: danh mục khóa. Module sở hữu khóa seed khóa + giá trị ban đầu trong migration của mình.
--  * policy_values: giá trị theo ngày hiệu lực; office_id null = toàn công ty, có giá trị = ghi đè cho văn phòng đó
--    (chỉ khi office_overridable). Đọc: giá trị văn phòng mới nhất có valid_from <= ngày, không có thì toàn công ty.
--  * Giá trị ban đầu dùng valid_from = 2000-01-01 để mọi ngày quá khứ (seed chấm công) đều có giá trị.

CREATE TABLE policy_definitions
(
    key                varchar(100) PRIMARY KEY,
    value_type         varchar(20)  NOT NULL,
    description        varchar(500) NOT NULL,
    owner_module       varchar(50)  NOT NULL,
    min_value          numeric,
    max_value          numeric,
    office_overridable boolean      NOT NULL DEFAULT false,
    created_at         timestamptz  NOT NULL DEFAULT now(),
    updated_at         timestamptz  NOT NULL DEFAULT now(),
    -- <module>.<ten_khoa>, chữ thường: vd leave.wfh_max_days_per_week
    CONSTRAINT ck_policy_definitions_key CHECK (key ~ '^[a-z][a-z0-9_]*\.[a-z][a-z0-9_.]*$'),
    CONSTRAINT ck_policy_definitions_type CHECK (value_type IN ('INTEGER', 'DECIMAL', 'BOOLEAN', 'STRING', 'DURATION')),
    CONSTRAINT ck_policy_definitions_range CHECK (min_value IS NULL OR max_value IS NULL OR min_value <= max_value)
);

CREATE TABLE policy_values
(
    id         uuid PRIMARY KEY      DEFAULT uuidv7(),
    policy_key varchar(100) NOT NULL,
    office_id  uuid, -- null = toàn công ty; uuid không FK (bảng offices của Quang, C4)
    value      varchar(500) NOT NULL, -- dạng chuỗi, kiểm tra theo value_type khi ghi (PolicyAdminService)
    valid_from date         NOT NULL,
    created_at timestamptz  NOT NULL DEFAULT now(),
    updated_at timestamptz  NOT NULL DEFAULT now(),
    created_by uuid,
    updated_by uuid,
    version    bigint       NOT NULL DEFAULT 0,
    CONSTRAINT fk_policy_values_definition FOREIGN KEY (policy_key) REFERENCES policy_definitions (key),
    -- NULLS NOT DISTINCT: hai giá trị toàn công ty (office_id null) cùng ngày cũng bị coi là trùng (PostgreSQL >= 15)
    CONSTRAINT uk_policy_values UNIQUE NULLS NOT DISTINCT (policy_key, office_id, valid_from)
);

CREATE INDEX idx_policy_values_lookup ON policy_values (policy_key, office_id, valid_from DESC);

-- Permission mới (quy tắc V4: gán ADMIN). 06: HR cấu hình phép / lịch làm việc / lương → HR cũng sửa được.
INSERT INTO permissions (code, name, description)
VALUES ('policy:read', 'View policies', 'View policy settings and their history'),
       ('policy:manage', 'Manage policies', 'Add or remove effective-dated policy values');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code IN ('policy:read', 'policy:manage')
WHERE r.code IN ('ADMIN', 'HR');

-- Khóa dùng chung do Cường sở hữu (bộ máy duyệt). Module khác seed khóa của mình theo mẫu này.
INSERT INTO policy_definitions (key, value_type, description, owner_module, min_value, max_value, office_overridable)
VALUES ('approval.leave_hr_step_min_days', 'INTEGER',
        'Leave requests of at least this many days need an extra HR approval step', 'approval', 1, 365, true);

INSERT INTO policy_values (policy_key, office_id, value, valid_from)
VALUES ('approval.leave_hr_step_min_days', NULL, '3', DATE '2000-01-01');
