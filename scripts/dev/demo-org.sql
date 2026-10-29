-- =====================================================================================================
-- Đơn vị tổ chức demo (1.3) với id cố định mà scripts/dev/demo-accounts.sql (Cường) đang tham chiếu. CHỈ DÙNG Ở DB LOCAL.
--
-- Cách chạy (sau khi app đã khởi động ít nhất một lần để Flyway tạo bảng):
--   * DBeaver / IntelliJ: mở file, chọn kết nối DB local, Execute Script (Alt+X).
--   * psql:   psql -h localhost -U hrm -d hr_workforce -f scripts/dev/demo-org.sql   (user / DB theo docker-compose.yml; đổi nếu khác)
-- Chạy lại nhiều lần không lỗi: id đã có thì bỏ qua (không ghi đè chỉnh sửa trên DB local).
-- Chạy TRƯỚC demo-accounts.sql: khi có khóa ngoại employees → offices / departments / teams / positions, hồ sơ demo
-- chỉ tạo được nếu các đơn vị dưới đây đã có.
--
--   office      00000000-0000-0000-0000-00000000d001   DEMO   Văn phòng demo
--   department  00000000-0000-0000-0000-00000000d002   DEMO   Phòng demo
--   position    00000000-0000-0000-0000-00000000d003   DEMO   Chức vụ demo
--   team        00000000-0000-0000-0000-00000000d004   DEMO   Team demo (thuộc phòng demo)
--
-- Trưởng team demo gán ở demo-org-leads.sql, chạy SAU demo-accounts.sql (cần hồ sơ Demo Manager): Demo Manager phải là
-- trưởng team demo (luật "role Manager = trưởng team hoặc trưởng phòng", modules/organization/README.md mục 4), nếu
-- không đội của họ rỗng.
-- Test: DemoOrgScriptTest (chạy script 2 lần).
-- =====================================================================================================

INSERT INTO offices (id, code, name, city, timezone)
VALUES ('00000000-0000-0000-0000-00000000d001', 'DEMO', 'Văn phòng demo', 'Hà Nội', 'Asia/Ho_Chi_Minh')
ON CONFLICT (id) DO NOTHING;

INSERT INTO departments (id, code, name)
VALUES ('00000000-0000-0000-0000-00000000d002', 'DEMO', 'Phòng demo')
ON CONFLICT (id) DO NOTHING;

INSERT INTO positions (id, code, name)
VALUES ('00000000-0000-0000-0000-00000000d003', 'DEMO', 'Chức vụ demo')
ON CONFLICT (id) DO NOTHING;

INSERT INTO teams (id, code, name, department_id)
VALUES ('00000000-0000-0000-0000-00000000d004', 'DEMO', 'Team demo', '00000000-0000-0000-0000-00000000d002')
ON CONFLICT (id) DO NOTHING;
