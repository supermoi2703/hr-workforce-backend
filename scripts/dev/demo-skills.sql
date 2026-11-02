-- =====================================================================================================
-- Danh mục kỹ năng và kỹ năng của tài khoản demo (3.9). CHỈ DÙNG Ở DB LOCAL.
--
-- Thứ tự chạy: demo-org.sql → demo-accounts.sql (Cường) → demo-org-leads.sql → file này.
--   * DBeaver / IntelliJ: mở file, chọn kết nối DB local, Execute Script (Alt+X).
--   * psql:   psql -h localhost -U hrm -d hr_workforce -f scripts/dev/demo-skills.sql
-- Chạy lại nhiều lần không lỗi: kỹ năng / dòng đã có thì bỏ qua (không ghi đè chỉnh sửa trên DB local).
--
-- Danh mục dùng `code` ổn định: bộ sinh seed 1.000 người (0.5) và AI-3 tham chiếu theo mã, không theo id.
-- Kỹ năng demo đủ ba trạng thái để thử màn hình và hàng chờ xác nhận:
--   Demo Employee: JAVA 3 đã xác nhận; SPRING_BOOT 3 chờ xác nhận; POSTGRESQL tự khai 4, Demo Manager chốt 3.
--   Demo Manager:  JAVA 4 chờ xác nhận (cấp trên chưa có → HR xác nhận); LEADERSHIP 3 chờ xác nhận.
--   Demo HR:       ENGLISH 4 chờ xác nhận.
-- Test: DemoSkillScriptTest.
-- =====================================================================================================

INSERT INTO skills (code, name, category)
VALUES ('JAVA', 'Java', 'PROGRAMMING_LANGUAGE'),
       ('KOTLIN', 'Kotlin', 'PROGRAMMING_LANGUAGE'),
       ('JAVASCRIPT', 'JavaScript', 'PROGRAMMING_LANGUAGE'),
       ('TYPESCRIPT', 'TypeScript', 'PROGRAMMING_LANGUAGE'),
       ('PYTHON', 'Python', 'PROGRAMMING_LANGUAGE'),
       ('CSHARP', 'C#', 'PROGRAMMING_LANGUAGE'),
       ('GO', 'Go', 'PROGRAMMING_LANGUAGE'),
       ('PHP', 'PHP', 'PROGRAMMING_LANGUAGE'),
       ('SWIFT', 'Swift', 'PROGRAMMING_LANGUAGE'),
       ('DART', 'Dart', 'PROGRAMMING_LANGUAGE'),
       ('SPRING_BOOT', 'Spring Boot', 'FRAMEWORK'),
       ('HIBERNATE', 'Hibernate / JPA', 'FRAMEWORK'),
       ('REACT', 'React', 'FRAMEWORK'),
       ('NEXTJS', 'Next.js', 'FRAMEWORK'),
       ('ANGULAR', 'Angular', 'FRAMEWORK'),
       ('VUE', 'Vue.js', 'FRAMEWORK'),
       ('NODEJS', 'Node.js', 'FRAMEWORK'),
       ('DOTNET', '.NET', 'FRAMEWORK'),
       ('DJANGO', 'Django', 'FRAMEWORK'),
       ('FLUTTER', 'Flutter', 'FRAMEWORK'),
       ('REACT_NATIVE', 'React Native', 'FRAMEWORK'),
       ('SQL', 'SQL', 'DATABASE'),
       ('POSTGRESQL', 'PostgreSQL', 'DATABASE'),
       ('MYSQL', 'MySQL', 'DATABASE'),
       ('ORACLE_DB', 'Oracle Database', 'DATABASE'),
       ('MONGODB', 'MongoDB', 'DATABASE'),
       ('REDIS', 'Redis', 'DATABASE'),
       ('DOCKER', 'Docker', 'CLOUD_DEVOPS'),
       ('KUBERNETES', 'Kubernetes', 'CLOUD_DEVOPS'),
       ('AWS', 'AWS', 'CLOUD_DEVOPS'),
       ('AZURE', 'Azure', 'CLOUD_DEVOPS'),
       ('GCP', 'Google Cloud', 'CLOUD_DEVOPS'),
       ('CI_CD', 'CI/CD', 'CLOUD_DEVOPS'),
       ('LINUX', 'Linux', 'CLOUD_DEVOPS'),
       ('MANUAL_TESTING', 'Kiểm thử thủ công', 'TESTING'),
       ('AUTOMATION_TESTING', 'Kiểm thử tự động', 'TESTING'),
       ('SELENIUM', 'Selenium', 'TESTING'),
       ('PERFORMANCE_TESTING', 'Kiểm thử hiệu năng', 'TESTING'),
       ('ENGLISH', 'Tiếng Anh', 'FOREIGN_LANGUAGE'),
       ('JAPANESE', 'Tiếng Nhật', 'FOREIGN_LANGUAGE'),
       ('KOREAN', 'Tiếng Hàn', 'FOREIGN_LANGUAGE'),
       ('COMMUNICATION', 'Giao tiếp', 'SOFT_SKILL'),
       ('TEAMWORK', 'Làm việc nhóm', 'SOFT_SKILL'),
       ('LEADERSHIP', 'Lãnh đạo', 'SOFT_SKILL'),
       ('PRESENTATION', 'Thuyết trình', 'SOFT_SKILL'),
       ('BANKING', 'Ngân hàng - tài chính', 'DOMAIN'),
       ('ECOMMERCE', 'Thương mại điện tử', 'DOMAIN'),
       ('HEALTHCARE', 'Y tế', 'DOMAIN'),
       ('AGILE_SCRUM', 'Agile / Scrum', 'OTHER'),
       ('BUSINESS_ANALYSIS', 'Phân tích nghiệp vụ', 'OTHER'),
       ('UI_UX', 'Thiết kế UI/UX', 'OTHER')
ON CONFLICT DO NOTHING;

-- (email, mã kỹ năng, mức tự khai, mức đã chốt, số năm, email người xác nhận)
INSERT INTO employee_skills (employee_id, skill_id, self_level, confirmed_level, years_experience,
                             confirmed_by_employee_id, confirmed_at)
SELECT e.id,
       s.id,
       d.self_level,
       d.confirmed_level,
       d.years,
       v.id,
       CASE WHEN d.confirmed_level IS NULL THEN NULL ELSE now() END
FROM (VALUES ('employee@demo.local', 'JAVA', 3, 3, 1.5, 'manager@demo.local'),
             ('employee@demo.local', 'SPRING_BOOT', 3, NULL, 1.0, NULL),
             ('employee@demo.local', 'POSTGRESQL', 4, 3, 1.0, 'manager@demo.local'),
             ('manager@demo.local', 'JAVA', 4, NULL, 6.0, NULL),
             ('manager@demo.local', 'LEADERSHIP', 3, NULL, 2.0, NULL),
             ('hr@demo.local', 'ENGLISH', 4, NULL, NULL, NULL))
         AS d(email, skill_code, self_level, confirmed_level, years, verifier_email)
         JOIN employees e ON e.work_email = d.email
         JOIN skills s ON s.code = d.skill_code
         LEFT JOIN employees v ON v.work_email = d.verifier_email
ON CONFLICT (employee_id, skill_id) DO NOTHING;
