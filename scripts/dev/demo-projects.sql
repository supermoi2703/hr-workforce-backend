-- =====================================================================================================
-- Dự án mẫu để xem màn hình /projects (3.1, 3.2). CHỈ DÙNG Ở DB LOCAL, không phải migration.
--
-- Chạy SAU demo-org-chart.sql (dùng mã NV00001... của công ty mẫu) và sau khi app đã khởi động một lần với migration
-- V20261106_2. Chạy lại không lỗi, không nhân đôi dữ liệu, không sửa dòng đã có.
--   docker exec -i hr-postgres psql -U hr -d hr_workforce < scripts/dev/demo-projects.sql
-- Xóa toàn bộ dữ liệu của file này:
--   docker exec hr-postgres psql -U hr -d hr_workforce -c "DELETE FROM project_members WHERE project_id::text LIKE '00000000-0000-0000-00c6-%'; DELETE FROM projects WHERE id::text LIKE '00000000-0000-0000-00c6-%';"
--
-- Dòng MEMBER ghi thẳng bằng SQL vì đề xuất phân bổ có duyệt (3.4) chưa có; khi có 3.4, dòng này do duyệt sinh ra.
-- Dự án có ngày kết thúc thì phân bổ của MEMBER phải có to_date trong khoảng đó, không thì PUT /api/projects/{id} báo
-- PROJECT_MEMBER_OUTSIDE_DATES ngay cả khi chỉ sửa tên.
-- Tổng % của mỗi người không vượt 100 ở mọi ngày.
--
-- Xem bằng tài khoản nào (mật khẩu Admin12345):
--   employee@test.com  An: thành viên HRM, MINHLONG; quan sát TRAINJAVA. Không sửa được gì.
--   manager@test.com   Bình: PM HRM, MINHLONG (sửa thông tin, người quan sát); quan sát HIRING2026.
--   hr@test.com        Hà: trưởng phòng HCNS, toàn quyền HIRING2026, tạo được dự án cho HCNS. Dự án phòng khác: thấy %
--                      nhờ allocation:read, không thấy mô tả.
--   admin@test.com     project:manage, không gắn hồ sơ: gỡ rối mọi dự án.
--
-- Các trường hợp có sẵn: đang chạy, sắp hết hạn (SAOMAI), quá hạn chưa đóng (BAOCAOQT), chưa bắt đầu (ANPHAT), đã đóng
-- (WEBCTY), đã đổi PM (SAOMAI), phòng chủ quản chưa có trưởng (BAOCAOQT, Phòng Kế toán), thành viên đang nghỉ dài hạn
-- (Dương Thị Yến ở SAOMAI), thành viên sắp vào (Ông Thị Lụa ở ANPHAT).
--
-- Id cố định: c6 dự án, c7 dòng thành viên (xem scripts/dev/demo-org-chart.sql cho c1-c5).
-- =====================================================================================================

SET client_encoding = 'UTF8';

BEGIN;

-- 1. Dự án. Phòng: c2-...2 HCNS, 3 KT, 4 PTPM, 5 KD. Văn phòng: c1-...1 HN, 2 ĐN, 3 HCM.
INSERT INTO projects (id, code, name, description, type, billable, owner_department_id, office_id, start_date, end_date,
                      status, closed_on, appointed_by_employee_id)
SELECT ('00000000-0000-0000-00c6-' || lpad(p.n::text, 12, '0'))::uuid, p.code, p.name, p.description, p.type, p.billable,
       d.id, o.id, p.start_date::date, p.end_date::date, p.status, p.closed_on::date, a.id
