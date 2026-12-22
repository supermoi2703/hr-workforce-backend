-- C3 | Bổ sung ví dụ cho MỌI trạng thái của các luồng có nhiều trạng thái, để màn hình nào cũng có dữ liệu mà xem.
-- Thứ tự: demo-cloud.sql → demo-cloud-refresh.sql → file này (→ demo-cloud-kpi.sql nếu cần). Xem bảng trạng thái ở
-- README-demo-cloud.md mục "Ma trận trạng thái". Chỉ thêm dòng, chạy lại không nhân đôi (id cố định, ON CONFLICT DO NOTHING).
-- Chỉ dùng người của seed (tài khoản demo có sẵn), không đụng dòng của người dùng tự tạo.
-- ID có dạng 00000000-0000-0000-XXXX-…; XXXX:
-- f017 yêu cầu duyệt (chung với seed cũ), f018 bước duyệt, f019 người duyệt, f01a dòng thời gian duyệt,
-- f030 đơn phép, f031 đơn WFH, f032 OT, f033 đổi ca và lịch cá nhân, f034 phân bổ vào dự án, f035 điều chuyển,
-- f036 giải trình công, f037 sự cố chấm công, f038 quyết định HR, f039 điều chỉnh tay, f03a thay đổi sau chốt kỳ,
-- f03b phản hồi phiếu lương, f03c nhật ký mail phiếu, f03d bảng tin, f03e số dư phép, f040 sprint, f041 bình luận việc,
-- f042 dự án đào tạo, f043 thành viên dự án đào tạo, f044 lịch sự kiện.
-- Ngày mẫu tính theo "hôm nay" giờ Việt Nam lúc chạy lần đầu. Dòng đã có thì giữ nguyên, nên chạy lại không dời ngày.
--
-- DỌN: DELETE FROM approval_requests WHERE id::text LIKE '00000000-0000-0000-f017-%' (đã có ở khối A của demo-cloud.sql),
-- rồi xóa các bảng đơn theo tiền tố ở trên (leave_requests f030, remote_work_requests f031, overtime_requests f032,
-- employee_work_schedules + shift_change_requests f033, allocation_requests f034, employee_transfers f035).

BEGIN;

CREATE TEMP TABLE fill_clock ON COMMIT DROP AS
SELECT coalesce(NULL::date, current_date) AS today;

-- ===== Hàm trợ giúp (chỉ sống trong phiên này) =====
CREATE OR REPLACE FUNCTION pg_temp.sid(prefix text, n bigint) RETURNS uuid LANGUAGE sql IMMUTABLE AS
$$ SELECT ('00000000-0000-0000-' || prefix || '-' || lpad(n::text, 12, '0'))::uuid $$;

CREATE OR REPLACE FUNCTION pg_temp.emp(p_email text) RETURNS uuid LANGUAGE sql AS
$$ SELECT u.employee_id FROM users u WHERE u.email = p_email AND u.id::text LIKE '00000000-0000-0000-f002-%' $$;

CREATE OR REPLACE FUNCTION pg_temp.usr(p_employee uuid) RETURNS uuid LANGUAGE sql AS
$$ SELECT u.id FROM users u WHERE u.employee_id = p_employee AND u.status = 'ACTIVE' ORDER BY u.created_at LIMIT 1 $$;

-- Ngày làm việc (T2–T6) thứ |p_offset| trước (âm) hoặc sau (dương) hôm nay mà người này chưa có phép / WFH đang chờ hoặc đã duyệt.
CREATE OR REPLACE FUNCTION pg_temp.free_day(p_employee uuid, p_offset integer) RETURNS date LANGUAGE plpgsql AS $$
DECLARE
    d date := (SELECT today FROM fill_clock);
    step integer := CASE WHEN p_offset < 0 THEN -1 ELSE 1 END;
    n integer := abs(p_offset);
BEGIN
    LOOP
        d := d + step;
        IF extract(isodow FROM d) <= 5 THEN
            IF n > 1 THEN
                n := n - 1;
            ELSIF NOT EXISTS (SELECT 1 FROM leave_requests l WHERE l.employee_id = p_employee
                                AND l.status IN ('PENDING', 'APPROVED') AND d BETWEEN l.start_date AND l.end_date)
              AND NOT EXISTS (SELECT 1 FROM remote_work_requests r WHERE r.employee_id = p_employee
                                AND r.status IN ('PENDING', 'APPROVED') AND r.work_date = d)
              AND NOT EXISTS (SELECT 1 FROM overtime_requests o WHERE o.employee_id = p_employee AND o.work_date = d
                                AND o.status IN ('WAIT_EMPLOYEE', 'WAIT_APPROVAL', 'ACTIVE', 'SETTLED')) THEN
                RETURN d;
            END IF;
        END IF;
    END LOOP;
END $$;

-- Giờ địa phương (Việt Nam) của một ngày: d + giờ:phút.
CREATE OR REPLACE FUNCTION pg_temp.at(p_day date, p_time time) RETURNS timestamptz LANGUAGE sql IMMUTABLE AS
$$ SELECT (p_day + p_time) AT TIME ZONE 'Asia/Ho_Chi_Minh' $$;

-- Một yêu cầu duyệt một bước, ở trạng thái cuối bất kỳ. Dựng đủ yêu cầu, bước, người duyệt và dòng thời gian như bộ duyệt thật.
-- p_status: PENDING / APPROVED / REJECTED / WITHDRAWN. p_pre_approved: người gửi tự tính là đã duyệt (kiểu "Trưởng phòng + PM").
CREATE OR REPLACE FUNCTION pg_temp.fill_approval(
    p_type text, p_ref uuid, p_requester uuid, p_approver uuid, p_status text,
    p_submitted timestamptz, p_decided timestamptz, p_title text, p_summary text, p_comment text,
    p_step text DEFAULT 'Quản lý trực tiếp', p_rule text DEFAULT 'DIRECT_MANAGER', p_mode text DEFAULT 'ANY',
    p_specific uuid[] DEFAULT NULL, p_pre_approved boolean DEFAULT false, p_subject uuid DEFAULT NULL) RETURNS uuid LANGUAGE plpgsql AS $$
DECLARE
    rid uuid := ('00000000-0000-0000-f017-' || left(md5(p_ref::text || ':' || p_type), 12))::uuid;
    stid uuid := ('00000000-0000-0000-f018-' || left(md5(rid::text), 12))::uuid;
    requester_user uuid := pg_temp.usr(p_requester);
    approver_user uuid := pg_temp.usr(p_approver);
    done boolean := p_status <> 'PENDING';
    step_status text := CASE p_status WHEN 'PENDING' THEN 'IN_PROGRESS' WHEN 'WITHDRAWN' THEN 'CANCELLED' ELSE p_status END;
    decision text := CASE p_status WHEN 'WITHDRAWN' THEN 'NOT_REQUIRED' ELSE p_status END;
BEGIN
    IF requester_user IS NULL OR approver_user IS NULL THEN
        RAISE EXCEPTION 'Thiếu tài khoản cho % (người gửi %, người duyệt %)', p_type, p_requester, p_approver;
    END IF;
    IF EXISTS (SELECT 1 FROM approval_requests WHERE id = rid) THEN
        RETURN rid;
    END IF;
    INSERT INTO approval_requests (id, type, ref_id, requester_user_id, requester_employee_id, office_id, title, summary,
                                   status, current_step_no, submitted_at, completed_at, subject_employee_id)
    SELECT rid, p_type, p_ref, requester_user, p_requester, e.office_id, p_title, p_summary, p_status, 1, p_submitted,
           CASE WHEN done THEN p_decided END, coalesce(p_subject, p_requester)
    FROM employees e WHERE e.id = p_requester;
    INSERT INTO approval_steps (id, request_id, step_no, name, rule, mode, requester_counts_as_approval,
                                specific_employee_ids, status, started_at, completed_at)
    VALUES (stid, rid, 1, p_step, p_rule, p_mode, p_pre_approved, p_specific, step_status, p_submitted,
            CASE WHEN done THEN p_decided END);
    INSERT INTO approval_step_approvers (id, step_id, approver_user_id, approver_employee_id, decision, assignment,
                                         comment, decided_at)
    VALUES (('00000000-0000-0000-f019-' || left(md5(stid::text || 'a'), 12))::uuid, stid, approver_user, p_approver,
            decision, 'RULE', CASE WHEN p_status IN ('APPROVED', 'REJECTED') THEN p_comment END,
            CASE WHEN p_status IN ('APPROVED', 'REJECTED') THEN p_decided END);
    IF p_pre_approved THEN
        INSERT INTO approval_step_approvers (id, step_id, approver_user_id, approver_employee_id, decision, assignment,
                                             decided_at)
        VALUES (('00000000-0000-0000-f019-' || left(md5(stid::text || 'p'), 12))::uuid, stid, requester_user,
                p_requester, 'APPROVED', 'REQUESTER_PRE_APPROVED', p_submitted);
    END IF;
    INSERT INTO approval_history (id, request_id, step_no, action, actor_user_id, comment, metadata, created_at)
    SELECT ('00000000-0000-0000-f01a-' || left(md5(rid::text || h.seq), 12))::uuid, rid, h.step_no, h.action,
           h.actor, h.comment, h.metadata::jsonb, h.at
    FROM (VALUES
        (1, NULL::integer, 'SUBMITTED', requester_user, p_summary, '{"steps":1}', p_submitted, true),
        (2, 1, 'STEP_STARTED', NULL::uuid, NULL, jsonb_build_object('name', p_step, 'rule', p_rule, 'mode', p_mode)::text,
         p_submitted, true),
        (3, 1, 'APPROVED', requester_user, NULL, '{"assignment":"REQUESTER_PRE_APPROVED"}', p_submitted, p_pre_approved),
        (4, 1, p_status, CASE WHEN p_status = 'WITHDRAWN' THEN requester_user ELSE approver_user END, p_comment,
         CASE WHEN p_status = 'WITHDRAWN' THEN '{}' ELSE '{"assignment":"RULE"}' END, p_decided,
         p_status IN ('APPROVED', 'REJECTED', 'WITHDRAWN')),
        (5, 1, 'STEP_COMPLETED', NULL::uuid, NULL, '{}', p_decided, p_status IN ('APPROVED', 'REJECTED')),
        (6, NULL::integer, 'COMPLETED', CASE WHEN p_status = 'WITHDRAWN' THEN requester_user ELSE approver_user END,
         NULL, jsonb_build_object('status', p_status)::text, p_decided, done)
    ) AS h(seq, step_no, action, actor, comment, metadata, at, include)
    WHERE h.include;
    RETURN rid;
