-- Việc, sprint, lịch sử, giờ làm (3.10–3.14). Đặc tả: docs/de-xuat/dieu-phoi-cong-viec.md.
-- Dự án và thành viên ở V20261106_2 (3.1 + 3.2). Không có bảng đội: chọn người từ team tổ chức hoặc dự án cũ (đặc tả mục 2).
--  * work_items: task cụ thể và task chung (is_common: họp, đào tạo, hỗ trợ). task_key = mã dự án + số, ví dụ HRM-12.
--  * work_item_history: chỉ thêm, không sửa; nguồn của metric cho thống kê và AI.
--  * worklogs.status chừa cho nộp tuần (3.15).
ALTER TABLE projects
    ADD COLUMN sprint_enabled boolean NOT NULL DEFAULT false,
    ADD COLUMN next_task_no   integer NOT NULL DEFAULT 0;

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
    CONSTRAINT fk_sprints_project FOREIGN KEY (project_id) REFERENCES projects (id)
);
CREATE UNIQUE INDEX uk_sprints_one_active ON sprints (project_id) WHERE status = 'ACTIVE';

CREATE TABLE work_items
(
    id                   uuid PRIMARY KEY      DEFAULT uuidv7(),
    project_id           uuid         NOT NULL,
    number               integer      NOT NULL,
    task_key             varchar(24)  NOT NULL,
    parent_id            uuid,
    type                 varchar(10)  NOT NULL DEFAULT 'TASK',
    is_common            boolean      NOT NULL DEFAULT false,
    title                varchar(300) NOT NULL,
    description          text,
    status               varchar(15)  NOT NULL DEFAULT 'TODO',
    priority             varchar(10)  NOT NULL DEFAULT 'MEDIUM',
    assignee_employee_id uuid,
    reporter_employee_id uuid,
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
    CONSTRAINT uk_work_items_key UNIQUE (task_key),
    CONSTRAINT uk_work_items_project_number UNIQUE (project_id, number),
    CONSTRAINT ck_work_items_type CHECK (type IN ('STORY', 'TASK', 'BUG')),
    CONSTRAINT ck_work_items_status CHECK (status IN ('TODO', 'IN_PROGRESS', 'IN_REVIEW', 'DONE', 'CANCELLED')),
    CONSTRAINT ck_work_items_priority CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH', 'URGENT')),
    CONSTRAINT ck_work_items_minutes CHECK ((estimate_minutes IS NULL OR estimate_minutes >= 0)
        AND (remaining_minutes IS NULL OR remaining_minutes >= 0) AND logged_minutes >= 0),
    CONSTRAINT fk_work_items_project FOREIGN KEY (project_id) REFERENCES projects (id),
    CONSTRAINT fk_work_items_parent FOREIGN KEY (parent_id) REFERENCES work_items (id) ON DELETE SET NULL,
    CONSTRAINT fk_work_items_assignee FOREIGN KEY (assignee_employee_id) REFERENCES employees (id),
    CONSTRAINT fk_work_items_reporter FOREIGN KEY (reporter_employee_id) REFERENCES employees (id),
    CONSTRAINT fk_work_items_sprint FOREIGN KEY (sprint_id) REFERENCES sprints (id) ON DELETE SET NULL
);
CREATE INDEX idx_work_items_project_status ON work_items (project_id, status);
CREATE INDEX idx_work_items_assignee_open ON work_items (assignee_employee_id) WHERE status NOT IN ('DONE', 'CANCELLED');
CREATE INDEX idx_work_items_sprint ON work_items (sprint_id);

