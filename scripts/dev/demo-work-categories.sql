-- =====================================================================================================
-- Kỹ năng gợi ý cho 10 nhóm công việc (workload bước 1). CHỈ DÙNG Ở DB LOCAL, không phải migration.
--
-- Nhóm công việc do migration V20261123_1 tạo sẵn; danh mục kỹ năng do công ty tự lập nên phần gắn kỹ năng nằm ở đây.
-- Chạy SAU demo-skills.sql (cần mã kỹ năng JAVA, SPRING_BOOT, SQL, REACT...).
--   * psql: psql -h localhost -U hr -d hr_workforce -f scripts/dev/demo-work-categories.sql
-- Chạy lại nhiều lần không lỗi: dòng đã có thì bỏ qua (không ghi đè chỉnh sửa trên DB local). Kỹ năng chưa có thì bỏ qua.
--
-- Giả định: công nghệ chính của công ty mẫu là Java + Spring Boot (backend) và React + TypeScript (frontend). Dự án khác
-- công nghệ thì PM đổi kỹ năng trên việc. BUG_FIX không gắn kỹ năng cố định: PM chọn theo việc.
-- Test: DemoWorkCategoryScriptTest.
--
-- Xoá dữ liệu của file này:
--   DELETE FROM work_category_skills;
-- =====================================================================================================

-- ORDER BY theo cột n: id (uuidv7) tăng theo thứ tự chèn, giao diện hiện kỹ năng theo thứ tự này.
INSERT INTO work_category_skills (work_category_id, skill_id, min_level)
SELECT c.id, s.id, x.min_level
FROM (VALUES
    (1, 'REQUIREMENT', 'BUSINESS_ANALYSIS', 2),
    (2, 'UI_DESIGN', 'UI_UX', 2),
    (3, 'TECH_DESIGN', 'SQL', 3),
    (4, 'API', 'JAVA', 2),
    (5, 'API', 'SPRING_BOOT', 2),
    (6, 'API', 'SQL', 2),
    (7, 'SCREEN', 'REACT', 2),
    (8, 'SCREEN', 'TYPESCRIPT', 2),
    (9, 'REPORT', 'SQL', 3),
    (10, 'INTEGRATION', 'JAVA', 3),
    (11, 'INTEGRATION', 'SPRING_BOOT', 3),
    (12, 'TESTING', 'MANUAL_TESTING', 2),
    (13, 'DEPLOYMENT', 'DOCKER', 2),
    (14, 'DEPLOYMENT', 'CI_CD', 2)
) AS x(n, category_code, skill_code, min_level)
JOIN work_categories c ON c.code = x.category_code
JOIN skills s ON s.code = x.skill_code
ORDER BY x.n
ON CONFLICT (work_category_id, skill_id) DO NOTHING;
