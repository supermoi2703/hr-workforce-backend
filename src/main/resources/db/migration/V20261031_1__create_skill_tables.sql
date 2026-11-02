-- Kỹ năng (3.9): danh mục kỹ năng (HR quản lý) và kỹ năng của từng nhân viên (tự khai, quản lý xác nhận / sửa).
-- Đặc tả: docs/06 mục C3; thang mức: docs/policies/skill.md; README: modules/skill/README.md.
-- Không xóa kỹ năng khỏi danh mục: ngừng dùng bằng active = false (không cho khai mới, dữ liệu cũ giữ nguyên).
-- employee_skills.employee_id / confirmed_by_employee_id để uuid, CHƯA có khóa ngoại tới employees (C4); thêm FK bằng
-- migration riêng cùng đợt với FK của bảng tổ chức.

CREATE TABLE skills
(
    id          uuid PRIMARY KEY      DEFAULT uuidv7(),
    code        varchar(50)  NOT NULL,
    name        varchar(100) NOT NULL,
    -- SkillCategory; danh sách cố định trong code (thêm nhóm = thêm giá trị enum + sửa CHECK bằng migration mới)
    category    varchar(30)  NOT NULL,
    description varchar(500),
    active      boolean      NOT NULL DEFAULT true,
    created_at  timestamptz  NOT NULL DEFAULT now(),
    updated_at  timestamptz  NOT NULL DEFAULT now(),
    created_by  uuid,
    updated_by  uuid,
    version     bigint       NOT NULL DEFAULT 0,
    CONSTRAINT uk_skills_code UNIQUE (code),
    -- Khớp SkillConstants.CODE_REGEX sau khi viết hoa
    CONSTRAINT ck_skills_code CHECK (code ~ '^[A-Z0-9][A-Z0-9_-]{1,49}$'),
    CONSTRAINT ck_skills_name CHECK (btrim(name) <> ''),
    CONSTRAINT ck_skills_category CHECK (category IN ('PROGRAMMING_LANGUAGE', 'FRAMEWORK', 'DATABASE', 'CLOUD_DEVOPS',
                                                       'TESTING', 'FOREIGN_LANGUAGE', 'SOFT_SKILL', 'DOMAIN',
                                                       'OTHER'))
);

-- "Java" và "java" là một kỹ năng
CREATE UNIQUE INDEX uk_skills_name_lower ON skills (lower(name));

CREATE TABLE employee_skills
(
    id                       uuid PRIMARY KEY     DEFAULT uuidv7(),
    employee_id              uuid        NOT NULL, -- employees.id; FK thêm sau
    skill_id                 uuid        NOT NULL,
    -- Mức nhân viên tự khai (1–5); null = nhân viên chưa tự khai, quản lý thêm hộ
    self_level               integer,
    -- Mức quản lý chốt; null = chưa xác nhận. Mức hiệu lực = coalesce(confirmed_level, self_level)
    confirmed_level          integer,
    years_experience         numeric(4, 1),
    note                     varchar(500),
    confirmed_by_employee_id uuid,                 -- người xác nhận; null nếu Admin chưa gắn hồ sơ
    confirmed_at             timestamptz,
    created_at               timestamptz NOT NULL DEFAULT now(),
    updated_at               timestamptz NOT NULL DEFAULT now(),
    created_by               uuid,
    updated_by               uuid,
    version                  bigint      NOT NULL DEFAULT 0,
    CONSTRAINT uk_employee_skills UNIQUE (employee_id, skill_id),
    CONSTRAINT fk_employee_skills_skill FOREIGN KEY (skill_id) REFERENCES skills (id),
    CONSTRAINT ck_employee_skills_self_level CHECK (self_level BETWEEN 1 AND 5),
    CONSTRAINT ck_employee_skills_confirmed_level CHECK (confirmed_level BETWEEN 1 AND 5),
    CONSTRAINT ck_employee_skills_has_level CHECK (self_level IS NOT NULL OR confirmed_level IS NOT NULL),
    CONSTRAINT ck_employee_skills_confirmed_at CHECK ((confirmed_level IS NULL) = (confirmed_at IS NULL)),
    CONSTRAINT ck_employee_skills_years CHECK (years_experience BETWEEN 0 AND 50)
);

-- Tìm người theo kỹ năng (đầu vào AI-3, 3.4); hàng chờ xác nhận
CREATE INDEX idx_employee_skills_skill ON employee_skills (skill_id);
CREATE INDEX idx_employee_skills_pending ON employee_skills (employee_id) WHERE confirmed_level IS NULL;

-- Xem danh mục: mọi người đã đăng nhập. Sửa danh mục: HR, Admin.
-- Xác nhận / sửa kỹ năng người khác: Manager (cấp dưới mọi tầng), HR, Admin, trong phạm vi DataScopeService của
-- skill:verify (HR văn phòng: văn phòng mình; HR toàn công ty, Admin: mọi người).
-- Xem kỹ năng người khác, tìm theo kỹ năng: Manager, HR, Admin, trên toàn công ty.
INSERT INTO permissions (code, name, description)
VALUES ('skill:manage', 'Manage skill catalog', 'Create, update, deactivate skills in the catalog'),
       ('skill:verify', 'Verify employee skills', 'Confirm or correct skill levels declared by employees in scope'),
       ('skill:read', 'Read employee skills', 'View other employees'' skills and search employees by skill');

-- QUY TẮC (V4): permission mới phải gán cho ADMIN.
-- QUY TẮC (1.2, role HR_COMPANY = HR toàn công ty): quyền cấp cho HR thì cấp cả cho HR_COMPANY. Ghi HR_COMPANY ở đây để
-- đúng với mọi thứ tự chạy (cloud bật out-of-order): role chưa có thì không có dòng nào được thêm, và migration tạo role
-- sẽ chép quyền của HR sang; role đã có thì được cấp ngay ở đây.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code = 'skill:manage'
WHERE r.code IN ('ADMIN', 'HR', 'HR_COMPANY');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code IN ('skill:verify', 'skill:read')
WHERE r.code IN ('ADMIN', 'HR', 'HR_COMPANY', 'MANAGER');
