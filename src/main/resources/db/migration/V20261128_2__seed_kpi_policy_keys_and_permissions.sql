-- Tham số KPI (docs/de-xuat/ot-kpi.md mục 2.3, 2.4; phiếu docs/agent/tasks/kpi.md bước K1 và "Đã chốt thêm 24/11").
-- Mức đạt là điểm cho hệ số 1,0 (không phải ngưỡng qua / trượt): HR sửa ở màn tham số, có ngày hiệu lực, được ghi đè
-- theo văn phòng. Trần chung và ngưỡng dưới của hệ số dùng lại payroll.kpi_cap / payroll.kpi_min_threshold (mục 2.3).
INSERT INTO policy_definitions (key, value_type, description, owner_module, min_value, max_value, office_overridable)
VALUES ('kpi.weight_on_time', 'DECIMAL', 'KPI weight of the on-time criterion (share of baseline hours done on time)',
        'kpi', 0, 1, false),
       ('kpi.weight_attendance', 'DECIMAL', 'KPI weight of the attendance criterion (paid days / standard days)',
        'kpi', 0, 1, false),
       ('kpi.weight_rating', 'DECIMAL', 'KPI weight of the project manager rating (1-5)', 'kpi', 0, 1, false),
       ('kpi.target_on_time', 'DECIMAL',
        'On-time ratio that scores exactly 1.0; below it the score drops in proportion, above it rises', 'kpi', 0.8, 1,
        true),
       ('kpi.target_attendance', 'DECIMAL',
        'Attendance ratio that scores exactly 1.0; below it the score drops in proportion, above it rises', 'kpi',
        0.8, 1, true),
       ('kpi.criterion_cap', 'DECIMAL', 'Highest score of one criterion (on time, attendance) after the target',
        'kpi', 1, 2, false),
       ('kpi.rating_factor_1', 'DECIMAL', 'KPI factor of a project manager rating of 1', 'kpi', 0, 2, false),
       ('kpi.rating_factor_2', 'DECIMAL', 'KPI factor of a project manager rating of 2', 'kpi', 0, 2, false),
       ('kpi.rating_factor_3', 'DECIMAL', 'KPI factor of a project manager rating of 3', 'kpi', 0, 2, false),
       ('kpi.rating_factor_4', 'DECIMAL', 'KPI factor of a project manager rating of 4', 'kpi', 0, 2, false),
       ('kpi.rating_factor_5', 'DECIMAL', 'KPI factor of a project manager rating of 5', 'kpi', 0, 2, false),
       ('kpi.lock_day_of_next_month', 'INTEGER',
        'Day of the next month by which the direct manager locks the KPI; after it payroll uses the machine value',
        'kpi', 1, 28, false);

INSERT INTO policy_values (policy_key, office_id, value, valid_from)
VALUES ('kpi.weight_on_time', NULL, '0.5', DATE '2000-01-01'),
       ('kpi.weight_attendance', NULL, '0.2', DATE '2000-01-01'),
       ('kpi.weight_rating', NULL, '0.3', DATE '2000-01-01'),
       ('kpi.target_on_time', NULL, '0.95', DATE '2000-01-01'),
       ('kpi.target_attendance', NULL, '0.95', DATE '2000-01-01'),
       ('kpi.criterion_cap', NULL, '1.2', DATE '2000-01-01'),
       ('kpi.rating_factor_1', NULL, '0.6', DATE '2000-01-01'),
       ('kpi.rating_factor_2', NULL, '0.8', DATE '2000-01-01'),
       ('kpi.rating_factor_3', NULL, '1.0', DATE '2000-01-01'),
       ('kpi.rating_factor_4', NULL, '1.1', DATE '2000-01-01'),
       ('kpi.rating_factor_5', NULL, '1.2', DATE '2000-01-01'),
       ('kpi.lock_day_of_next_month', NULL, '3', DATE '2000-01-01');

-- kpi:read: HR xem KPI của người trong phạm vi dữ liệu (tiến độ khóa). kpi:manage: HR công ty mở khóa kỳ có lý do.
-- PM chấm và sếp trực tiếp xem / sửa / khóa không cần quyền này (xét theo vai trò trong dự án / tổ chức).
INSERT INTO permissions (code, name, description)
VALUES ('kpi:read', 'Read KPI', 'View KPI reviews and locking progress of employees within the data scope'),
       ('kpi:manage', 'Manage KPI', 'Unlock a locked KPI month with a reason (company HR)');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code = 'kpi:read'
WHERE r.code IN ('ADMIN', 'HR', 'HR_COMPANY');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code = 'kpi:manage'
WHERE r.code IN ('ADMIN', 'HR_COMPANY');
