-- Tham số làm tròn công theo tỷ lệ giờ và khoảng cách tối thiểu hai lần chấm ngày văn phòng (đặc tả TS-59, TS-62),
-- cùng bước chuyển dữ liệu cũ sang "chờ quyết" (Q2). Code đọc các tham số này ở lượt sau (L2j).
INSERT INTO policy_definitions (key, value_type, description, owner_module, min_value, max_value, office_overridable)
VALUES ('attendance.paid_units_rounding_mode', 'STRING',
        'How worked-hours ratio is rounded to paid units: HALF_UP, DOWN or UP', 'attendance', NULL, NULL, false),
       ('attendance.paid_units_rounding_step', 'DECIMAL',
        'Paid units are rounded to a multiple of this step (0.1 = tenth of a day)', 'attendance', 0.01, 1, false),
       ('attendance.min_span_percent', 'INTEGER',
        'On an office day, in and out must be at least this percent of the required hours apart, otherwise the day is MISSING_OUT',
        'attendance', 0, 100, false);

INSERT INTO policy_values (policy_key, office_id, value, valid_from)
VALUES ('attendance.paid_units_rounding_mode', NULL, 'HALF_UP', DATE '2000-01-01'),
       ('attendance.paid_units_rounding_step', NULL, '0.1', DATE '2000-01-01'),
       ('attendance.min_span_percent', NULL, '50', DATE '2000-01-01');

-- Dòng cũ chưa kết luận ghi 0: đổi thành null (chờ quyết). Chỉ dòng do quét sinh ra, không đụng dòng đã có quyết định.
UPDATE timesheet_days
SET paid_units = NULL
WHERE status IN ('MISSING_OUT', 'IN_PROGRESS', 'UPCOMING')
  AND paid_units_source = 'SCAN';
