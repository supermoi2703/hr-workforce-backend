-- Seed role hệ thống và permission nhóm user/role.
-- QUY TẮC: migration nào thêm permission mới cũng phải gán permission đó cho role ADMIN
-- (RolePermissionSeedTest kiểm tra ADMIN luôn có đủ mọi permission).

INSERT INTO roles (code, name, description, is_system)
VALUES ('ADMIN', 'Administrator', 'Configures the system, organization structure and access control', true),
       ('HR', 'Human Resources', 'Operates HR processes across the whole company', true),
       ('MANAGER', 'Manager', 'Approves requests and monitors the team they manage', true),
       ('EMPLOYEE', 'Employee', 'Self-service for their own profile, attendance, leave and payslips', true);

INSERT INTO permissions (code, name, description)
VALUES ('user:read', 'View users', 'View user accounts'),
       ('user:create', 'Create users', 'Create user accounts'),
       ('user:update', 'Update users', 'Update user account information'),
       ('user:lock', 'Lock users', 'Lock, unlock or disable user accounts'),
       ('role:read', 'View roles', 'View roles and their permissions'),
       ('role:assign', 'Assign roles', 'Assign or remove roles of users'),
       ('role:manage', 'Manage roles', 'Create, update or delete custom roles and their permissions'),
       ('session:read-all', 'View all sessions', 'View login sessions of all users');

-- ADMIN: toàn bộ permission
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         CROSS JOIN permissions p
WHERE r.code = 'ADMIN';

-- HR: quản lý tài khoản, xem role
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code IN ('user:read', 'user:create', 'user:update', 'user:lock', 'role:read')
WHERE r.code = 'HR';
