# Seed demo staging

Dữ liệu demo trông như công ty đã chạy đều 12 tháng: người vào / nghỉ mỗi tháng, 12 dự án ở các giai đoạn khác nhau
(2 đã đóng, 6 đúng tiến độ, 2 rủi ro có việc trễ, 2 mới mở), việc nối tiếp nhau tới ít nhất 28/02/2027, có lịch sử
và worklog, bảng tin, đơn chờ duyệt, kỳ lương T-3 / T-2 đã phát hành. Ngày dự án và ngày việc là ngày tuyệt đối;
trạng thái việc, công, OT, KPI, đơn chờ tính theo "hôm nay" giờ Việt Nam mỗi lần chạy refresh.

## Thứ tự chạy lần đầu

1. Staging đã chạy Flyway đến ít nhất `V20261201.2`.
2. Nếu DB cloud từng chạy seed C1 (bản cũ của `demo-cloud.sql`): dọn trước theo mục **Dọn toàn bộ** ở dưới.
3. Supabase → SQL Editor → New query: dán toàn bộ [demo-cloud.sql](demo-cloud.sql), **Run**. Ngay sau đó, cùng ngày,
   dán [demo-cloud-refresh.sql](demo-cloud-refresh.sql), **Run** (có thể dán cả hai file vào một lần Run).
   `demo-cloud.sql` chỉ dựng phần cố định; mọi dữ liệu đổi theo ngày nằm trong refresh.
4. Chạy BE đã trỏ vào DB đó, rồi trên máy Windows:
   ```powershell
   .\scripts\dev\demo-cloud-payroll.ps1 -BaseUrl https://<api-staging> -Password <mật khẩu demo>
   ```
   Script gọi API thật: `hr.company` mở → khóa → tính → gửi duyệt, `hr.approver` duyệt, `hr.company` phát hành kỳ T-3
   và T-2. Kỳ T-1 **không** tạo, để tính trực tiếp khi demo. Chạy lại an toàn (bỏ qua bước đã làm); lỗi API thì in mã
   HTTP + `code` và dừng.

Đo trên Postgres 17 local (DB sạch): `demo-cloud.sql` 1,2–2,1 s; refresh lần đầu 7–8 s, lần sau 4,6 s;
script lương 1,9–2,7 s lần đầu, 0,2 s lần sau. DB sau tất cả khoảng 44 MB.

## Trước mỗi buổi demo

Chạy lại [demo-cloud-refresh.sql](demo-cloud-refresh.sql) trong SQL Editor (sáng hôm demo). Refresh:

- thêm công / chấm công / phép / WFH đã duyệt từ T-3 tới **hôm qua** (không ghi đè ngày đã có);
- chốt kỳ công T-3, T-2, T-1, mở kỳ tháng này; KPI T-3 / T-2 đã khóa, T-1 đang review;
- cập nhật trạng thái việc theo ngày: hết hạn → DONE (trừ việc trễ URGENT), đang trong khoảng → IN_PROGRESS,
  đúng ngày hạn → IN_REVIEW, chưa tới → TODO; thêm lịch sử và worklog tương ứng;
- rút các đơn chờ seed đã qua ngày và tạo đơn chờ mới ở tuần này / tuần tới (phép, WFH, OT khai, OT do PM giao).

Việc nào người dùng đã sửa qua giao diện (`updated_by` khác rỗng) thì refresh không đụng. Chạy nhiều lần trong ngày
không nhân đôi dữ liệu.

**Giả lập ngày** (ví dụ xem trước ngày bảo vệ): trong refresh sửa dòng

```sql
SELECT coalesce(NULL::date, current_date) AS today;
```

thành `SELECT coalesce(DATE '2026-12-27', current_date) AS today;`. Chỉ giả lập **tiến** về sau: refresh không xóa
công và không mở lại việc đã DONE, nên sau khi chạy ngày giả mà muốn quay lại hôm nay thì phải dọn toàn bộ và seed lại.
Ngày 26/12/2026 là thứ Bảy nên công có tới thứ Sáu 25/12.

## Demo chốt công hai cấp

Sau khi DB demo đã chạy Flyway qua `V20261214_1`, chạy [demo-cloud-two-level.sql](demo-cloud-two-level.sql) sau refresh. Khi giả lập ngày, dùng cùng ngày ở `coalesce(NULL::date, current_date)` trong cả hai script. Có thể chạy lại file này để chuẩn bị buổi demo tiếp theo.

Tháng trước trở về `OPEN`. Hồ Chí Minh và Đà Nẵng đã chốt. Hà Nội còn ba ngày thiếu giờ ra và ba thắc mắc khác nhau, đồng thời có người đã xác nhận. HR Hà Nội xử lý rồi chốt để HR toàn công ty nhận thông báo và chốt kỳ.

