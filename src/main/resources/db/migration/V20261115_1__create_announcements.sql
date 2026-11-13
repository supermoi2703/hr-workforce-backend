-- Bảng tin nội bộ (announcement). Hướng dẫn: modules/announcement/README.md, đề xuất: docs/de-xuat/announcement.md.
--
--  * Bài do HR đăng: DRAFT -> PUBLISHED -> REMOVED (gỡ là đổi trạng thái, không xóa cứng).
--  * Đối tượng nhận: COMPANY (cả công ty), OFFICE (một văn phòng) hoặc DEPARTMENT (một phòng ban). Phòng ban không
--    thuộc văn phòng nào nên DEPARTMENT là mọi người của phòng đó ở mọi văn phòng.
--  * Nội dung là Markdown thô; backend không lọc, frontend không render HTML.
--  * Chưa có ảnh bìa, hẹn giờ đăng, theo dõi đã đọc (xem README "Giới hạn đã biết").

CREATE TABLE announcements
(
    id            uuid PRIMARY KEY     DEFAULT uuidv7(),
    title         varchar(200) NOT NULL,
    content       text         NOT NULL,
    category      varchar(20)  NOT NULL,
    status        varchar(20)  NOT NULL,
    pinned        boolean      NOT NULL DEFAULT false,
    audience_type varchar(20)  NOT NULL,
    office_id     uuid,
    department_id uuid,
    published_at  timestamptz,
    published_by  uuid,
    removed_at    timestamptz,
    created_at    timestamptz  NOT NULL DEFAULT now(),
    updated_at    timestamptz  NOT NULL DEFAULT now(),
    created_by    uuid,
    updated_by    uuid,
    version       bigint       NOT NULL DEFAULT 0,
    CONSTRAINT fk_announcements_office FOREIGN KEY (office_id) REFERENCES offices (id),
    CONSTRAINT fk_announcements_department FOREIGN KEY (department_id) REFERENCES departments (id),
    CONSTRAINT ck_announcements_category CHECK (category IN ('POLICY', 'EVENT', 'HEALTH', 'OTHER')),
    CONSTRAINT ck_announcements_status CHECK (status IN ('DRAFT', 'PUBLISHED', 'REMOVED')),
    CONSTRAINT ck_announcements_audience CHECK (
        (audience_type = 'COMPANY' AND office_id IS NULL AND department_id IS NULL)
            OR (audience_type = 'OFFICE' AND office_id IS NOT NULL AND department_id IS NULL)
            OR (audience_type = 'DEPARTMENT' AND department_id IS NOT NULL AND office_id IS NULL)),
    CONSTRAINT ck_announcements_title_len CHECK (char_length(title) <= 200),
    CONSTRAINT ck_announcements_content_len CHECK (char_length(content) <= 20000)
);

-- Danh sách đọc: bài đã đăng, ghim trước, mới nhất trước.
CREATE INDEX idx_announcements_published ON announcements (pinned DESC, published_at DESC) WHERE status = 'PUBLISHED';
CREATE INDEX idx_announcements_office ON announcements (office_id) WHERE office_id IS NOT NULL;
CREATE INDEX idx_announcements_department ON announcements (department_id) WHERE department_id IS NOT NULL;

INSERT INTO permissions (code, name, description)
VALUES ('announcement:read', 'Read announcements',
        'Read published announcements addressed to your office, department or the whole company'),
       ('announcement:manage', 'Manage announcements',
        'Create, edit, publish and remove announcements, within the data scope (HR: own office only)');

-- QUY TẮC: permission mới gán ADMIN (V4); gán HR thì gán cả HR_COMPANY (1.2). Phạm vi lấy từ roles.data_scope:
-- HR là OFFICE (chỉ đăng cho văn phòng mình), HR_COMPANY và ADMIN là ALL.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code = 'announcement:read'
WHERE r.code IN ('ADMIN', 'HR', 'HR_COMPANY', 'MANAGER', 'EMPLOYEE');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code = 'announcement:manage'
WHERE r.code IN ('ADMIN', 'HR', 'HR_COMPANY');