FROM (VALUES
    (1, 'HRM', 'Hệ thống HRM & Workforce',
     'Sản phẩm quản trị nhân sự dùng nội bộ: hồ sơ, chấm công, nghỉ phép, dự án và phân bổ.',
     'PRODUCT', false, 'PTPM', 'HN', '2026-06-01', NULL, 'ACTIVE', NULL, 'NV00010'),
    (2, 'MINHLONG', 'Cổng bán hàng Minh Long',
     'Khách hàng Minh Long. Tính theo giờ, nghiệm thu hằng tháng. Đầu mối phía khách hàng do team Kinh doanh miền Bắc giữ.',
     'TIME_AND_MATERIAL', true, 'PTPM', 'HN', '2026-03-02', '2026-12-31', 'ACTIVE', NULL, 'NV00010'),
    (3, 'SAOMAI', 'Ứng dụng giao hàng Sao Mai',
     'Trọn gói 5 tháng, giai đoạn nghiệm thu cuối. Đổi PM từ 01/09/2026.',
     'FIXED_PRICE', true, 'PTPM', 'HCM', '2026-07-01', '2026-11-20', 'ACTIVE', NULL, 'NV00010'),
    (4, 'ODCSAKURA', 'ODC Sakura',
     'Đội phát triển chuyên trách cho đối tác Nhật tại văn phòng Đà Nẵng, gia hạn theo năm.',
     'ODC', true, 'PTPM', 'DN', '2026-01-05', NULL, 'ACTIVE', NULL, 'NV00010'),
    (5, 'TRAINJAVA', 'Đào tạo Java cho fresher',
     'Khóa nội bộ 12 tuần, mỗi tuần hai buổi và một bài tập lớn.',
     'TRAINING', false, 'PTPM', 'HN', '2026-10-01', '2026-12-18', 'ACTIVE', NULL, 'NV00010'),
    (6, 'BAOCAOQT', 'Chuẩn hóa báo cáo quản trị',
     'Gom báo cáo tháng về một mẫu. Đã quá hạn, chờ chốt mẫu cuối cùng trước khi đóng.',
     'INTERNAL', false, 'KT', 'HN', '2026-08-03', '2026-10-31', 'ACTIVE', NULL, 'NV00001'),
    (7, 'HIRING2026', 'Chiến dịch tuyển dụng cuối năm',
     'Tuyển 15 vị trí kỹ thuật và kinh doanh cho kế hoạch 2027.',
     'INTERNAL', false, 'HCNS', 'HN', '2026-09-01', '2026-12-31', 'ACTIVE', NULL, 'NV00004'),
    (8, 'CRMKD', 'CRM cho đội kinh doanh',
     'Quản lý khách hàng tiềm năng và cơ hội bán hàng cho hai team kinh doanh.',
     'PRODUCT', false, 'KD', 'HCM', '2026-05-04', NULL, 'ACTIVE', NULL, 'NV00030'),
    (9, 'ANPHAT', 'Ví điện tử An Phát',
     'Khách hàng An Phát, dự kiến bắt đầu sau khi ký hợp đồng tháng 11.',
     'TIME_AND_MATERIAL', true, 'PTPM', 'HCM', '2026-12-01', '2027-06-30', 'ACTIVE', NULL, 'NV00010'),
    (10, 'WEBCTY', 'Website giới thiệu công ty',
     'Đã bàn giao cho phòng Kinh doanh quản trị nội dung.',
     'INTERNAL', false, 'PTPM', 'HN', '2026-02-02', '2026-09-30', 'CLOSED', '2026-09-30', 'NV00010')
) AS p(n, code, name, description, type, billable, department, office, start_date, end_date, status, closed_on, appointed_by)
JOIN departments d ON d.code = p.department
JOIN offices o ON o.code = p.office
JOIN employees a ON a.employee_code = p.appointed_by
ON CONFLICT DO NOTHING;

-- 2. Người tham gia
INSERT INTO project_members (id, project_id, employee_id, role, allocation_percent, from_date, to_date)
SELECT ('00000000-0000-0000-00c7-' || lpad(m.n::text, 12, '0'))::uuid, p.id, e.id, m.role, m.percent,
       m.from_date::date, m.to_date::date
