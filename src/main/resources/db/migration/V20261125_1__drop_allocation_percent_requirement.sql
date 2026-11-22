-- =====================================================================================================
-- Bỏ "% phân bổ" nhập tay (workload bước 3). README module project mục 7.2, 8.
--
-- Tải của một người giờ tính từ giờ của task (WorkloadService), không còn ai nhập %. Đề xuất phân bổ chỉ còn nghĩa là
-- "vào dự án từ … tới …"; PM không kèm %. Không xoá cột: dòng cũ giữ giá trị (không ai đọc), dòng mới ghi null.
-- =====================================================================================================

ALTER TABLE project_members DROP CONSTRAINT ck_project_members_percent;
ALTER TABLE project_members ADD CONSTRAINT ck_project_members_percent CHECK (
    (role = 'OBSERVER' AND allocation_percent IS NULL)
        OR (role <> 'OBSERVER' AND (allocation_percent IS NULL
            OR (allocation_percent BETWEEN 5 AND 100 AND allocation_percent % 5 = 0))));

ALTER TABLE allocation_requests ALTER COLUMN percent DROP NOT NULL;
ALTER TABLE allocation_requests DROP CONSTRAINT ck_allocation_requests_percent;
ALTER TABLE allocation_requests ADD CONSTRAINT ck_allocation_requests_percent CHECK (
    percent IS NULL OR (percent BETWEEN 5 AND 100 AND percent % 5 = 0));

-- Trần tổng % không còn được đọc (thay bằng ba vùng của project.workload_*). Giữ khóa để dữ liệu cũ và danh sách tham số
-- của trợ lý chính sách không lệch; chỉ ghi rõ là không dùng.
UPDATE policy_definitions
SET description = 'No longer used (workload step 3): load is computed from task hours, see project.workload_* keys'
WHERE key = 'project.allocation_max_percent';
