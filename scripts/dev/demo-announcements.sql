-- =====================================================================================================
-- Bài mẫu cho bảng tin nội bộ (announcement). CHỈ DÙNG Ở DB LOCAL.
--
-- Thứ tự chạy: demo-org.sql → demo-accounts.sql (Cường) → file này.
--   * DBeaver / IntelliJ: mở file, chọn kết nối DB local, Execute Script (Alt+X).
--   * psql:   psql -h localhost -U hrm -d hr_workforce -f scripts/dev/demo-announcements.sql
-- Chạy lại nhiều lần không lỗi (id cố định, đã có thì bỏ qua).
--
-- Sáu bài đủ để thử mọi trạng thái và đối tượng nhận, với demo văn phòng …d001 và phòng …d002:
--   1. Toàn công ty, ghim, chính sách (đã đăng)      4. Phòng ban demo (đã đăng)
--   2. Toàn công ty, sự kiện (đã đăng)               5. Văn phòng demo, bản nháp (chỉ HR thấy ở /announcements/manage)
--   3. Văn phòng demo, sức khỏe (đã đăng)            6. Toàn công ty, đã gỡ (không ai đọc được)
-- Người đăng là hr.company@demo.local nếu tài khoản này đã có (chưa có thì để trống, bài vẫn hiện).
-- Test: DemoAnnouncementsScriptTest.
-- =====================================================================================================

INSERT INTO announcements (id, title, content, category_id, status, pinned, audience_type, office_id, department_id,
                           published_at, published_by, removed_at)
SELECT v.id,
       v.title,
       v.content,
       -- Bốn loại có sẵn từ migration V20261115_2 (id cố định)
       CASE v.category
           WHEN 'POLICY' THEN '00000000-0000-0000-0000-00000000c001'::uuid
           WHEN 'EVENT' THEN '00000000-0000-0000-0000-00000000c002'::uuid
           WHEN 'HEALTH' THEN '00000000-0000-0000-0000-00000000c003'::uuid
           ELSE '00000000-0000-0000-0000-00000000c004'::uuid
           END,
       v.status,
       v.pinned,
       v.audience_type,
       v.office_id,
       v.department_id,
       CASE WHEN v.status IN ('PUBLISHED', 'REMOVED') THEN now() - v.age ELSE NULL END,
       CASE WHEN v.status IN ('PUBLISHED', 'REMOVED') THEN (SELECT u.id FROM users u WHERE u.email = 'hr.company@demo.local') END,
       CASE WHEN v.status = 'REMOVED' THEN now() - interval '1 day' ELSE NULL END
FROM (VALUES
          ('00000000-0000-0000-0000-0000000a0001'::uuid,
           'Đổi cách tính phép năm từ 01/01',
           E'Từ **01/01** phép năm được cộng theo tháng thay vì cộng một lần đầu năm.\n\n- Nhân viên mới vào giữa năm được cộng theo số tháng còn lại.\n- Phép chưa dùng hết được chuyển sang năm sau tối đa 5 ngày.\n\nChi tiết xem [quy định nghỉ phép](https://example.com/quy-dinh-nghi-phep). Có thắc mắc, liên hệ HR.',
           'POLICY', 'PUBLISHED', true, 'COMPANY', NULL::uuid, NULL::uuid, interval '3 days'),
          ('00000000-0000-0000-0000-0000000a0002'::uuid,
           'Du lịch công ty 2026',
           E'Công ty tổ chức chuyến du lịch **Đà Nẵng - Hội An** vào cuối tháng 12.\n\nHạn đăng ký: hết tuần này. Đăng ký với HR văn phòng của bạn.',
           'EVENT', 'PUBLISHED', false, 'COMPANY', NULL, NULL, interval '1 day'),
          ('00000000-0000-0000-0000-0000000a0003'::uuid,
           'Khám sức khỏe định kỳ',
           E'Văn phòng demo khám sức khỏe định kỳ vào **thứ Sáu tuần sau**.\n\n1. Nhịn ăn từ 22h hôm trước.\n2. Mang theo CCCD.\n3. Có mặt tại sảnh lúc 8h00.',
           'HEALTH', 'PUBLISHED', false, 'OFFICE', '00000000-0000-0000-0000-00000000d001'::uuid, NULL, interval '2 days'),
          ('00000000-0000-0000-0000-0000000a0004'::uuid,
           'Họp phòng thứ Hai',
           E'Phòng demo họp lúc 9h00 sáng thứ Hai để chốt kế hoạch quý.',
           'OTHER', 'PUBLISHED', false, 'DEPARTMENT', NULL, '00000000-0000-0000-0000-00000000d002'::uuid, interval '4 hours'),
          ('00000000-0000-0000-0000-0000000a0005'::uuid,
           'Lịch nghỉ lễ cuối năm',
           E'Bản nháp, chưa đăng: lịch nghỉ lễ cuối năm của văn phòng demo.',
           'OTHER', 'DRAFT', false, 'OFFICE', '00000000-0000-0000-0000-00000000d001'::uuid, NULL, interval '0 seconds'),
          ('00000000-0000-0000-0000-0000000a0006'::uuid,
           'Thông báo cũ đã gỡ',
           E'Bài này đã bị gỡ nên không ai đọc được.',
           'OTHER', 'REMOVED', false, 'COMPANY', NULL, NULL, interval '10 days')
     ) AS v(id, title, content, category, status, pinned, audience_type, office_id, department_id, age)
WHERE EXISTS (SELECT 1 FROM offices o WHERE o.id = '00000000-0000-0000-0000-00000000d001')
ON CONFLICT (id) DO NOTHING;
