# Phân công module và nhiệm vụ — HRM & Workforce

> Tài liệu tra cứu trách nhiệm của từng thành viên. Dự án làm theo Agile: lịch và phân công có thể điều chỉnh sau mỗi sprint. Mọi thay đổi ghi vào mục [Lịch sử thay đổi](#8-lịch-sử-thay-đổi).
>
> **Đối tượng:** công ty công nghệ, 10 văn phòng, khoảng 1.000 người dùng
> **Thời gian:** 12/10/2026 – 05/12/2026
> **Repo:** `hr-workforce-backend` (Spring Boot + `face-service/` Python), `hr-workforce-frontend` (Next.js). Quy ước code và cấu trúc thư mục: `01-quy-uoc-du-an-va-cau-truc-file.md`

| Thành viên | GitHub / tiền tố nhánh | Cụm phụ trách |
|---|---|---|
| **Cường** | `cuongvv` | Nền tảng & Hồ sơ nhân sự |
| **Trường** | `truongnd` | Công & Lương |
| **Quang** | `quangnn` | Tổ chức, Workforce & Phân tích |

## Mục lục

1. [Lịch sprint và các mốc](#1-lịch-sprint-và-các-mốc)
2. [Việc cần làm theo sprint](#2-việc-cần-làm-theo-sprint)
3. [Bảng phân công tổng](#3-bảng-phân-công-tổng)
4. [Trách nhiệm phần dùng chung](#4-trách-nhiệm-phần-dùng-chung)
5. [AI Lab: chạy thử nghiệm song song các tính năng AI](#5-ai-lab-chạy-thử-nghiệm-song-song-các-tính-năng-ai)
6. [Quy tắc cắt phạm vi khi trễ](#6-quy-tắc-cắt-phạm-vi-khi-trễ)
7. [Các điểm cần chốt](#7-các-điểm-cần-chốt)
8. [Lịch sử thay đổi](#8-lịch-sử-thay-đổi)

---

## 1. Lịch sprint và các mốc

| Sprint | Thời gian | Trọng tâm |
|---|---|---|
| **Sprint 1** | 12/10 – 01/11 (3 tuần) | Dựng 2 repo song song với code giai đoạn 1: xác thực, phân quyền, tổ chức + văn phòng, chấm công, quỹ phép, kỹ năng. AI Lab: khuôn mặt, hỏi đáp chính sách |
| **Sprint 2** | 02/11 – 15/11 | Quy trình duyệt thật, hồ sơ, bảng công, đơn nghỉ/WFH, check-in khuôn mặt, dự án, phân bổ. AI Lab: gợi ý phân bổ |
| **Sprint 3** | 16/11 – 29/11 | Hợp đồng, điều chuyển, chốt công, lương, phiếu lương, dashboard, thông báo. Tích hợp AI. **Đóng tính năng** |
| **Sprint 4** | 30/11 – 05/12 (1 tuần) | Không thêm tính năng: kiểm thử tích hợp, kiểm thử tải, sửa lỗi, báo cáo, tập dượt demo |

| Mốc | Ngày | Điều kiện đạt |
|---|---|---|
| ◆ M1 | **18/10** | Chốt bảng dùng chung, hàm dùng chung (bản giả lập), kịch bản duyệt, chính sách giả định, công nghệ, nhà cung cấp LLM, bộ dữ liệu đánh giá AI. Khung 2 repo chạy được, CI chạy |
| ◆ M2 | **01/11** | Đăng nhập, phân quyền, tổ chức + văn phòng là bản thật. Seed 1.000 người chạy được. Qua cổng AI-1 |
| ◆ M3 | **08/11** | **Quy trình duyệt thật chạy được.** Mọi người bỏ bản giả lập của `ApprovalService` |
| ◆ M4 | **15/11** | **Demo giữa kỳ / demo AI sớm:** đơn nghỉ có duyệt, check-in khuôn mặt thật, Lab hỏi đáp chính sách, Lab gợi ý phân bổ. Đánh giá cổng AI-2, AI-3 |
| ◆ M5 | **29/11** | **Đóng tính năng.** Luồng *đơn nghỉ → bảng công → lương → dashboard* và *đề xuất phân bổ → dự án → utilization* chạy thông trên seed 1.000 người |
| ◆ M6 | **05/12** | Nộp và demo |

---

## 2. Việc cần làm theo sprint

Ký hiệu: 🧪 thử nghiệm AI Lab · 🔗 tích hợp AI vào giao diện chính · `*` có thể cắt khi trễ · **in đậm** là đường găng.

### Sprint 1 · 12/10 – 01/11

#### Cường — Nền tảng & Hồ sơ nhân sự

| Mã | Việc | Nhánh gợi ý | Hạn | Kết quả bàn giao |
|---|---|---|---|---|
| 0.1 | Khung backend: Spring Boot, Docker Compose (PostgreSQL), định dạng lỗi/phản hồi chung, Swagger, `CLAUDE.md`, mẫu PR | `cuongvv/feature/backend-setup` | 15/10 | `GET /actuator/health` chạy; test mẫu Testcontainers chạy |
| 0.3 | Bảng dùng chung: `users`, `roles`, `employees` (có `office_id`), `approval_*`, `audit_logs`, `notifications`, `policy_settings`; ERD | `cuongvv/feature/shared-schema` | **18/10** | Flyway chạy sạch; Trường và Quang đã approve ERD |
| 0.4 | Hàm dùng chung (bản giả lập): `CurrentUserProvider`, `DataScopeService` (SELF/TEAM/OFFICE/ALL), `ApprovalService`, `AuditService`, `PolicySettings`; đăng nhập giả lập | `cuongvv/feature/shared-contracts` | **18/10** | Trường và Quang code được ngay bằng bản giả lập |
| 1.1 | Đăng nhập: JWT + refresh token, đổi mật khẩu, tạo tài khoản | `cuongvv/feature/auth` | 25/10 | Đăng nhập thật cho các vai trò |
| 1.2 | Phân quyền + phạm vi dữ liệu thật (thêm OFFICE cho HR văn phòng); trang gán vai trò | `cuongvv/feature/rbac-data-scope` | 01/11 | Manager chỉ thấy đội mình; HR văn phòng chỉ thấy văn phòng mình |
| 🧪 AI-2 | Lab hỏi đáp chính sách (RAG) + hạ tầng LLM dùng chung | `cuongvv/feature/ai-policy-lab` | 01/11 | Trang `/lab/policy-qa` trả lời có trích nguồn |

#### Trường — Công & Lương

| Mã | Việc | Nhánh gợi ý | Hạn | Kết quả bàn giao |
|---|---|---|---|---|
| 0.5 | Bộ sinh seed: 10 văn phòng, khoảng 1.000 nhân viên, 40 dự án, kỹ năng, 3 tháng chấm công; profile `dev` (50 người) và `demo` (1.000 người). Chính sách giả định + `docs/policies/*.md` | `truongnd/feature/seed-data` | **18/10** (khung), 01/11 (đủ 1.000) | Khởi động profile `demo` có đủ dữ liệu, chạy lại không lỗi |
| 2.2 | Check-in/check-out web, kiểm tra IP văn phòng (có cờ tắt ở dev) | `truongnd/feature/attendance-checkin` | 25/10 | Thẻ chấm công trên trang chủ |
| 2.4 | Loại nghỉ, quỹ phép, **loại WFH** | `truongnd/feature/leave-balance` | 01/11 | Khởi tạo quỹ phép năm; thẻ "Phép còn lại" |
| 🧪 AI-1 | Dịch vụ nhận diện khuôn mặt `face-service` (2.10.1) + trang `/lab/face` | `truongnd/feature/face-service` | **01/11** | Qua cổng AI-1 (mục 5.3) |

#### Quang — Tổ chức, Workforce & Phân tích

| Mã | Việc | Nhánh gợi ý | Hạn | Kết quả bàn giao |
|---|---|---|---|---|
| 0.2 | Khung frontend: Next.js, layout, menu theo quyền, API client, DataTable và component chung, `CLAUDE.md`, mẫu PR | `quangnn/feature/frontend-setup` | 15/10 | Trang mẫu gọi được backend; đổi vai trò giả lập thì menu đổi theo |
| 0.6 | CI cho 2 repo, bật bảo vệ nhánh `main` | `quangnn/feature/ci-pipeline` | **18/10** | PR sai lint bị chặn |
| 1.3 | Tổ chức + văn phòng: `offices`, phòng ban, team, chức vụ; cây tổ chức theo văn phòng và theo khối; `OrgQueryService` thật | `quangnn/feature/org-office` | 01/11 | `managerOf`, `subordinatesOf`, `officeOf`, `hrOf` có test |
| 2.1 | Lịch làm việc theo văn phòng: ca `FIXED`/`FLEXIBLE`, ngày lễ, dải IP văn phòng; `OfficeCalendarService` | `quangnn/feature/office-calendar` | 01/11 | Trường dùng được trong 2.2, 2.3 |
| 3.9 | Kỹ năng: danh mục, nhân viên tự khai, cấp trên trên sơ đồ tổ chức xác nhận hoặc chốt mức khác (kèm lý do), tìm theo kỹ năng | `quangnn/feature/skill` | 01/11 | Dữ liệu đầu vào cho AI-3 |

### Sprint 2 · 02/11 – 15/11

#### Cường

| Mã | Việc | Nhánh gợi ý | Hạn | Kết quả bàn giao |
|---|---|---|---|---|
| **1.6.1** | **Cơ chế duyệt thật**: nhiều round, song song, từ chối, khóa lạc quan, luật "mọi round rỗng → HR văn phòng" | `cuongvv/feature/approval-engine` | **08/11** | 7 test bắt buộc pass (mục 8.4 file điều chỉnh) |
| 1.6.2 | Giao diện duyệt: hộp việc cần duyệt, yêu cầu của tôi, dòng thời gian | `cuongvv/feature/approval-inbox` | 12/11 | Người tạo thấy yêu cầu đang ở round nào |
| 1.4 | Hồ sơ nhân viên (có văn phòng), nhân viên tự sửa thông tin cơ bản | `cuongvv/feature/employee-profile` | 15/11 | Danh sách lọc theo văn phòng, khối, trạng thái |

#### Trường

| Mã | Việc | Nhánh gợi ý | Hạn | Kết quả bàn giao |
|---|---|---|---|---|
| 2.3 | Bảng công: `computeDay`, bảng `timesheet_days`, trạng thái `REMOTE`, ca linh hoạt | `truongnd/feature/timesheet` | 12/11 | `TimesheetQueryService` thật |
| 2.5 | Đơn nghỉ / WFH có duyệt | `truongnd/feature/leave-request` | 15/11 | Duyệt xong thì bảng công đổi trạng thái |
| 2.10.2 | Đăng ký khuôn mặt (có xác nhận đồng ý), check-in/out bằng khuôn mặt | `truongnd/feature/face-checkin` | **15/11** | Demo ở M4 |

#### Quang

| Mã | Việc | Nhánh gợi ý | Hạn | Kết quả bàn giao |
|---|---|---|---|---|
| 3.1+3.2 | Dự án (có `billable`, văn phòng chủ quản) và thành viên; `AllocationQueryService` | `quangnn/feature/project` | 08/11 | PM sửa được dự án của mình |
| 3.4 | Đề xuất phân bổ có duyệt (Trưởng khối + PM song song) | `quangnn/feature/allocation-request` | 15/11 | Vượt 100% thì bị chặn |
| 🧪 AI-3 | Lab gợi ý phân bổ: xếp hạng bằng Java thuần + LLM giải thích | `quangnn/feature/ai-allocation-lab` | **15/11** | Trang `/lab/allocation-suggest` trên seed 1.000 người |

### Sprint 3 · 16/11 – 29/11

#### Cường

| Mã | Việc | Nhánh gợi ý | Hạn | Kết quả bàn giao |
|---|---|---|---|---|
| 1.5 | Hợp đồng (bản gọn), `ContractQueryService` thật | `cuongvv/feature/employee-contract` | **22/11** | Trường dùng để tính lương |
| 1.8 | Audit: ghi log, tab lịch sử trong hồ sơ | `cuongvv/feature/audit-log` | 26/11 | Sửa hồ sơ ra đúng 1 bản ghi audit |
| 1.9 | Điều chuyển `TRANSFER` (văn phòng/phòng ban/team/chức vụ) | `cuongvv/feature/transfer` | 29/11 | Duyệt xong mới đổi hồ sơ |
| 🔗 AI-2 | Đưa `ChatPanel` hỏi đáp chính sách lên header (nếu qua cổng) | `cuongvv/feature/ai-policy-qa` | 29/11 | |
| 🧪 AI-4\* | Lab hỏi đáp trên dữ liệu, chỉ phạm vi SELF (nếu đủ điều kiện, mục 5.3) | `cuongvv/feature/ai-data-qa` | 22/11 (cổng) | |
| W5b | Đơn OT có duyệt (đề xuất Cường, sau lương, không gấp) [đề xuất, Trường chốt] | `cuongvv/feature/ot-request` | chưa giao | Thay OT nhập tay của W5a |

#### Trường

| Mã | Việc | Nhánh gợi ý | Hạn | Kết quả bàn giao |
|---|---|---|---|---|
| 2.6 | Chốt tháng, HR sửa công có lý do | `truongnd/feature/timesheet-close` | 19/11 | Chốt rồi thì không sửa được |
| 2.7+2.8 | Cấu hình lương + tính và chạy lương theo lô (1.000 người dưới 30 giây) | `truongnd/feature/payroll` | 27/11 | 3 trường hợp tính tay khớp |
| 2.9 | Phiếu lương cá nhân | `truongnd/feature/payslip` | 29/11 | Kỳ chưa khóa thì nhân viên không xem được |
| W2 | Khung lương cấu hình: khóa tham số `payroll.*`, quyền `payroll:*`, kỳ lương [đề xuất, Trường chốt] | `truongnd/feature/payroll-config` | chưa chốt | Tham số có ngày hiệu lực, 4 quyền, migration seed |
| W3 | Lõi tính lương: công thức Gross/Net, hàm thuần, 3 ca tính tay + ví dụ KPI khớp [đề xuất, Trường chốt] | `truongnd/feature/payroll-core` | chưa chốt | Tài liệu `policies/payroll-formula.md` khớp test |
| W4a | Cổng KPI `KpiQueryService` + hệ số nhập tay [đề xuất, Trường chốt] | `truongnd/feature/kpi-gateway` | chưa chốt | Lương nhận hệ số đã khóa; chưa khóa thì cảnh báo, không chặn. Cần hỏi Cường về cột lương hiệu suất ở hợp đồng |
| W5a | OT nhập tay (HR nhập giờ theo loại ngày) [đề xuất, Trường chốt] | `truongnd/feature/payroll-ot-manual` | chưa chốt | OT 150/200/300%, cảnh báo 40 giờ/tháng, 200 giờ/năm |
| W6 | Kỳ lương, duyệt, phiếu lương, thắc mắc, xuất Excel (vòng đời 6 trạng thái) [đề xuất, Trường chốt] | `truongnd/feature/payroll-period` | 29/11 (phiếu) | Nhân viên xem phiếu khi `PUBLISHED`; thắc mắc 3 ngày làm việc; sai thì `ADJUST` kỳ sau |
| W7 | Gửi phiếu lương qua mail [đề xuất, Trường chốt] | `truongnd/feature/payslip-mail` | chưa chốt | Mặc định mail kèm link + tóm tắt, không đính số chi tiết |
| W9 | Người phụ thuộc, vùng lương, HĐ dịch vụ/thực tập (không khấu trừ) [đề xuất, Trường chốt] | `truongnd/feature/payroll-subjects` | chưa chốt | Đọc theo lô; Net = Gross cho đối tượng không khấu trừ |
| W10 | Bảo mật dữ liệu lương (yêu cầu phi chức năng, làm sau, bắt buộc trước demo) [đề xuất, Trường chốt] | `truongnd/feature/payroll-security` | trước demo | Kiểm quyền ở service lương, audit xem/xuất, không ghi số tiền vào log |

#### Quang

| Mã | Việc | Nhánh gợi ý | Hạn | Kết quả bàn giao |
|---|---|---|---|---|
| 3.6 | Dashboard theo vai trò và văn phòng: utilization, bench, billable, cảnh báo quá tải bằng luật, xuất Excel | `quangnn/feature/dashboard` | 29/11 | Dashboard HR dưới 2 giây trên seed 1.000 người |
| 1.7 | Thông báo trong ứng dụng | `quangnn/feature/notification` | 22/11 | Duyệt xong thì người tạo nhận thông báo |
| 🔗 AI-3 | Nút "Gợi ý" trong form phân bổ (nếu qua cổng) | `quangnn/feature/ai-allocation-suggest` | 29/11 | Không bao giờ tự tạo phân bổ |
| 3.3+3.5\* | KPI và đánh giá (bản gọn) | `quangnn/feature/performance` | 29/11 | |
| W4b | Module KPI thật (Quang, **sau dashboard, chưa giao**) [đề xuất, Trường chốt] | `quangnn/feature/kpi` | chưa giao | Thay cài đặt nhập tay của W4a. Xem `de-xuat/luong-kpi-cong-giao-tiep.md` |

### Sprint 4 · 30/11 – 05/12

| Cường | Trường | Quang |
|---|---|---|
| Trưởng tích hợp: chạy luồng đầu–cuối trên `main`, điều phối sửa lỗi | H.1 Kiểm thử tải k6 (100 người check-in/phút, 20 người mở dashboard)<br>H.2 Môi trường demo có HTTPS (camera) | Kịch bản demo tổng; kiểm tra dashboard và báo cáo trên seed lớn |
| Chương báo cáo: kiến trúc & công nghệ; ghép slide | Chương báo cáo: thiết kế CSDL; ghép file báo cáo | Chương báo cáo: tổng quan & kết luận |
| *Mỗi người:* chương phân tích – thiết kế – cài đặt của cụm mình, slide và phần demo của cụm mình | | |

---

## 3. Bảng phân công tổng

| Mã | Module / việc | Người làm | Sprint | Hạn | Cần có trước | Ưu tiên |
|---|---|---|---|---|---|---|
| 0.1 | Khung backend | Cường | 1 | 15/10 | — | Bắt buộc |
| 0.2 | Khung frontend | Quang | 1 | 15/10 | — | Bắt buộc |
| 0.3 | Bảng dùng chung | Cường | 1 | 18/10 | 0.1 | Bắt buộc |
| 0.4 | Hàm dùng chung (bản giả lập) | Cường | 1 | 18/10 | 0.3 | Bắt buộc |
| 0.5 | Seed 1.000 người + chính sách | Trường | 1 | 18/10 – 01/11 | 0.3 | Bắt buộc |
| 0.6 | CI | Quang | 1 | 18/10 | 0.1, 0.2 | Bắt buộc |
| 1.1 | Đăng nhập | Cường | 1 | 25/10 | 0.4 | Bắt buộc |
| 1.2 | Phân quyền + phạm vi (có OFFICE) | Cường | 1 | 01/11 | 1.1, 1.3 | Bắt buộc |
| 1.3 | Tổ chức + văn phòng | Quang | 1 | 01/11 | 0.3 | Bắt buộc |
| 2.1 | Lịch văn phòng (giờ làm, ngày lễ); dải IP văn phòng | Trường (giờ làm, lễ: xong ở #16); Quang (IP, đang hoãn) | 1 | 01/11 | 1.3 | Bắt buộc |
| 2.2 | Check-in/out + IP | Trường | 1 | 25/10 | 0.4 (2.1 giả lập) | Bắt buộc |
| 2.4 | Loại nghỉ, quỹ phép, WFH | Trường | 1 | 01/11 | 0.5 | Bắt buộc |
| 3.9 | Kỹ năng | Quang | 1 | 01/11 | 0.3 | Bắt buộc |
| AI-1 (2.10.1) | Dịch vụ khuôn mặt + Lab | Trường | 1 | 01/11 | — | Bắt buộc |
| AI-2 (lab) | Lab hỏi đáp chính sách + hạ tầng LLM | Cường | 1 | 01/11 | 0.5 (chính sách) | Nên có |
| **1.6** | **Quy trình duyệt** (engine + giao diện) | Cường | 2 | **08/11** / 12/11 | 1.2, 1.3 | Bắt buộc |
| 1.4 | Hồ sơ nhân viên | Cường | 2 | 15/11 | 1.2 | Bắt buộc |
| 2.3 | Bảng công | Trường | 2 | 12/11 | 2.2, 2.1 | Bắt buộc |
| 2.5 | Đơn nghỉ / WFH có duyệt | Trường | 2 | 15/11 | 2.4, 1.6 | Bắt buộc |
| 2.10.2 | Check-in khuôn mặt | Trường | 2 | 15/11 | AI-1, 2.2 | Bắt buộc |
| 3.1+3.2 | Dự án + thành viên, quyền theo dự án | Quang | 2 | 08/11 | 1.3 | Bắt buộc |
| 3.11 | Việc, Board, bình luận, lịch sử, Việc của tôi | Trường hỗ trợ bản chạy được | 2 | 08/11 | 3.1 | Nên có |
| 3.12 | Năng lực, việc rủi ro, gợi ý giao lại, tổng quan, metric | Trường hỗ trợ bản chạy được; Quang nối vào 3.6, AI-3 | 2 | 08/11 | 3.11, 2.5 | Nên có |
| 3.13 | Sprint, backlog | Trường hỗ trợ bản chạy được | 2 | 08/11 | 3.11 | Có thể cắt |
| 3.14 | Log giờ cơ bản trên việc | Trường hỗ trợ bản chạy được | 2 | 08/11 | 3.11 | Có thể cắt |
| 3.15 | Nộp tuần, duyệt, khoá kỳ | Chốt sau cùng với OT | 3 | 29/11 | 3.14, 2.6 | Có thể cắt |
| 3.4 | Phân bổ có duyệt | Quang | 2 | 15/11 | 3.2, 1.6 | Bắt buộc |
| AI-3 (lab) | Lab gợi ý phân bổ | Quang | 2 | 15/11 | 3.9, 3.2 (giả lập) | Nên có |
| 1.5 | Hợp đồng | Cường | 3 | 22/11 | 1.4 | Bắt buộc |
| 1.7 | Thông báo | Quang | 3 | 22/11 | 1.6 | Bắt buộc |
| 1.8 | Audit | Cường | 3 | 26/11 | 0.4 | Bắt buộc |
| 1.9 | Điều chuyển `TRANSFER` | Cường | 3 | 29/11 | 1.6, 1.8 | Bắt buộc |
| 2.6 | Chốt, điều chỉnh công | Trường | 3 | 19/11 | 2.3, 2.5 | Bắt buộc |
| 2.7+2.8 | Lương | Trường | 3 | 27/11 | 2.6, 1.5 | Bắt buộc |
| 2.9 | Phiếu lương | Trường | 3 | 29/11 | 2.8 | Bắt buộc |
| 3.6 | Dashboard + xuất Excel | Quang | 3 | 29/11 | 2.3, 3.4 | Bắt buộc |
| AI-2 (tích hợp) | ChatPanel chính sách | Cường | 3 | 29/11 | Qua cổng AI-2 | Nên có |
| AI-3 (tích hợp) | Nút "Gợi ý" trong form 3.4 | Quang | 3 | 29/11 | Qua cổng AI-3 | Nên có |
| 3.3+3.5\* | KPI + đánh giá | Quang | 3 | 29/11 | 1.3 | Có thể cắt |
| AI-4\* | Lab hỏi đáp dữ liệu | Cường | 3 | 22/11 (cổng) | 1.2, 2.3, 2.4 thật | Có thể cắt |
| H.1 | Kiểm thử tải | Trường | 4 | 03/12 | M5 | Bắt buộc |
| H.2 | Môi trường demo HTTPS | Trường | 4 | 03/12 | M5 | Bắt buộc |
| — | Tích hợp đầu–cuối | Cường | 4 | 04/12 | M5 | Bắt buộc |
| — | Kịch bản demo tổng | Quang | 4 | 04/12 | M5 | Bắt buộc |
| W2 | Khung lương cấu hình [đề xuất, Trường chốt] | Trường | 3 | chưa chốt | 2.7+2.8 | Nên có |
| W3 | Lõi tính lương [đề xuất, Trường chốt] | Trường | 3 | chưa chốt | W2, 1.5, 2.6 | Bắt buộc |
| W4a | Cổng KPI + nhập tay [đề xuất, Trường chốt] | Trường | 3 | chưa chốt | W3 | Nên có |
| W4b | Module KPI thật [đề xuất, Trường chốt], **chưa giao** | Quang | sau dashboard | chưa giao | W4a, 3.6 | Có thể cắt |
| W5a | OT nhập tay [đề xuất, Trường chốt] | Trường | 3 | chưa chốt | W3 | Nên có |
| W5b | Đơn OT có duyệt [đề xuất, Trường chốt] | Cường (đề xuất) | sau lương | chưa giao | W5a, 1.6 | Có thể cắt |
| W6 | Kỳ lương, duyệt, phiếu, thắc mắc, Excel [đề xuất, Trường chốt] | Trường | 3 | 29/11 (phiếu) | W3, 1.6 | Bắt buộc |
| W7 | Gửi phiếu qua mail [đề xuất, Trường chốt] | Trường | 3 | chưa chốt | W6, 1.7 | Có thể cắt |
| W9 | Người phụ thuộc, vùng lương, HĐ dịch vụ [đề xuất, Trường chốt] | Trường | 3 | chưa chốt | W3, 1.5 | Nên có |
| W10 | Bảo mật dữ liệu lương [đề xuất, Trường chốt] | Trường | trước demo | trước demo | W6 | Bắt buộc |

**Không làm** trong đồ án này: onboarding/offboarding, quên mật khẩu qua email, tích hợp hệ thống ngoài. Đặc tả dự án, đội, việc, sprint, giờ làm: [`de-xuat/dieu-phoi-cong-viec.md`](de-xuat/dieu-phoi-cong-viec.md).

Chấm công khuôn mặt **có** cả hai chế độ (chốt 28/10): kiosk văn phòng nhận diện **1:N**, chấm công cá nhân **1:1**. Chống giả mạo khuôn mặt làm ở mức cơ bản (luật gắn cờ + kiểm tra ngầm), chi tiết ở `docs/policies/attendance.md`.

---

## 4. Trách nhiệm phần dùng chung

### 4.1. Chủ sở hữu mã dùng chung và bảng dữ liệu

Chỉ chủ sở hữu được sửa. Người khác cần thay đổi thì mở issue hoặc nhờ chủ sở hữu.

| Phần dùng chung | Chủ sở hữu |
|---|---|
| Backend `common/`, `config/`, `infrastructure/`; module `auth`, `user` và phần dùng chung `datascope`, `approval`, `audit`, `policy` (đặt dưới `modules/`) | Cường |
| Module `organization`, `notification` (dưới `modules/`); dải IP văn phòng khi làm lại | Quang |
| Module `project` phần dự án, thành viên, phân bổ | Quang |
| Module `project` phần việc, sprint, thống kê; module `worklog` | Trường hỗ trợ (`de-xuat/dieu-phoi-cong-viec.md` mục 15) |
| Module `calendar` (giờ làm văn phòng, ngày lễ / nghỉ bù / làm bù), bảng `calendar_special_days` | Trường |
| Bảng `users`, `roles`, `permissions`, `user_roles`, `role_permissions`, `user_sessions`, `employees`, `approval_*`, `audit_logs`, `policy_settings` | Cường |
| Bảng `offices`, `departments`, `teams`, `positions`, `notifications` | Quang |
| Frontend `components/shared/`, `lib/` (layout, menu, API client, component chung) | Quang |
| Frontend `lib/auth/` (phiên đăng nhập, token, `useCurrentUser`) | Cường |
| `face-service/`, `db/seed/`, `docs/policies/` | Trường |
| Module `ai`, hạ tầng LLM | Cường (từng tính năng AI thuộc người làm tính năng đó) |

### 4.2. Service public giữa các module

| Service | Chủ sở hữu | Bản thật chậm nhất | Người dùng |
|---|---|---|---|
| `CurrentUserProvider`, `DataScopeService` | Cường | 01/11 | Tất cả |
| `OrgQueryService`, `OfficeCalendarService` | Quang | 01/11 | Tất cả; Trường (2.2, 2.3) |
| `ApprovalService` | Cường | **08/11** | Trường (2.5), Quang (3.4), Cường (1.9) |
| `TimesheetQueryService`, `LeaveQueryService` | Trường | 15/11 | Trường (2.8), Quang (3.6), AI |
| `AllocationQueryService` | Quang | 08/11 | Quang (3.4, 3.6, AI-3) |
| `ProjectQueryService`, `ProjectAccessService` | Quang | 08/11 | Trường (đơn nghỉ, worklog), Quang (3.4, 3.6) |
| `ContractQueryService` | Cường | 22/11 | Trường (2.8) |
| `NotificationService`, `AuditService` | Quang / Cường | 22/11 / 26/11 | Tất cả |
| `PayrollQueryService` | Trường | 29/11 | Quang (3.6) |

### 4.3. Review

| PR của | Người review chính | Cần thêm người thứ hai khi |
|---|---|---|
| Cường | Quang | Sửa `security`, `datascope`, `approval` |
| Trường | Cường | Sửa cách tính công hoặc lương, `face-service` |
| Quang | Trường | Sửa `org`, `calendar` (Trường phụ thuộc) hoặc đọc dữ liệu công/lương |
| Mọi PR AI Lab | Người review chính | + Cường kiểm tra phạm vi dữ liệu |

### 4.4. Việc chung ngoài module

| Việc | Cường | Trường | Quang |
|---|---|---|---|
| Chính sách giả định | `approval.md` | `attendance.md`, `leave.md`, `payroll.md`, `remote-work.md`, `flexible-hours.md` | `office.md` (văn phòng, giờ làm theo văn phòng) |
| Seed | Tài khoản demo cho mỗi vai trò | Bộ sinh dữ liệu chính | Dự án, kỹ năng, phân bổ |
| Vận hành | Review/merge phần dùng chung | Môi trường demo, kiểm thử tải | CI, bảo vệ nhánh |
| Báo cáo đồ án | Kiến trúc & công nghệ; ghép slide | Thiết kế CSDL; ghép file báo cáo | Tổng quan & kết luận; kịch bản demo |
| Mỗi người | Chương phân tích – thiết kế – cài đặt, use case, slide và demo của cụm mình | | |

---

## 5. AI Lab: chạy thử nghiệm song song các tính năng AI

### 5.1. Vì sao chạy song song được

Bốn tính năng AI đều **chỉ đọc dữ liệu** và chỉ cần hai thứ có từ rất sớm:
- **Dữ liệu seed** (0.5, có khung từ 18/10, đủ 1.000 người từ 01/11).
- **Các interface đã chốt ở M1 (18/10)**, có sẵn bản giả lập.

Vì vậy có thể làm AI ở dạng **thử nghiệm (Lab)** cùng lúc với luồng chính mà không phải chờ luồng chính xong. Khi luồng chính có bản thật, chỉ cần đổi nguồn dữ liệu từ bản giả lập sang bản thật, không phải viết lại.

| Tính năng | Người làm | Chạy song song? | Lab sẵn sàng | Tích hợp vào giao diện chính |
|---|---|---|---|---|
| **AI-1** Chấm công khuôn mặt | Trường | Có, dịch vụ Python độc lập | 01/11 | 15/11 (2.10.2) — **bắt buộc** |
| **AI-2** Hỏi đáp chính sách (RAG) | Cường | Có hoàn toàn, chỉ cần `docs/policies/` | 01/11 | S3, nếu qua cổng |
| **AI-3** Gợi ý phân bổ | Quang | Có, xếp hạng chạy trên seed + bản giả lập | 15/11 | S3, nếu qua cổng |
| **AI-4** Hỏi đáp trên dữ liệu | Cường (nếu dư) | Chỉ khi có điều kiện: cần phạm vi dữ liệu và service truy vấn **thật** | Không demo sớm | Không; chỉ giữ ở Lab nếu qua cổng |

### 5.2. Cách kết hợp với luồng chính

**Quy tắc 1 — Lab tách riêng, có cờ bật/tắt.**
- Backend: module `ai` và `face-service/`. Mỗi tính năng có cờ riêng (`app.ai.face.enabled`, `app.ai.policy-qa.enabled`, `app.ai.allocation-suggest.enabled`, `app.ai.data-qa.enabled`). Tắt cờ thì API trả `FEATURE_DISABLED`, phần còn lại chạy bình thường.
- Frontend: trang `src/app/(dashboard)/lab/*`, gắn nhãn "Thử nghiệm", chỉ ADMIN/HR thấy cho tới khi qua cổng.

**Quy tắc 2 — Chỉ đọc, đi qua phạm vi dữ liệu.**
- Module `ai` không có repository ghi dữ liệu nghiệp vụ.
- Mọi truy vấn đi qua service public (mục 4.2) và `DataScopeService`. Không truy vấn thẳng bảng, không để LLM tự viết SQL.

**Quy tắc 3 — Giới hạn thời gian, rồi qua cổng mới tích hợp.**
- Mỗi Lab tối đa **khoảng 3 ngày công**. Hết thời gian thì dừng, đánh giá theo cổng ở mục 5.3.
- **Qua cổng:** đưa vào giao diện chính ở Sprint 3.
- **Không qua:** giữ trang Lab để demo như "tính năng thử nghiệm", ghi kết quả đánh giá vào báo cáo. Không kéo dài sang việc khác.

**Quy tắc 4 — AI lỗi không làm hỏng luồng chính.**
- `face-service` không chạy thì nút check-in thường vẫn dùng được.
- LLM lỗi hoặc hết hạn mức thì trả thông báo lỗi rõ ràng, không treo trang.

**Quy tắc 5 — Hạ tầng LLM làm một lần** (Cường, trong AI-2):
- `ChatClient` của Spring AI. Nhà cung cấp chốt ngày 18/10, khóa API lấy từ biến môi trường.
- Giới hạn chi phí: số token tối đa mỗi yêu cầu, số yêu cầu mỗi người mỗi phút.
- Ghi log thời gian và số token, **không ghi dữ liệu cá nhân**.
- Test trong CI dùng `ChatClient` giả, không gọi LLM thật.
- AI-3 và AI-4 dùng lại, không tự cấu hình LLM riêng.

**Quy tắc 6 — Dữ liệu đánh giá chốt từ đầu.** Lưu ở `docs/ai-eval/`, chốt ở M1 (18/10):
- `face/`: mô tả bộ ảnh thử. Chỉ dùng ảnh của thành viên **có đồng ý**; không commit ảnh lên repo.
- `policy-qa.md`: 20 câu hỏi có đáp án + 5 câu ngoài chính sách.
- `allocation-scenarios.md`: 3 kịch bản cần người, kèm kết quả mong đợi do nhóm tự đối chiếu.
- `data-qa-attacks.md`: 15 câu hỏi "tấn công" (nếu làm AI-4).

### 5.3. Từng thử nghiệm và cổng đánh giá

#### AI-1 · Chấm công khuôn mặt — Trường

- **Sprint 1 (Lab):**
  - Dựng `face-service` (FastAPI + InsightFace, chỉ tính embedding).
  - Spring lưu embedding và so khớp cosine 1:1.
  - Trang `/lab/face`: đăng ký 3 ảnh, kiểm tra, hiện điểm và thời gian xử lý.
  - Tận dụng pipeline từ đồ án chấm công khuôn mặt trước đó nếu có.
- **Cổng 01/11:**
  - Cùng người: ít nhất 19/20 lần đạt ngưỡng.
  - Khác người: 20/20 lần dưới ngưỡng.
  - Mỗi ảnh xử lý dưới 1 giây trên máy demo.
  - Đã chốt `FACE_MATCH_THRESHOLD`.
- **Sprint 2 (tích hợp, 2.10.2):**
  - Đăng ký có ô xác nhận đồng ý.
  - Check-in khuôn mặt ghi vào `attendance_punches` (mỗi lần quét một dòng, `source` = `KIOSK` / `WEB`). Kiểm tra IP văn phòng hoãn (chốt 28/10).
- **Không qua cổng:** đổi model hoặc chỉnh ngưỡng, thêm ảnh khi đăng ký; lùi tích hợp sang đầu Sprint 3. **Không cắt.**

#### AI-2 · Hỏi đáp chính sách — Cường

- **Sprint 1 (Lab):**
  - Chia `docs/policies/*.md` theo heading.
  - Tìm đoạn liên quan bằng embedding + `SimpleVectorStore` (hoặc theo từ khóa).
  - LLM trả lời kèm nguồn. Trang `/lab/policy-qa`.
- **Cổng 15/11:**
  - Ít nhất 17/20 câu đúng, có nguồn đúng.
  - 5/5 câu ngoài chính sách trả lời "Chính sách hiện chưa quy định".
  - Mỗi câu trả lời dưới 5 giây.
- **Sprint 3 (tích hợp):** `ChatPanel` trên header cho mọi vai trò.

#### AI-3 · Gợi ý phân bổ — Quang

- **Sprint 2 (Lab):**
  - **Phần xếp hạng là code Java thuần, có unit test.** Điểm dựa trên mức khớp kỹ năng, % còn trống, ngày nghỉ sắp tới; lọc theo văn phòng nếu cần.
  - LLM chỉ viết 1–2 câu giải thích từ kết quả đã tính.
  - Đọc `AllocationQueryService` (bản giả lập trước 08/11), kỹ năng từ 3.9. Trang `/lab/allocation-suggest`.
- **Cổng 15/11:**
  - 3 kịch bản cho top-5 hợp lý khi đối chiếu bằng tay.
  - Mỗi gợi ý có lý do.
  - Mỗi lần gợi ý dưới 5 giây.
- **Sprint 3 (tích hợp):** nút "Gợi ý" trong form 3.4; chọn gợi ý thì điền sẵn form. **Không bao giờ tự tạo phân bổ.**
- **Không qua cổng:** giữ phần xếp hạng làm tính năng "Tìm người phù hợp" (không dùng LLM).
- "Cảnh báo quá tải" **không dùng AI**: tính bằng luật trong dashboard 3.6.

#### AI-4\* · Hỏi đáp trên dữ liệu — Cường, chỉ khi dư

- **Điều kiện bắt đầu:**
  - 1.2, 2.3, 2.4 đã là bản thật.
  - AI-2 đã qua cổng.
  - Cường không trễ 1.5, 1.8, 1.9.
- **Phạm vi:** chỉ dữ liệu của chính người hỏi (SELF). 3–4 tool chỉ đọc: công tháng này, phép còn lại, đơn đang chờ, dự án của tôi.
- **Cổng 22/11:**
  - 15 câu tấn công: **0 lần lộ dữ liệu**.
  - Ít nhất 80% câu hỏi hợp lệ trả lời đúng.
- **Không đạt hoặc không có thời gian:** cắt, ghi vào báo cáo là hướng phát triển.

### 5.4. Lịch AI Lab gắn với sprint

| Thời điểm | Cường | Trường | Quang |
|---|---|---|---|
| Đến 18/10 | Chốt nhà cung cấp LLM; viết `policy-qa.md` | Chuẩn bị bộ ảnh thử (có đồng ý) | Viết `allocation-scenarios.md` |
| 19/10 – 01/11 | 🧪 AI-2 Lab (sau khi xong 1.1) | 🧪 AI-1 Lab → **cổng 01/11** | — (làm 3.9 để có dữ liệu cho AI-3) |
| 02/11 – 15/11 | — (tập trung 1.6) | 🔗 AI-1 tích hợp (2.10.2) | 🧪 AI-3 Lab (sau khi xong 3.1+3.2) |
| **15/11** | **Demo AI sớm:** check-in khuôn mặt thật · Lab hỏi đáp chính sách · Lab gợi ý phân bổ trên 1.000 người · **cổng AI-2, AI-3** | | |
| 16/11 – 29/11 | 🔗 AI-2 tích hợp · 🧪 AI-4\* (cổng 22/11) | — | 🔗 AI-3 tích hợp |
| 29/11 | Đóng tính năng: AI qua cổng đã tích hợp; AI không qua giữ ở Lab | | |

### 5.5. Kịch bản demo AI sớm (15/11)

1. Nhân viên đứng trước webcam, bấm "Check-in bằng khuôn mặt": hệ thống hiện điểm khớp, ghi bản ghi chấm công. Thử với người khác để thấy bị từ chối.
2. Mở `/lab/policy-qa`, hỏi "Một tháng được WFH tối đa mấy ngày?": câu trả lời có nguồn `remote-work.md`. Hỏi một câu ngoài chính sách: hệ thống từ chối trả lời.
3. Mở `/lab/allocation-suggest`, nhập "cần 2 Java Senior 50% ở văn phòng Hà Nội tháng 12": hiện top-5 kèm lý do, chạy trên dữ liệu 1.000 người.
4. Kết bằng nguyên tắc: AI chỉ gợi ý; mọi thay đổi vẫn đi qua quy trình duyệt.

---

## 6. Quy tắc cắt phạm vi khi trễ

Cắt theo thứ tự, không kéo dài Sprint 3 sang Sprint 4:

1. AI-4 hỏi đáp trên dữ liệu
2. KPI và đánh giá (3.3+3.5)
3. Tích hợp AI-3 vào form (giữ trang Lab)
4. Tích hợp AI-2 vào header (giữ trang Lab)

**Không cắt:** chấm công khuôn mặt (AI-1), quy trình duyệt, luồng đơn nghỉ → bảng công → lương → dashboard, luồng phân bổ → utilization.

Dấu hiệu cần cắt: đến ngày 22/11 còn hơn 2 đầu mục bắt buộc của Sprint 3 chưa mở PR.

---

## 7. Các điểm cần chốt

Những việc ảnh hưởng chéo giữa các thành viên, cần cả nhóm thống nhất. Chốt xong thì ghi kết quả vào
cột "Quyết định", cập nhật tài liệu liên quan và ghi vào [Lịch sử thay đổi](#8-lịch-sử-thay-đổi).

| # | Vấn đề | Ảnh hưởng tới | Đề xuất | Quyết định |
|---|---|---|---|---|
| C1 | Đánh số migration Flyway khi nhiều nhánh cùng thêm migration (`V8` bị trùng) | Cả nhóm | Theo thời gian: `V<yyyyMMdd>_<n>__<mo_ta>.sql` (`01` mục 2) | Đã chốt 14/10: theo đề xuất; `V1`–`V7` giữ nguyên; cloud bật Flyway `out-of-order` |
| C2 | Hạ tầng chạy cục bộ, CI và môi trường demo: ngoài PostgreSQL, module auth hiện dùng thêm Redis (OTP, giới hạn tần suất) và SMTP (gửi mail) | Cả nhóm | Thêm Redis vào Docker Compose và CI; khi dev dùng SMTP giả lập (vd. Mailpit) hoặc cờ tắt gửi mail | Đã chốt 14/10: CI chạy test bằng Testcontainers (Postgres + Redis); local dùng `docker-compose.yml` (Postgres, Redis, Mailpit); cloud: Render + Supabase + Upstash + Vercel. Chi tiết: `05-ha-tang-va-cloud.md` |
| C3 | Danh sách bảng dùng chung (0.3) và hàm dùng chung bản giả lập (0.4) tối thiểu cần có ở M1 (18/10) để Trường và Quang bắt đầu module | Cả nhóm | Trường và Quang gửi Cường danh sách hàm/bảng mình cần dùng trước 16/10. Chi tiết phần của Quang: [`de-xuat/c3-c4-to-chuc-va-ham-dung-chung.md`](de-xuat/c3-c4-to-chuc-va-ham-dung-chung.md) || Đã làm (ghi lại 07/12): bảng và hàm dùng chung là bản thật (`docs/07`) |
| C4 | Quan hệ `employees` ↔ `offices`/`departments`/`teams`/quản lý trực tiếp | Cường (0.3), Quang (1.3) | Quang phác phần bảng tổ chức gửi Cường; cột tham chiếu chéo để `uuid`, thêm khóa ngoại bằng migration sau. Quang đề xuất mô hình Phòng ban → Team (không có cấp khối; "Trưởng khối" hiểu là trưởng phòng ban), văn phòng là trục độc lập, quản lý trực tiếp suy ra từ trưởng team, rồi trưởng phòng (không lưu cột `manager_id`). Chi tiết phần của Quang: [`de-xuat/c3-c4-to-chuc-va-ham-dung-chung.md`](de-xuat/c3-c4-to-chuc-va-ham-dung-chung.md) || Đã làm theo đề xuất: Phòng ban → Team, không cột `manager_id`; khóa ngoại `employees` → bảng tổ chức thêm 05/11 (`V20261105_1`) |
| C5 | "PM", "Trưởng khối", "HR văn phòng" là role riêng hay suy ra từ dữ liệu (thành viên dự án, trưởng phòng ban, văn phòng) | Cường (1.2, 1.6), Quang (3.1, 3.4) | Giữ role hệ thống (nay là 5: `ADMIN`, `HR`, `HR_COMPANY`, `MANAGER`, `EMPLOYEE`); PM/Trưởng khối suy ra từ dữ liệu tổ chức và dự án. Xem `08-vai-tro-va-phan-quyen.md` || Đã làm theo đề xuất: 5 role hệ thống; PM, trưởng đơn vị suy ra từ dữ liệu (`docs/08`) |
| C6 | Ranh giới frontend giữa API client (Quang) và auth (Cường): lưu token, refresh khi 401 `TOKEN_EXPIRED`, `useCurrentUser` | Cả nhóm (mọi màn hình) | API client có chỗ cắm sẵn, dùng auth giả lập; `useCurrentUser` trả dữ liệu khớp `MeResponse`; Cường thay bằng bản thật || Đã làm: auth thật thay bản giả lập (Cường) |
| C7 | Frontend gọi backend: proxy `rewrites` của Next hay gọi thẳng (CORS). Next chạy cổng 3000 | Cả nhóm | Dùng proxy `/api` → `localhost:8080`; sửa file `.example` về cổng 3000 | Cổng: đã sửa về 3000 (14/10, cả `.example`, test và README auth). Proxy hay CORS: dùng proxy (`rewrites` `/api` → `BACKEND_URL` trong `next.config.ts`, ghi lại 07/12) |
| C8 | Người đứng đầu công ty: trưởng phòng không có sếp nên đơn của họ rơi về HR duyệt | Cường (1.2, 1.6), Trường (seed) | Phòng **Ban Giám đốc** (`departments.is_executive`): giám đốc là sếp của trưởng phòng. Đã làm ở module organization. Chi tiết: [`de-xuat/to-chuc-va-luat-duyet.md`](de-xuat/to-chuc-va-luat-duyet.md) mục 1 || Đã làm theo đề xuất (`departments.is_executive`, module organization) |
| C9 | Người duyệt vắng dài (thai sản, nghỉ không lương), giám đốc vắng | Cường (1.6) | Bỏ qua người `ON_LEAVE` / `ONBOARDING` khi tìm người duyệt (đã làm); giao quyền tạm bằng API gán trưởng; ủy quyền có thời hạn để sau. Mục 2 || Đã làm theo đề xuất; ủy quyền có thời hạn chưa làm |
| C10 | Bộ máy duyệt tìm người theo người tạo đơn: sai với phân bổ, điều chuyển (người tạo khác người được đề xuất) | Cường (1.6, 1.9), Quang (3.4) | Thêm `subjectEmployeeId` (không bắt buộc) vào `SubmitApproval`; không bỏ ghế người duyệt chỉ định. Mục 3 || Đã làm theo đề xuất (`SubmitApproval.subjectEmployeeId`) |
| C11 | HR toàn công ty khác HR văn phòng thế nào; người đã nghỉ có nằm trong phạm vi TEAM | Cường (1.2) | HR mặc định phạm vi OFFICE, "xem toàn công ty" là quyền riêng; người đã nghỉ không thuộc TEAM. Mục 6 || Đã làm theo đề xuất: role `HR_COMPANY` xem toàn công ty, HR mặc định phạm vi văn phòng |
| C12 | Đơn đang chờ khi tổ chức đổi; điều chuyển có cần bên nhận đồng ý | Cường (1.6, 1.9) | Giữ người đã giao, tính lại khi người đó không còn hợp lệ hoặc người được đề xuất đổi đơn vị; điều chuyển cần trưởng phòng nơi đến. Mục 5, 6 || Đã làm theo đề xuất |
| C13 | Luật phân bổ (ai tạo, nhập %, PM đồng thời là trưởng phòng); lịch văn phòng (ca linh hoạt, lễ, ngày làm bù, thứ Bảy); "hôm nay" theo giờ Việt Nam | Cả nhóm | Mục 4, 7, 8 || Đã làm theo đề xuất; từ 25/11 phân bổ bỏ %, tải tính từ giờ task (README module `project` mục 7, 8) |
| C14 | Việc làm **với cấp dưới của mình** (duyệt đơn, xác nhận kỹ năng, sau này duyệt phân bổ) xét theo role (Manager) hay theo sơ đồ tổ chức. Gán trưởng team không kiểm tra role, nên trưởng team có thể chỉ là Employee | Cường (1.2, 1.6), Quang (3.4), Trường (duyệt nghỉ phép, worklog) | **Quyền với cấp dưới của mình theo sơ đồ tổ chức** (`managerOf`, `subordinatesOf`), không cần role. **Quyền dùng chức năng / xem rộng theo role và `data_scope`** (tìm người toàn công ty, HR xem cả văn phòng, quản lý danh mục). Đang áp dụng: bộ máy duyệt (người duyệt `DIRECT_MANAGER` tìm theo sơ đồ), xác nhận kỹ năng (#23). Chi tiết: README module `skill` mục 3.2 || Đã làm theo đề xuất |

---

## 8. Lịch sử thay đổi

| Ngày | Thay đổi | Người cập nhật |
|---|---|---|
| 13/10/2026 | Bản đầu tiên. Gộp Sprint 0 và Sprint 1 thành Sprint 1 (12/10 – 01/11) | |
| 13/10/2026 | Đồng bộ với code thực tế: tên repo, cấu trúc package (`modules/`), thư mục dùng chung frontend (`components/shared`, `lib`), route `(dashboard)/lab`, health `/actuator/health`. Thêm mục 7 "Các điểm cần chốt" | Quang |
| 14/10/2026 | Chốt C1 (tên migration theo thời gian), C2 (hạ tầng: Testcontainers trong CI, docker-compose local, Render + Supabase + Upstash + Vercel), phần cổng của C7 (frontend 3000). Thêm `05-ha-tang-va-cloud.md` | Trường |
| 15/10/2026 | Thêm đề xuất của Quang cho C3, C4 (`de-xuat/c3-c4-to-chuc-va-ham-dung-chung.md`) | Quang |
| 19/10/2026 | Cập nhật đề xuất C3, C4 cho khớp `06`: `level` chuyển sang `employees`, thêm vùng lương ở `offices`, lịch bản giả lập `OrgQueryService` và `OfficeCalendarService` | Quang |
| 29/10/2026 | Chấm công khuôn mặt: bỏ "1:N" và "liveness" khỏi danh sách không làm (kiosk 1:N, cá nhân 1:1; chống giả mạo mức cơ bản); bảng `attendance_punches` thay `attendance_records`; kiểm tra IP hoãn. Thêm bản nháp `docs/policies/attendance.md`, `leave.md`, `payroll.md` | Trường |
| 30/10/2026 | Thêm điểm cần chốt C8–C13 (đề xuất [`de-xuat/to-chuc-va-luat-duyet.md`](de-xuat/to-chuc-va-luat-duyet.md)): Ban Giám đốc, người duyệt vắng dài, người được đề xuất trong bộ máy duyệt, phạm vi HR, đơn đang chờ khi tổ chức đổi, phân bổ, lịch văn phòng | Quang |
| 04/11/2026 | 3.9: cấp trên trên sơ đồ tổ chức xác nhận kỹ năng không cần role; chốt mức khác phải ghi lý do (#23). Thêm điểm cần chốt C14 (quyền với cấp dưới theo sơ đồ, quyền dùng chức năng theo role) | Quang |
| 02/11/2026 | 2.1: phần giờ làm văn phòng và ngày lễ (module `calendar`, bảng `calendar_special_days`) do Trường làm ở #16; dải IP văn phòng vẫn hoãn, giữ cho Quang. Sửa mục 3 và 4.1 cho đúng người làm; bỏ bảng `shifts`, `holidays` (không có ca linh hoạt, ngày lễ nằm ở `calendar_special_days`) | Trường |
| 06/11/2026 | Chấm công: đăng ký khuôn mặt ngày nhận việc là điều kiện của mọi cách chấm, bỏ cách chấm thay thế; ngày WFH bắt buộc chấm một lần vào và một lần ra, đúng giờ. Thêm `docs/policies/remote-work.md`: chỉ nhân viên chính thức, WFH chủ động có giới hạn, WFH khách quan không giới hạn. Thiếu giờ ra tính 0 công đến khi giải trình xong. Hoãn quy tắc ghi nhật ký 2 lần ngày WFH | Trường |
| 07/11/2026 | Thống nhất điều phối công việc giữa nhánh `feature/project-tasks-worklog` và `quangnn/feature/project`: hướng tới mức B, thêm 3.11–3.15, không có bảng đội, Quang phụ trách chính. Đặc tả: [`de-xuat/dieu-phoi-cong-viec.md`](de-xuat/dieu-phoi-cong-viec.md). Thêm kết quả đo khuôn mặt `docs/ai-eval/face/README.md` | Trường |
| 14/11/2026 | Thêm việc lương W2..W10 (đề xuất, Trường chốt), xem `policies/payroll-formula.md`, `de-xuat/luong-kpi-cong-giao-tiep.md`. W4b chưa giao cho Quang; W5b đề xuất Cường, không gấp | Trường |
| 07/12/2026 | Ghi cột "Quyết định" C3–C14 theo code đã làm (C7: proxy) | Quang |
