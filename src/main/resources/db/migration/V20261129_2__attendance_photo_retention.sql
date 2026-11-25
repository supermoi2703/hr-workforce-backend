INSERT INTO policy_definitions (key, value_type, description, owner_module, min_value, max_value, office_overridable)
VALUES ('attendance.photo_retention_days', 'INTEGER', 'Days to keep first and last attendance photos',
        'attendance', 1, 365, false);

INSERT INTO policy_values (policy_key, office_id, value, valid_from)
VALUES ('attendance.photo_retention_days', NULL, '90', DATE '2000-01-01');

CREATE INDEX idx_attendance_punches_photo ON attendance_punches (photo_file_id) WHERE photo_file_id IS NOT NULL;
