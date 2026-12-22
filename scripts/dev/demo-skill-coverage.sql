-- =====================================================================================================
-- Kỹ năng cho người làm dự án, để "Gợi ý người" và trợ lý AI có người để gợi ý. CHỈ DÙNG Ở DB LOCAL.
--
-- Vì sao cần: demo-skills.sql chỉ cho kỹ năng vài tài khoản demo; demo-1000-people.sql chỉ cho 2 kỹ năng ngẫu nhiên
-- người chưa có dự án. Kiểm thử AI 08–09/12 thấy SQL 0 người, Thiết kế UI/UX 1, React 4: đúng kỹ năng vẫn ra 0 người.
--
-- Chạy SAU demo-skills.sql (danh mục) và các file tạo người / dự án (demo-org-chart.sql, demo-projects.sql,
-- demo-1000-people.sql nếu có):
--   docker exec -i hr-postgres psql -X -v ON_ERROR_STOP=1 -U hr -d hr_workforce < scripts/dev/demo-skill-coverage.sql
-- Chạy lại không lỗi, không nhân đôi. Kỹ năng đã có của một người giữ nguyên (không ghi đè chỉnh sửa / xác nhận).
-- Xoá toàn bộ dòng của file này:
--   docker exec hr-postgres psql -U hr -d hr_workforce -c "DELETE FROM employee_skills WHERE note = 'demo-skill-coverage';"
--
-- Ai được thêm: người đang làm (chưa nghỉ việc) có tên trong project_members của bất kỳ dự án nào, hoặc người chưa có
-- dự án của bộ 1.000 người (bench, id 00d1), VÀ thuộc phòng kỹ thuật (PTPM, CL-OPS). Người ở phòng khác (Nhân sự,
-- Kế toán, Kinh doanh, Ban Giám đốc) không được thêm kỹ năng công nghệ, vì "Gợi ý người" sẽ đề xuất sai người.
--
-- Hồ sơ vai trò theo team (team không có trong danh sách thì chia đều theo thứ tự id), 4 kỹ năng mức 2–4, đã xác nhận:
--   0 Backend   Java, Spring Boot, SQL, PostgreSQL           (team BACKEND)
--   1 Frontend  TypeScript, React, Next.js, Thiết kế UI/UX   (team FRONTEND)
--   2 Fullstack JavaScript, Node.js, React, SQL
--   3 QA        Kiểm thử thủ công, Kiểm thử tự động, Selenium, SQL   (team QA)
--   4 BA        Phân tích nghiệp vụ, Giao tiếp, Tiếng Anh, SQL
--   5 DevOps    Docker, Kubernetes, Linux, CI/CD             (phòng / team CL-OPS)
--   6 Mobile    Kotlin, Flutter, Swift, Thiết kế UI/UX       (team MOBILE)
-- Thêm: cứ 4 người có Phân tích nghiệp vụ (lập trình viên biết làm BA), cứ 3 người có Giao tiếp, cứ 4 người có Tiếng Anh, cứ 5 người có Làm việc nhóm; cứ 10 người có kỹ năng đầu
-- của vai trò ở mức 5 (để có người cho câu "mức 5" / "giỏi").
-- =====================================================================================================

SET client_encoding = 'UTF8';

BEGIN;

WITH people AS (
    SELECT e.id, row_number() OVER (ORDER BY e.id) - 1 AS r,
           CASE
               WHEN t.code = 'BACKEND' THEN 0
               WHEN t.code = 'FRONTEND' THEN 1
               WHEN t.code = 'QA' THEN 3
               WHEN t.code = 'MOBILE' THEN 6
               WHEN d.code = 'CL-OPS' OR t.code = 'CL-OPS' THEN 5
               ELSE NULL
           END AS team_role
    FROM employees e
             JOIN departments d ON d.id = e.department_id
             LEFT JOIN teams t ON t.id = e.team_id
    WHERE e.status <> 'TERMINATED'
      AND d.code IN ('PTPM', 'CL-OPS')
      AND (EXISTS (SELECT 1 FROM project_members pm WHERE pm.employee_id = e.id)
        OR e.id::text LIKE '00000000-0000-0000-00d1-%')
),
profile (role, i, code) AS (
    VALUES (0, 0, 'JAVA'), (0, 1, 'SPRING_BOOT'), (0, 2, 'SQL'), (0, 3, 'POSTGRESQL'),
           (1, 0, 'TYPESCRIPT'), (1, 1, 'REACT'), (1, 2, 'NEXTJS'), (1, 3, 'UI_UX'),
           (2, 0, 'JAVASCRIPT'), (2, 1, 'NODEJS'), (2, 2, 'REACT'), (2, 3, 'SQL'),
           (3, 0, 'MANUAL_TESTING'), (3, 1, 'AUTOMATION_TESTING'), (3, 2, 'SELENIUM'), (3, 3, 'SQL'),
           (4, 0, 'BUSINESS_ANALYSIS'), (4, 1, 'COMMUNICATION'), (4, 2, 'ENGLISH'), (4, 3, 'SQL'),
           (5, 0, 'DOCKER'), (5, 1, 'KUBERNETES'), (5, 2, 'LINUX'), (5, 3, 'CI_CD'),
           (6, 0, 'KOTLIN'), (6, 1, 'FLUTTER'), (6, 2, 'SWIFT'), (6, 3, 'UI_UX')
),
wanted AS (
    SELECT p.id AS employee_id, pr.code,
           CASE WHEN pr.i = 0 AND p.r % 10 = 0 THEN 5 ELSE 2 + (p.r + pr.i) % 3 END AS level
    FROM people p
             JOIN profile pr ON pr.role = coalesce(p.team_role, p.r % 5)
    UNION ALL
    SELECT p.id, 'COMMUNICATION', 2 + p.r % 3 FROM people p WHERE p.r % 3 = 0
    UNION ALL
    SELECT p.id, 'ENGLISH', 2 + p.r % 3 FROM people p WHERE p.r % 4 = 0
    UNION ALL
    SELECT p.id, 'TEAMWORK', 3 FROM people p WHERE p.r % 5 = 0
    UNION ALL
    SELECT p.id, 'BUSINESS_ANALYSIS', 2 + p.r % 3 FROM people p WHERE p.r % 4 = 1
)
INSERT INTO employee_skills (employee_id, skill_id, self_level, confirmed_level, years_experience, note, confirmed_at)
SELECT DISTINCT ON (w.employee_id, s.id) w.employee_id, s.id, w.level, w.level, w.level, 'demo-skill-coverage', now()
FROM wanted w
         JOIN skills s ON s.code = w.code
ORDER BY w.employee_id, s.id, w.level DESC
ON CONFLICT (employee_id, skill_id) DO NOTHING;

COMMIT;

-- Số người có từng kỹ năng hay được hỏi (sau khi chạy)
SELECT s.name, count(es.employee_id) AS people
FROM skills s
         LEFT JOIN employee_skills es ON es.skill_id = s.id
WHERE s.code IN ('JAVA', 'SPRING_BOOT', 'SQL', 'REACT', 'TYPESCRIPT', 'UI_UX', 'MANUAL_TESTING', 'BUSINESS_ANALYSIS',
                 'DOCKER', 'COMMUNICATION')
GROUP BY s.name
ORDER BY s.name;
