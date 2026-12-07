-- Nhóm công việc là chuẩn ước lượng chung của công ty: người hiểu "một API mất bao lâu" là quản lý / trưởng phòng,
-- không phải Admin (chỉ lo tài khoản, vai trò). Cấp thêm cho MANAGER; Admin vẫn gán cho role khác được ở /admin/roles.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code = 'work-category:manage'
WHERE r.code = 'MANAGER'
ON CONFLICT DO NOTHING;
