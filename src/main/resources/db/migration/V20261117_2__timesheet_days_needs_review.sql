-- Cờ "HR xem lại" của ngày công (Q9): quyết định HR / sửa công đang thắng đơn nghỉ, WFH hoặc sự cố duyệt sau; sự cố đã
-- cứu ngày; ngày lễ / nghỉ tuần có quyết định còn nằm trong bảng. TimesheetService.recompute ghi cột này (thiết kế L2 R5).
ALTER TABLE timesheet_days
    ADD COLUMN needs_review boolean NOT NULL DEFAULT false;
