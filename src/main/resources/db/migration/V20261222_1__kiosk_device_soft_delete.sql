-- Xóa thiết bị kiosk đã thu hồi chỉ ẩn khỏi danh sách: các lượt chấm công cũ vẫn trỏ tới thiết bị (khóa ngoại), cần giữ lịch sử.
ALTER TABLE kiosk_devices
    ADD COLUMN deleted_at timestamptz;
