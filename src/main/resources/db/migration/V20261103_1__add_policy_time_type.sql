-- Kiểu giá trị TIME (HH:mm) cho tham số chính sách. Trước đây giờ lưu kiểu STRING nên API nhận mọi chuỗi:
-- lưu "8h30" thì lịch làm việc / đăng ký giờ lỗi 500 từ ngày đó (code đọc bằng LocalTime.parse).
-- Kiểu TIME được kiểm tra khi ghi (PolicyAdminService). PolicySettings.getString vẫn đọc được khóa TIME (trả "HH:mm"),
-- nên code đang có của calendar và timesheet không phải sửa; code mới dùng getTime.

ALTER TABLE policy_definitions
    DROP CONSTRAINT ck_policy_definitions_type,
    ADD CONSTRAINT ck_policy_definitions_type
        CHECK (value_type IN ('INTEGER', 'DECIMAL', 'BOOLEAN', 'STRING', 'DURATION', 'TIME'));

-- Giá trị đã có đều đúng HH:mm (seed: 08:30, 07:30, 09:30), PolicySettings parse lại khi nạp cache
UPDATE policy_definitions
SET value_type = 'TIME', updated_at = now()
WHERE key IN ('calendar.work_start', 'schedule.start_earliest', 'schedule.start_latest');
