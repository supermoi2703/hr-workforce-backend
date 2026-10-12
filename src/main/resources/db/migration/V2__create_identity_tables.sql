-- Tài khoản, role, permission (RBAC: user N-N role N-N permission)

CREATE TABLE permissions
(
    id          uuid PRIMARY KEY      DEFAULT uuidv7(),
    code        varchar(100) NOT NULL,
    name        varchar(150) NOT NULL,
    description varchar(500),
    created_at  timestamptz  NOT NULL DEFAULT now(),
    updated_at  timestamptz  NOT NULL DEFAULT now(),
    created_by  uuid,
    updated_by  uuid,
    version     bigint       NOT NULL DEFAULT 0,
    CONSTRAINT uk_permissions_code UNIQUE (code)
);

CREATE TABLE roles
(
    id          uuid PRIMARY KEY      DEFAULT uuidv7(),
    code        varchar(50)  NOT NULL,
    name        varchar(100) NOT NULL,
    description varchar(500),
    is_system   boolean      NOT NULL DEFAULT false,
    created_at  timestamptz  NOT NULL DEFAULT now(),
    updated_at  timestamptz  NOT NULL DEFAULT now(),
    created_by  uuid,
    updated_by  uuid,
    version     bigint       NOT NULL DEFAULT 0,
    CONSTRAINT uk_roles_code UNIQUE (code)
);

CREATE TABLE role_permissions
(
    role_id       uuid NOT NULL,
    permission_id uuid NOT NULL,
    CONSTRAINT pk_role_permissions PRIMARY KEY (role_id, permission_id),
    CONSTRAINT fk_role_permissions_role FOREIGN KEY (role_id) REFERENCES roles (id) ON DELETE CASCADE,
    CONSTRAINT fk_role_permissions_permission FOREIGN KEY (permission_id) REFERENCES permissions (id) ON DELETE CASCADE
);

CREATE INDEX idx_role_permissions_permission_id ON role_permissions (permission_id);

CREATE TABLE users
(
    id                  uuid PRIMARY KEY      DEFAULT uuidv7(),
    email               citext       NOT NULL,
    password_hash       varchar(255),
    google_sub          varchar(255),
    display_name        varchar(150) NOT NULL,
    status              varchar(20)  NOT NULL DEFAULT 'PENDING',
    employee_id         uuid, -- FK tới employees sẽ được thêm khi có module employee
    token_version       integer      NOT NULL DEFAULT 0,
    failed_login_count  integer      NOT NULL DEFAULT 0,
    locked_until        timestamptz,
    password_changed_at timestamptz,
    email_verified_at   timestamptz,
    last_login_at       timestamptz,
    created_at          timestamptz  NOT NULL DEFAULT now(),
    updated_at          timestamptz  NOT NULL DEFAULT now(),
    created_by          uuid,
    updated_by          uuid,
    version             bigint       NOT NULL DEFAULT 0,
    CONSTRAINT uk_users_email UNIQUE (email),
    CONSTRAINT uk_users_google_sub UNIQUE (google_sub),
    CONSTRAINT uk_users_employee_id UNIQUE (employee_id),
    CONSTRAINT ck_users_status CHECK (status IN ('PENDING', 'ACTIVE', 'LOCKED', 'DISABLED'))
);

CREATE TABLE user_roles
(
    user_id     uuid        NOT NULL,
    role_id     uuid        NOT NULL,
    assigned_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT pk_user_roles PRIMARY KEY (user_id, role_id),
    CONSTRAINT fk_user_roles_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_user_roles_role FOREIGN KEY (role_id) REFERENCES roles (id)
);

CREATE INDEX idx_user_roles_role_id ON user_roles (role_id);
