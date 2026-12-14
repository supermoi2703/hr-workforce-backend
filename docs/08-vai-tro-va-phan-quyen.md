# Vai trò và phân quyền

File này trả lời các câu hay bị hỏi lại: có bao nhiêu role, chức vụ có liên quan quyền không, giám đốc là ai, manager có phải PM không,
ai tạo dự án, ai thêm người. Ma trận ở mục 4 lấy từ DB sau khi chạy đủ migration, mục 6 lấy từ `ProjectPermissionTable`. Luồng nghiệp vụ
chi tiết ở `docs/06`.

## 1. Bốn thứ khác nhau

Một người có đủ cả 4 thứ này cùng lúc, và 4 thứ này độc lập với nhau.

| Lớp | Lưu ở đâu | Dùng để | Số lượng | Ví dụ với chị Chi |
|---|---|---|---|---|
| Role hệ thống | `roles`, `user_roles` | Được mở chức năng nào, thấy dữ liệu tới đâu | 5 | `MANAGER` |
| Chức vụ | `positions` | Hiển thị trên hồ sơ, **không dùng để phân quyền** | 9 ở dữ liệu mẫu | Trưởng phòng |
| Vị trí trên sơ đồ tổ chức | `departments.head_employee_id`, `teams.lead_employee_id`, `is_executive` | Ai duyệt đơn cho ai, ai tạo dự án | Theo sơ đồ | Trưởng phòng Phát triển phần mềm |
| Tư cách trên dự án | `project_members` và suy ra từ sơ đồ | Làm được gì trong một dự án | 3 vai trò dự án, 7 tư cách | Trưởng phòng chủ quản của dự án HRM |

Hệ quả cần nhớ:

- Đổi chức vụ của một người không đổi quyền của người đó.
- `MANAGER` là role, PM là vai trò trên một dự án. Hai thứ không liên quan: nhân viên role `EMPLOYEE` vẫn làm PM được nếu được chọn.
- Giám đốc không phải role. Giám đốc là trưởng phòng ban có `is_executive = true`.

## 2. Actor trong báo cáo

`docs/06` gộp 7 actor: Admin, HR, Employee, Manager/Trưởng bộ phận, Giám đốc, PM, Hệ thống. Khi vẽ use case nên tách Manager thành
Trưởng team và Trưởng phòng vì quyền khác nhau (ví dụ tạo dự án), thành 8 actor.

| Actor | Nhận biết bằng |
|---|---|
| Admin | Role `ADMIN` |
| HR | Role `HR` (một văn phòng) hoặc `HR_COMPANY` (toàn công ty) |
| Employee | Role `EMPLOYEE` |
| Trưởng team | `teams.lead_employee_id` |
| Trưởng phòng | `departments.head_employee_id` |
| Giám đốc | Trưởng phòng ban `is_executive` |
| PM | Dòng `project_members` có `role = 'PM'` |
| Hệ thống | Job, listener |

## 3. Năm role

| Role | Phạm vi dữ liệu | Số quyền | Có sẵn và không xoá được | Ý nghĩa |
|---|---|---:|---|---|
| `ADMIN` | Toàn công ty | 34 | Có | Quản trị hệ thống, role, audit, gỡ rối dự án |
| `HR` | Văn phòng của mình | 30 | Có | HR một văn phòng |
| `HR_COMPANY` | Toàn công ty | 33 | Không | Bộ quyền của `HR`, rộng hơn về phạm vi, thêm 3 quyền lương (`payroll:manage`, `payroll:approve`, `payroll:config`) |
| `MANAGER` | Team của mình | 8 | Có | Quản lý trực tiếp |
| `EMPLOYEE` | Bản thân | 4 | Có | Nhân viên |

Admin tạo thêm role qua `POST /api/roles`. Hai role `HR` và `HR_COMPANY` khác nhau đúng ở phạm vi dữ liệu. Người được gán cả hai thì lấy
phạm vi rộng hơn.

## 4. Ma trận role và quyền

`x` là có quyền. Quyền hệ thống chỉ mở cửa chức năng; dữ liệu thấy được vẫn bị cắt theo phạm vi ở mục 3.

