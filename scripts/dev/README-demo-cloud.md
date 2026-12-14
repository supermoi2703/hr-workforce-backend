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
   `demo-cloud.sql` dựng phần cố định. Refresh cập nhật công, việc và đơn theo ngày.
4. Nếu dùng kịch bản chốt công hai cấp, chạy [demo-cloud-two-level.sql](demo-cloud-two-level.sql). Sau đó chạy
   [demo-cloud-kpi.sql](demo-cloud-kpi.sql) trong SQL Editor. KPI chụp việc đã tính và dùng dữ liệu công, điểm PM,
   tham số có hiệu lực cuối tháng để tính hệ số. T-3 và T-2 đã khóa, T-1 đang duyệt.
5. Nếu đã phát hành T-3 hoặc T-2 với dữ liệu cũ, đặt lại lương theo mục bên dưới. Chạy BE đã trỏ vào DB demo,
   rồi chạy lệnh sau trên Windows.
   ```powershell
   .\scripts\dev\demo-cloud-payroll.ps1 -BaseUrl https://<api-staging> -Password <mật khẩu demo>
   ```
   Script gọi API thật: `hr.company` mở → khóa → tính → gửi duyệt, `hr.approver` duyệt, `hr.company` phát hành kỳ T-3
   và T-2. Kỳ T-1 **không** tạo, để tính trực tiếp khi demo. Chạy lại an toàn (bỏ qua bước đã làm); lỗi API thì in mã
   HTTP + `code` và dừng. Chạy lương sau KPI vì phiếu lưu hệ số lúc tính. Script lương bỏ qua kỳ đã phát hành,
   nên phiếu cũ chỉ nhận hệ số mới sau khi đặt lại và phát hành lại.

Đo trên Postgres 17 local (DB sạch): `demo-cloud.sql` 1,2–2,1 s; refresh lần đầu 7–8 s, lần sau 4,6 s;
script lương 1,9–2,7 s lần đầu, 0,2 s lần sau. DB sau tất cả khoảng 44 MB.

## Trước mỗi buổi demo

Chạy lại [demo-cloud-refresh.sql](demo-cloud-refresh.sql) trong SQL Editor (sáng hôm demo).

- thêm công / chấm công / phép / WFH đã duyệt từ T-3 tới **hôm qua** (không ghi đè ngày đã có);
- tạo các kỳ công còn thiếu, với T-3, T-2, T-1 đã chốt và kỳ tháng này đang mở;
- cập nhật trạng thái việc theo ngày: hết hạn → DONE (trừ việc trễ URGENT), đang trong khoảng → IN_PROGRESS,
  đúng ngày hạn → IN_REVIEW, chưa tới → TODO; thêm lịch sử và worklog tương ứng;
- rút các đơn chờ seed đã qua ngày và tạo đơn chờ mới ở tuần này / tuần tới (phép, WFH, OT khai, OT do PM giao).

Việc nào người dùng đã sửa qua giao diện (`updated_by` khác rỗng) thì refresh không đụng. Chạy nhiều lần trong ngày
không nhân đôi dữ liệu.

Chạy lại KPI sau refresh và sau bước chốt công hai cấp nếu dùng. Điểm PM đã nhập qua giao diện được giữ.
Tháng T-1 dành ba lượt chấm CLVINAPAY cho `pm.hn@demo.local` và ít nhất bốn lượt duyệt đã đủ điểm cho
`manager.hn@demo.local` trên bộ dữ liệu chuẩn. Nếu dùng kịch bản chốt công hai cấp, HR chốt kỳ công T-1 trước
khi quản lý khóa từng dòng KPI. Khi phát hiện kỳ lương T-1, script KPI in thông báo và giữ nguyên kỳ lương.

**Giả lập ngày** (ví dụ xem trước ngày bảo vệ). Thay `NULL::date` bằng cùng một ngày trong refresh, chốt công hai cấp,
KPI và đặt lại lương nếu chạy các file đó. Ví dụ dùng ngày 27/12/2026.

```sql
SELECT coalesce(DATE '2026-12-27', current_date) AS today;
```

