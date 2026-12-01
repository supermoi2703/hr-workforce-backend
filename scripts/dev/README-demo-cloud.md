# Seed demo staging

1. Kiểm tra staging đã chạy Flyway đến ít nhất `V20261201.2`.
2. Mở Supabase → SQL Editor → New query. Dán toàn bộ [demo-cloud.sql](demo-cloud.sql) rồi bấm **Run** một lần. Seed tự tạo cây tổ chức, hồ sơ, tài khoản và dữ liệu nghiệp vụ. Có thể chạy sau `demo-org-chart.sql` nếu cây demo đã có.
3. Mở dashboard nguồn lực và bảng công. Để demo tính lương, dùng HR công ty mở, khóa và tính kỳ lương T-1. Seed tạo kỳ công chung cho toàn công ty. Trong tháng hiện tại chỉ có công cho ngày làm việc trước ngày chạy theo giờ Việt Nam.
4. Có thể chạy lại trong cùng tháng. Các kỳ công đã tồn tại giữ nguyên trạng thái.

## Tài khoản

| Văn phòng | HR | Trưởng phòng · MANAGER | PM · MANAGER | EMPLOYEE |
|---|---|---|---|---|
| Hà Nội | `hr.hn@demo.local` | `manager.hn@demo.local` | `pm.hn@demo.local` | `employee1.hn@demo.local`, `employee2.hn@demo.local` |
| Hồ Chí Minh | `hr.hcm@demo.local` | `manager.hcm@demo.local` | `pm.hcm@demo.local` | `employee1.hcm@demo.local`, `employee2.hcm@demo.local` |
| Đà Nẵng | `hr.dn@demo.local` | `manager.dn@demo.local` | `pm.dn@demo.local` | `employee1.dn@demo.local`, `employee2.dn@demo.local` |

| Tài khoản | Vai trò |
|---|---|
| `hr.company@demo.local` | HR + HR_COMPANY, lập và gửi kỳ lương |
| `hr.approver@demo.local` | HR + HR_COMPANY, có quyền `payroll:approve` và duyệt kỳ do người khác gửi |
| `admin@demo.local` | ADMIN, tài khoản hệ thống không gắn hồ sơ |

Mật khẩu demo **Password123 (hash bcrypt như demo-accounts.sql)**. Mật khẩu ADMIN demo công khai trong repo. Hãy thay hash ADMIN ở đầu SQL trước khi chạy trên môi trường công khai, hoặc đổi mật khẩu ngay sau lần đăng nhập đầu tiên. Tạo hash mới trong Java bằng `PasswordEncoderFactories.createDelegatingPasswordEncoder().encode(matKhauMoi)`, rồi dùng toàn bộ chuỗi trả về, gồm tiền tố `{bcrypt}`.

## Dọn dữ liệu

Dọn các bản ghi phát sinh trong buổi demo như phiên đăng nhập và kỳ lương trước. Từ đầu [demo-cloud.sql](demo-cloud.sql), chép các lệnh của khối A vào SQL Editor, bỏ `--` và thêm `COMMIT;` cuối giao dịch. Các lệnh xóa theo tiền tố `f001`–`f014` và theo khóa ngoại. Khi seed chạy trên DB sạch và sở hữu toàn bộ nền tổ chức demo, chép thêm khối B (`00c1`–`00c5`) trước `COMMIT;`. Khi đã có cây từ `demo-org-chart.sql`, chỉ chạy khối A.
