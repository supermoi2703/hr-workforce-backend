-- Quyền ai:policy-qa: hỏi đáp chính sách (AI-2). Quyền chỉ mở chức năng; trợ lý chỉ trả lời từ tài liệu chính sách
-- và một số tham số công khai, không đọc dữ liệu của ai.
-- Giai đoạn Lab (docs/04 mục 5.2 quy tắc 1): chỉ ADMIN, HR, HR_COMPANY. Qua cổng đánh giá thì một migration mới gán thêm
-- cho MANAGER và EMPLOYEE, không phải sửa code.
INSERT INTO permissions (code, name, description)
VALUES ('ai:policy-qa', 'Ask the policy assistant',
        'Ask questions about company policies (AI assistant, answers come from the policy documents)');

-- QUY TẮC: permission mới gán ADMIN (V4); gán HR thì gán cả HR_COMPANY (1.2, RolePermissionSeedTest).
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code = 'ai:policy-qa'
WHERE r.code IN ('ADMIN', 'HR', 'HR_COMPANY');
