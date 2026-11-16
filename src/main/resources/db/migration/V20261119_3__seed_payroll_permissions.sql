-- Quyền lương (đặc tả lương v1 mục 6). Quyền chỉ mở chức năng; dữ liệu thấy được vẫn bị cắt theo phạm vi của role.
-- Phiếu của chính mình không cần quyền (chỉ khi kỳ đã phát hành).
INSERT INTO permissions (code, name, description)
VALUES ('payroll:read', 'Read payroll',
        'View payroll sheets and payslips of other employees and export them, within the data scope'),
       ('payroll:manage', 'Manage payroll',
        'Open, lock, calculate, enter items, submit, publish and close payroll periods; handle payslip complaints'),
       ('payroll:approve', 'Approve payroll',
        'Approve or return a payroll sheet (the approver must differ from the submitter)'),
       ('payroll:config', 'Configure payroll',
        'Add effective-dated company payroll parameter values and payroll item catalogs');

-- NGOẠI LỆ so với quy tắc "permission mới gán ADMIN (V4)": theo đặc tả (PR-40, điểm mở 7) Admin hệ thống mặc định
-- KHÔNG có quyền lương (tách quyền quản trị hệ thống khỏi dữ liệu lương); Admin vẫn có thể gán qua role:manage.
-- MANAGER và EMPLOYEE không có quyền lương.
-- Quy tắc "gán HR thì gán cả HR_COMPANY" vẫn giữ: payroll:read cho cả hai; manage, approve, config chỉ HR_COMPANY.
-- Xử lý thắc mắc của HR trong văn phòng chưa có quyền riêng: để lượt viết luồng thắc mắc quyết định.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code = 'payroll:read'
WHERE r.code IN ('HR', 'HR_COMPANY');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code IN ('payroll:manage', 'payroll:approve', 'payroll:config')
WHERE r.code = 'HR_COMPANY';