| Quyền | ADMIN | HR | HR_COMPANY | MANAGER | EMPLOYEE |
|---|---|---|---|---|---|
| `allocation:read` | x | x | x |  |  |
| `announcement:manage` | x | x | x |  |  |
| `announcement:read` | x | x | x | x | x |
| `approval:read-all` | x | x | x |  |  |
| `attendance:kiosk` | x | x | x |  |  |
| `attendance:manage` | x | x | x |  |  |
| `attendance:punch` | x | x | x | x | x |
| `attendance:read` | x | x | x | x | x |
| `audit:read` | x |  |  |  |  |
| `calendar:manage` | x | x | x |  |  |
| `contract:manage` | x | x | x |  |  |
| `contract:read` | x | x | x |  |  |
| `employee:manage` | x | x | x |  |  |
| `employee:read` | x | x | x | x |  |
| `employee:sensitive` | x | x | x |  |  |
| `employee:transfer` | x | x | x | x |  |
| `face:manage` | x | x | x |  |  |
| `file:read-all` | x | x | x |  |  |
| `kpi:manage` | x |  | x |  |  |
| `kpi:read` | x | x | x |  |  |
| `org:manage` | x | x | x |  |  |
| `payroll:approve` |  |  | x |  |  |
| `payroll:config` |  |  | x |  |  |
| `payroll:manage` |  |  | x |  |  |
| `payroll:read` |  | x | x |  |  |
| `policy:manage` | x | x | x |  |  |
| `policy:read` | x | x | x |  |  |
| `project:manage` | x |  |  |  |  |
| `project:read` | x | x | x | x | x |
| `role:assign` | x |  |  |  |  |
| `role:manage` | x |  |  |  |  |
| `role:read` | x | x | x |  |  |
| `session:read-all` | x |  |  |  |  |
| `skill:manage` | x | x | x |  |  |
| `skill:read` | x | x | x | x |  |
| `skill:verify` | x | x | x | x |  |
| `user:create` | x | x | x |  |  |
| `user:lock` | x | x | x |  |  |
| `user:read` | x | x | x |  |  |
| `user:update` | x | x | x |  |  |
| `work-category:manage` | x |  |  | x |  |

`attendance:manage` là một mã duy nhất cho quyết ngày thiếu giờ ra (MISSING_OUT), ghi sự cố, HR sửa công và xem hàng chờ; HR chỉ xử lý nhân viên văn phòng mình, `HR_COMPANY` và Admin toàn công ty. Nhân viên tự giải trình công của mình không cần quyền này.

Cùng quyền `attendance:manage`, HR văn phòng xem và chốt công văn phòng của mình. Tài khoản có phạm vi toàn công ty xem và chốt thay mọi văn phòng, trả lại công văn phòng có lý do trước khi chốt kỳ, và chốt kỳ khi đủ văn phòng.

Quyền `payroll:*` (đặc tả lương mục 6): Admin hệ thống **không** có (ngoại lệ so với quy tắc "quyền mới gán ADMIN"; điểm mở 7, vẫn có thể gán qua `role:manage`), nên ADMIN 34 quyền chưa kể 4 quyền lương. `HR` chỉ có `payroll:read` (văn phòng mình); `payroll:manage`, `payroll:approve`, `payroll:config` chỉ `HR_COMPANY`. Quản lý và nhân viên không có quyền lương. Việc HR văn phòng xử lý thắc mắc phiếu lương chưa có quyền riêng, quyết khi viết luồng thắc mắc.

Quyền `kpi:*` (đề xuất KPI, phiếu `docs/agent/tasks/kpi.md`): `kpi:read` cho HR xem KPI và tiến độ khóa trong phạm vi dữ liệu; `kpi:manage` cho HR công ty mở khóa tháng đã khóa, có lý do. PM chấm điểm và sếp trực tiếp xem, sửa, khóa KPI không cần quyền hệ thống (xét theo vai trò trong dự án và sơ đồ tổ chức).

Lưu ý: nhân viên tạo đơn nghỉ, xem phiếu lương của mình không cần quyền trong bảng này vì đó là dữ liệu của chính họ. Quyền trong dự án
không nằm ở đây mà ở mục 6.

## 5. Tư cách trên dự án suy ra thế nào

Ma trận dự án **không** theo 5 role. Mỗi lần gọi API, hệ thống tính người đang đăng nhập có những tư cách nào trên đúng dự án đó, rồi tra
bảng ở mục 6. Một người có thể có nhiều tư cách và được cộng quyền.

| Tư cách | Điều kiện |
|---|---|
| `PM`, `MEMBER`, `OBSERVER` | Có dòng `project_members` còn hiệu lực với vai trò đó |
| `OWNER_HEAD` | Là trưởng phòng của phòng chủ quản dự án |
| `DIRECTOR` | Là giám đốc |
| `ADMIN` | Có quyền `project:manage` |
| `ALLOCATION_READER` | Có quyền `allocation:read` với phạm vi cả công ty (`HR_COMPANY`, `ADMIN`); HR văn phòng không có |

Role chỉ ảnh hưởng tới dự án qua 2 tư cách cuối. Ví dụ `manager@test.com` (Bình) mở dự án MINHLONG thấy nút quản lý vì Bình là PM ở đó,
không phải vì Bình có role `MANAGER`. Sang dự án Bình không tham gia thì Bình chỉ là người ngoài.

## 6. Ma trận trên dự án

