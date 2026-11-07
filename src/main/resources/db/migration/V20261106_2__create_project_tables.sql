-- Dự án và thành viên (3.1 + 3.2). Hướng dẫn: modules/project/README.md. Luật: docs/de-xuat/du-an-task-worklog-gop-y.md.
--
--  * PM không có cột trong projects: PM là một dòng project_members (role = 'PM'), vì vai trò trong dự án tính theo ngày
--    (đổi PM giữ lại lịch sử ai làm PM từ ngày nào đến ngày nào).
--  * allocation_percent: % thời gian dành cho dự án, có ở PM và thành viên, không có ở người quan sát (không tính vào
--    giới hạn 100%). Bảng đề xuất phân bổ có duyệt làm ở 3.4; duyệt xong mới sinh dòng role = 'MEMBER'.
--  * appointed_by_employee_id: người chỉ định PM (trưởng phòng / giám đốc); null nếu Admin chưa gắn hồ sơ làm thay.
--  * Permission: project:read (mọi role, vào khu dự án), project:manage (chỉ ADMIN, gỡ rối; hằng ngày trưởng phòng và
--    giám đốc thao tác nhờ sơ đồ tổ chức, không cần permission), allocation:read (HR xem % phân bổ).

CREATE TABLE projects
(
    id                       uuid PRIMARY KEY       DEFAULT uuidv7(),
    code                     varchar(10)   NOT NULL, -- 2-10 ký tự, dùng làm tiền tố mã task (HRM-12)
    name                     varchar(200)  NOT NULL,
    description              varchar(2000),
    type                     varchar(20)   NOT NULL, -- ProjectType, docs/06 C4
    billable                 boolean       NOT NULL DEFAULT false,
    owner_department_id      uuid          NOT NULL, -- phòng chủ quản: quyền của trưởng phòng
    office_id                uuid          NOT NULL, -- văn phòng chủ quản: báo cáo
    start_date               date          NOT NULL,
    end_date                 date,                   -- ngày kết thúc dự kiến; null = chưa xác định
    status                   varchar(10)   NOT NULL DEFAULT 'ACTIVE',
    closed_on                date,
    appointed_by_employee_id uuid,
    created_at               timestamptz   NOT NULL DEFAULT now(),
    updated_at               timestamptz   NOT NULL DEFAULT now(),
    created_by               uuid,
    updated_by               uuid,
    version                  bigint        NOT NULL DEFAULT 0,
    CONSTRAINT uk_projects_code UNIQUE (code),
    CONSTRAINT fk_projects_department FOREIGN KEY (owner_department_id) REFERENCES departments (id),
    CONSTRAINT fk_projects_office FOREIGN KEY (office_id) REFERENCES offices (id),
    CONSTRAINT fk_projects_appointed_by FOREIGN KEY (appointed_by_employee_id) REFERENCES employees (id),
    -- Khớp ProjectConstants.CODE_REGEX sau khi viết hoa
    CONSTRAINT ck_projects_code CHECK (code ~ '^[A-Z][A-Z0-9]{1,9}$'),
    CONSTRAINT ck_projects_name CHECK (btrim(name) <> ''),
    CONSTRAINT ck_projects_type CHECK (type IN ('TIME_AND_MATERIAL', 'FIXED_PRICE', 'ODC', 'PRODUCT', 'TRAINING',
                                                'INTERNAL')),
    CONSTRAINT ck_projects_status CHECK (status IN ('ACTIVE', 'CLOSED')),
    CONSTRAINT ck_projects_dates CHECK (end_date IS NULL OR end_date >= start_date),
    CONSTRAINT ck_projects_closed CHECK ((status = 'CLOSED') = (closed_on IS NOT NULL))
);

CREATE INDEX idx_projects_department ON projects (owner_department_id);
CREATE INDEX idx_projects_office ON projects (office_id);

CREATE TABLE project_members
(
    id                 uuid PRIMARY KEY     DEFAULT uuidv7(),
    project_id         uuid        NOT NULL,
    employee_id        uuid        NOT NULL,
    role               varchar(10) NOT NULL, -- ProjectRole
    allocation_percent integer,
    from_date          date        NOT NULL,
    to_date            date,                 -- null = đang tham gia, chưa có ngày kết thúc
    created_at         timestamptz NOT NULL DEFAULT now(),
    updated_at         timestamptz NOT NULL DEFAULT now(),
    created_by         uuid,
    updated_by         uuid,
    version            bigint      NOT NULL DEFAULT 0,
    CONSTRAINT fk_project_members_project FOREIGN KEY (project_id) REFERENCES projects (id),
    CONSTRAINT fk_project_members_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT ck_project_members_role CHECK (role IN ('PM', 'MEMBER', 'OBSERVER')),
    CONSTRAINT ck_project_members_dates CHECK (to_date IS NULL OR to_date >= from_date),
    -- Bội số của 5, từ 5 đến 100 (to-chuc-va-luat-duyet.md mục 4); quan sát không có %
    CONSTRAINT ck_project_members_percent CHECK (
        (role = 'OBSERVER' AND allocation_percent IS NULL)
            OR (role <> 'OBSERVER' AND allocation_percent BETWEEN 5 AND 100 AND allocation_percent % 5 = 0))
);

-- Mỗi dự án tối đa một PM đang giữ (không có co-PM); mỗi người tối đa một dòng đang mở trong một dự án
CREATE UNIQUE INDEX uk_project_members_current_pm ON project_members (project_id) WHERE role = 'PM' AND to_date IS NULL;
CREATE UNIQUE INDEX uk_project_members_current_person ON project_members (project_id, employee_id) WHERE to_date IS NULL;

CREATE INDEX idx_project_members_project ON project_members (project_id, role);
CREATE INDEX idx_project_members_employee ON project_members (employee_id);

INSERT INTO permissions (code, name, description)
VALUES ('project:read', 'View projects', 'Open the projects area: project details, participants'),
       ('project:manage', 'Manage all projects',
        'Create and change projects of any department, as a fallback when no department head or director can act'),
       ('allocation:read', 'View allocations', 'View the allocation percent of project participants');

-- QUY TẮC: permission mới gán ADMIN (V4); gán HR thì gán cả HR_COMPANY (1.2, RolePermissionSeedTest)
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code = 'project:read'
WHERE r.code IN ('ADMIN', 'HR', 'HR_COMPANY', 'MANAGER', 'EMPLOYEE');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code = 'project:manage'
WHERE r.code = 'ADMIN';

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code = 'allocation:read'
WHERE r.code IN ('ADMIN', 'HR', 'HR_COMPANY');