CREATE TABLE work_item_links
(
    id                     uuid PRIMARY KEY     DEFAULT uuidv7(),
    blocker_work_item_id   uuid        NOT NULL,
    blocked_work_item_id   uuid        NOT NULL,
    created_at             timestamptz NOT NULL DEFAULT now(),
    updated_at             timestamptz NOT NULL DEFAULT now(),
    created_by             uuid,
    updated_by             uuid,
    version                bigint      NOT NULL DEFAULT 0,
    CONSTRAINT uk_work_item_links UNIQUE (blocker_work_item_id, blocked_work_item_id),
    CONSTRAINT ck_work_item_links_self CHECK (blocker_work_item_id <> blocked_work_item_id),
    CONSTRAINT fk_work_item_links_blocker FOREIGN KEY (blocker_work_item_id) REFERENCES work_items (id) ON DELETE CASCADE,
    CONSTRAINT fk_work_item_links_blocked FOREIGN KEY (blocked_work_item_id) REFERENCES work_items (id) ON DELETE CASCADE
);
CREATE INDEX idx_work_item_links_blocked ON work_item_links (blocked_work_item_id);

CREATE TABLE work_item_skills
(
    id           uuid PRIMARY KEY     DEFAULT uuidv7(),
    work_item_id uuid        NOT NULL,
    skill_id     uuid        NOT NULL,
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now(),
    created_by   uuid,
    updated_by   uuid,
    version      bigint      NOT NULL DEFAULT 0,
    CONSTRAINT uk_work_item_skills UNIQUE (work_item_id, skill_id),
    CONSTRAINT fk_work_item_skills_item FOREIGN KEY (work_item_id) REFERENCES work_items (id) ON DELETE CASCADE,
    CONSTRAINT fk_work_item_skills_skill FOREIGN KEY (skill_id) REFERENCES skills (id)
);

CREATE TABLE work_item_comments
(
    id                 uuid PRIMARY KEY     DEFAULT uuidv7(),
    work_item_id       uuid        NOT NULL,
    author_employee_id uuid,
    body               text        NOT NULL,
    created_at         timestamptz NOT NULL DEFAULT now(),
    updated_at         timestamptz NOT NULL DEFAULT now(),
    created_by         uuid,
    updated_by         uuid,
    version            bigint      NOT NULL DEFAULT 0,
    CONSTRAINT fk_work_item_comments_item FOREIGN KEY (work_item_id) REFERENCES work_items (id) ON DELETE CASCADE,
    CONSTRAINT fk_work_item_comments_author FOREIGN KEY (author_employee_id) REFERENCES employees (id)
);
CREATE INDEX idx_work_item_comments_item ON work_item_comments (work_item_id, created_at);

CREATE TABLE work_item_history
(
    id                uuid PRIMARY KEY     DEFAULT uuidv7(),
    work_item_id      uuid        NOT NULL,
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
    CONSTRAINT fk_work_item_history_item FOREIGN KEY (work_item_id) REFERENCES work_items (id) ON DELETE CASCADE,
    CONSTRAINT fk_work_item_history_project FOREIGN KEY (project_id) REFERENCES projects (id),
    CONSTRAINT fk_work_item_history_actor FOREIGN KEY (actor_employee_id) REFERENCES employees (id)
);
CREATE INDEX idx_work_item_history_item ON work_item_history (work_item_id, occurred_at);
CREATE INDEX idx_work_item_history_project ON work_item_history (project_id, occurred_at DESC);

CREATE TABLE worklogs
(
    id           uuid PRIMARY KEY     DEFAULT uuidv7(),
    work_item_id uuid        NOT NULL,
    project_id   uuid        NOT NULL,
    employee_id  uuid        NOT NULL,
    work_date    date        NOT NULL,
    minutes      integer     NOT NULL,
    note         varchar(500),
    status       varchar(10) NOT NULL DEFAULT 'DRAFT',
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now(),
    created_by   uuid,
    updated_by   uuid,
    version      bigint      NOT NULL DEFAULT 0,
    CONSTRAINT ck_worklogs_minutes CHECK (minutes > 0),
    CONSTRAINT fk_worklogs_item FOREIGN KEY (work_item_id) REFERENCES work_items (id),
    CONSTRAINT fk_worklogs_project FOREIGN KEY (project_id) REFERENCES projects (id),
    CONSTRAINT fk_worklogs_employee FOREIGN KEY (employee_id) REFERENCES employees (id)
);
CREATE INDEX idx_worklogs_item ON worklogs (work_item_id, work_date);
CREATE INDEX idx_worklogs_employee ON worklogs (employee_id, work_date);
