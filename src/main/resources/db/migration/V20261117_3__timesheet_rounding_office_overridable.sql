-- Làm tròn công theo tỷ lệ giờ và khoảng cách tối thiểu vào/ra đọc theo văn phòng và ngày hiệu lực (TS-59, TS-62):
-- V20261117_1 seed ba khóa với office_overridable = false, nay cho văn phòng ghi đè.
UPDATE policy_definitions
SET office_overridable = true
WHERE key IN ('attendance.paid_units_rounding_mode', 'attendance.paid_units_rounding_step',
              'attendance.min_span_percent');
