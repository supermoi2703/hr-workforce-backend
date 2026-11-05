-- Hồ sơ nhân viên (1.4). Hướng dẫn: modules/employee/README.md.
--
--  * Khóa ngoại 2 chiều giữa employees và bảng tổ chức (C4: thêm khi 1.3 đã merge).
--    NOT VALID: chặn dữ liệu sai từ nay (INSERT / UPDATE), không kiểm tra lại dòng cũ, để migration không hỏng trên
--    DB đang có hồ sơ trỏ tới đơn vị không tồn tại (dữ liệu thử cũ). Dọn xong thì chạy tay:
--      -- tìm dòng mồ côi
--      SELECT e.id, e.employee_code FROM employees e
--      WHERE NOT EXISTS (SELECT 1 FROM offices o WHERE o.id = e.office_id)
--         OR NOT EXISTS (SELECT 1 FROM departments d WHERE d.id = e.department_id)
--         OR (e.team_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM teams t WHERE t.id = e.team_id));
--      -- rồi kiểm tra lại từng ràng buộc
--      ALTER TABLE employees VALIDATE CONSTRAINT fk_employees_office;   -- tương tự với các fk_* bên dưới
--  * employee_sensitive_info: CCCD, mã số thuế, BHXH, ngân hàng, số người phụ thuộc. Bảng riêng (1-1) để module khác
--    không vô tình đọc / làm lộ. Chỉ HR (employee:sensitive) và chính nhân viên xem; Manager không xem.
--  * Permission: employee:read (xem theo phạm vi), employee:manage (tạo / sửa / đổi trạng thái),
--    employee:sensitive (thông tin nhạy cảm).

-- position_id CHƯA có FK: OrgTestData (test của module organization) tạo hồ sơ với chức vụ ngẫu nhiên. API hồ sơ vẫn
-- kiểm tra chức vụ tồn tại (OrgQueryService.positionExists). Thêm fk_employees_position bằng migration sau khi
-- OrgTestData tạo chức vụ thật.
ALTER TABLE employees
    ADD CONSTRAINT fk_employees_office FOREIGN KEY (office_id) REFERENCES offices (id) NOT VALID,
    ADD CONSTRAINT fk_employees_department FOREIGN KEY (department_id) REFERENCES departments (id) NOT VALID,
    ADD CONSTRAINT fk_employees_team FOREIGN KEY (team_id) REFERENCES teams (id) NOT VALID;

ALTER TABLE departments
    ADD CONSTRAINT fk_departments_head FOREIGN KEY (head_employee_id) REFERENCES employees (id) NOT VALID;

ALTER TABLE teams
    ADD CONSTRAINT fk_teams_lead FOREIGN KEY (lead_employee_id) REFERENCES employees (id) NOT VALID;

CREATE TABLE employee_sensitive_info
(
    employee_id              uuid PRIMARY KEY,
    national_id              varchar(12),  -- CCCD 12 số
    national_id_issued_on    date,
    national_id_issued_place varchar(150),
    tax_code                 varchar(13),  -- mã số thuế cá nhân 10 hoặc 13 số
    social_insurance_no      varchar(10),  -- mã số BHXH 10 số
    bank_name                varchar(100),
    bank_account_no          varchar(30),
    bank_account_holder      varchar(150),
    tax_dependents           int          NOT NULL DEFAULT 0, -- người phụ thuộc (giảm trừ gia cảnh, thuế TNCN 2.8)
    created_at               timestamptz  NOT NULL DEFAULT now(),
    updated_at               timestamptz  NOT NULL DEFAULT now(),
    created_by               uuid,
    updated_by               uuid,
    version                  bigint       NOT NULL DEFAULT 0,
    CONSTRAINT fk_employee_sensitive_info_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT uk_employee_sensitive_info_national_id UNIQUE (national_id),
    CONSTRAINT uk_employee_sensitive_info_tax_code UNIQUE (tax_code),
    CONSTRAINT ck_employee_sensitive_info_national_id CHECK (national_id ~ '^[0-9]{12}$'),
    CONSTRAINT ck_employee_sensitive_info_tax_code CHECK (tax_code ~ '^([0-9]{10}|[0-9]{13})$'),
    CONSTRAINT ck_employee_sensitive_info_social_insurance CHECK (social_insurance_no ~ '^[0-9]{10}$'),
    CONSTRAINT ck_employee_sensitive_info_bank_account CHECK (bank_account_no ~ '^[0-9]{6,30}$'),
    CONSTRAINT ck_employee_sensitive_info_dependents CHECK (tax_dependents BETWEEN 0 AND 20)
);

INSERT INTO permissions (code, name, description)
VALUES ('employee:read', 'View employees', 'View employee profiles within the data scope (no personal details for managers)'),
       ('employee:manage', 'Manage employees', 'Create and update employee profiles, change employment status'),
       ('employee:sensitive', 'View sensitive employee data',
        'View and update national id, tax code, social insurance, bank account and tax dependents');

-- QUY TẮC: permission mới gán ADMIN (V4); gán HR thì gán cả HR_COMPANY (1.2, RolePermissionSeedTest)
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code IN ('employee:read', 'employee:manage', 'employee:sensitive')
WHERE r.code IN ('ADMIN', 'HR', 'HR_COMPANY');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code = 'employee:read'
WHERE r.code = 'MANAGER';
