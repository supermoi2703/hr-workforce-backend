-- Workload bước 1 (docs/de-xuat/goi-y-nhan-su-theo-task.md mục 8, 9): nhóm công việc, ngày bắt đầu của việc,
-- mức kỹ năng tối thiểu. Chưa đổi cách tính tải (bước 2).

-- Nhóm công việc: mẫu việc dùng chung cả công ty ("API nghiệp vụ: 8 giờ"). Khác TaskType (STORY/TASK/BUG).
CREATE TABLE work_categories
(
    id              uuid PRIMARY KEY      DEFAULT uuidv7(),
    code            varchar(40)  NOT NULL,
    name            varchar(100) NOT NULL,
    description     varchar(500),
    phase           varchar(30)  NOT NULL,
    default_minutes integer      NOT NULL,
    sort_order      integer      NOT NULL DEFAULT 0,
    active          boolean      NOT NULL DEFAULT true,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    created_by      uuid,
    updated_by      uuid,
    version         bigint       NOT NULL DEFAULT 0,
    CONSTRAINT uk_work_categories_code UNIQUE (code),
    CONSTRAINT ck_work_categories_phase CHECK (phase IN ('ANALYSIS_DESIGN', 'DEVELOPMENT', 'TESTING_OPERATIONS')),
    CONSTRAINT ck_work_categories_minutes CHECK (default_minutes > 0 AND default_minutes <= 100000)
);

-- Kỹ năng gợi ý cho nhóm, kèm mức tối thiểu. Danh mục kỹ năng do công ty tự lập nên dữ liệu nằm ở
-- scripts/dev/demo-work-categories.sql, không seed ở đây.
CREATE TABLE work_category_skills
(
    id               uuid PRIMARY KEY     DEFAULT uuidv7(),
    work_category_id uuid        NOT NULL,
    skill_id         uuid        NOT NULL,
    min_level        integer     NOT NULL,
    created_at       timestamptz NOT NULL DEFAULT now(),
    updated_at       timestamptz NOT NULL DEFAULT now(),
    created_by       uuid,
    updated_by       uuid,
    version          bigint      NOT NULL DEFAULT 0,
    CONSTRAINT uk_work_category_skills UNIQUE (work_category_id, skill_id),
    CONSTRAINT ck_work_category_skills_level CHECK (min_level BETWEEN 1 AND 5),
    CONSTRAINT fk_work_category_skills_category FOREIGN KEY (work_category_id) REFERENCES work_categories (id)
        ON DELETE CASCADE,
    CONSTRAINT fk_work_category_skills_skill FOREIGN KEY (skill_id) REFERENCES skills (id)
);

-- Ngày bắt đầu dự kiến và nhóm của việc. Thiếu ngày thì lấy theo sprint khi đọc, không ghi vào đây.
ALTER TABLE work_items
    ADD COLUMN planned_start_date date,
    ADD COLUMN work_category_id   uuid,
    ADD CONSTRAINT fk_work_items_category FOREIGN KEY (work_category_id) REFERENCES work_categories (id),
    ADD CONSTRAINT ck_work_items_dates CHECK (planned_start_date IS NULL OR due_date IS NULL
        OR planned_start_date <= due_date);
CREATE INDEX idx_work_items_category ON work_items (work_category_id);

-- Mức kỹ năng tối thiểu cho việc; null = chỉ cần có kỹ năng (việc tạo trước bước này).
ALTER TABLE work_item_skills
    ADD COLUMN min_level integer,
    ADD CONSTRAINT ck_work_item_skills_level CHECK (min_level IS NULL OR min_level BETWEEN 1 AND 5);

-- 10 nhóm ban đầu theo vòng đời phần mềm. Giờ mặc định là giả định cho "một đơn vị việc điển hình", PM luôn sửa được.
INSERT INTO work_categories (code, name, description, phase, default_minutes, sort_order)
VALUES ('REQUIREMENT', 'Phân tích yêu cầu, viết đặc tả', 'Làm rõ yêu cầu một chức năng, viết đặc tả và tiêu chí nghiệm thu',
        'ANALYSIS_DESIGN', 480, 1),
       ('UI_DESIGN', 'Thiết kế giao diện', 'Thiết kế UI/UX cho một màn hình hoặc một luồng', 'ANALYSIS_DESIGN', 480, 2),
       ('TECH_DESIGN', 'Thiết kế kỹ thuật', 'Thiết kế bảng dữ liệu, API cho một chức năng', 'ANALYSIS_DESIGN', 480, 3),
       ('API', 'API nghiệp vụ', 'Một API thêm, sửa, xóa, xem kèm kiểm tra dữ liệu và test', 'DEVELOPMENT', 480, 4),
       ('SCREEN', 'Màn hình giao diện', 'Một màn hình danh sách (lọc, phân trang) hoặc form nhập liệu', 'DEVELOPMENT',
        720, 5),
       ('REPORT', 'Báo cáo, xuất file', 'Một báo cáo tổng hợp hoặc xuất Excel', 'DEVELOPMENT', 720, 6),
       ('INTEGRATION', 'Tích hợp hệ thống ngoài', 'Kết nối API bên thứ ba, mail, đăng nhập SSO', 'DEVELOPMENT', 960, 7),
       ('TESTING', 'Kiểm thử', 'Viết và chạy ca kiểm thử cho một chức năng', 'TESTING_OPERATIONS', 480, 8),
       ('BUG_FIX', 'Sửa lỗi', 'Tìm nguyên nhân và sửa một lỗi', 'TESTING_OPERATIONS', 240, 9),
       ('DEPLOYMENT', 'Triển khai, CI/CD', 'Dựng hoặc sửa quy trình build, triển khai', 'TESTING_OPERATIONS', 480, 10);

-- Sửa danh mục nhóm công việc: chỉ ADMIN (quy tắc V4: quyền mới phải gán cho ADMIN).
INSERT INTO permissions (code, name, description)
VALUES ('work-category:manage', 'Manage work categories', 'Create, update, deactivate work categories used by tasks');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code = 'work-category:manage'
WHERE r.code = 'ADMIN';
