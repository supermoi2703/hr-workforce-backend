-- Điều phối công việc: đội dự án, dự án, thành viên, sprint, việc, lịch sử, giờ làm.
-- Đặc tả: docs/de-xuat/dieu-phoi-cong-viec.md. Đội dự án (work_teams) khác team tổ chức (teams): đội chỉ nói ai làm việc
-- cùng ai, không ảnh hưởng tới sếp trực tiếp hay luồng duyệt.
CREATE TABLE work_teams
(
    id                uuid PRIMARY KEY      DEFAULT uuidv7(),
    code              varchar(20)  NOT NULL,
    name              varchar(150) NOT NULL,
    description       varchar(500),
    lead_employee_id  uuid,
    owner_employee_id uuid,
    active            boolean      NOT NULL DEFAULT true,
    created_at        timestamptz  NOT NULL DEFAULT now(),
    updated_at        timestamptz  NOT NULL DEFAULT now(),
    created_by        uuid,
    updated_by        uuid,
    version           bigint       NOT NULL DEFAULT 0,
    CONSTRAINT uk_work_teams_code UNIQUE (code),
    CONSTRAINT ck_work_teams_code CHECK (code ~ '^[A-Z0-9][A-Z0-9_-]{1,19}$'),
    CONSTRAINT fk_work_teams_lead FOREIGN KEY (lead_employee_id) REFERENCES employees (id),
    CONSTRAINT fk_work_teams_owner FOREIGN KEY (owner_employee_id) REFERENCES employees (id)
);

CREATE TABLE work_team_members
(
    id           uuid PRIMARY KEY     DEFAULT uuidv7(),
    work_team_id uuid        NOT NULL,
    employee_id  uuid        NOT NULL,
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now(),
    created_by   uuid,
    updated_by   uuid,
    version      bigint      NOT NULL DEFAULT 0,
    CONSTRAINT uk_work_team_members UNIQUE (work_team_id, employee_id),
    CONSTRAINT fk_work_team_members_team FOREIGN KEY (work_team_id) REFERENCES work_teams (id) ON DELETE CASCADE,
    CONSTRAINT fk_work_team_members_employee FOREIGN KEY (employee_id) REFERENCES employees (id)
);
CREATE INDEX idx_work_team_members_employee ON work_team_members (employee_id);

CREATE TABLE projects
(
    id                  uuid PRIMARY KEY      DEFAULT uuidv7(),
    code                varchar(10)  NOT NULL,
    name                varchar(200) NOT NULL,
    description         varchar(2000),
    type                varchar(20)  NOT NULL,
    billable            boolean      NOT NULL DEFAULT false,
    status              varchar(20)  NOT NULL DEFAULT 'ACTIVE',
    pm_employee_id      uuid         NOT NULL,
    owner_employee_id   uuid,
    owner_department_id uuid,
    sprint_enabled      boolean      NOT NULL DEFAULT false,
    start_date          date,
    end_date            date,
    next_task_no        integer      NOT NULL DEFAULT 0,
    created_at          timestamptz  NOT NULL DEFAULT now(),
    updated_at          timestamptz  NOT NULL DEFAULT now(),
    created_by          uuid,
    updated_by          uuid,
    version             bigint       NOT NULL DEFAULT 0,
    CONSTRAINT uk_projects_code UNIQUE (code),
    CONSTRAINT ck_projects_code CHECK (code ~ '^[A-Z][A-Z0-9]{1,9}$'),
    CONSTRAINT ck_projects_type CHECK (type IN ('TIME_MATERIAL', 'FIXED_PRICE', 'ODC', 'PRODUCT', 'TRAINING',
                                                'INTERNAL')),
    CONSTRAINT ck_projects_status CHECK (status IN ('ACTIVE', 'CLOSED')),
    CONSTRAINT ck_projects_dates CHECK (end_date IS NULL OR start_date IS NULL OR end_date >= start_date),
    CONSTRAINT fk_projects_pm FOREIGN KEY (pm_employee_id) REFERENCES employees (id),
    CONSTRAINT fk_projects_owner FOREIGN KEY (owner_employee_id) REFERENCES employees (id),
    CONSTRAINT fk_projects_department FOREIGN KEY (owner_department_id) REFERENCES departments (id)
);