Nếu tháng trước đã có kỳ lương, file đặt lại kỳ lương về `OPEN`, bỏ kết quả tính, phiếu lương và dữ liệu phát hành liên quan, đồng thời giữ khoản nhập. Chốt lại kỳ công qua giao diện trước khi khóa kỳ lương. Refresh chỉ tạo kỳ chưa có nên giữ trạng thái `OPEN` của tháng đã chạy kịch bản này.

## Tài khoản của mọi nhân viên

Ngoài 18 tài khoản demo, **mọi hồ sơ đang làm** (ACTIVE, ONBOARDING, ON_LEAVE) đều có tài khoản, đăng nhập bằng email
công việc của hồ sơ (vd `bui.anh.10@demo.local`) và cùng mật khẩu **Password123**. Vai trò: phòng Hành chính Nhân sự là
HR; giám đốc, trưởng phòng, trưởng team, PM là MANAGER; còn lại EMPLOYEE. Người đã nghỉ việc không có tài khoản.
Vì quản lý trực tiếp giờ có tài khoản, đơn chờ do refresh tạo về sau đi tới đúng quản lý trực tiếp thay vì dồn lên
`manager.hn`.

## 6 tài khoản chính cho kịch bản demo

Mật khẩu chung **Password123**. Số liệu đo ngày 02/12/2026.

| Tài khoản | Vai trò | Dùng khi demo | Dữ liệu sẵn có |
|---|---|---|---|
| `admin@demo.local` | ADMIN, không gắn hồ sơ | Quản lý tài khoản, phân quyền, cấu hình hệ thống | Tài khoản hệ thống |
| `hr.company@demo.local` | HR + HR_COMPANY | Dashboard nhân sự 12 tháng, hồ sơ, kỳ công; lập kỳ lương T-1: mở → khóa → tính → gửi duyệt → phát hành | Task DONE 16 / IN_PROGRESS 1 / TODO 9; phiếu lương T-3, T-2; 1 đơn WFH đang chờ; OT 9 đã chốt; KPI T-3, T-2 khóa, T-1 đang review |
| `hr.approver@demo.local` | HR + HR_COMPANY, `payroll:approve` | Duyệt kỳ lương do `hr.company` gửi; duyệt WFH của `hr.company` (inbox 1) | Task DONE 4 / IN_PROGRESS 1 / TODO 9; phiếu lương T-3, T-2; OT 9; KPI như trên |
| `manager.hn@demo.local` | MANAGER, trưởng phòng PTPM Hà Nội | Inbox duyệt (khoảng 9 đơn phép / WFH), dashboard nguồn lực, heatmap tải, đánh giá KPI | Task DONE 18 / IN_PROGRESS 1 / TODO 9; phiếu lương T-3, T-2; OT 6; KPI T-3, T-2, T-1 khóa |
| `pm.hn@demo.local` | MANAGER, PM dự án CLVINAPAY | Tổng quan dự án, Gantt / timeline, chỉ số tiến độ, giao việc, giao OT, duyệt OT khai (inbox 1) | Task DONE 24 / IN_PROGRESS 5 / TODO 20; phiếu lương T-3, T-2; 1 đơn WFH đang chờ; OT 6; KPI T-1 đang review |
| `employee1.hn@demo.local` | EMPLOYEE, CLVINAPAY | Chấm công, bảng công, xin phép / WFH, nhận OT, việc của tôi, "Phiếu của tôi" | Task DONE 8 / IN_REVIEW 1 / TODO 10; phiếu lương T-3, T-2; 1 đơn phép chờ; OT: 6 đã chốt, 1 khai chờ PM duyệt, 1 PM giao chờ nhận; KPI 3 tháng đã khóa |

Trạng thái task đổi theo ngày chạy refresh; người có tài khoản luôn có việc đang làm hoặc chờ review vào ngày làm việc.

## Tài khoản khác

| Văn phòng | HR | Trưởng phòng · MANAGER | PM · MANAGER | EMPLOYEE |
|---|---|---|---|---|
| Hà Nội | `hr.hn@demo.local` | `manager.hn@demo.local` | `pm.hn@demo.local` | `employee1.hn@demo.local`, `employee2.hn@demo.local` |
| Hồ Chí Minh | `hr.hcm@demo.local` | `manager.hcm@demo.local` | `pm.hcm@demo.local` | `employee1.hcm@demo.local`, `employee2.hcm@demo.local` |
| Đà Nẵng | `hr.dn@demo.local` | `manager.dn@demo.local` | `pm.dn@demo.local` | `employee1.dn@demo.local`, `employee2.dn@demo.local` |

Mật khẩu ADMIN demo công khai trong repo. Thay hash ADMIN ở đầu SQL trước khi chạy trên môi trường công khai, hoặc
đổi mật khẩu ngay sau lần đăng nhập đầu tiên. Tạo hash mới trong Java bằng
`PasswordEncoderFactories.createDelegatingPasswordEncoder().encode(matKhauMoi)`, dùng toàn bộ chuỗi trả về, gồm tiền
tố `{bcrypt}`.

## Dọn kỳ lương T-1 sau buổi demo

