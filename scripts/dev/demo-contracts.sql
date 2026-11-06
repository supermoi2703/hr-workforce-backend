-- =====================================================================================================
-- Hợp đồng demo (1.5). CHỈ DÙNG Ở DB LOCAL.
--
-- Thứ tự chạy: demo-org.sql → demo-accounts.sql → (demo-org-leads.sql) → file này.
--   * DBeaver / IntelliJ: mở file, chọn kết nối DB local, Execute Script (Alt+X).
--   * psql:   psql -h localhost -U hrm -d hr_workforce -f scripts/dev/demo-contracts.sql
-- Chạy lại nhiều lần không lỗi: hợp đồng đã có thì bỏ qua.
--
-- Mỗi hồ sơ demo có một hợp đồng không thời hạn từ ngày vào làm 06/01/2025, một mức lương, ăn trưa 1.200.000 đ.
-- Test: DemoContractsScriptTest.
-- =====================================================================================================

INSERT INTO employment_contracts (employee_id, contract_number, type, start_date, end_date, employment_synced)
SELECT e.id, demo.contract_number, 'INDEFINITE', e.hire_date, NULL, true
FROM (VALUES ('hr@demo.local', 'DEMO-HD-HR'),
             ('hr.company@demo.local', 'DEMO-HD-HRC'),
             ('manager@demo.local', 'DEMO-HD-MGR'),
             ('employee@demo.local', 'DEMO-HD-EMP')) AS demo (email, contract_number)
         JOIN employees e ON e.work_email = demo.email
ON CONFLICT (contract_number) DO NOTHING;

INSERT INTO contract_salaries (contract_id, employee_id, effective_from, base_salary, lunch_allowance, other_allowance,
                               insurance_salary)
SELECT c.id, c.employee_id, c.start_date, demo.base_salary, 1200000, 0, demo.base_salary
FROM (VALUES ('DEMO-HD-HR', 18000000),
             ('DEMO-HD-HRC', 25000000),
             ('DEMO-HD-MGR', 35000000),
             ('DEMO-HD-EMP', 15000000)) AS demo (contract_number, base_salary)
         JOIN employment_contracts c ON c.contract_number = demo.contract_number
WHERE NOT EXISTS (SELECT 1 FROM contract_salaries s WHERE s.contract_id = c.id);