Chỉ giả lập **tiến** về sau. Refresh không xóa công hay mở lại việc đã DONE. Muốn quay lại hôm nay sau khi chạy ngày
giả thì dọn toàn bộ và seed lại.
Ngày 26/12/2026 là thứ Bảy nên công có tới thứ Sáu 25/12. Script PowerShell phát hành T-3 / T-2 theo ngày chạy thực tế.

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
| `manager.hn@demo.local` | MANAGER, trưởng phòng PTPM Hà Nội | Inbox duyệt (khoảng 9 đơn phép / WFH), dashboard nguồn lực, heatmap tải, đánh giá KPI | Task DONE 18 / IN_PROGRESS 1 / TODO 9; phiếu lương T-3, T-2; OT 6; ít nhất 4 cấp dưới đã đủ điểm PM, chờ khóa T-1 |
| `pm.hn@demo.local` | MANAGER, PM dự án CLVINAPAY | Tổng quan dự án, Gantt / timeline, chỉ số tiến độ, giao việc, giao OT, duyệt OT khai (inbox 1), chấm KPI | Task DONE 24 / IN_PROGRESS 5 / TODO 20; phiếu lương T-3, T-2; 1 đơn WFH đang chờ; OT 6; 3 người chờ chấm KPI T-1 ở CLVINAPAY |
| `employee1.hn@demo.local` | EMPLOYEE, CLVINAPAY | Chấm công, bảng công, xin phép / WFH, nhận OT, việc của tôi, "Phiếu của tôi" | Task DONE 8 / IN_REVIEW 1 / TODO 10; phiếu lương T-3, T-2; 1 đơn phép chờ; OT: 6 đã chốt, 1 khai chờ PM duyệt, 1 PM giao chờ nhận; KPI T-1 chưa khóa |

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

## Đặt lại kỳ lương demo

Chạy [demo-cloud-payroll-reset.sql](demo-cloud-payroll-reset.sql) trong SQL Editor của DB demo để dọn T-3, T-2,
T-1 theo giờ Việt Nam. Script dọn phiếu, dòng phiếu, phản hồi, nhật ký gửi mail, thông báo phát hành và luồng
duyệt. Kỳ nào còn khoản nhập hoặc là kỳ nguồn của `ADJUST` thì về `OPEN` và giữ ID để bảo toàn tất cả khoản nhập
và lịch sử sửa. Các kỳ còn lại được xóa. Script in số kỳ xóa, số kỳ về `OPEN` và số dòng khoản nhập được giữ.

Sau khi chạy KPI và đặt lại lương, [demo-cloud-payroll.ps1](demo-cloud-payroll.ps1) phát hành lại T-3, T-2.
Để chỉ dọn T-1 sau buổi demo, đổi `generate_series(1, 3)` thành `generate_series(1, 1)` khi dán SQL.
Kỳ công giữ nguyên trạng thái.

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

1. Dọn lương bằng script đặt lại ở trên. Nếu muốn xóa cả hồ sơ nhân viên, dọn thêm các khoản nhập còn tham chiếu tới họ.
2. Từ đầu [demo-cloud.sql](demo-cloud.sql), chép khối A vào SQL Editor, bỏ `--` và thêm `COMMIT;` cuối giao dịch. Khối A
   xóa theo tiền tố seed (gồm công, việc, lịch sử, worklog, đơn chờ, bảng tin) và theo khóa ngoại.
   Trước khi xóa kỳ KPI và dự án, dọn điểm PM do seed tạo theo tiền tố `00000000-0000-0000-f022-%`;
   bản chụp task tự xóa theo dòng KPI.
3. Khi seed chạy trên DB sạch và sở hữu toàn bộ nền tổ chức demo, chép thêm khối B (`00c1`–`00c5`) trước `COMMIT;`.
   Khi đã có cây từ `demo-org-chart.sql`, chỉ chạy khối A.

Phiên đăng nhập, thông báo và dữ liệu người dùng tự tạo trong buổi demo (đơn mới, việc mới) có thể chặn xóa theo khóa
ngoại; xóa các bản ghi đó trước.

Nếu đã chạy `demo-cloud-two-level.sql`, dọn danh sách người đóng băng trước lịch sử chốt văn phòng, rồi dọn các phản hồi demo trước khi xóa hồ sơ nhân viên. Dọn các quyết định công demo sau khi xóa dòng công tham chiếu hoặc bỏ tham chiếu `timesheet_days.decision_id`.
