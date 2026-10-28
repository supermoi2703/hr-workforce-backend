-- Cơ cấu tổ chức (1.3): văn phòng, phòng ban, team, chức vụ.
-- Đặc tả: docs/de-xuat/c3-c4-to-chuc-va-ham-dung-chung.md mục 2. Văn phòng là trục độc lập với phòng ban → team.
-- Không xóa đơn vị: ngừng dùng bằng active = false (OrgQueryService.*Exists trả false cho đơn vị đã ngừng dùng).
-- head_employee_id / lead_employee_id để uuid, CHƯA có khóa ngoại tới employees (C4); thêm FK bằng migration riêng
-- khi bảng employees đã merge.
-- Mã đơn vị: CHECK ở database (không chỉ ở API) để seed ghi thẳng bằng SQL cũng phải đúng định dạng; nếu không, API
-- (luôn kiểm tra mã khi sửa) sẽ không sửa được đơn vị có mã sai. Mã khớp với OrgConstants.CODE_REGEX (sau khi viết hoa).

CREATE TABLE offices
(
    id              uuid PRIMARY KEY      DEFAULT uuidv7(),
    code            varchar(20)  NOT NULL,
    name            varchar(150) NOT NULL,
    city            varchar(100),
    address         varchar(500),
    timezone        varchar(50)  NOT NULL DEFAULT 'Asia/Ho_Chi_Minh',
    -- Vùng lương tối thiểu I–IV (D10 trong 06); chỉ module lương dùng
    min_wage_region varchar(3),
    active          boolean      NOT NULL DEFAULT true,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    created_by      uuid,
    updated_by      uuid,
    version         bigint       NOT NULL DEFAULT 0,
    CONSTRAINT uk_offices_code UNIQUE (code),
    CONSTRAINT ck_offices_code CHECK (code ~ '^[A-Z0-9][A-Z0-9_-]{1,19}$'),
    CONSTRAINT ck_offices_name CHECK (btrim(name) <> ''),
    CONSTRAINT ck_offices_min_wage_region CHECK (min_wage_region IN ('I', 'II', 'III', 'IV'))
);

CREATE TABLE departments
(
    id               uuid PRIMARY KEY      DEFAULT uuidv7(),
    code             varchar(20)  NOT NULL,
    name             varchar(150) NOT NULL,
    head_employee_id uuid, -- trưởng phòng; FK tới employees thêm sau
    active           boolean      NOT NULL DEFAULT true,
    created_at       timestamptz  NOT NULL DEFAULT now(),
    updated_at       timestamptz  NOT NULL DEFAULT now(),
    created_by       uuid,
    updated_by       uuid,
    version          bigint       NOT NULL DEFAULT 0,
    CONSTRAINT uk_departments_code UNIQUE (code),
    CONSTRAINT ck_departments_code CHECK (code ~ '^[A-Z0-9][A-Z0-9_-]{1,19}$'),
    CONSTRAINT ck_departments_name CHECK (btrim(name) <> '')
);

CREATE TABLE teams
(
    id               uuid PRIMARY KEY      DEFAULT uuidv7(),
    code             varchar(20)  NOT NULL,
    name             varchar(150) NOT NULL,
    department_id    uuid         NOT NULL,
    lead_employee_id uuid, -- trưởng team; FK tới employees thêm sau
    active           boolean      NOT NULL DEFAULT true,
    created_at       timestamptz  NOT NULL DEFAULT now(),
    updated_at       timestamptz  NOT NULL DEFAULT now(),
    created_by       uuid,
    updated_by       uuid,
    version          bigint       NOT NULL DEFAULT 0,
    CONSTRAINT uk_teams_code UNIQUE (code),
    CONSTRAINT ck_teams_code CHECK (code ~ '^[A-Z0-9][A-Z0-9_-]{1,19}$'),
    CONSTRAINT ck_teams_name CHECK (btrim(name) <> ''),
    CONSTRAINT fk_teams_department FOREIGN KEY (department_id) REFERENCES departments (id)
);

CREATE INDEX idx_teams_department_id ON teams (department_id);

-- Chức danh, không kèm cấp bậc ("Developer", không phải "Developer Senior"); cấp bậc là employees.level
CREATE TABLE positions
(
    id         uuid PRIMARY KEY      DEFAULT uuidv7(),
    code       varchar(20)  NOT NULL,
    name       varchar(150) NOT NULL,
    active     boolean      NOT NULL DEFAULT true,
    created_at timestamptz  NOT NULL DEFAULT now(),
    updated_at timestamptz  NOT NULL DEFAULT now(),
    created_by uuid,
    updated_by uuid,
    version    bigint       NOT NULL DEFAULT 0,
    CONSTRAINT uk_positions_code UNIQUE (code),
    CONSTRAINT ck_positions_code CHECK (code ~ '^[A-Z0-9][A-Z0-9_-]{1,19}$'),
    CONSTRAINT ck_positions_name CHECK (btrim(name) <> '')
);

-- Xem cơ cấu tổ chức: mọi người đã đăng nhập (06 mục C1), không cần permission.
-- Tạo / sửa / ngừng dùng đơn vị: Admin và HR (06 mục C1: "Admin/HR thiết lập").
INSERT INTO permissions (code, name, description)
VALUES ('org:manage', 'Manage organization', 'Create, update, deactivate offices, departments, teams and positions');

-- QUY TẮC (V4): permission mới phải gán cho ADMIN.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code = 'org:manage'
WHERE r.code IN ('ADMIN', 'HR');
