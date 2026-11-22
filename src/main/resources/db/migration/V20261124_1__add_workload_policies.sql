-- =====================================================================================================
-- Tham số tính tải theo task (workload bước 2). README module project mục 7.2; docs/de-xuat/goi-y-nhan-su-theo-task.md.
--
-- Ba vùng theo tuần: xanh khi tải ≤ 100% năng lực (định nghĩa, không phải tham số), vàng tới yellow_max_percent, đỏ khi
-- vượt. Thêm hai mốc đỏ theo Bộ luật Lao động 2019 Điều 107: một ngày quá day_max_hours (tính cả OT, tối đa 12 giờ) và
-- tổng giờ vượt trong một tháng quá month_overtime_max_hours (OT tối đa 40 giờ/tháng).
-- Toàn công ty, không ghi đè theo văn phòng: một người có thể làm cho dự án của nhiều văn phòng.
-- project.allocation_max_percent vẫn giữ tới khi bỏ ô % (bước 3).
-- =====================================================================================================

INSERT INTO policy_definitions (key, value_type, description, owner_module, min_value, max_value, office_overridable)
VALUES ('project.workload_task_hours_per_day', 'INTEGER',
        'Hours of task work one person can take in a full working day (capacity used for workload)', 'project',
        4, 12, false),
       ('project.workload_yellow_max_percent', 'INTEGER',
        'Weekly load above 100% of capacity up to this percent is yellow (needs agreement); above it is red', 'project',
        100, 200, false),
       ('project.workload_day_max_hours', 'INTEGER',
        'A day with more task hours than this is red (labour code: at most 12 hours a day including overtime)',
        'project', 8, 16, false),
       ('project.workload_month_overtime_max_hours', 'INTEGER',
        'Hours above weekly capacity summed over a month; more than this is red (labour code: 40 overtime hours a month)',
        'project', 0, 200, false);

INSERT INTO policy_values (policy_key, office_id, value, valid_from)
VALUES ('project.workload_task_hours_per_day', NULL, '8', DATE '2000-01-01'),
       ('project.workload_yellow_max_percent', NULL, '125', DATE '2000-01-01'),
       ('project.workload_day_max_hours', NULL, '12', DATE '2000-01-01'),
       ('project.workload_month_overtime_max_hours', NULL, '40', DATE '2000-01-01');