CREATE TABLE project_teams
(
    id           uuid PRIMARY KEY     DEFAULT uuidv7(),
    project_id   uuid        NOT NULL,
    work_team_id uuid        NOT NULL,
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now(),
    created_by   uuid,
    updated_by   uuid,
    version      bigint      NOT NULL DEFAULT 0,
    CONSTRAINT uk_project_teams UNIQUE (project_id, work_team_id),
    CONSTRAINT fk_project_teams_project FOREIGN KEY (project_id) REFERENCES projects (id) ON DELETE CASCADE,
    CONSTRAINT fk_project_teams_team FOREIGN KEY (work_team_id) REFERENCES work_teams (id)
);

-- Giữ cả dòng đã rời dự án (left_on có giá trị) để biết ai từng làm ở đâu.
CREATE TABLE project_members
(
    id                 uuid PRIMARY KEY     DEFAULT uuidv7(),
    project_id         uuid        NOT NULL,
    employee_id        uuid        NOT NULL,
    role               varchar(10) NOT NULL,
    source             varchar(10) NOT NULL,
    source_team_id     uuid,
    allocation_percent integer     NOT NULL DEFAULT 100,
    joined_on          date        NOT NULL,
    left_on            date,
    created_at         timestamptz NOT NULL DEFAULT now(),
    updated_at         timestamptz NOT NULL DEFAULT now(),
    created_by         uuid,
    updated_by         uuid,
    version            bigint      NOT NULL DEFAULT 0,
    CONSTRAINT ck_project_members_role CHECK (role IN ('PM', 'MEMBER', 'VIEWER')),
    CONSTRAINT ck_project_members_source CHECK (source IN ('DIRECT', 'TEAM')),
    CONSTRAINT ck_project_members_percent CHECK (allocation_percent BETWEEN 0 AND 100),
    CONSTRAINT fk_project_members_project FOREIGN KEY (project_id) REFERENCES projects (id) ON DELETE CASCADE,
    CONSTRAINT fk_project_members_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT fk_project_members_team FOREIGN KEY (source_team_id) REFERENCES work_teams (id)
);
CREATE UNIQUE INDEX uk_project_members_active ON project_members (project_id, employee_id) WHERE left_on IS NULL;
CREATE INDEX idx_project_members_employee ON project_members (employee_id) WHERE left_on IS NULL;

