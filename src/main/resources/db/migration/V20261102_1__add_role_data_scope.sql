-- Phạm vi dữ liệu thật (1.2): mỗi role khai báo phạm vi của mình (06 A2). Hướng dẫn: modules/datascope/README.md.
--  * SELF: chính mình; TEAM: cấp dưới theo sơ đồ tổ chức (OrgQueryService.subordinatesOf);
--    OFFICE: cùng văn phòng; ALL: toàn công ty. Người nhiều role → phạm vi rộng nhất trong các role CÓ permission đang hỏi.
--  * HR mặc định chỉ thấy VĂN PHÒNG mình. "HR toàn công ty" là role riêng HR_COMPANY (phạm vi ALL, cùng permission với HR),
--    gán THÊM cho HR trụ sở (người dùng mang cả HR và HR_COMPANY để vẫn là HR văn phòng khi tìm người duyệt).
--  * QUY TẮC từ migration này: permission mới cấp cho HR thì cấp cả cho HR_COMPANY (RolePermissionSeedTest kiểm tra).

ALTER TABLE roles
    ADD COLUMN data_scope varchar(10) NOT NULL DEFAULT 'SELF',
    ADD CONSTRAINT ck_roles_data_scope CHECK (data_scope IN ('SELF', 'TEAM', 'OFFICE', 'ALL'));

UPDATE roles SET data_scope = 'TEAM' WHERE code = 'MANAGER';
UPDATE roles SET data_scope = 'OFFICE' WHERE code = 'HR';
UPDATE roles SET data_scope = 'ALL' WHERE code = 'ADMIN';

-- Không phải role hệ thống (C5 giữ 4 role hệ thống): Admin sửa / xóa / gán được qua API như role tự tạo
INSERT INTO roles (code, name, description, is_system, data_scope)
VALUES ('HR_COMPANY', 'HR toàn công ty',
        'HR permissions with company-wide data scope; assign together with the HR role', false, 'ALL');

INSERT INTO role_permissions (role_id, permission_id)
SELECT c.id, rp.permission_id
FROM roles c
         JOIN roles hr ON hr.code = 'HR'
         JOIN role_permissions rp ON rp.role_id = hr.id
WHERE c.code = 'HR_COMPANY';
