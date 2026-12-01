-- Lịch văn phòng: thêm loại EVENT (sự kiện chỉ để xem, ví dụ "Khám sức khỏe (sáng)").
-- EVENT không đổi loại ngày: công / lương vẫn tính như ngày không có dòng nào.
ALTER TABLE calendar_special_days DROP CONSTRAINT ck_calendar_special_days_kind;
ALTER TABLE calendar_special_days
    ADD CONSTRAINT ck_calendar_special_days_kind CHECK (kind IN ('HOLIDAY', 'WORKDAY', 'EVENT'));