CREATE TABLE sprints
(
    id                uuid PRIMARY KEY      DEFAULT uuidv7(),
    project_id        uuid         NOT NULL,
    name              varchar(100) NOT NULL,
    goal              varchar(500),
    status            varchar(10)  NOT NULL DEFAULT 'PLANNED',
    start_date        date         NOT NULL,
    end_date          date         NOT NULL,
    committed_minutes integer,
    created_at        timestamptz  NOT NULL DEFAULT now(),
    updated_at        timestamptz  NOT NULL DEFAULT now(),
    created_by        uuid,
    updated_by        uuid,
    version           bigint       NOT NULL DEFAULT 0,
    CONSTRAINT ck_sprints_status CHECK (status IN ('PLANNED', 'ACTIVE', 'CLOSED')),
    CONSTRAINT ck_sprints_dates CHECK (end_date >= start_date),
    CONSTRAINT fk_sprints_project FOREIGN KEY (project_id) REFERENCES projects (id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX uk_sprints_one_active ON sprints (project_id) WHERE status = 'ACTIVE';

CREATE TABLE tasks
(
    id                   uuid PRIMARY KEY      DEFAULT uuidv7(),
    project_id           uuid         NOT NULL,
    number               integer      NOT NULL,
    task_key             varchar(24)  NOT NULL,
    parent_id            uuid,
    type                 varchar(10)  NOT NULL DEFAULT 'TASK',
    title                varchar(300) NOT NULL,
    description          text,
    status               varchar(15)  NOT NULL DEFAULT 'TODO',
    priority             varchar(10)  NOT NULL DEFAULT 'MEDIUM',
    assignee_employee_id uuid,
    reporter_employee_id uuid,
    work_team_id         uuid,
    sprint_id            uuid,
    due_date             date,
    estimate_minutes     integer,
    remaining_minutes    integer,
    logged_minutes       integer      NOT NULL DEFAULT 0,
    started_at           timestamptz,
    completed_at         timestamptz,
    created_at           timestamptz  NOT NULL DEFAULT now(),
    updated_at           timestamptz  NOT NULL DEFAULT now(),
    created_by           uuid,
    updated_by           uuid,
    version              bigint       NOT NULL DEFAULT 0,
    CONSTRAINT uk_tasks_key UNIQUE (task_key),
    CONSTRAINT uk_tasks_project_number UNIQUE (project_id, number),
    CONSTRAINT ck_tasks_type CHECK (type IN ('STORY', 'TASK', 'BUG')),
    CONSTRAINT ck_tasks_status CHECK (status IN ('TODO', 'IN_PROGRESS', 'IN_REVIEW', 'DONE', 'CANCELLED')),
    CONSTRAINT ck_tasks_priority CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH', 'URGENT')),
    CONSTRAINT ck_tasks_minutes CHECK ((estimate_minutes IS NULL OR estimate_minutes >= 0)
        AND (remaining_minutes IS NULL OR remaining_minutes >= 0) AND logged_minutes >= 0),
    CONSTRAINT fk_tasks_project FOREIGN KEY (project_id) REFERENCES projects (id) ON DELETE CASCADE,
    CONSTRAINT fk_tasks_parent FOREIGN KEY (parent_id) REFERENCES tasks (id) ON DELETE SET NULL,
    CONSTRAINT fk_tasks_assignee FOREIGN KEY (assignee_employee_id) REFERENCES employees (id),
    CONSTRAINT fk_tasks_reporter FOREIGN KEY (reporter_employee_id) REFERENCES employees (id),
    CONSTRAINT fk_tasks_team FOREIGN KEY (work_team_id) REFERENCES work_teams (id),
    CONSTRAINT fk_tasks_sprint FOREIGN KEY (sprint_id) REFERENCES sprints (id) ON DELETE SET NULL
);
CREATE INDEX idx_tasks_project_status ON tasks (project_id, status);
CREATE INDEX idx_tasks_assignee_open ON tasks (assignee_employee_id) WHERE status NOT IN ('DONE', 'CANCELLED');
CREATE INDEX idx_tasks_sprint ON tasks (sprint_id);

CREATE TABLE task_links
(
    id              uuid PRIMARY KEY     DEFAULT uuidv7(),
    blocker_task_id uuid        NOT NULL,
    blocked_task_id uuid        NOT NULL,
    created_at      timestamptz NOT NULL DEFAULT now(),
    updated_at      timestamptz NOT NULL DEFAULT now(),
    created_by      uuid,
    updated_by      uuid,
    version         bigint      NOT NULL DEFAULT 0,
    CONSTRAINT uk_task_links UNIQUE (blocker_task_id, blocked_task_id),
    CONSTRAINT ck_task_links_self CHECK (blocker_task_id <> blocked_task_id),
    CONSTRAINT fk_task_links_blocker FOREIGN KEY (blocker_task_id) REFERENCES tasks (id) ON DELETE CASCADE,
    CONSTRAINT fk_task_links_blocked FOREIGN KEY (blocked_task_id) REFERENCES tasks (id) ON DELETE CASCADE
);
CREATE INDEX idx_task_links_blocked ON task_links (blocked_task_id);

CREATE TABLE task_skills
(
    id         uuid PRIMARY KEY     DEFAULT uuidv7(),
    task_id    uuid        NOT NULL,
    skill_id   uuid        NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    created_by uuid,
    updated_by uuid,
    version    bigint      NOT NULL DEFAULT 0,
    CONSTRAINT uk_task_skills UNIQUE (task_id, skill_id),
    CONSTRAINT fk_task_skills_task FOREIGN KEY (task_id) REFERENCES tasks (id) ON DELETE CASCADE,
    CONSTRAINT fk_task_skills_skill FOREIGN KEY (skill_id) REFERENCES skills (id)
);

CREATE TABLE task_comments
(
    id                 uuid PRIMARY KEY     DEFAULT uuidv7(),
    task_id            uuid        NOT NULL,
    author_employee_id uuid,
    body               text        NOT NULL,
    created_at         timestamptz NOT NULL DEFAULT now(),
    updated_at         timestamptz NOT NULL DEFAULT now(),
    created_by         uuid,
    updated_by         uuid,
    version            bigint      NOT NULL DEFAULT 0,
    CONSTRAINT fk_task_comments_task FOREIGN KEY (task_id) REFERENCES tasks (id) ON DELETE CASCADE,
    CONSTRAINT fk_task_comments_author FOREIGN KEY (author_employee_id) REFERENCES employees (id)
);
CREATE INDEX idx_task_comments_task ON task_comments (task_id, created_at);

-- Lịch sử chỉ thêm, không sửa: nguồn của metric cho thống kê và AI (đặc tả mục 7).
CREATE TABLE task_events
(
    id                uuid PRIMARY KEY     DEFAULT uuidv7(),
    task_id           uuid        NOT NULL,
    project_id        uuid        NOT NULL,
    actor_employee_id uuid,
    kind              varchar(20) NOT NULL,
    from_value        varchar(100),
    to_value          varchar(100),
    occurred_at       timestamptz NOT NULL DEFAULT now(),
    created_at        timestamptz NOT NULL DEFAULT now(),
    updated_at        timestamptz NOT NULL DEFAULT now(),
    created_by        uuid,
    updated_by        uuid,
    version           bigint      NOT NULL DEFAULT 0,
    CONSTRAINT fk_task_events_task FOREIGN KEY (task_id) REFERENCES tasks (id) ON DELETE CASCADE,
    CONSTRAINT fk_task_events_project FOREIGN KEY (project_id) REFERENCES projects (id) ON DELETE CASCADE,
    CONSTRAINT fk_task_events_actor FOREIGN KEY (actor_employee_id) REFERENCES employees (id)
);
CREATE INDEX idx_task_events_task ON task_events (task_id, occurred_at);
CREATE INDEX idx_task_events_project ON task_events (project_id, occurred_at DESC);

CREATE TABLE worklogs
(
    id          uuid PRIMARY KEY      DEFAULT uuidv7(),
    task_id     uuid         NOT NULL,
    project_id  uuid         NOT NULL,
    employee_id uuid         NOT NULL,
    work_date   date         NOT NULL,
    minutes     integer      NOT NULL,
    note        varchar(500),
    status      varchar(10)  NOT NULL DEFAULT 'DRAFT', -- chừa cho nộp tuần (3.15)
    created_at  timestamptz  NOT NULL DEFAULT now(),
    updated_at  timestamptz  NOT NULL DEFAULT now(),
    created_by  uuid,
    updated_by  uuid,
    version     bigint       NOT NULL DEFAULT 0,
    CONSTRAINT ck_worklogs_minutes CHECK (minutes > 0),
    CONSTRAINT fk_worklogs_task FOREIGN KEY (task_id) REFERENCES tasks (id),
    CONSTRAINT fk_worklogs_project FOREIGN KEY (project_id) REFERENCES projects (id),
    CONSTRAINT fk_worklogs_employee FOREIGN KEY (employee_id) REFERENCES employees (id)
);
CREATE INDEX idx_worklogs_task ON worklogs (task_id, work_date);
CREATE INDEX idx_worklogs_employee ON worklogs (employee_id, work_date);

INSERT INTO permissions (code, name, description)
VALUES ('project:create', 'Create projects', 'Create projects and appoint a project manager'),
       ('project:read-all', 'View all projects', 'View every project at overview level, without task content'),
       ('project:admin', 'Administer projects', 'Administer every project'),
       ('work-team:create', 'Create work teams', 'Create work teams across departments'),
       ('work-team:admin', 'Administer work teams', 'Edit every work team');

-- QUY TẮC: permission mới gán ADMIN (V4); gán HR thì gán cả HR_COMPANY.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code IN ('project:create', 'project:read-all', 'project:admin', 'work-team:create',
                                          'work-team:admin')
WHERE r.code = 'ADMIN';

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code IN ('project:create', 'project:read-all', 'work-team:create', 'work-team:admin')
WHERE r.code IN ('HR', 'HR_COMPANY');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code IN ('project:create', 'work-team:create')
WHERE r.code = 'MANAGER';
