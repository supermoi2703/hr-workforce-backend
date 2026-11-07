-- Hợp đồng và lịch sử lương (1.5, 06 A6). Hướng dẫn: modules/contract/README.md.
--
--  * employment_contracts: end_date là NGÀY CUỐI, tính cả ngày đó; null = không thời hạn. Hợp đồng của một người không
--    chồng lấn: kiểm tra ở service trong khóa theo nhân viên (pg_advisory_xact_lock).
--  * contract_salaries: mỗi lần đổi lương thêm một dòng có effective_from, KHÔNG sửa đè. Không có valid_to: khoảng hiệu
--    lực [valid_from, valid_to) của 06 suy ra từ dòng kế tiếp nên không thể chồng lấn. Cùng effective_from thì dòng tạo
--    sau thắng, dòng cũ giữ làm lịch sử (cách sửa nhầm một mức đã có hiệu lực).
--  * employment_synced: employees.employment_type đã theo hợp đồng này chưa (hợp đồng tương lai do job đồng bộ).
--  * Số tiền là đồng Việt Nam, không có phần lẻ.

CREATE TABLE employment_contracts
(
    id                uuid PRIMARY KEY     DEFAULT uuidv7(),
    employee_id       uuid        NOT NULL,
    contract_number   varchar(50) NOT NULL,
    type              varchar(20) NOT NULL,
    start_date        date        NOT NULL,
    end_date          date,
    employment_synced boolean     NOT NULL DEFAULT false,
    created_at        timestamptz NOT NULL DEFAULT now(),
    updated_at        timestamptz NOT NULL DEFAULT now(),
    created_by        uuid,
    updated_by        uuid,
    version           bigint      NOT NULL DEFAULT 0,
    CONSTRAINT fk_employment_contracts_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT uk_employment_contracts_number UNIQUE (contract_number),
    CONSTRAINT ck_employment_contracts_type CHECK (type IN
                                                   ('PROBATION', 'FIXED_TERM', 'INDEFINITE', 'INTERNSHIP', 'SERVICE')),
    CONSTRAINT ck_employment_contracts_dates CHECK (end_date IS NULL OR end_date >= start_date)
);

CREATE INDEX idx_employment_contracts_employee ON employment_contracts (employee_id, start_date);
CREATE INDEX idx_employment_contracts_end_date ON employment_contracts (end_date);

CREATE TABLE contract_salaries
(
    id               uuid PRIMARY KEY       DEFAULT uuidv7(),
    contract_id      uuid          NOT NULL,
    employee_id      uuid          NOT NULL,
    effective_from   date          NOT NULL,
    base_salary      numeric(15, 0) NOT NULL,
    lunch_allowance  numeric(15, 0) NOT NULL DEFAULT 0, -- tách riêng vì không tính thuế trong hạn mức (payroll.md mục 4)
    other_allowance  numeric(15, 0) NOT NULL DEFAULT 0,
    insurance_salary numeric(15, 0) NOT NULL,
    reason           varchar(500),
    created_at       timestamptz   NOT NULL DEFAULT now(),
    updated_at       timestamptz   NOT NULL DEFAULT now(),
    created_by       uuid,
    updated_by       uuid,
    version          bigint        NOT NULL DEFAULT 0,
    CONSTRAINT fk_contract_salaries_contract FOREIGN KEY (contract_id) REFERENCES employment_contracts (id),
    CONSTRAINT fk_contract_salaries_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT ck_contract_salaries_amounts CHECK (base_salary > 0 AND lunch_allowance >= 0 AND other_allowance >= 0
        AND insurance_salary >= 0)
);

CREATE INDEX idx_contract_salaries_contract ON contract_salaries (contract_id, effective_from);
CREATE INDEX idx_contract_salaries_employee ON contract_salaries (employee_id, effective_from);

INSERT INTO permissions (code, name, description)
VALUES ('contract:read', 'View contracts', 'View employment contracts and salary history within the data scope'),
       ('contract:manage', 'Manage contracts', 'Create and end employment contracts, add salary changes');

-- QUY TẮC: permission mới gán ADMIN (V4); gán HR thì gán cả HR_COMPANY (1.2). Manager không có quyền lương.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code IN ('contract:read', 'contract:manage')
WHERE r.code IN ('ADMIN', 'HR', 'HR_COMPANY');

INSERT INTO policy_definitions (key, value_type, description, owner_module, min_value, max_value, office_overridable)
VALUES ('contract.expiry_warning_days', 'INTEGER', 'Warn about contracts ending within this many days', 'contract', 1,
        365, false);

INSERT INTO policy_values (policy_key, office_id, value, valid_from)
VALUES ('contract.expiry_warning_days', NULL, '30', DATE '2000-01-01');
