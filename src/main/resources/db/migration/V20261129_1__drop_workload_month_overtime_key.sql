-- =====================================================================================================
-- Bỏ khóa project.workload_month_overtime_max_hours (V20261124_1). Workload so giờ làm thêm một tháng với khóa dùng chung
-- payroll.ot_monthly_hour_cap (lương và phiếu OT cùng đọc), docs/de-xuat/ot-kpi.md mục 1.6.
-- Giờ làm thêm tháng = OT đã duyệt + phần tải vẫn vượt năng lực sau khi cộng OT (README module project mục 7.2).
-- =====================================================================================================

DELETE FROM policy_values
WHERE policy_key = 'project.workload_month_overtime_max_hours';

DELETE FROM policy_definitions
WHERE key = 'project.workload_month_overtime_max_hours';