FROM (VALUES
    -- HRM
    (101, 'HRM', 'NV00012', 'PM',       50,   '2026-06-01', NULL),
    (102, 'HRM', 'NV00013', 'MEMBER',   50,   '2026-06-01', NULL),
    (103, 'HRM', 'NV00015', 'MEMBER',   40,   '2026-06-01', NULL),
    (104, 'HRM', 'NV00017', 'MEMBER',   60,   '2026-08-03', NULL),
    (105, 'HRM', 'NV00021', 'MEMBER',   50,   '2026-10-01', NULL),
    (106, 'HRM', 'NV00028', 'MEMBER',   30,   '2026-07-01', NULL),
    (107, 'HRM', 'NV00005', 'OBSERVER', NULL, '2026-06-01', NULL),
    -- MINHLONG
    (201, 'MINHLONG', 'NV00012', 'PM',       30,   '2026-03-02', NULL),
    (202, 'MINHLONG', 'NV00013', 'MEMBER',   30,   '2026-09-01', '2026-12-31'),
    (203, 'MINHLONG', 'NV00014', 'MEMBER',   80,   '2026-03-02', '2026-12-31'),
    (204, 'MINHLONG', 'NV00016', 'MEMBER',   60,   '2026-03-02', '2026-12-31'),
    (205, 'MINHLONG', 'NV00022', 'MEMBER',   70,   '2026-04-01', '2026-12-31'),
    (206, 'MINHLONG', 'NV00028', 'MEMBER',   40,   '2026-04-01', '2026-12-31'),
    (207, 'MINHLONG', 'NV00031', 'OBSERVER', NULL, '2026-03-02', NULL),
    -- SAOMAI: Dung làm PM tới 31/08, Sơn nhận từ 01/09
    (301, 'SAOMAI', 'NV00019', 'PM',     40, '2026-07-01', '2026-08-31'),
    (302, 'SAOMAI', 'NV00024', 'PM',     60, '2026-09-01', NULL),
    (303, 'SAOMAI', 'NV00025', 'MEMBER', 100, '2026-07-01', '2026-11-20'),
    (304, 'SAOMAI', 'NV00026', 'MEMBER', 80, '2026-07-01', '2026-11-20'),
    (305, 'SAOMAI', 'NV00023', 'MEMBER', 50, '2026-07-01', '2026-11-20'),
    (306, 'SAOMAI', 'NV00029', 'MEMBER', 50, '2026-08-03', '2026-11-20'),
    -- ODCSAKURA
    (401, 'ODCSAKURA', 'NV00011', 'PM',     70,  '2026-01-05', NULL),
    (402, 'ODCSAKURA', 'NV00020', 'MEMBER', 100, '2026-01-05', NULL),
    (403, 'ODCSAKURA', 'NV00018', 'MEMBER', 80,  '2026-03-02', NULL),
    (404, 'ODCSAKURA', 'NV00029', 'MEMBER', 40,  '2026-08-03', NULL),
    (405, 'ODCSAKURA', 'NV00019', 'MEMBER', 50,  '2026-10-01', NULL),
    -- TRAINJAVA
    (501, 'TRAINJAVA', 'NV00015', 'PM',       20,   '2026-10-01', NULL),
    (502, 'TRAINJAVA', 'NV00017', 'MEMBER',   20,   '2026-10-01', '2026-12-18'),
    (503, 'TRAINJAVA', 'NV00018', 'MEMBER',   10,   '2026-10-01', '2026-12-18'),
    (504, 'TRAINJAVA', 'NV00013', 'OBSERVER', NULL, '2026-10-01', NULL),
    -- BAOCAOQT
    (601, 'BAOCAOQT', 'NV00008', 'PM',     40, '2026-08-03', NULL),
    (602, 'BAOCAOQT', 'NV00009', 'MEMBER', 50, '2026-08-03', '2026-10-31'),
    -- HIRING2026
    (701, 'HIRING2026', 'NV00005', 'PM',       50,   '2026-09-01', NULL),
    (702, 'HIRING2026', 'NV00006', 'MEMBER',   30,   '2026-09-01', '2026-12-31'),
    (703, 'HIRING2026', 'NV00007', 'MEMBER',   50,   '2026-09-01', '2026-12-31'),
    (704, 'HIRING2026', 'NV00012', 'OBSERVER', NULL, '2026-09-15', NULL),
    -- CRMKD
    (801, 'CRMKD', 'NV00035', 'PM',     30, '2026-05-04', NULL),
    (802, 'CRMKD', 'NV00036', 'MEMBER', 20, '2026-05-04', NULL),
    (803, 'CRMKD', 'NV00031', 'MEMBER', 20, '2026-05-04', NULL),
    (804, 'CRMKD', 'NV00028', 'MEMBER', 30, '2026-05-04', NULL),
    -- ANPHAT: chưa bắt đầu, PM và một người đã xếp sẵn
    (901, 'ANPHAT', 'NV00016', 'PM',     30, '2026-12-01', NULL),
    (902, 'ANPHAT', 'NV00025', 'MEMBER', 50, '2026-12-01', '2027-06-30'),
    -- WEBCTY: đã đóng, mọi người đã rời
    (1001, 'WEBCTY', 'NV00019', 'PM',     40, '2026-02-02', '2026-09-30'),
    (1002, 'WEBCTY', 'NV00021', 'MEMBER', 50, '2026-02-02', '2026-09-30'),
    (1003, 'WEBCTY', 'NV00027', 'MEMBER', 20, '2026-05-04', '2026-09-30')
) AS m(n, project, employee, role, percent, from_date, to_date)
JOIN projects p ON p.code = m.project
JOIN employees e ON e.employee_code = m.employee
ON CONFLICT DO NOTHING;

COMMIT;