Để lần demo sau tính lại T-1 từ đầu, chạy trong SQL Editor (chỉ xóa kỳ của tháng trước theo giờ Việt Nam):

```sql
BEGIN;
SET LOCAL TIME ZONE 'Asia/Ho_Chi_Minh';
CREATE TEMP TABLE t1_period ON COMMIT DROP AS
SELECT id, approval_request_id FROM payroll_periods
WHERE period_month = (date_trunc('month', current_date) - interval '1 month')::date;
DELETE FROM payslip_feedback WHERE payslip_id IN (SELECT s.id FROM payslips s JOIN t1_period p ON p.id = s.period_id);
DELETE FROM payslips WHERE period_id IN (SELECT id FROM t1_period);
DELETE FROM payslip_mail_logs WHERE period_id IN (SELECT id FROM t1_period);
DELETE FROM payroll_inputs WHERE period_id IN (SELECT id FROM t1_period) OR adjust_source_period_id IN (SELECT id FROM t1_period);
DELETE FROM payroll_status_log WHERE period_id IN (SELECT id FROM t1_period);
DELETE FROM payroll_periods WHERE id IN (SELECT id FROM t1_period);
DELETE FROM approval_requests WHERE id IN (SELECT approval_request_id FROM t1_period);
COMMIT;
```

`payslip_lines`, bước duyệt và lịch sử duyệt tự xóa theo khóa ngoại. Kỳ công T-1 vẫn LOCKED nên mở lại kỳ lương ngay được.

## Kỹ năng cho "Gợi ý người" và trợ lý AI

Gợi ý người (và trợ lý AI) đòi người có **đủ mọi** kỹ năng yêu cầu. Thiếu người có một kỹ năng thì kết quả là 0 người,
dù AI đoán đúng. Kiểm thử AI 08–09/12 trên DB local gặp đúng lỗi này: SQL 0 người, Thiết kế UI/UX 1, React 4. DB local
đã được bổ sung bằng [demo-skill-coverage.sql](demo-skill-coverage.sql). Khi chuẩn bị hoặc sửa seed deploy, kiểm:

- **Kỹ năng mặc định của nhóm công việc** ([demo-work-categories.sql](demo-work-categories.sql)) phải có người giữ.
  Ví dụ "Báo cáo, xuất file", "Thiết kế kỹ thuật", "API nghiệp vụ" đều cần SQL. Trong `demo-cloud.sql` hiện tại, SQL
  chỉ có ở phòng Kế toán, không có người làm dự án nào.
- Mỗi kỹ năng hay được hỏi (Java, Spring Boot, SQL, React, TypeScript, Thiết kế UI/UX, Kiểm thử thủ công, Phân tích
  nghiệp vụ, Docker, Giao tiếp, Tiếng Anh) nên có **ít nhất 5–10 người**, rải nhiều văn phòng, có cả người rảnh và
  người bận.
- Có vài người **mức 4–5** để câu "giỏi" / "mức 5" ra kết quả.
- Có cả người **đã xác nhận** (`confirmed_level`) và người chỉ tự khai, để thử tùy chọn "chỉ kỹ năng đã xác nhận" của màn tìm theo kỹ năng.
- Kiểm nhanh sau khi seed:
  ```sql
  SELECT s.name, count(es.employee_id) AS people
  FROM skills s LEFT JOIN employee_skills es ON es.skill_id = s.id
  GROUP BY s.name ORDER BY people;
  ```
  Kỹ năng mặc định của nhóm mà còn 0 người thì phải bổ sung trước buổi demo.

## Dọn toàn bộ

1. Xóa lương do script / buổi demo tạo: chạy khối SQL ở mục trên nhưng đổi điều kiện tháng thành
   `period_month >= (date_trunc('month', current_date) - interval '3 month')::date`.
2. Từ đầu [demo-cloud.sql](demo-cloud.sql), chép khối A vào SQL Editor, bỏ `--` và thêm `COMMIT;` cuối giao dịch. Khối A
   xóa theo tiền tố `f001`–`f020` (gồm công, việc, lịch sử, worklog, đơn chờ, bảng tin) và theo khóa ngoại.
3. Khi seed chạy trên DB sạch và sở hữu toàn bộ nền tổ chức demo, chép thêm khối B (`00c1`–`00c5`) trước `COMMIT;`.
   Khi đã có cây từ `demo-org-chart.sql`, chỉ chạy khối A.

Phiên đăng nhập, thông báo và dữ liệu người dùng tự tạo trong buổi demo (đơn mới, việc mới) có thể chặn xóa theo khóa
ngoại; xóa các bản ghi đó trước.

Nếu đã chạy `demo-cloud-two-level.sql`, dọn danh sách người đóng băng trước lịch sử chốt văn phòng, rồi dọn các phản hồi demo trước khi xóa hồ sơ nhân viên. Dọn các quyết định công demo sau khi xóa dòng công tham chiếu hoặc bỏ tham chiếu `timesheet_days.decision_id`.