| Hành động | PM | Thành viên | Quan sát | Trưởng phòng chủ quản | Giám đốc | Admin | Đọc phân bổ (HR) |
|---|---|---|---|---|---|---|---|
| Xem nội dung việc | x | x | x | x | x | x | |
| Xem phân bổ, năng lực | x | | | x | x | x | x |
| Sửa thông tin dự án | x | | | x | x | x | |
| Sửa loại, phòng, văn phòng, đổi PM | | | | x | x | x | |
| Thêm, bớt người quan sát | x | | | x | x | x | |
| Thêm, bớt thành viên | x | | | x | x | x | |
| Đóng dự án | | | | x | x | x | |
| Tạo việc | x | x | | x | x | x | |
| Sửa mọi việc, giao việc, xem cảnh báo | x | | | x | x | x | |
| Bình luận | x | x | x | x | x | x | |
| Quản lý sprint | x | | | x | x | x | |
| Log giờ | x | x | | | | | |

Thành viên sửa được việc do mình tạo hoặc đang làm, không sửa được việc của người khác. Người ngoài dự án, gồm cả HR, không mở được việc
(404). HR toàn công ty xem được số liệu tổng và phân bổ, không xem nội dung việc. Thành viên chỉ thấy tải (giờ ở dự án, vùng) của chính mình.

Trang **Phân bổ nhân sự** (`/allocations`, lịch phân bổ của một người trên mọi dự án) mở cho mọi người: ai cũng xem lịch của
mình; trưởng team, trưởng phòng xem cấp dưới trên sơ đồ; giám đốc và `project:manage` xem mọi người; `allocation:read` **theo
phạm vi dữ liệu** (HR văn phòng chỉ văn phòng mình, `HR_COMPANY` và Admin cả công ty). Luật nằm ở `AllocationViewerScope`
(README module project mục 8.6). Cột "Đọc phân bổ (HR)" ở bảng trên chỉ là HR toàn công ty. HR văn phòng không mở màn năng
lực, đơn phân bổ, tổng quan của dự án, nhưng ở danh sách người tham gia vẫn thấy % của người văn phòng mình (cùng luật lịch).

## 7. Ai tạo dự án

Không có bước đăng ký. Người có quyền tạo dự án rồi chọn PM ngay lúc tạo. Dựa vào vị trí trên sơ đồ tổ chức, không dựa vào role.

| Người | Tạo được | Ví dụ ở dữ liệu mẫu |
|---|---|---|
| Giám đốc | Mọi phòng | `thanh.nv@demo-org.local` |
| Trưởng phòng | Chỉ phòng mình | `chi.dq@demo-org.local` tạo cho PTPM; tạo cho phòng Kinh doanh bị 403 |
| Admin | Mọi phòng, để gỡ rối | `admin@test.com` |
| Trưởng team | Không | `manager@test.com` bị 403 dù có role `MANAGER` |
| HR, Employee | Không, trừ khi đang là trưởng phòng | `hr@test.com` tạo được cho HCNS vì là trưởng phòng HCNS |

Nút "Tạo dự án" hiện theo `GET /api/projects/create-scope`. API chặn lại lần nữa khi gửi lên.

## 8. Ai thêm người

| Việc | PM | Trưởng phòng chủ quản | Giám đốc | Admin | Thành viên, HR, người ngoài |
|---|---|---|---|---|---|
| Thêm, bớt thành viên | Có | Có | Có | Có | Không |
| Thêm, bớt người quan sát | Có | Có | Có | Có | Không |
| Đổi PM | Không | Có | Có | Có | Không |

- Chọn người từ một team tổ chức, một dự án cũ hoặc từng người, rồi tick. Không có bảng đội riêng.
- Người đang nghỉ dài hạn hoặc đã nghỉ việc không hiện trong danh sách chọn.
- Bớt người hoặc đổi PM: việc đang mở của người đó về "chưa giao".
- Thêm người vào dự án qua đề xuất phân bổ có duyệt (3.4). Từ workload bước 3 đề xuất không còn %, không còn trần 100%:
  tải tính từ task, xét khi giao việc (README module `project` mục 7.2, 8.3).

## 9. Tài khoản để thử

Chạy các script theo `CHAY-LOCAL.md`. Mật khẩu `Admin12345`.

| Tài khoản | Role | Vị trí | Dùng để thử |
|---|---|---|---|
| `admin@test.com` | `ADMIN` | Không có hồ sơ | Gỡ rối, không log giờ |
| `thanh.nv@demo-org.local` | `MANAGER` | Giám đốc | Tạo dự án mọi phòng |
| `chi.dq@demo-org.local` | `MANAGER` | Trưởng phòng PTPM | Tạo, đóng dự án của phòng |
| `manager@test.com` | `MANAGER` | Trưởng team Backend, PM dự án HRM, MINHLONG | Quản lý việc, thêm người |
| `employee@test.com` | `EMPLOYEE` | Thành viên HRM | Góc nhìn thành viên |
| `hr@test.com` | `HR` | Trưởng phòng HCNS | Xem phân bổ, không xem nội dung việc |
