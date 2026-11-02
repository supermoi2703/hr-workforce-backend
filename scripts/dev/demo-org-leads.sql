-- =====================================================================================================
-- Gán trưởng team demo (1.3). CHỈ DÙNG Ở DB LOCAL.
--
-- Thứ tự chạy: demo-org.sql → demo-accounts.sql (Cường) → file này.
--   * DBeaver / IntelliJ: mở file, chọn kết nối DB local, Execute Script (Alt+X).
--   * psql:   psql -h localhost -U hrm -d hr_workforce -f scripts/dev/demo-org-leads.sql
-- Chạy lại nhiều lần không lỗi.
--
-- Vì sao cần: sếp trực tiếp được suy ra từ tổ chức (không có cột manager_id). Demo Manager phải là trưởng team demo
-- …d004 thì mới có "đội" (Demo Employee) và mới nhận đơn của Demo Employee; nếu không, đơn rơi về Demo HR.
-- Phòng demo chưa có trưởng phòng và chưa có Ban Giám đốc: đơn của chính Demo Manager đi tiếp lên HR (luật đẩy lên của
-- bộ máy duyệt). Muốn thử Ban Giám đốc: tạo phòng có "executive": true qua API rồi gán giám đốc.
-- Test: DemoOrgScriptTest.
-- =====================================================================================================

UPDATE teams t
SET lead_employee_id = e.id,
    updated_at       = now()
FROM employees e
WHERE t.id = '00000000-0000-0000-0000-00000000d004'
  AND e.work_email = 'manager@demo.local'
  AND e.team_id = t.id
  AND t.lead_employee_id IS DISTINCT FROM e.id;

-- Lịch sử trưởng team: một khoảng đang mở từ hôm nay (giờ Việt Nam), nếu team chưa có khoảng nào đang mở
INSERT INTO org_unit_head_history (unit_type, unit_id, employee_id, valid_from)
SELECT 'TEAM', t.id, t.lead_employee_id, (now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date
FROM teams t
WHERE t.id = '00000000-0000-0000-0000-00000000d004'
  AND t.lead_employee_id IS NOT NULL
  AND NOT EXISTS (SELECT 1
                  FROM org_unit_head_history h
                  WHERE h.unit_type = 'TEAM'
                    AND h.unit_id = t.id
                    AND h.valid_to IS NULL);
