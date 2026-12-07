-- Giai đoạn thứ tư của nhóm công việc: việc không làm ra sản phẩm (họp, quản lý dự án, hỗ trợ người dùng, đào tạo) trước
-- đây không có chỗ. Giai đoạn chỉ để gom nhóm khi hiển thị, không vào cách tính tải. Không thêm nhóm mẫu.
ALTER TABLE work_categories DROP CONSTRAINT ck_work_categories_phase;
ALTER TABLE work_categories
    ADD CONSTRAINT ck_work_categories_phase
        CHECK (phase IN ('ANALYSIS_DESIGN', 'DEVELOPMENT', 'TESTING_OPERATIONS', 'MANAGEMENT_SUPPORT'));
