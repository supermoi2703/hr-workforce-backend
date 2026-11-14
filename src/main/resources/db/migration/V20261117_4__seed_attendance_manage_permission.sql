-- Quyền attendance:manage: một mã duy nhất cho quyết ngày thiếu giờ ra (MISSING_OUT), ghi sự cố, HR sửa công và xem hàng chờ.
-- Quyền chỉ mở chức năng; dữ liệu thấy được vẫn bị cắt theo phạm vi của role (HR: văn phòng mình, HR_COMPANY và ADMIN: toàn công ty).
INSERT INTO permissions (code, name, description)
VALUES ('attendance:manage', 'Manage attendance',
        'Decide missing check-out days, record incidents, adjust timesheet days and view the pending queue, within the data scope');

-- QUY TẮC: permission mới gán ADMIN (V4); gán HR thì gán cả HR_COMPANY (1.2, RolePermissionSeedTest).
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code = 'attendance:manage'
WHERE r.code IN ('ADMIN', 'HR', 'HR_COMPANY');