END $$;

-- ===== 1. Nghỉ phép: REJECTED, CANCELLED và ba kết quả của yêu cầu hủy đơn đã duyệt =====
-- WITHDRAWN (#6) là đơn đang chờ mà chính người gửi rút lại. Yêu cầu hủy là một yêu cầu duyệt riêng (LEAVE_CANCEL) trên cùng đơn:
-- duyệt → đơn CANCELLED; từ chối / rút → đơn vẫn APPROVED, chỉ cancel_status ghi lại kết quả; đang chờ → cancel_status PENDING.
DO $$
DECLARE
    r record; emp uuid; mgr uuid; d date; lid uuid; today date := (SELECT today FROM fill_clock);
    sub date; main_status text; who text;
BEGIN
    FOR r IN SELECT * FROM (VALUES
        (1, 'employee2.hn@demo.local', 'manager.hn@demo.local', 'REJECTED', NULL::text, NULL::text,
         'Đi công chứng giấy tờ nhà', 'Trùng đợt nghiệm thu, vui lòng dời sang tuần sau', -12),
        (2, 'employee1.hcm@demo.local', 'manager.hcm@demo.local', 'CANCELLED', 'APPROVED',
         'Việc gia đình đã được sắp xếp xong', NULL, 'Đồng ý hủy', 5),
        (3, 'employee1.dn@demo.local', 'manager.dn@demo.local', 'APPROVED', 'REJECTED',
         'Đổi kế hoạch cá nhân', NULL, 'Đã chốt người trực thay, không hủy được', 8),
        (4, 'employee2.dn@demo.local', 'manager.dn@demo.local', 'APPROVED', 'PENDING',
         'Hoãn chuyến đi vì thời tiết', NULL, NULL, 9),
        (5, 'employee2.hcm@demo.local', 'manager.hcm@demo.local', 'APPROVED', 'WITHDRAWN',
         'Tự rút yêu cầu hủy vì vẫn đi được', NULL, NULL, 7),
        (6, 'employee1.hn@demo.local', 'manager.hn@demo.local', 'WITHDRAWN', NULL,
         NULL, NULL, NULL, 4)
    ) AS v(n, email, mgr, status, cancel_status, cancel_reason, comment_or_reason, comment, day_offset)
    LOOP
        emp := pg_temp.emp(r.email); mgr := pg_temp.emp(r.mgr);
        d := pg_temp.free_day(emp, r.day_offset); lid := pg_temp.sid('f030', r.n);
        sub := CASE WHEN d < today THEN d - 3 ELSE today - 6 END;
        who := (SELECT full_name FROM employees WHERE id = emp);
        main_status := CASE WHEN r.status IN ('REJECTED', 'WITHDRAWN') THEN r.status ELSE 'APPROVED' END;
        -- #2 là phép năm (trừ ngày phép) để thấy hủy được duyệt thì ngày phép được hoàn lại (REFUND).
        INSERT INTO leave_requests (id, employee_id, leave_type_code, start_date, end_date, part, days, reason,
                                    short_notice, status, decided_at, cancel_status, cancel_reason, created_at)
        VALUES (lid, emp, CASE WHEN r.n = 2 THEN 'ANNUAL' ELSE 'PERSONAL_PAID' END, d, d, 'FULL_DAY', 1,
                CASE WHEN r.status = 'REJECTED' THEN r.comment_or_reason ELSE 'Việc cá nhân' END, false, r.status,
                pg_temp.at(sub + 1, '15:00'), r.cancel_status, r.cancel_reason, pg_temp.at(sub, '09:00'))
        ON CONFLICT DO NOTHING;
        IF r.n = 2 THEN
            INSERT INTO leave_balance_entries (id, employee_id, leave_year, kind, days, request_id, note, created_at)
            VALUES (pg_temp.sid('f03e', 1), emp, extract(year FROM d)::integer, 'DEDUCT', -1, lid,
                    'Trừ phép năm khi đơn được duyệt', pg_temp.at(sub + 1, '15:00')),
                   (pg_temp.sid('f03e', 2), emp, extract(year FROM d)::integer, 'REFUND', 1, lid,
                    'Hoàn phép năm khi hủy đơn được duyệt', pg_temp.at(today - 1, '11:00'))
            ON CONFLICT DO NOTHING;
        END IF;
        PERFORM pg_temp.fill_approval('LEAVE', lid, emp, mgr, main_status, pg_temp.at(sub, '09:00'),
            pg_temp.at(sub + 1, '15:00'), who || CASE WHEN r.n = 2 THEN ' · Nghỉ phép năm ' ELSE ' · Việc riêng có lương ' END || to_char(d, 'DD/MM/YYYY'),
            CASE WHEN r.status = 'REJECTED' THEN r.comment_or_reason ELSE 'Việc cá nhân' END,
            CASE WHEN r.status = 'REJECTED' THEN r.comment END);
        IF r.cancel_status IS NOT NULL THEN
            PERFORM pg_temp.fill_approval('LEAVE_CANCEL', lid, emp, mgr, r.cancel_status,
                pg_temp.at(today - 2, '10:00'), pg_temp.at(today - 1, '11:00'),
                who || ' · Hủy phép ' || to_char(d, 'DD/MM/YYYY'), r.cancel_reason, r.comment);
        END IF;
    END LOOP;
END $$;

-- ===== 2. Làm việc từ xa (WFH): REJECTED, CANCELLED và ba kết quả của yêu cầu hủy =====
DO $$
DECLARE
    r record; emp uuid; mgr uuid; d date; wid uuid; today date := (SELECT today FROM fill_clock);
    sub date; main_status text; who text;
BEGIN
    FOR r IN SELECT * FROM (VALUES
        (1, 'employee1.hn@demo.local', 'manager.hn@demo.local', 'REJECTED', NULL::text, NULL::text,
         'PERSONAL_TRAVEL', 'Về quê dự đám cưới, cần làm từ xa một ngày', 'Ngày này có buổi họp trực tiếp với khách', -10),
        (2, 'employee2.hn@demo.local', 'manager.hn@demo.local', 'CANCELLED', 'APPROVED',
         'Người nhà đã khỏe, vào văn phòng làm việc', 'FAMILY', 'Chăm người nhà ốm, vẫn online đủ giờ', 'Đồng ý hủy', 6),
        (3, 'employee1.hcm@demo.local', 'manager.hcm@demo.local', 'APPROVED', 'REJECTED',
         'Đổi lịch khám nên xin hủy làm từ xa', 'HEALTH', 'Khám sức khỏe buổi sáng, làm từ xa buổi còn lại',
         'Cần có mặt tại văn phòng cho buổi demo', 10),
        (4, 'employee2.hcm@demo.local', 'manager.hcm@demo.local', 'APPROVED', 'PENDING',
         'Con đã khỏi bệnh, vào văn phòng bình thường', 'FAMILY', 'Đưa con đi tiêm phòng', NULL, 11),
        (5, 'employee1.dn@demo.local', 'manager.dn@demo.local', 'APPROVED', 'WITHDRAWN',
         'Tự rút yêu cầu hủy vì vẫn cần làm từ xa', 'OFFICE_INCIDENT', 'Văn phòng cúp điện theo lịch', NULL, 12),
        (6, 'employee2.dn@demo.local', 'manager.dn@demo.local', 'WITHDRAWN', NULL,
         NULL, 'PERSONAL_TRAVEL', 'Xin làm từ xa khi đi công tác ngắn, sau đó tự rút vì đổi lịch', NULL, 5)
    ) AS v(n, email, mgr, status, cancel_status, cancel_reason, reason_code, detail, comment, day_offset)
    LOOP
        emp := pg_temp.emp(r.email); mgr := pg_temp.emp(r.mgr);
        d := pg_temp.free_day(emp, r.day_offset); wid := pg_temp.sid('f031', r.n);
        sub := CASE WHEN d < today THEN d - 3 ELSE today - 6 END;
        who := (SELECT full_name FROM employees WHERE id = emp);
        main_status := CASE WHEN r.status IN ('REJECTED', 'WITHDRAWN') THEN r.status ELSE 'APPROVED' END;
        INSERT INTO remote_work_requests (id, employee_id, work_date, part, reason_code, detail, short_notice, status,
                                          decided_at, cancel_status, cancel_reason, created_at)
        VALUES (wid, emp, d, 'FULL_DAY', r.reason_code, r.detail, false, r.status, pg_temp.at(sub + 1, '15:00'),
                r.cancel_status, r.cancel_reason, pg_temp.at(sub, '09:00'))
        ON CONFLICT DO NOTHING;
        PERFORM pg_temp.fill_approval('WFH', wid, emp, mgr, main_status, pg_temp.at(sub, '09:00'),
            pg_temp.at(sub + 1, '15:00'), who || ' · Làm từ xa ' || to_char(d, 'DD/MM/YYYY'), r.detail,
            CASE WHEN r.status = 'REJECTED' THEN r.comment END);
        IF r.cancel_status IS NOT NULL THEN
            PERFORM pg_temp.fill_approval('WFH_CANCEL', wid, emp, mgr, r.cancel_status,
                pg_temp.at(today - 2, '10:00'), pg_temp.at(today - 1, '11:00'),
                who || ' · Hủy làm từ xa ' || to_char(d, 'DD/MM/YYYY'), r.cancel_reason, r.comment);
        END IF;
    END LOOP;
END $$;

-- ===== 3. Đổi giờ làm riêng: APPROVED (kèm lịch riêng có hiệu lực) và REJECTED =====
-- PENDING và WITHDRAWN cũng thêm ở đây vì seed gốc không có. Duyệt xong thì ghi thêm employee_work_schedules (request_id trỏ về đơn), từ chối thì không.
DO $$
DECLARE
    r record; emp uuid; mgr uuid; sid uuid; today date := (SELECT today FROM fill_clock);
    sub date; eff date; who text;
BEGIN
    FOR r IN SELECT * FROM (VALUES
        (1, 'employee1.hn@demo.local', 'manager.hn@demo.local', 'APPROVED', time '09:00',
         'Đưa con đi học buổi sáng, xin vào làm từ 09:00 và ra muộn tương ứng', 'Đồng ý, nhớ báo lại khi họp sớm'),
        (2, 'employee2.hcm@demo.local', 'manager.hcm@demo.local', 'REJECTED', time '10:00',
         'Muốn vào làm từ 10:00 để tránh giờ cao điểm', 'Đội đang có họp giao ban đầu giờ, chưa dời được'),
        (3, 'employee2.hn@demo.local', 'manager.hn@demo.local', 'PENDING', time '08:30',
         'Xin vào làm từ 08:30 để về sớm đón con', NULL),
        (4, 'employee1.dn@demo.local', 'manager.dn@demo.local', 'WITHDRAWN', time '09:30',
         'Xin vào muộn nửa tiếng, sau đó tự rút vì đổi lịch học', NULL)
    ) AS v(n, email, mgr, status, start_time, reason, comment)
    LOOP
        emp := pg_temp.emp(r.email); mgr := pg_temp.emp(r.mgr); sid := pg_temp.sid('f033', r.n);
        sub := today - 9; eff := date_trunc('week', today)::date + 14;
        who := (SELECT full_name FROM employees WHERE id = emp);
        INSERT INTO shift_change_requests (id, employee_id, start_time, reason, status, effective_from, decided_at, created_at)
        VALUES (sid, emp, r.start_time, r.reason, r.status, CASE WHEN r.status = 'APPROVED' THEN eff END,
                CASE WHEN r.status <> 'PENDING' THEN pg_temp.at(sub + 1, '14:00') END, pg_temp.at(sub, '09:00'))
        ON CONFLICT DO NOTHING;
        IF r.status = 'APPROVED' THEN
            INSERT INTO employee_work_schedules (id, employee_id, office_id, start_time, effective_from, request_id)
            SELECT pg_temp.sid('f033', 100 + r.n), emp, e.office_id, r.start_time, eff, sid
            FROM employees e WHERE e.id = emp
            ON CONFLICT DO NOTHING;
        END IF;
        PERFORM pg_temp.fill_approval('SHIFT_CHANGE', sid, emp, mgr, r.status, pg_temp.at(sub, '09:00'),
            pg_temp.at(sub + 1, '14:00'), who || ' · Đổi giờ vào làm ' || to_char(r.start_time, 'HH24:MI'), r.reason,
            r.comment);
    END LOOP;
END $$;

-- ===== 4. Đề xuất phân bổ vào dự án (CLVINAPAY): PENDING, REJECTED, WITHDRAWN =====
-- Bên tạo (PM) coi như đã đồng ý; còn chờ trưởng phòng của người được phân bổ. Duyệt xong mới ghi project_members.
DO $$
DECLARE
    r record; emp uuid; pm uuid; head uuid; proj uuid; aid uuid; today date := (SELECT today FROM fill_clock);
    sub date; who text; pm_name text;
BEGIN
    SELECT p.id, m.employee_id INTO proj, pm
    FROM projects p JOIN project_members m ON m.project_id = p.id AND m.role = 'PM' AND m.to_date IS NULL
    WHERE p.code = 'CLVINAPAY';
    IF proj IS NULL THEN
        RAISE NOTICE 'Không có dự án CLVINAPAY, bỏ qua phân bổ';
        RETURN;
    END IF;
    pm_name := (SELECT full_name FROM employees WHERE id = pm);
    FOR r IN SELECT * FROM (VALUES
        (1, 'employee1.hn@demo.local', 'PENDING', 30, 'Developer cho module đối soát giao dịch', NULL::text, 2),
        (2, 'employee2.hn@demo.local', 'REJECTED', 40, 'Tester bổ sung cho đợt nghiệm thu',
         'Người này đang đủ tải ở dự án khác, xin dời sang quý sau', 5),
        (3, 'employee1.hcm@demo.local', 'WITHDRAWN', 20, 'Hỗ trợ tích hợp cổng thanh toán', NULL, 4),
        (4, 'employee2.hcm@demo.local', 'APPROVED', 25, 'Hỗ trợ kiểm thử tích hợp', 'Đồng ý', 12)
    ) AS v(n, email, status, percent, note, comment, age)
    LOOP
        emp := pg_temp.emp(r.email);
        head := (SELECT d.head_employee_id FROM employees e JOIN departments d ON d.id = e.department_id WHERE e.id = emp);
        aid := pg_temp.sid('f034', r.n); sub := today - r.age;
        who := (SELECT full_name FROM employees WHERE id = emp);
        IF head IS NULL OR head = emp OR pm IS NULL THEN
            RAISE NOTICE 'Bỏ qua phân bổ % (thiếu trưởng phòng hoặc PM)', r.n;
            CONTINUE;
        END IF;
        INSERT INTO allocation_requests (id, project_id, employee_id, percent, from_date, to_date, note, status,
                                         requested_by_employee_id, approval_request_id, decided_at, created_at)
        VALUES (aid, proj, emp, r.percent, CASE WHEN r.status = 'APPROVED' THEN today - 7 ELSE today + 14 END,
                CASE WHEN r.status = 'APPROVED' THEN today + 60 ELSE today + 14 + 60 END, r.note, r.status, pm,
                ('00000000-0000-0000-f017-' || left(md5(aid::text || ':ALLOCATION'), 12))::uuid,
                CASE WHEN r.status <> 'PENDING' THEN pg_temp.at(sub + 1, '16:00') END, pg_temp.at(sub, '10:00'))
        ON CONFLICT DO NOTHING;
        -- Duyệt xong mới có dòng thành viên dự án với đúng % và khoảng ngày của đề xuất.
        IF r.status = 'APPROVED' THEN
            INSERT INTO project_members (id, project_id, employee_id, role, allocation_percent, from_date, to_date)
            VALUES (pg_temp.sid('f034', 100 + r.n), proj, emp, 'MEMBER', r.percent, today - 7, today + 60)
            ON CONFLICT DO NOTHING;
        END IF;
        PERFORM pg_temp.fill_approval('ALLOCATION', aid, pm, head, r.status, pg_temp.at(sub, '10:00'),
            pg_temp.at(sub + 1, '16:00'), 'Phân bổ ' || who || ' vào CLVINAPAY ' || r.percent || '%', r.note, r.comment,
            'Trưởng phòng + PM', 'SPECIFIC', 'ALL', ARRAY[head, pm], true, emp);
    END LOOP;
END $$;

-- ===== 5. Làm thêm giờ (OT): các tổ hợp loại / trạng thái còn thiếu =====
-- Có sẵn: ASSIGNED/WAIT_EMPLOYEE, CLAIMED/WAIT_APPROVAL, CLAIMED/SETTLED.
-- ASSIGNED (PM giao, nhân viên trả lời, không qua bộ duyệt): ACTIVE, SETTLED, REJECTED, CANCELLED (PM hủy), EXPIRED.
-- CLAIMED (nhân viên khai, PM duyệt qua bộ duyệt OVERTIME): REJECTED, CANCELLED (nhân viên rút).
DO $$
DECLARE
    r record; emp uuid; pm uuid; proj uuid; oid uuid; d date; st timestamptz; en timestamptz;
    today date := (SELECT today FROM fill_clock); who text; sub date;
BEGIN
    FOR r IN SELECT * FROM (VALUES
        (1, 'employee1.hn@demo.local',  'ASSIGNED', 'ACTIVE',    NULL::text, NULL::text,        'PM giao, nhân viên đã đồng ý',  3),
        (2, 'employee2.dn@demo.local',  'ASSIGNED', 'SETTLED',   NULL, NULL,                    'Đã làm xong, đã chốt phút',     -8),
        (3, 'employee1.hcm@demo.local', 'ASSIGNED', 'REJECTED',  NULL, 'Tối nay tôi có lịch học, xin phép không nhận', 'Nhân viên từ chối',  4),
        (4, 'employee2.hcm@demo.local', 'ASSIGNED', 'CANCELLED', 'PM_CANCELLED', 'Dời đợt bàn giao nên không cần làm thêm', 'PM hủy', 5),
        (5, 'employee1.dn@demo.local',  'ASSIGNED', 'EXPIRED',   NULL, NULL,                    'Quá hạn không trả lời',         -4),
        (6, 'employee2.dn@demo.local',  'CLAIMED',  'REJECTED',  NULL, 'Phần việc này nằm trong giờ hành chính, không tính làm thêm', 'PM từ chối', -6),
        (7, 'hr.hn@demo.local',         'CLAIMED',  'CANCELLED', 'WITHDRAWN', NULL,             'Nhân viên tự rút',              -5)
    ) AS v(n, email, kind, status, close_reason, response_note, reason, day_offset)
    LOOP
        emp := pg_temp.emp(r.email);
        SELECT m.project_id INTO proj FROM project_members m
        WHERE m.employee_id = emp AND m.to_date IS NULL AND m.role <> 'PM' ORDER BY m.created_at LIMIT 1;
        SELECT m.employee_id INTO pm FROM project_members m
        WHERE m.project_id = proj AND m.role = 'PM' AND m.to_date IS NULL LIMIT 1;
        IF proj IS NULL OR pm IS NULL OR pm = emp THEN
            RAISE NOTICE 'Bỏ qua OT % (% chưa thuộc dự án nào có PM khác)', r.n, r.email;
            CONTINUE;
        END IF;
        d := pg_temp.free_day(emp, r.day_offset); oid := pg_temp.sid('f032', r.n);
        st := pg_temp.at(d, '18:00'); en := pg_temp.at(d, '20:00'); sub := least(d, today) - 1;
        who := (SELECT full_name FROM employees WHERE id = emp);
        INSERT INTO overtime_requests (id, employee_id, project_id, work_date, start_at, end_at, kind, status, reason,
                                       requested_by_employee_id, approval_request_id, responded_at, response_note,
                                       close_reason, paid_minutes_normal, day_type, settled_at, created_at)
        VALUES (oid, emp, proj, d, st, en, r.kind, r.status, r.reason,
                CASE WHEN r.kind = 'ASSIGNED' THEN pm ELSE emp END,
                CASE WHEN r.kind = 'CLAIMED' THEN ('00000000-0000-0000-f017-' || left(md5(oid::text || ':OVERTIME'), 12))::uuid END,
                CASE WHEN r.status <> 'WAIT_EMPLOYEE' THEN pg_temp.at(sub, '16:00') END, r.response_note, r.close_reason,
                CASE WHEN r.status = 'SETTLED' THEN 120 ELSE 0 END, 'WORKING_DAY',
                CASE WHEN r.status = 'SETTLED' THEN en + interval '1 hour' END, pg_temp.at(sub - 1, '17:00'))
        ON CONFLICT DO NOTHING;
        IF r.kind = 'CLAIMED' THEN
            PERFORM pg_temp.fill_approval('OVERTIME', oid, emp, pm,
                CASE WHEN r.status = 'REJECTED' THEN 'REJECTED' ELSE 'WITHDRAWN' END,
                pg_temp.at(sub - 1, '17:00'), pg_temp.at(sub, '16:00'),
                who || ' · Làm thêm giờ ' || to_char(d, 'DD/MM/YYYY') || ' 18:00–20:00', r.reason, r.response_note,
                'PM dự án', 'SPECIFIC', 'ANY', ARRAY[pm]);
        END IF;
    END LOOP;
END $$;

-- ===== 6. Điều chuyển nhân sự: đủ 6 trạng thái =====
-- Chỉ đổi đội trong cùng phòng (người đề xuất hr.hn, người duyệt hr.approver). APPROVED chờ tới ngày hiệu lực,
-- APPLIED là dòng lịch sử công tác (to_* = đúng hồ sơ hiện tại). Mỗi người chỉ một đề xuất đang chạy (PENDING / APPROVED), còn WITHDRAWN / CANCELLED là lịch sử nên dùng lại người của #1, #2.
DO $$
DECLARE
    r record; emp uuid; hr uuid; approver uuid; tid uuid; e employees%ROWTYPE; to_team uuid; st text; eff date; sub date;
    today date := (SELECT today FROM fill_clock); who text;
BEGIN
    hr := pg_temp.emp('hr.hn@demo.local'); approver := pg_temp.emp('hr.approver@demo.local');
    FOR r IN SELECT * FROM (VALUES
        (1, 'employee1.hn@demo.local', 'PENDING',   25,  3, NULL::text, 'Chuyển sang đội phát triển mới để cân bằng nhân sự'),
        (2, 'employee2.hn@demo.local', 'APPROVED',  25,  6, NULL, 'Đã duyệt, chờ tới ngày hiệu lực'),
        (3, 'employee1.dn@demo.local', 'APPLIED',  -20, 30, NULL, 'Điều chuyển đội theo định hướng quý IV'),
        (4, 'pm.hn@demo.local',        'REJECTED',  20,  8, 'Dự án đang cần giữ nguyên đội cho đợt nghiệm thu', 'Đề xuất đổi đội'),
        (5, 'employee1.hn@demo.local', 'WITHDRAWN', 15,  7, NULL, 'Người đề xuất rút lại'),
        (6, 'employee2.hn@demo.local', 'CANCELLED', 12, 10, 'Hủy vì nhân sự nghỉ việc trước ngày hiệu lực', 'Đề xuất đổi đội')
    ) AS v(n, email, status, eff_offset, age, comment, reason)
    LOOP
        emp := pg_temp.emp(r.email);
        SELECT * INTO e FROM employees x WHERE x.id = emp;
        IF NOT FOUND THEN RAISE NOTICE 'Bỏ qua điều chuyển % (không có %)', r.n, r.email; CONTINUE; END IF;
        -- đội khác trong cùng phòng, ưu tiên đội có tên nhỏ nhất khác đội hiện tại
        SELECT t.id INTO to_team FROM teams t
        WHERE t.department_id = e.department_id AND t.id IS DISTINCT FROM e.team_id ORDER BY t.name LIMIT 1;
        IF to_team IS NULL THEN RAISE NOTICE 'Bỏ qua điều chuyển % (phòng chỉ có một đội)', r.n; CONTINUE; END IF;
        tid := pg_temp.sid('f035', r.n); sub := today - r.age; eff := today + r.eff_offset;
        who := e.full_name;
        INSERT INTO employee_transfers (id, employee_id, from_office_id, from_department_id, from_team_id,
                                        from_position_id, to_office_id, to_department_id, to_team_id, to_position_id,
                                        effective_date, reason, status, applied_on, cancel_reason, created_at)
        VALUES (tid, emp, e.office_id, e.department_id,
                CASE WHEN r.status = 'APPLIED' THEN to_team ELSE e.team_id END, e.position_id,
                e.office_id, e.department_id, CASE WHEN r.status = 'APPLIED' THEN e.team_id ELSE to_team END,
                e.position_id, eff, r.reason, r.status, CASE WHEN r.status = 'APPLIED' THEN eff END,
                CASE WHEN r.status = 'CANCELLED' THEN r.comment END, pg_temp.at(sub, '09:00'))
        ON CONFLICT DO NOTHING;
        IF r.status <> 'CANCELLED' THEN
            PERFORM pg_temp.fill_approval('TRANSFER', tid, hr, approver,
                CASE r.status WHEN 'APPLIED' THEN 'APPROVED' WHEN 'APPROVED' THEN 'APPROVED' ELSE r.status END,
                pg_temp.at(sub, '09:00'), pg_temp.at(sub + 1, '10:00'), who || ' · Đổi đội ' || to_char(eff, 'DD/MM/YYYY'),
                r.reason, CASE WHEN r.status = 'REJECTED' THEN r.comment END, 'HR công ty', 'SPECIFIC', 'ANY',
                ARRAY[approver], false, emp);
        END IF;
    END LOOP;
END $$;

-- ===== 7. Chấm công: giải trình, quyết định của HR, sự cố, điều chỉnh tay, thay đổi sau chốt kỳ =====
-- Ngày mẫu lấy trong kỳ công đang mở (tối đa 28 ngày gần đây), ưu tiên ngày đi trễ / thiếu giờ ra. Mỗi mẫu có id cố định
-- (f036 giải trình, f037 sự cố, f038 quyết định HR, f039 điều chỉnh tay, f03a thay đổi sau chốt): có rồi thì bỏ qua.
CREATE OR REPLACE FUNCTION pg_temp.pick_day(p_employee uuid, p_skip integer) RETURNS date LANGUAGE sql AS $$
    SELECT t.work_date FROM timesheet_days t
    JOIN timesheet_periods tp ON tp.period_month = date_trunc('month', t.work_date)::date AND tp.status = 'OPEN'
    WHERE t.employee_id = p_employee AND t.work_date < (SELECT today FROM fill_clock)
      AND t.work_date >= (SELECT today FROM fill_clock) - 28
      AND t.status IN ('WORK', 'LATE', 'EARLY', 'LATE_EARLY', 'MISSING_OUT')
      AND t.decision_id IS NULL AND t.incident_id IS NULL AND t.current_adjustment_id IS NULL
      AND NOT EXISTS (SELECT 1 FROM attendance_explanations x WHERE x.employee_id = t.employee_id AND x.work_date = t.work_date)
    ORDER BY (t.status = 'WORK'), t.work_date DESC
    OFFSET p_skip LIMIT 1
$$;

-- Giải trình công: một yêu cầu ATTENDANCE_EXPLANATION (một bước, quản lý trực tiếp duyệt). Duyệt xong trong kỳ đang mở
-- thì ngày công được tính lại (nguồn EXPLANATION); duyệt sau khi kỳ đã chốt thì chỉ ghi thay đổi trễ cho lương kỳ sau.
DO $$
DECLARE
    r record; emp uuid; mgr uuid; d date; xid uuid; today date := (SELECT today FROM fill_clock); sub date; who text;
    locked_period uuid; locked_month date; aid uuid;
BEGIN
    SELECT id, period_month INTO locked_period, locked_month FROM timesheet_periods
    WHERE status = 'LOCKED' ORDER BY period_month DESC LIMIT 1;
    FOR r IN SELECT * FROM (VALUES
        (1, 'employee1.hcm@demo.local', 'manager.hcm@demo.local', 'PENDING',   0, 'Quên mang thẻ, đã báo bảo vệ mở cửa lúc 8:25', NULL::text),
        (2, 'employee2.hcm@demo.local', 'manager.hcm@demo.local', 'APPROVED',  0, 'Kẹt xe do sự cố cầu, đã nhắn quản lý từ sáng', 'Đã xác nhận với bảo vệ'),
        (3, 'employee1.dn@demo.local',  'manager.dn@demo.local',  'REJECTED',  0, 'Quên chấm công lúc ra về', 'Không có bằng chứng ở lại làm việc'),
        (4, 'employee2.dn@demo.local',  'manager.dn@demo.local',  'WITHDRAWN', 0, 'Xin giải trình nhầm ngày, sẽ gửi lại', NULL),
        (5, 'pm.hcm@demo.local',        'manager.hcm@demo.local', 'APPROVED', -1, 'Đi gặp khách ngoài văn phòng cả buổi sáng', 'Đồng ý, ghi vào kỳ lương sau')
    ) AS v(n, email, mgr, status, skip, reason, comment)
    LOOP
        emp := pg_temp.emp(r.email); mgr := pg_temp.emp(r.mgr); xid := pg_temp.sid('f036', r.n);
        IF EXISTS (SELECT 1 FROM attendance_explanations WHERE id = xid) THEN CONTINUE; END IF;
        IF r.skip = -1 THEN
            -- sau chốt kỳ: chọn một ngày làm việc trong kỳ đã khóa gần nhất
            IF locked_period IS NULL THEN RAISE NOTICE 'Chưa có kỳ công đã khóa, bỏ qua giải trình sau chốt'; CONTINUE; END IF;
            SELECT t.work_date INTO d FROM timesheet_days t WHERE t.employee_id = emp
              AND t.work_date >= locked_month AND t.work_date < (locked_month + interval '1 month')::date
              AND t.status IN ('WORK', 'LATE', 'MISSING_OUT') ORDER BY t.work_date DESC LIMIT 1;
        ELSE
            d := pg_temp.pick_day(emp, r.skip);
        END IF;
        IF d IS NULL THEN RAISE NOTICE 'Bỏ qua giải trình % (% chưa có ngày công phù hợp)', r.n, r.email; CONTINUE; END IF;
        sub := least(d, today - 1); who := (SELECT full_name FROM employees WHERE id = emp);
        -- Yêu cầu duyệt phải có trước vì giải trình trỏ khóa ngoại tới nó.
        aid := pg_temp.fill_approval('ATTENDANCE_EXPLANATION', xid, emp, mgr, r.status, pg_temp.at(sub, '09:00'),
            pg_temp.at(sub + 1, '10:00'), who || ' · Giải trình công ' || to_char(d, 'DD/MM/YYYY'), r.reason, r.comment);
        INSERT INTO attendance_explanations (id, employee_id, work_date, claimed_in, claimed_out, reason, status,
                                             approval_request_id, applied_as, created_at)
        VALUES (xid, emp, d, pg_temp.at(d, '08:25'), pg_temp.at(d, '17:35'), r.reason, r.status, aid,
                CASE WHEN r.status = 'APPROVED' THEN CASE WHEN r.skip = -1 THEN 'ADJUST_NEXT_PERIOD' ELSE 'RECOMPUTED' END END,
                pg_temp.at(sub, '09:00'));
        IF r.status = 'APPROVED' AND r.skip <> -1 THEN
            UPDATE timesheet_days SET status = 'WORK', late_minutes = 0, early_minutes = 0, paid_units = 1,
                   paid_units_source = 'EXPLANATION', needs_review = false, updated_at = now()
            WHERE employee_id = emp AND work_date = d;
        ELSIF r.status = 'APPROVED' THEN
            INSERT INTO timesheet_late_changes (id, employee_id, work_date, period_id, source, ref_type, ref_id,
                                                proposed_paid_units, reason, created_at)
            VALUES (pg_temp.sid('f03a', r.n), emp, d, locked_period, 'EXPLANATION_APPROVED', 'ATTENDANCE_EXPLANATION',
                    xid, 1, 'Giải trình được duyệt sau khi kỳ công đã chốt', pg_temp.at(sub + 1, '10:00'))
            ON CONFLICT DO NOTHING;
        END IF;
    END LOOP;
    -- Thay đổi sau chốt do HR đề nghị (không qua giải trình).
    IF locked_period IS NOT NULL THEN
        emp := pg_temp.emp('employee1.hcm@demo.local');
        SELECT t.work_date INTO d FROM timesheet_days t WHERE t.employee_id = emp
          AND t.work_date >= locked_month AND t.work_date < (locked_month + interval '1 month')::date
          AND t.status IN ('WORK', 'LATE') ORDER BY t.work_date LIMIT 1;
        IF d IS NOT NULL THEN
            INSERT INTO timesheet_late_changes (id, employee_id, work_date, period_id, source, proposed_paid_units, reason,
                                                created_by, created_at)
            VALUES (pg_temp.sid('f03a', 100), emp, d, locked_period, 'HR_REQUEST', 0.5,
                    'HR đề nghị điều chỉnh sau khi kỳ đã chốt: đi trễ quá giờ cho phép', pg_temp.usr(pg_temp.emp('hr.hn@demo.local')),
                    pg_temp.at(today - 3, '11:00'))
            ON CONFLICT DO NOTHING;
        END IF;
    END IF;
END $$;

-- Quyết định của HR cho ngày thiếu giờ ra mà nhân viên không giải trình: HALF, nguồn công HR_DECISION.
DO $$
DECLARE
    emp uuid := pg_temp.emp('pm.dn@demo.local'); d date; did uuid := pg_temp.sid('f038', 1); hr uuid;
BEGIN
    hr := pg_temp.usr(pg_temp.emp('hr.hn@demo.local'));
    IF EXISTS (SELECT 1 FROM timesheet_day_decisions WHERE id = did) THEN RETURN; END IF;
    d := pg_temp.pick_day(emp, 1);
    IF d IS NULL THEN RAISE NOTICE 'Bỏ qua quyết định HR (pm.dn chưa có ngày phù hợp)'; RETURN; END IF;
    INSERT INTO timesheet_day_decisions (id, employee_id, work_date, choice, paid_units, reason, no_explanation, created_by)
    VALUES (did, emp, d, 'HALF', 0.5, 'Thiếu giờ ra, nhân viên không giải trình: tính nửa công', true, hr);
    UPDATE timesheet_days SET status = 'MISSING_OUT', paid_units = 0.5, paid_units_source = 'HR_DECISION',
           decision_id = did, needs_review = false, updated_at = now()
    WHERE employee_id = emp AND work_date = d;
END $$;

-- Điều chỉnh tay của HR (HR_ADJUST): sửa số công của một ngày kèm lý do, bản mới nhất là bản đang dùng.
DO $$
DECLARE
    emp uuid := pg_temp.emp('employee1.hn@demo.local'); d date; aid uuid := pg_temp.sid('f039', 1); hr uuid;
BEGIN
    hr := pg_temp.usr(pg_temp.emp('hr.hn@demo.local'));
    IF EXISTS (SELECT 1 FROM timesheet_manual_adjustments WHERE id = aid) THEN RETURN; END IF;
    d := pg_temp.pick_day(emp, 0);
    IF d IS NULL THEN RAISE NOTICE 'Bỏ qua điều chỉnh tay (employee1.hn chưa có ngày phù hợp)'; RETURN; END IF;
    INSERT INTO timesheet_manual_adjustments (id, employee_id, work_date, new_paid_units, new_in, new_out, reason, created_by)
    VALUES (aid, emp, d, 1, pg_temp.at(d, '08:30'), pg_temp.at(d, '17:30'),
            'Máy chấm công lỗi buổi sáng, HR xác nhận có mặt đủ giờ', hr);
    UPDATE timesheet_days SET paid_units = 1, paid_units_source = 'HR_ADJUST', current_adjustment_id = aid,
           first_in = pg_temp.at(d, '08:30'), last_out = pg_temp.at(d, '17:30'), updated_at = now()
    WHERE employee_id = emp AND work_date = d;
END $$;

-- Sự cố chấm công của văn phòng: ACTIVE (ngày công của người bị ảnh hưởng thành INCIDENT, 1 công, có cờ cần xem lại)
-- và CANCELLED (đã hủy, ngày công trở về bình thường nên không còn dòng nào trỏ tới).
DO $$
DECLARE
    r record; d date; iid uuid; hn uuid; dn uuid; p record; today date := (SELECT today FROM fill_clock);
    hr uuid := pg_temp.usr(pg_temp.emp('hr.hn@demo.local'));
BEGIN
    SELECT id INTO hn FROM offices WHERE code = 'HN';
    SELECT id INTO dn FROM offices WHERE code = 'DN';
    iid := pg_temp.sid('f037', 1);
    IF NOT EXISTS (SELECT 1 FROM attendance_incidents WHERE id = iid) AND hn IS NOT NULL THEN
        d := pg_temp.pick_day(pg_temp.emp('employee2.hn@demo.local'), 1);
        IF d IS NULL THEN
            RAISE NOTICE 'Bỏ qua sự cố ACTIVE (employee2.hn chưa có ngày phù hợp)';
        ELSE
            INSERT INTO attendance_incidents (id, office_id, start_at, end_at, reason, status, created_by, created_at)
            VALUES (iid, hn, pg_temp.at(d, '08:00'), pg_temp.at(d, '12:00'), 'Mất điện toàn tòa nhà, máy chấm công ngừng hoạt động',
                    'ACTIVE', hr, pg_temp.at(d, '13:00'));
            FOR p IN SELECT e FROM (VALUES ('employee2.hn@demo.local'), ('hr.hn@demo.local')) AS v(e) LOOP
                UPDATE timesheet_days SET status = 'INCIDENT', paid_units = 1, paid_units_source = 'INCIDENT',
                       incident_id = iid, needs_review = true, updated_at = now()
                WHERE employee_id = pg_temp.emp(p.e) AND work_date = d AND decision_id IS NULL AND incident_id IS NULL;
            END LOOP;
        END IF;
    END IF;
    iid := pg_temp.sid('f037', 2);
    IF NOT EXISTS (SELECT 1 FROM attendance_incidents WHERE id = iid) AND dn IS NOT NULL THEN
        INSERT INTO attendance_incidents (id, office_id, start_at, end_at, reason, status, created_by, created_at)
        VALUES (iid, dn, pg_temp.at(today - 4, '08:00'), pg_temp.at(today - 4, '10:00'),
                'Mạng văn phòng gián đoạn buổi sáng (đã khôi phục sớm nên hủy sự cố)', 'CANCELLED', hr,
                pg_temp.at(today - 4, '10:30'));
    END IF;
END $$;

-- ===== 8. Lương: phản hồi phiếu lương (xác nhận / thắc mắc) và nhật ký gửi mail phiếu =====
-- Dùng phiếu lương của kỳ ĐÃ phát hành gần nhất (PUBLISHED, không có thì CLOSED). Chưa có kỳ nào thì bỏ qua.
-- Khoản nhập lương (payroll_inputs: thưởng, điều chỉnh, ...) chỉ thêm khi có kỳ truy lĩnh kế tiếp, vì kỳ đã phát hành
-- không nhận khoản mới (số tiền phải khớp phiếu). Kỳ T-1 cố ý để trống để nhập trực tiếp khi demo.
-- ack_status của phiếu đổi theo lần phản hồi đầu và giữ nguyên sau khi HR xử lý (đúng như service).
DO $$
DECLARE
    r record; emp uuid; pid uuid; pmonth date; nid uuid; slip uuid; fid uuid; adj uuid; today date := (SELECT today FROM fill_clock);
    hr uuid := pg_temp.usr(pg_temp.emp('hr.company@demo.local')); mail text;
BEGIN
    SELECT p.id, p.period_month INTO pid, pmonth FROM payroll_periods p
    WHERE p.status IN ('PUBLISHED', 'CLOSED') AND EXISTS (SELECT 1 FROM payslips s WHERE s.period_id = p.id)
    ORDER BY (p.status = 'PUBLISHED') DESC, p.period_month DESC LIMIT 1;
    IF pid IS NULL THEN RAISE NOTICE 'Chưa có kỳ lương đã phát hành, bỏ qua phản hồi phiếu lương'; RETURN; END IF;
    SELECT p.id INTO nid FROM payroll_periods p WHERE p.period_month > pmonth AND p.status IN ('OPEN', 'LOCKED')
    ORDER BY p.period_month LIMIT 1;
    FOR r IN SELECT * FROM (VALUES
        (1, 'employee1.hn@demo.local',  'CONFIRM', NULL::text, NULL::text, NULL::text, 'SENT'),
        (2, 'employee2.hn@demo.local',  'DISPUTE', 'Số ngày công trên phiếu thiếu 1 ngày so với bảng công của tôi', NULL, NULL, 'SENT'),
        (3, 'employee1.hcm@demo.local', 'DISPUTE', 'Chưa thấy khoản thưởng dự án tháng này', 'ACCEPTED', NULL, 'SENT'),
        (4, 'employee2.hcm@demo.local', 'DISPUTE', 'Thuế khấu trừ cao hơn tháng trước', 'REJECTED',
         'Đã kiểm tra: mức giảm trừ người phụ thuộc không đổi, thuế tăng do thu nhập tăng', 'FAILED'),
        (5, 'employee1.dn@demo.local',  NULL, NULL, NULL, NULL, 'PENDING')
    ) AS v(n, email, kind, note, decision, decision_reason, mail_status)
    LOOP
        emp := pg_temp.emp(r.email);
        SELECT s.id INTO slip FROM payslips s WHERE s.period_id = pid AND s.employee_id = emp;
        IF slip IS NULL THEN RAISE NOTICE 'Bỏ qua phản hồi % (% chưa có phiếu kỳ %)', r.n, r.email, pmonth; CONTINUE; END IF;
        mail := left(r.email, 1) || '***' || substr(r.email, position('@' IN r.email));
        INSERT INTO payslip_mail_logs (id, period_id, employee_id, masked_email, status, last_error, attempts, sent_at, created_at)
        VALUES (pg_temp.sid('f03c', r.n), pid, emp, mail, r.mail_status,
                CASE WHEN r.mail_status = 'FAILED' THEN 'Mailbox unavailable' END,
                CASE r.mail_status WHEN 'SENT' THEN 1 WHEN 'FAILED' THEN 3 ELSE 0 END,
                CASE WHEN r.mail_status = 'SENT' THEN pg_temp.at(today - 4, '09:30') END, pg_temp.at(today - 4, '09:00'))
        ON CONFLICT DO NOTHING;
        IF r.kind IS NULL THEN CONTINUE; END IF;
        fid := pg_temp.sid('f03b', r.n); adj := NULL;
        IF EXISTS (SELECT 1 FROM payslip_feedback WHERE id = fid OR payslip_id = slip) THEN CONTINUE; END IF;
        IF r.decision = 'ACCEPTED' AND nid IS NOT NULL THEN
            adj := pg_temp.sid('f03b', 100 + r.n);
            INSERT INTO payroll_inputs (id, period_id, employee_id, code, amount, reason, adjust_source_period_id, created_by, created_at)
            VALUES (adj, nid, emp, 'ADJUST', 500000, 'Truy lĩnh khoản thưởng dự án theo thắc mắc phiếu lương ' || to_char(pmonth, 'MM/YYYY'),
                    pid, hr, pg_temp.at(today - 2, '14:00'))
            ON CONFLICT DO NOTHING;
        END IF;
        INSERT INTO payslip_feedback (id, payslip_id, kind, note, status, decision, decision_reason, handled_by, handled_at,
                                      adjust_input_id, created_at)
        VALUES (fid, slip, r.kind, r.note,
                CASE WHEN r.kind = 'CONFIRM' OR r.decision IS NOT NULL THEN 'RESOLVED' ELSE 'OPEN' END, r.decision,
                r.decision_reason, CASE WHEN r.decision IS NOT NULL THEN hr END,
                CASE WHEN r.decision IS NOT NULL THEN pg_temp.at(today - 2, '14:00') END, adj, pg_temp.at(today - 3, '10:00'));
        UPDATE payslips SET ack_status = CASE r.kind WHEN 'CONFIRM' THEN 'CONFIRMED' ELSE 'DISPUTED' END,
               ack_at = pg_temp.at(today - 3, '10:00'), updated_at = now()
        WHERE id = slip;
    END LOOP;
END $$;

-- ===== 9. Dự án: sprint đủ trạng thái, việc bị hủy, bình luận, giờ làm thêm trên worklog, dự án đào tạo =====
-- Chỉ chạm việc của seed (id f014) còn nguyên (chưa ai sửa qua giao diện); việc bị hủy được đóng dấu updated_by để refresh
-- không đổi trạng thái lại. Sprint: mỗi dự án (3 dự án đang chạy đầu tiên theo mã) có CLOSED / ACTIVE / PLANNED.
DO $$
DECLARE
    proj record; k integer; sp uuid; today date := (SELECT today FROM fill_clock); mon date; pm_user uuid;
    s_from date; s_to date; s_status text; sprint_idx integer := 0;
BEGIN
    mon := date_trunc('week', today)::date;
    FOR proj IN
        SELECT p.id, p.code, (SELECT m.employee_id FROM project_members m WHERE m.project_id = p.id AND m.role = 'PM' AND m.to_date IS NULL LIMIT 1) AS pm
        FROM projects p WHERE p.id::text LIKE '00000000-0000-0000-f008-%' AND p.status = 'ACTIVE' ORDER BY p.code LIMIT 3
    LOOP
        sprint_idx := sprint_idx + 1;
        FOR k IN 1..3 LOOP
            sp := pg_temp.sid('f040', sprint_idx * 10 + k);
            s_status := (ARRAY['CLOSED', 'ACTIVE', 'PLANNED'])[k];
            s_from := mon + (ARRAY[-21, -7, 7])[k]; s_to := s_from + 13;
            IF s_status = 'ACTIVE' AND EXISTS (SELECT 1 FROM sprints WHERE project_id = proj.id AND status = 'ACTIVE') THEN CONTINUE; END IF;
            INSERT INTO sprints (id, project_id, name, goal, status, start_date, end_date, committed_minutes, created_at)
            VALUES (sp, proj.id, 'Sprint ' || (CASE s_status WHEN 'CLOSED' THEN 'A' WHEN 'ACTIVE' THEN 'B' ELSE 'C' END),
                    CASE s_status WHEN 'CLOSED' THEN 'Hoàn tất các việc tồn của đợt trước'
                                  WHEN 'ACTIVE' THEN 'Chốt tính năng chính để nghiệm thu nội bộ'
                                  ELSE 'Chuẩn bị bàn giao và sửa lỗi sau nghiệm thu' END,
                    s_status, s_from, s_to, NULL, pg_temp.at(s_from - 3, '09:00'))
            ON CONFLICT DO NOTHING;
            -- Gắn tối đa 6 việc chưa thuộc sprint nào có hạn trong khoảng ngày của sprint.
            UPDATE work_items w SET sprint_id = sp
            WHERE w.id IN (SELECT x.id FROM work_items x WHERE x.project_id = proj.id AND x.sprint_id IS NULL
                           AND x.id::text LIKE '00000000-0000-0000-f014-%' AND x.type <> 'STORY'
                           AND x.due_date BETWEEN s_from AND s_to ORDER BY x.due_date, x.id LIMIT 6)
              AND NOT EXISTS (SELECT 1 FROM sprints q WHERE q.id = w.sprint_id);
            UPDATE sprints SET committed_minutes = (SELECT sum(w.estimate_minutes) FROM work_items w WHERE w.sprint_id = sp)
            WHERE id = sp AND committed_minutes IS NULL;
        END LOOP;
        -- Việc bị hủy: một việc TODO còn xa hạn của dự án, kèm lịch sử và bình luận lý do.
        IF NOT EXISTS (SELECT 1 FROM work_items WHERE project_id = proj.id AND status = 'CANCELLED') THEN
            pm_user := pg_temp.usr(proj.pm);
            WITH picked AS (
                SELECT x.id, x.assignee_employee_id FROM work_items x
                WHERE x.project_id = proj.id AND x.status = 'TODO' AND x.id::text LIKE '00000000-0000-0000-f014-%'
                  AND x.type = 'TASK' AND x.updated_by IS NULL AND x.due_date > today + 10
                ORDER BY x.due_date DESC, x.id LIMIT 1),
            upd AS (
                UPDATE work_items w SET status = 'CANCELLED', remaining_minutes = 0, updated_by = pm_user, updated_at = now()
                FROM picked WHERE w.id = picked.id RETURNING w.id, w.project_id)
            INSERT INTO work_item_history (id, work_item_id, project_id, actor_employee_id, kind, from_value, to_value, occurred_at, created_at)
            SELECT pg_temp.sid('f040', 900 + sprint_idx), upd.id, upd.project_id, proj.pm, 'STATUS_CHANGED', 'TODO', 'CANCELLED',
                   pg_temp.at(today - 1, '15:00'), pg_temp.at(today - 1, '15:00')
            FROM upd ON CONFLICT DO NOTHING;
            INSERT INTO work_item_comments (id, work_item_id, author_employee_id, body, created_at)
            SELECT pg_temp.sid('f041', 900 + sprint_idx), w.id, proj.pm,
                   'Hủy việc này: khách đã bỏ yêu cầu ở buổi họp hôm qua, phần còn lại gộp vào việc cùng nhóm.',
                   pg_temp.at(today - 1, '15:05')
            FROM work_items w WHERE w.project_id = proj.id AND w.status = 'CANCELLED' AND w.updated_by = pm_user
            ORDER BY w.updated_at DESC LIMIT 1
            ON CONFLICT DO NOTHING;
        END IF;
    END LOOP;
END $$;

-- Bình luận trên các việc đang làm / chờ review (người giao việc hoặc người làm viết).
INSERT INTO work_item_comments (id, work_item_id, author_employee_id, body, created_at)
SELECT pg_temp.sid('f041', t.rn), t.id,
       CASE WHEN t.rn % 2 = 0 THEN coalesce(t.assignee_employee_id, t.reporter_employee_id) ELSE coalesce(t.reporter_employee_id, t.assignee_employee_id) END,
       (ARRAY['Đã cập nhật theo góp ý, nhờ xem lại giúp mình.',
              'Phần này phụ thuộc API của dự án khác, mình đã hỏi bên đó và chờ phản hồi.',
              'Đã test trên môi trường staging, chưa thấy lỗi. Còn thiếu trường hợp dữ liệu rỗng.',
              'Ước lượng ban đầu hơi thấp, mình cần thêm nửa ngày để viết test.'])[1 + t.rn % 4],
       (SELECT today FROM fill_clock)::timestamp AT TIME ZONE 'Asia/Ho_Chi_Minh' - (t.rn || ' hours')::interval
FROM (SELECT w.id, w.assignee_employee_id, w.reporter_employee_id, row_number() OVER (ORDER BY w.project_id, w.id) AS rn
      FROM work_items w WHERE w.id::text LIKE '00000000-0000-0000-f014-%' AND w.status IN ('IN_PROGRESS', 'IN_REVIEW')) t
WHERE t.rn <= 12 AND coalesce(t.assignee_employee_id, t.reporter_employee_id) IS NOT NULL
ON CONFLICT DO NOTHING;

-- Worklog có phần vượt trần giờ chuẩn: WAIT (chưa có phiếu OT che) và OK (có phiếu OT ACTIVE / SETTLED che).
UPDATE worklogs w SET ot_state = x.state, over_cap_minutes = least(w.minutes, 60)
FROM (SELECT l.id, CASE WHEN row_number() OVER (ORDER BY l.work_date DESC, l.id) % 2 = 0 THEN 'OK' ELSE 'WAIT' END AS state
      FROM worklogs l JOIN work_items i ON i.id = l.work_item_id
      WHERE l.id::text LIKE '00000000-0000-0000-f016-%' AND l.ot_state = 'NONE' AND l.minutes >= 60
        AND NOT EXISTS (SELECT 1 FROM worklogs z WHERE z.ot_state <> 'NONE')
      ORDER BY l.work_date DESC, l.id LIMIT 6) x
WHERE w.id = x.id;

-- Dự án đào tạo (loại TRAINING, không tính tiền khách hàng): có PM và một thành viên.
DO $$
DECLARE
    pm uuid := pg_temp.emp('pm.hn@demo.local'); mem uuid := pg_temp.emp('employee1.hn@demo.local');
    pid uuid := pg_temp.sid('f042', 1); today date := (SELECT today FROM fill_clock); e employees%ROWTYPE;
BEGIN
    SELECT * INTO e FROM employees WHERE id = pm;
    IF NOT FOUND OR EXISTS (SELECT 1 FROM projects WHERE id = pid OR code = 'DAOTAO') THEN RETURN; END IF;
    INSERT INTO projects (id, code, name, description, type, billable, owner_department_id, office_id, start_date, end_date,
                          status, appointed_by_employee_id, created_at)
    VALUES (pid, 'DAOTAO', 'Đào tạo nội bộ Spring Boot', 'Khóa học nội bộ cho nhân viên mới: Spring Boot, JPA và kiểm thử.',
            'TRAINING', false, e.department_id, e.office_id, today - 14, today + 45, 'ACTIVE', pm, pg_temp.at(today - 14, '09:00'));
    INSERT INTO project_members (id, project_id, employee_id, role, allocation_percent, from_date, to_date)
    VALUES (pg_temp.sid('f043', 1), pid, pm, 'PM', 5, today - 14, NULL),
           (pg_temp.sid('f043', 2), pid, mem, 'MEMBER', 5, today - 14, NULL);
END $$;

-- ===== 10. Bảng tin: nháp, đã gỡ, và bài dài có ảnh bìa =====
-- Ảnh bìa dùng lại tệp bìa của các bài đã có (không tạo tệp mới). Chưa có bìa nào thì để trống.
INSERT INTO announcements (id, title, content, category_id, status, pinned, audience_type, office_id, published_at,
                           published_by, removed_at, cover_file_id, created_at)
SELECT pg_temp.sid('f03d', v.n), v.title, v.content,
       CASE v.category WHEN 'POLICY' THEN '00000000-0000-0000-0000-00000000c001'::uuid
                       WHEN 'EVENT' THEN '00000000-0000-0000-0000-00000000c002'::uuid
                       WHEN 'HEALTH' THEN '00000000-0000-0000-0000-00000000c003'::uuid
                       ELSE '00000000-0000-0000-0000-00000000c004'::uuid END,
       v.status, false, v.audience, o.id,
       CASE WHEN v.status <> 'DRAFT' THEN pg_temp.at(clock.today - v.age, '09:30') END,
       CASE WHEN v.status <> 'DRAFT' THEN pg_temp.usr(pg_temp.emp('hr.company@demo.local')) END,
       CASE WHEN v.status = 'REMOVED' THEN pg_temp.at(clock.today - v.age + 1, '10:00') END,
       CASE WHEN v.cover THEN (SELECT a.cover_file_id FROM announcements a WHERE a.cover_file_id IS NOT NULL
                               ORDER BY a.created_at, a.id OFFSET v.n % 3 LIMIT 1) END,
       pg_temp.at(clock.today - v.age - 1, '15:00')
FROM fill_clock clock,
(VALUES
    (1, 'Chính sách làm việc linh hoạt 2027 (bản nháp)',
        E'## Mục tiêu\n\nTừ quý I/2027 công ty thử nghiệm **làm việc linh hoạt**: nhân viên có thể chọn giờ vào làm trong khung 08:00–10:00 và làm từ xa theo quy định của từng văn phòng.\n\n## Nội dung dự kiến\n\n1. Giờ vào làm riêng: gửi đơn *Đổi giờ làm* cho quản lý trực tiếp duyệt, có hiệu lực từ thứ Hai tuần sau.\n2. Làm việc từ xa: tối đa số ngày mỗi tuần và mỗi tháng theo cấu hình chính sách.\n3. Quản lý theo dõi kết quả công việc bằng bảng việc của dự án, không theo dõi giờ ngồi.\n\n## Cần HR hoàn thiện trước khi đăng\n\n- Ví dụ cụ thể cho từng văn phòng.\n- Câu hỏi thường gặp về lương và bảo hiểm khi đổi giờ.',
        'POLICY', 'DRAFT', 'COMPANY', NULL, 2, true),
    (2, 'Kế hoạch đào tạo quý I/2027 văn phòng Hà Nội (bản nháp)',
        E'Danh sách khóa học dự kiến:\n\n- **Spring Boot nâng cao** (4 buổi, tối thứ Ba).\n- **Kiểm thử tự động** (3 buổi).\n- **Giao tiếp với khách hàng** (2 buổi, có thực hành).\n\nNhân viên đăng ký qua trưởng phòng trước 31/12.',
        'EVENT', 'DRAFT', 'OFFICE', 'HN', 1, false),
    (3, 'Họp toàn công ty ngày 20/12 (đã gỡ do đổi lịch)',
        E'Buổi họp toàn công ty dời sang đầu tháng 1. Thông báo này đã được gỡ để tránh nhầm lịch; chi tiết sẽ gửi lại sau.',
        'OTHER', 'REMOVED', 'COMPANY', NULL, 9, false),
    (4, 'Hướng dẫn chấm công bằng khuôn mặt trên điện thoại',
        E'## Vì sao dùng khuôn mặt\n\nChấm công bằng khuôn mặt giúp chấm nhanh, không cần thẻ và hạn chế chấm hộ. Hệ thống chỉ lưu **vector đặc trưng** của khuôn mặt, không lưu ảnh gốc.\n\n## Đăng ký lần đầu\n\n1. Vào mục **Hồ sơ của tôi → Khuôn mặt**.\n2. Cho phép trình duyệt dùng camera, đặt mặt trong khung, ánh sáng đều.\n3. Làm theo hướng dẫn quay trái, quay phải và chớp mắt để hệ thống kiểm tra người thật.\n\n## Chấm công hằng ngày\n\n- Dùng **điện thoại kiosk** đặt ở văn phòng: đứng trước camera, chờ thông báo xanh.\n- Quên chấm công: gửi **giải trình** trong màn Bảng công để quản lý duyệt.\n\n## Lưu ý\n\nNếu nhận diện không thành công nhiều lần, báo HR văn phòng để đăng ký lại. Không chia sẻ tài khoản cho người khác.',
        'POLICY', 'PUBLISHED', 'COMPANY', NULL, 6, true),
    (5, 'Quy trình nghỉ phép, làm việc từ xa và làm thêm giờ',
        E'## Nghỉ phép\n\nGửi đơn trước ít nhất vài ngày làm việc (xem chính sách văn phòng). Đơn tới **quản lý trực tiếp**; được duyệt thì ngày phép năm bị trừ. Muốn hủy đơn đã duyệt, gửi *yêu cầu hủy*: được duyệt thì ngày phép được hoàn lại.\n\n## Làm việc từ xa (WFH)\n\nGửi đơn kèm lý do. Số ngày tối đa mỗi tuần và mỗi tháng do công ty cấu hình. Ngày WFH được duyệt vẫn tính công nếu bạn chấm công từ xa đúng quy định.\n\n## Làm thêm giờ (OT)\n\n- **PM giao**: bạn nhận hoặc từ chối trong mục Làm thêm giờ.\n- **Tự khai**: khai sau khi làm, PM dự án duyệt. Phút được trả chỉ tính từ lượt chấm công thật.\n\n## Cần hỗ trợ\n\nLiên hệ HR văn phòng của bạn.',
        'POLICY', 'PUBLISHED', 'COMPANY', NULL, 12, false),
    (6, 'Tổng kết dự án CLVINAPAY giai đoạn 1',
        E'## Kết quả\n\nGiai đoạn 1 của cổng thanh toán VinaPay đã hoàn tất đúng kế hoạch: module thanh toán, đối soát và báo cáo giao dịch chạy ổn định trên staging.\n\n## Con số\n\n- 100% hạng mục nghiệm thu đợt 1.\n- Thời gian phản hồi API thanh toán trung bình dưới 300 ms.\n- 0 lỗi nghiêm trọng sau 2 tuần chạy thử.\n\n## Bài học\n\n1. Chốt giao diện tích hợp sớm với đối tác.\n2. Viết test đối soát trước khi viết code.\n3. Cập nhật tiến độ hằng ngày trên bảng việc để PM nhìn thấy rủi ro.\n\nCảm ơn cả đội đã làm việc cùng nhau trong những tuần nước rút.',
        'EVENT', 'PUBLISHED', 'COMPANY', NULL, 3, false)
) AS v(n, title, content, category, status, audience, office, age, cover)
LEFT JOIN offices o ON o.code = v.office
ON CONFLICT DO NOTHING;

-- ===== 11. Tài khoản chưa kích hoạt / bị khóa, lịch sự kiện, cộng ngày phép =====
-- Lấy từ các tài khoản phụ (f021) của seed, mỗi trạng thái một tài khoản; có rồi thì bỏ qua.
DO $$
DECLARE
    st text; uid uuid; n integer := 0;
BEGIN
    FOREACH st IN ARRAY ARRAY['PENDING', 'LOCKED', 'DISABLED'] LOOP
        n := n + 1;
        IF EXISTS (SELECT 1 FROM users WHERE id::text LIKE '00000000-0000-0000-f021-%' AND status = st) THEN CONTINUE; END IF;
        SELECT u.id INTO uid FROM users u WHERE u.id::text LIKE '00000000-0000-0000-f021-%' AND u.status = 'ACTIVE'
          AND u.updated_by IS NULL ORDER BY u.id DESC OFFSET n LIMIT 1;
        IF uid IS NOT NULL THEN
            UPDATE users SET status = st, updated_at = now(),
                   password_hash = CASE WHEN st = 'PENDING' THEN NULL ELSE password_hash END WHERE id = uid;
        END IF;
    END LOOP;
END $$;

INSERT INTO calendar_special_days (id, office_id, day, kind, name)
SELECT pg_temp.sid('f044', v.n), o.id, (SELECT today FROM fill_clock) + v.offset_days, 'EVENT', v.name
FROM (VALUES (1, 'HN', 9, 'Tiệc tất niên văn phòng Hà Nội'), (2, NULL, 14, 'Họp tổng kết năm toàn công ty'),
             (3, 'HCM', 11, 'Team building văn phòng Hồ Chí Minh')) AS v(n, office, offset_days, name)
LEFT JOIN offices o ON o.code = v.office
WHERE v.office IS NULL OR o.id IS NOT NULL
ON CONFLICT DO NOTHING;

-- HR cộng bù ngày phép năm (ADJUSTMENT), kèm ghi chú lý do.
INSERT INTO leave_balance_entries (id, employee_id, leave_year, kind, days, note, created_at)
SELECT pg_temp.sid('f03e', 10), pg_temp.emp('employee1.hcm@demo.local'), extract(year FROM clock.today)::integer, 'ADJUSTMENT', 2,
       'HR cộng bù 2 ngày phép năm do làm việc ngày lễ', pg_temp.at(clock.today - 5, '14:00')
FROM fill_clock clock WHERE pg_temp.emp('employee1.hcm@demo.local') IS NOT NULL
ON CONFLICT DO NOTHING;

COMMIT;
