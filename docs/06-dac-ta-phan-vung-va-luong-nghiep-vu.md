# Đặc tả phân vùng và luồng nghiệp vụ — HRM & Workforce

> **Mục đích:** để mỗi thành viên đọc xong biết cụm của mình **gồm những module nào**, mỗi module **có
> những luồng nào**, luồng đó **cần dữ liệu của ai** và **đưa kết quả cho ai**. Tài liệu này nằm giữa
> `00-project-overview.md` (ý tưởng, phạm vi) và `04-phan-cong-nhiem-vu.md` (mã việc, hạn, người làm).
>
> **Trạng thái:** bản đề xuất ngày 16/10/2026. Các điểm cần cả nhóm thống nhất nằm ở
> [mục 10](#10-các-điểm-cần-chốt). Chốt xong mới cập nhật ngược sang `04`.
>
> **Căn cứ:** bản đặc tả `.docx` ngày 12/10, trải nghiệm dùng tool Timesheet của NCC, và khảo sát luồng
> thực tế của NCC (mã nguồn mở `github.com/ncc-erp`), MISA AMIS, Base.vn, 1Office, Odoo
> (xem [Nguồn tham khảo](#nguồn-tham-khảo)).

## Mục lục

1. [Hệ thống trong một đoạn](#1-hệ-thống-trong-một-đoạn)
2. [Cách đọc: phân vùng → module → luồng → việc](#2-cách-đọc-phân-vùng--module--luồng--việc)
3. [Mỗi actor làm gì trong hệ thống](#3-mỗi-actor-làm-gì-trong-hệ-thống)
4. [Một tháng của một nhân viên: các cụm nối nhau thế nào](#4-một-tháng-của-một-nhân-viên-các-cụm-nối-nhau-thế-nào)
5. [Ba phân vùng và tên gọi mới](#5-ba-phân-vùng-và-tên-gọi-mới)
6. [Đặc tả từng module](#6-đặc-tả-từng-module)
7. [Ranh giới giữa các cụm](#7-ranh-giới-giữa-các-cụm)
8. [Yêu cầu phi chức năng](#8-yêu-cầu-phi-chức-năng)
9. [Gợi ý biểu đồ cho báo cáo](#9-gợi-ý-biểu-đồ-cho-báo-cáo)
10. [Các điểm cần chốt](#10-các-điểm-cần-chốt)

---

## 1. Hệ thống trong một đoạn

Hệ thống quản trị nhân sự cho **một công ty công nghệ vừa** (khoảng 1.000 người, nhiều văn phòng như
Hà Nội, Đà Nẵng, TP.HCM, Vinh; làm việc theo dự án; mô hình gần với công ty outsourcing phần mềm). Hệ
thống quản lý **một người từ lúc vào công ty đến lúc nghỉ việc**: họ thuộc văn phòng, phòng ban, team
nào; làm theo lịch nào; được phân bổ vào dự án nào và bao nhiêu phần trăm thời gian; mỗi ngày đi làm,
nghỉ, làm từ xa ra sao; cuối tháng được trả bao nhiêu và vì sao; làm việc hiệu quả thế nào. Điểm khác
một ứng dụng nhập liệu là **mọi thay đổi quan trọng đều là một yêu cầu đi qua người duyệt** (nghỉ phép,
đổi giờ làm, điều chuyển, tăng lương, phân bổ vào dự án), được **lưu vết**, và **chính sách (phép, công,
lương, KPI) là cấu hình có ngày hiệu lực** chứ không viết cứng. Nhờ vậy khi luật hay quy chế đổi, kỳ
lương đã chốt vẫn giữ nguyên. AI chỉ tra cứu, giải thích và gợi ý, không tự sửa dữ liệu. Ngoài phạm vi:
nhiều công ty dùng chung, khai thuế/BHXH thật, máy chấm công vật lý, tuyển dụng, quản lý dự án kiểu Jira.

---

## 2. Cách đọc: phân vùng → module → luồng → việc

| Cấp | Là gì | Ví dụ |
|---|---|---|
| **Phân vùng** (cụm) | Nhóm module do một người chịu trách nhiệm, trả lời một câu hỏi lớn | *Thời gian làm việc & Tiền lương* |
| **Module** | Một khối nghiệp vụ có dữ liệu riêng, màn hình riêng, service riêng | *Đơn từ thời gian*, *Kỳ lương & Bảng lương* |
| **Luồng** | Một chuỗi thao tác của actor, có điểm bắt đầu và kết quả rõ ràng | *Nhân viên xin nghỉ → quản lý duyệt → trừ phép → bảng công đổi* |
| **Việc** (task) | Đơn vị chia việc trong `04`, có mã, hạn, nhánh | `2.5` Đơn nghỉ/WFH có duyệt |

Một module có thể có nhiều luồng; một luồng có thể chạm vào module của người khác (ví dụ luồng xin nghỉ
dùng bộ máy duyệt của cụm A). Khi chạm, luồng **chỉ gọi service public** của module kia (`04` mục 4.2),
không đọc thẳng bảng của người khác.

Mỗi module có hoạt động ở một hoặc nhiều **tầng**:

| Tầng | Đặc điểm | Ai làm |
|---|---|---|
| **Thiết lập** | Làm ít lần, thay đổi hiếm; định ra "luật chơi" | Admin, HR |
| **Vận hành hằng ngày** | Tạo dữ liệu liên tục; thường là yêu cầu có duyệt | Nhân viên, Quản lý, PM |
| **Chốt định kỳ** | Đóng băng dữ liệu của một kỳ (tuần, tháng) | HR, hệ thống |
| **Xem & phân tích** | Chỉ đọc, tổng hợp theo phạm vi quyền | Mọi người, theo vai trò |

---

## 3. Mỗi actor làm gì trong hệ thống

Có 5 **vai trò hệ thống** (`ADMIN`, `HR`, `HR_COMPANY`, `MANAGER`, `EMPLOYEE`, dùng để phân quyền) và các **vai trò nghiệp
vụ** suy ra từ dữ liệu (một người có thể vừa là Employee vừa là PM của một dự án). Phân biệt role, chức vụ, vị trí trên sơ
đồ, vai trò trong dự án: [`08-vai-tro-va-phan-quyen.md`](08-vai-tro-va-phan-quyen.md).

| Actor | Loại | Làm gì chính |
|---|---|---|
| **Admin** | Hệ thống | Cấp tài khoản, gán vai trò; dựng văn phòng, phòng ban, team, chức vụ; cấu hình chung. Không mặc định xem lương |
| **HR** (toàn công ty hoặc HR văn phòng) | Hệ thống | Lập hồ sơ, hợp đồng; cấu hình phép, lịch làm việc, lương; chốt công, chạy lương, phát phiếu lương; xác nhận các biến động nhân sự |
| **Manager / Trưởng bộ phận** | Hệ thống + suy ra từ tổ chức | Duyệt đơn của cấp dưới; xem công, phép, hiệu suất của đội; đồng ý cho người của mình vào dự án; đánh giá cấp dưới |
| **PM** | Suy ra từ dự án | Quản lý thành viên dự án; đề xuất cần người; duyệt nhật ký công việc của thành viên; tham gia đánh giá |
| **Giám đốc** | Suy ra từ tổ chức (trưởng phòng Ban Giám đốc, `docs/de-xuat/to-chuc-va-luat-duyet.md` mục 1) | Cấp trên của các trưởng phòng: duyệt đơn của trưởng phòng; tạo dự án cho mọi phòng |
| **Employee** | Hệ thống | Check-in/out; ghi nhật ký công việc; xin nghỉ, làm từ xa, đổi giờ làm, giải trình; xem bảng công, phiếu lương, KPI, dự án của mình |
| **Hệ thống** (tác vụ tự động) | — | Tính công mỗi ngày, cộng phép định kỳ, khóa nhật ký theo tuần, nhắc quên check-out, gửi thông báo, gợi ý nhân sự |

---

## 4. Một tháng của một nhân viên: các cụm nối nhau thế nào

Câu chuyện dưới đây đi qua gần hết hệ thống. Mã trong ngoặc là module ở [mục 6](#6-đặc-tả-từng-module):
**A**, **B**, **C** là mã cụm ở [mục 5](#5-ba-phân-vùng-và-tên-gọi-mới).

1. **Trước khi nhân viên vào làm.** Admin đã dựng văn phòng Đà Nẵng, phòng Phát triển, team Backend, chức vụ
   Developer (C1). HR đã khai giờ làm của văn phòng Đà Nẵng (8:30–12:00, 13:30–17:30), ngày lễ, dải IP
   văn phòng (C2); khai loại nghỉ và chính sách phép (B3), bộ thành phần lương và tham số BH/thuế 2026 (B6).
2. **Ngày nhận việc.** HR tạo hồ sơ nhân viên, gắn vào team Backend (A5), tạo hợp đồng thử việc với mức lương
   có ngày hiệu lực (A6). Admin cấp tài khoản vai trò Employee (A1, A2). Hệ thống mở sổ phép cho nhân viên (B3).
3. **Vào dự án.** PM dự án X đề xuất đưa nhân viên vào dự án từ 01/11 (C5). Trưởng phòng Phát triển và PM
   cùng duyệt (A3). Nhân viên trở thành thành viên dự án X (C4).
4. **Mỗi ngày.** Nhân viên check-in bằng khuôn mặt ở văn phòng (B1). Cuối ngày ghi nhật ký: 8 giờ cho task
   "API đơn hàng" của dự án X (B4). Cuối tuần gửi nhật ký, PM duyệt.
5. **Khi có việc riêng.** Nhân viên xin nghỉ phép thứ Sáu (B2). Quản lý duyệt (A3). Hệ thống trừ 1 ngày phép
   (B3) và ngày đó trên bảng công chuyển thành "Nghỉ phép có lương" (B5). Nhân viên cũng xin đổi giờ làm sang
   9:00–18:00 từ tuần sau (B2); duyệt xong thì từ ngày hiệu lực, giờ đi muộn được tính theo giờ mới.
6. **Cuối tháng.** HR chốt đơn rồi chốt công (B5). Nhân viên xem và xác nhận bảng công. HR mở kỳ lương, chạy
   lương (B7) dựa trên bảng công đã chốt và lương hợp đồng (A6), gửi duyệt, rồi phát phiếu lương (B8).
   Nhân viên xác nhận phiếu đúng hoặc khiếu nại trong hạn.
7. **Cuối kỳ đánh giá.** Nhân viên tự đánh giá, quản lý và PM chấm (C7). Điểm quy ra hệ số thưởng, được đưa
   vào lương kỳ sau như một khoản thu nhập (B7); hoặc thành đề xuất tăng lương (A7) để tạo mức lương mới
   có ngày hiệu lực (A6).
8. **Suốt quá trình.** Mỗi đề xuất và kết quả duyệt đều có thông báo (C9) và được ghi vào nhật ký thay đổi
   (A4). Dashboard (C6) cho thấy tỉ lệ đi muộn của team, mức độ sử dụng nhân lực của dự án X (kế hoạch
   theo phân bổ so với thực tế theo nhật ký), quỹ lương của văn phòng.

```
                 CỤM A                        CỤM B                                CỤM C
         ┌────────────────────┐   ┌─────────────────────────────────┐   ┌────────────────────────┐
Thiết lập│ Tài khoản, quyền   │   │ Loại nghỉ, chính sách phép (B3) │   │ Cơ cấu tổ chức (C1)    │
         │ Hồ sơ (A5)         │   │ Thành phần & tham số lương (B6) │   │ Lịch làm việc VP (C2)  │
         │ Hợp đồng, lương(A6)│   │                                 │   │ Dự án, thành viên (C4) │
         └─────────┬──────────┘   └────────────────┬────────────────┘   └───────────┬────────────┘
                   │ người, lương hiệu lực          │                               │ giờ làm, lễ, dự án
Vận hành           ▼                                ▼                               ▼
         ┌────────────────────┐   ┌─────────────────────────────────┐   ┌────────────────────────┐
         │ Bộ máy duyệt (A3)◄─┼───┤ Chấm công (B1)  Đơn từ (B2)     │   │ Phân bổ nguồn lực (C5) │
         │ Biến động NS (A7)  │   │ Nhật ký công việc (B4) ◄────────┼───┤ (kế hoạch % theo dự án)│
         └────────────────────┘   └────────────────┬────────────────┘   └───────────┬────────────┘
Chốt kỳ                                            ▼                                │
                                  ┌─────────────────────────────────┐               │
                                  │ Bảng công & chốt công (B5)      │               │
                                  │ Kỳ lương (B7) → Phiếu lương (B8)│◄── hệ số KPI ─┤ Đánh giá (C7)
                                  └────────────────┬────────────────┘               │
Phân tích                                          └──────── công, phép, lương ────►│ Dashboard (C6)
```

---

## 5. Ba phân vùng và tên gọi mới

Tên cũ trong `04` quá ngắn để hình dung. Đề xuất đổi thành tên nói rõ **nội dung** và **câu hỏi mà cụm
trả lời**:

| Mã cụm | Tên cũ | Tên đề xuất | Câu hỏi cụm trả lời | Module |
|---|---|---|---|---|
| **A** | Nền tảng & Hồ sơ nhân sự | **Tài khoản, Phê duyệt & Hồ sơ nhân sự** | Người này là ai, được làm gì; mọi thay đổi về họ được duyệt và ghi lại thế nào? | A1–A8 |
| **B** | Công & Lương | **Thời gian làm việc & Tiền lương** | Mỗi ngày người này làm bao nhiêu, ở đâu, cho dự án nào; cuối tháng được trả bao nhiêu và vì sao? | B1–B8 |
| **C** | Tổ chức, Workforce & Phân tích | **Cơ cấu tổ chức, Dự án – Nguồn lực & Báo cáo** | Người này thuộc đơn vị nào, theo lịch văn phòng nào, đang được dùng cho dự án nào; đội làm việc ra sao? | C1–C9 |

Giải nghĩa các từ hay gây mơ hồ:

- **"Nền tảng"** không phải một luồng. Đó là các **dịch vụ dùng chung** mà luồng của người khác gọi vào:
  đăng nhập, phân quyền và phạm vi dữ liệu, bộ máy duyệt, nhật ký thay đổi. Trong số này chỉ bộ máy duyệt
  có màn hình và luồng riêng (hộp việc cần duyệt).
- **"Tổ chức"** là **khung cứng**: có những văn phòng, phòng ban, team, chức vụ nào, ai là trưởng. Ít
  thay đổi, Admin/HR thiết lập. Việc **đặt một người vào khung** (lúc nhận việc, lúc điều chuyển) thuộc
  hồ sơ và biến động nhân sự của cụm A, không thuộc tổ chức.
- **"Workforce"** trong đồ án này nghĩa hẹp là **dùng người cho dự án**: dự án, thành viên, phân bổ phần
  trăm thời gian theo giai đoạn, kỹ năng để tìm người. Nó là *kế hoạch* dùng người. *Thực tế* đã làm bao
  nhiêu giờ nằm ở nhật ký công việc (B4).
- **"Phân tích"** gồm dashboard/báo cáo tính bằng luật và đánh giá hiệu suất (KPI). **"Đề xuất"** được
  đổi thành **"Gợi ý nhân sự cho dự án"** (AI-3): cho một yêu cầu cần người, xếp hạng ứng viên và giải
  thích lý do; không tự tạo phân bổ.

---

## 6. Đặc tả từng module

Mỗi module ghi: **mục đích**, **actor**, **luồng**, **dữ liệu sở hữu**, **cần từ / cung cấp cho**,
**ngoài phạm vi**, **mã việc** trong `04` và **mức ưu tiên** (Bắt buộc / Nên có / Có thể cắt).

### 6A. Cụm A — Tài khoản, Phê duyệt & Hồ sơ nhân sự

#### A1. Tài khoản & đăng nhập · `1.1` · Bắt buộc
- **Mục đích:** mỗi người có một tài khoản để vào hệ thống.
- **Luồng:** Admin tạo tài khoản → người dùng đăng nhập (JWT + refresh token) → đổi mật khẩu → Admin khóa
  tài khoản; hồ sơ chuyển "Đã nghỉ việc" thì tự khóa.
- **Dữ liệu:** `users`, `user_sessions`.
- **Cung cấp cho:** mọi module (`CurrentUserProvider`).

#### A2. Phân quyền & phạm vi dữ liệu · `1.2` · Bắt buộc
- **Mục đích:** cùng một API trả dữ liệu khác nhau theo người hỏi: Employee chỉ thấy mình, Manager thấy
  đội, HR văn phòng thấy văn phòng, HR thấy toàn công ty. Lương là quyền riêng, không đi kèm Manager.
- **Luồng:** Admin gán vai trò → mọi truy vấn đi qua `DataScopeService` (SELF/TEAM/OFFICE/ALL).
- **Dữ liệu:** `roles`, `permissions`, `user_roles`, `role_permissions`.
- **Cần từ:** C1 (`managerOf`, `subordinatesOf`, `officeOf`) để suy ra TEAM/OFFICE.

#### A3. Bộ máy phê duyệt · `1.6.1`, `1.6.2` · Bắt buộc (đường găng)
- **Mục đích:** một cơ chế duyệt dùng chung cho mọi loại yêu cầu: đơn nghỉ, WFH, đổi giờ làm, giải
  trình, phân bổ dự án, điều chuyển, điều chỉnh lương.
- **Luồng chính:**
  1. Module nghiệp vụ tạo yêu cầu, gắn loại và dữ liệu (ví dụ B2 tạo "đơn nghỉ 3 ngày").
  2. Bộ máy dựng chuỗi bước theo loại và điều kiện (ví dụ nghỉ trên 3 ngày thì thêm bước HR); một bước có
     thể có nhiều người duyệt song song (Trưởng bộ phận + PM). Bước nào không có người thì đẩy lên HR văn phòng.
  3. Người duyệt mở **hộp việc cần duyệt**, duyệt hoặc từ chối kèm ghi chú.
  4. Duyệt bước cuối → bộ máy báo lại module gốc để áp dụng thay đổi (trừ phép, đổi hồ sơ...). Từ chối →
     báo lại, module gốc trả phép tạm giữ.
  5. Người tạo xem **yêu cầu của tôi**: đang ở bước nào, ai duyệt tiếp, dòng thời gian.
- **Luồng phụ:** người tạo rút yêu cầu chưa duyệt; hai người duyệt cùng lúc thì khóa lạc quan chặn ghi đè.
- **Dữ liệu:** `approval_*`.
- **Cung cấp cho:** B2, B4 (nếu duyệt nhật ký qua bộ máy), C5, A7 (`ApprovalService`).

#### A4. Nhật ký thay đổi (audit) · `1.8` · Bắt buộc
- **Mục đích:** trả lời "ai sửa gì, lúc nào, trước và sau là gì" với hồ sơ, hợp đồng, lương, quyền, cấu
  hình, đơn từ, kết quả duyệt. Chỉ ghi thêm, không sửa, không xóa.
- **Luồng:** module nghiệp vụ gọi `AuditService` khi thay đổi → HR xem tab "Lịch sử" trong hồ sơ.

#### A5. Hồ sơ nhân viên · `1.4` · Bắt buộc
- **Mục đích:** nguồn gốc duy nhất về một nhân viên. Module khác chỉ tham chiếu, không chép.
- **Luồng:** HR tạo hồ sơ (mã NV, họ tên, văn phòng, phòng ban/team, chức vụ, level, quản lý trực tiếp,
  loại nhân viên: chính thức/thử việc/thực tập/cộng tác viên, ngày vào làm, trạng thái) → nhân viên tự sửa
  thông tin cơ bản → HR tìm kiếm, lọc theo văn phòng, phòng ban, team, trạng thái. Không xóa cứng; nghỉ việc thì đổi trạng thái.
- **Dữ liệu:** `employees`.
- **Cung cấp cho:** tất cả.
- **Lưu ý:** mỗi danh mục (loại nhân viên, giới tính, trạng thái) **chỉ định nghĩa một lần** cho cả hệ thống.
  Tool của NCC tách nhiều service và bị lệch giá trị enum giữa các tool; monolith của mình tránh được.

#### A6. Hợp đồng & lịch sử lương · `1.5` · Bắt buộc
- **Mục đích:** biết **tại một ngày bất kỳ**, nhân viên có hợp đồng gì, lương cơ bản bao nhiêu, phụ cấp cố
  định nào, đóng bảo hiểm trên mức nào.
- **Luồng:** HR tạo hợp đồng (loại, số, từ ngày–đến ngày, lương cơ bản, phụ cấp cố định, mức đóng BH) →
  khi tăng lương, hệ thống **thêm bản ghi mới có ngày hiệu lực**, không sửa đè → cảnh báo hợp đồng sắp hết hạn.
- **Dữ liệu:** hợp đồng, lịch sử lương dạng khoảng hiệu lực `[valid_from, valid_to)`, không chồng lấn.
- **Cung cấp cho:** B7 qua `ContractQueryService.salaryOn(employeeId, date)`.

#### A7. Biến động nhân sự · `1.9` · Bắt buộc (điều chuyển); Nên có (điều chỉnh lương, nghỉ việc)
- **Mục đích:** các thay đổi lớn về vị trí, lương, trạng thái đều là **đề xuất có duyệt**, rồi mới cập nhật
  hồ sơ và lịch sử công tác.
- **Luồng:**
  - Điều chuyển (văn phòng/phòng ban/team/chức vụ): Manager hoặc HR tạo đề xuất → quản lý hiện tại → HR xác
    nhận → cập nhật A5 từ ngày hiệu lực.
  - Thăng level / điều chỉnh lương: đề xuất (có thể đến từ kết quả đánh giá C7) → duyệt → tạo bản ghi lương
    mới ở A6 từ ngày hiệu lực. Lương kỳ sau tự dùng mức mới.
  - Nghỉ việc: nhân viên nộp hoặc HR ghi nhận → ngày làm việc cuối → khóa tài khoản sau ngày đó.
- **Cần từ:** A3, A4, C1.

#### A8. Chính sách chung & trợ lý hỏi đáp chính sách · `0.3` (`policy_settings`), AI-2 · Nên có
- **Mục đích:** lưu các tham số dùng chung không thuộc riêng module nào (số cấp duyệt mặc định, ngưỡng
  chuyển HR...). AI-2 trả lời câu hỏi về quy chế dựa trên `docs/policies/*.md`, có trích nguồn.

### 6B. Cụm B — Thời gian làm việc & Tiền lương

Chuỗi xương sống của cụm:

```
[B3 Quỹ phép]──┐
               ▼
[B1 Chấm công]──►[B5 Bảng công theo ngày]──►[B5 Chốt công tháng]──►[B7 Kỳ lương]──►[B8 Phiếu lương]
               ▲            ▲                                       ▲      ▲
[B2 Đơn từ]────┘            │                     [B6 Cấu hình lương]┘      └── hệ số KPI (C7), lương hiệu lực (A6)
[B4 Nhật ký công việc]──────┘ (giờ OT, đối chiếu)
```

Ba "cửa" bàn giao của cụm (học từ cả năm hệ thống tham khảo):
1. **Bảng công tháng đã khóa**: lương chỉ đọc bảng này, không đọc log check-in.
2. **Khoản nhập có mã** cho mọi thứ biến động từ bên ngoài (hệ số KPI, thưởng, phạt): lương không cần
   biết chúng được tính thế nào.
3. **Lương có ngày hiệu lực** từ A6: tăng lương giữa chừng hay hồi tố đều không phải sửa kỳ đã chốt.

#### B1. Chấm công · `2.2`, `2.10.1` (AI-1), `2.10.2` · Bắt buộc
- **Mục đích:** ghi giờ vào/ra thật của nhân viên, có bằng chứng **ai** chấm và chấm **ở đâu**.
- **Actor:** Employee; HR (quản lý thiết bị kiosk, xem toàn bộ); thiết bị kiosk.
- **Hai hình thức check-in** (học theo cách NCC dùng máy tính bảng đặt ở văn phòng và bot `mezon-checkin`):

| Hình thức | Ở đâu | Xác minh "ai" | Xác minh "ở đâu" |
|---|---|---|---|
| **Kiosk văn phòng** | Máy tính bảng hoặc laptop chạy trang kiosk, cắm cố định ở văn phòng | Nhận diện khuôn mặt **1:N** trong nhân viên của văn phòng đó | Thiết bị đã được HR đăng ký vào văn phòng (mã thiết bị) |
| **Check-in cá nhân** | Điện thoại hoặc máy tính của nhân viên, đã đăng nhập | Phiên đăng nhập + khuôn mặt **1:1** (bắt buộc, chốt 28/10) | WFH/onsite: phải có đơn đã duyệt (B2), không có đơn thì gắn cờ "chấm ngoài văn phòng". Kiểm tra IP văn phòng: hoãn |

- **Luồng chính — kiosk:**
  1. Trang kiosk luôn bật camera. Trình duyệt phát hiện chuyển động và khuôn mặt, chỉ khi có mặt người mới
     chụp một khung hình và gửi lên.
  2. Backend nhận ảnh kèm mã thiết bị → gửi `face-service` tính embedding → so khớp với embedding của nhân
     viên thuộc văn phòng của thiết bị.
  3. Xử lý theo độ khớp (ngưỡng là tham số, chốt bằng bộ ảnh thử ở cổng AI-1):

| Độ khớp | Hệ thống làm gì | Lưu ảnh |
|---|---|---|
| **Cao** (≥ ngưỡng chắc chắn) | Check-in luôn, hiện tên và giờ, phát âm thanh | **Có**, gắn với bản ghi chấm công |
| **Giữa** (vùng nghi ngờ) | Hỏi ngay trên kiosk: "Đây có phải bạn không? *Tên*" | **Có** khi người dùng xác nhận đúng; ảnh được đánh dấu "người dùng xác nhận" |
| **Thấp**, hoặc người dùng chọn "Không phải tôi" | Báo "Không nhận diện được", camera chạy tiếp | **Không** |

  4. Lần chấm đầu trong ngày là check-in, các lần sau là check-out (lấy lần cuối). Hai lần chấm của cùng một
     người cách nhau quá ngắn (tham số, ví dụ 2 phút) thì bỏ qua để tránh chấm trùng.
- **Luồng chính — check-in cá nhân:** nhân viên mở trang chủ → thẻ chấm công hôm nay → bấm "Check-in" →
  hệ thống lấy **giờ máy chủ**, kiểm tra điều kiện theo bảng trên → thẻ hiện kết quả tạm: đúng giờ / đi
  muộn N phút (so với giờ làm áp dụng, có ngưỡng cho phép). Cuối ngày bấm "Check-out".
- **Luồng phụ:** HR đăng ký và thu hồi thiết bị kiosk; đăng ký khuôn mặt (3 ảnh, có ô xác nhận đồng ý; lưu
  embedding); nhắc quên check-out cuối ngày; xem lịch sử chấm công của tôi theo tháng, có ảnh chấm công.
- **Quy tắc WFH:** bắt buộc chấm cá nhân 1:1 vào và ra, chi tiết ở `docs/policies/remote-work.md`. Quy tắc ghi nhật
  ký công việc 2 lần trong ngày WFH **hoãn (06/11)** vì phụ thuộc worklog (B4).
- **Lưu ảnh:** ảnh đi theo luồng Kiosk → Backend → `face-service` → (nếu lưu) kho file. Trình duyệt **không**
  tải ảnh thẳng lên kho file. Ảnh được thu nhỏ (khoảng 320px, WebP) trước khi lưu. Kho file đi qua
  module `file` (interface `ObjectStorage`, giao thức S3): MinIO khi chạy ở máy, Supabase Storage trên cloud.
  Thời hạn lưu ảnh là tham số; giai đoạn hiện tại để **không xóa**.
- **Dữ liệu:** `attendance_punches` (mỗi lần quét một dòng: nguồn KIOSK/WEB, mã thiết bị, IP, điểm khớp, ảnh
  trỏ tới `stored_files`, cờ "người dùng xác nhận"), `face_profiles` (trạng thái, đồng ý), `face_templates`
  (embedding + ảnh mẫu). Thiết bị kiosk (`kiosk_devices`) làm sau. Kết quả theo ngày nằm ở `timesheet_days` (B5).
  ERD: `docs/07` mục A4.
- **Cần từ:** A5 (nhân viên, văn phòng), C2 (giờ làm mặc định, dải IP), B2 (giờ làm cá nhân sau khi đổi,
  đơn WFH/onsite đã duyệt).
- **Cung cấp cho:** B5.
- **Ngoài phạm vi:** máy chấm công chuyên dụng, định vị GPS, VPN và hạ tầng mạng cho người làm từ xa.
  Chống giả mạo khuôn mặt chỉ ở mức cơ bản: luật gắn cờ để HR rà soát và kiểm tra ngầm ở server.
- **Khi không chấm được (chốt 28/10):** không có nút chấm công không cần khuôn mặt. Lỗi của một người → đơn giải
  trình (B2) hoặc HR sửa công có lý do (B5). Lỗi cả văn phòng (mất mạng, `face-service` hỏng) → HR ghi nhận sự cố
  theo văn phòng và khung giờ. Đăng ký khuôn mặt ngày nhận việc là điều kiện của mọi cách chấm (chốt 06/11), không có
  cách chấm thay thế; người bị gỡ khuôn mặt → HR sửa công có lý do. Chi tiết: `docs/policies/attendance.md`.

#### B2. Đơn từ thời gian · `2.5` + bổ sung · Bắt buộc
- **Mục đích:** mọi yêu cầu làm thay đổi thời gian làm việc dùng **một khung đơn chung**: phần đầu đơn
  (loại, lý do, trạng thái) và chi tiết theo ngày (cả ngày / sáng / chiều / số giờ). Học theo
  `AbsenceDayRequest` + `AbsenceDayDetail` của NCC.
- **Các loại đơn:**

| Loại | Dùng khi | Duyệt xong thì |
|---|---|---|
| Nghỉ (theo loại nghỉ) | Phép năm, ốm, không lương, cưới... | Trừ phép (B3), ngày đó thành "nghỉ có/không lương" (B5) |
| Làm từ xa (WFH) | Làm ở nhà | Ngày đó thành `REMOTE`, không bị tính vắng; giới hạn số ngày/tuần là tham số |
| ~~Đi muộn / về sớm có phép~~ | Biết trước sẽ đến muộn | **Bỏ (29/10):** dùng nghỉ nửa ngày hoặc giải trình. Đi muộn / về sớm chỉ được ghi lại và thống kê, không phạt tiền (BLLĐ 2019 Điều 127) |
| Giải trình công | Quên chấm, chấm sai, đi công tác | Bảng công ngày đó được tính lại theo giờ giải trình |
| Làm thêm giờ (OT) | Làm ngoài giờ được yêu cầu | Giờ OT được ghi nhận cho lương (nếu chưa làm B4) |
| **Đổi giờ làm** (mới) | Muốn làm 9:00–18:00 thay vì giờ văn phòng | Từ **ngày hiệu lực**, giờ làm cá nhân thay giờ mặc định. Học theo `HistoryWorkingTime` của NCC |

- **Luồng chính — xin nghỉ:**
  1. Nhân viên chọn loại nghỉ, từ ngày–đến ngày, cả ngày hoặc nửa ngày, lý do, đính kèm.
  2. Hệ thống tự tính số ngày thực (bỏ cuối tuần, ngày lễ của văn phòng), kiểm tra số dư phép, **tạm giữ** số ngày.
  3. Gửi vào bộ máy duyệt (A3). Mặc định quản lý trực tiếp duyệt; vượt ngưỡng (ví dụ trên 3 ngày, nghỉ
     không lương) thì thêm bước HR.
  4. Duyệt → trừ chính thức (B3) và bảng công đổi (B5). Từ chối → trả lại số ngày tạm giữ.
- **Luồng phụ:** rút đơn chưa duyệt; xin hủy đơn đã duyệt (hoàn phép, bảng công tính lại; nếu kỳ đã chốt
  thì chênh lệch chuyển sang kỳ sau); Manager xem lịch nghỉ của đội trước khi duyệt.
- **Quy tắc là tham số, không viết cứng:** số ngày WFH tối đa/tuần, thực tập sinh có được WFH không, số lần
  đi muộn có phép/tháng, ngưỡng thêm bước HR.
- **Dữ liệu:** `time_requests`, `time_request_days`, giờ làm cá nhân có hiệu lực.
- **Cần từ:** A3, B3, C2 (ngày lễ), C1 (quản lý trực tiếp).
- **Cung cấp cho:** B5, `LeaveQueryService` (C6 dashboard, C8 gợi ý nhân sự cần biết ai sắp nghỉ).

#### B3. Quỹ phép · `2.4` · Bắt buộc
- **Mục đích:** biết **lúc nào cũng được** mỗi người còn bao nhiêu ngày phép, và vì sao.
- **Luồng:** HR khai loại nghỉ (có lương hay không, có trừ quỹ phép không, số ngày tối đa) và chính sách
  (12 ngày/năm, cộng theo tháng hay đầu năm, thâm niên cộng thêm, chuyển phép tồn có trần và hạn dùng) →
  hệ thống cộng phép định kỳ → mỗi đơn duyệt/hủy sinh một bút toán trừ/hoàn → nhân viên xem thẻ "Phép còn lại".
- **Dữ liệu:** `leave_types`, sổ phép dạng **bút toán** (cộng, trừ, hoàn, chuyển tồn, hết hạn).
- **Ghi chú thiết kế:** NCC chỉ quyết toán phép lúc chạy lương nên trong tháng không biết số dư thật.
  Sổ bút toán cho số dư tức thời và tra được lịch sử.

#### B4. Nhật ký công việc (worklog) · mới · Nên có
- **Mục đích:** nhân viên ghi mỗi ngày đã làm gì, bao nhiêu giờ, cho task nào của dự án nào. Đây là
  **thực tế dùng người**, đối chiếu với phân bổ (kế hoạch) của C5. Học theo `MyTimesheet` của NCC.
- **Actor:** Employee ghi; PM duyệt; HR/Manager xem.
- **Luồng chính:**
  1. Nhân viên chọn ngày → chọn dự án (chỉ dự án mình là thành viên) → task → số giờ → loại (giờ thường / OT)
     → ghi chú.
  2. Cuối tuần bấm "Gửi" cả tuần: nháp → chờ duyệt.
  3. PM thấy nhật ký của thành viên **dự án mình**, duyệt hoặc trả lại kèm lý do.
  4. Hệ thống tự khóa tuần trước sau một mốc (ví dụ thứ Hai cho nhân viên, thứ Ba cho PM; tháng trước khóa
     hẳn sau ngày 5). Ghi bù sau khi khóa phải xin mở khóa, có lý do và lưu vết.
- **Cung cấp cho:** B5/B7 (giờ OT đã duyệt), C6 (giờ thực tế theo dự án, so với phân bổ).
- **Đối chiếu:** tổng giờ nhật ký trong ngày lệch nhiều với giờ check-in thì cảnh báo, không chặn.
- **Cần từ:** C4 (dự án, thành viên, task, ai là PM).
- **Ngoài phạm vi:** quản lý task kiểu Jira (giao việc, trạng thái task, sprint).
- **Khi bị cắt:** OT lấy từ đơn làm thêm giờ ở B2; dashboard chỉ có số liệu phân bổ.

#### B5. Bảng công & chốt công · `2.3`, `2.6` · Bắt buộc
- **Mục đích:** biến dữ liệu thô thành **kết quả công từng ngày** rồi **khóa theo tháng** để làm căn cứ lương.
- **Luồng — tính công một ngày** (`computeDay`, chạy lại được bất cứ lúc nào trước khi chốt): lấy giờ làm
  áp dụng (giờ cá nhân nếu có, không thì giờ văn phòng) → áp theo thứ tự ưu tiên **ngày lễ > nghỉ đã duyệt
  > WFH đã duyệt > chấm công > lịch chuẩn** → ra một mã kết quả: `WORK`, `LATE`, `EARLY`, `MISSING_IN/OUT`,
  `ABSENT`, `LEAVE_PAID`, `LEAVE_UNPAID`, `REMOTE`, `HOLIDAY`, kèm số phút đi muộn và giờ OT.
- **Luồng chốt công**
  1. Sau khi hết tháng, nhân viên xem bảng công và gửi xác nhận hoặc thắc mắc. HR xử lý ngày thiếu giờ ra, phiếu làm thêm chờ và thắc mắc chưa trả lời. Người chưa xác nhận chỉ tạo cảnh báo.
  2. HR tính và chốt công trong phạm vi văn phòng. Người đã chốt giữ nguyên văn phòng của lần chốt. Người chưa chốt thuộc văn phòng hiện tại. HR chốt bổ sung cho người chưa chốt chuyển đến.
  3. Khi cần sửa công đã chốt ở văn phòng, HR toàn công ty trả lại trước khi chốt kỳ và ghi lý do. Hệ thống tính lại công và báo HR văn phòng.
  4. HR toàn công ty chốt kỳ khi mọi người đã được chốt ở văn phòng. Kỳ công đã khóa là căn cứ tính lương. Sai sót phát hiện sau đó thành điều chỉnh kỳ sau.
- **Dữ liệu** gồm `timesheet_days`, `timesheet_periods`, `timesheet_confirmations`, `timesheet_office_closings` và `timesheet_office_closing_employees`.
- **Cung cấp cho:** B7, `TimesheetQueryService` (C6, AI).

#### B6. Cấu hình lương · `2.7` · Bắt buộc
- **Mục đích:** định nghĩa **cách tính lương bằng cấu hình**, để đổi quy chế hay luật không phải sửa code.
- **Thu hẹp (đề xuất 29/10, chờ Trường chốt):** công thức **cố định trong code** có unit test; chỉ **con số** (tỷ lệ BH,
  trần, giảm trừ, biểu thuế, hệ số OT, ngày công chuẩn) là tham số có ngày hiệu lực. Bỏ phần HR tự viết công thức
  và "phiên bản bộ luật". Quy chế cụ thể: `docs/policies/payroll.md`. Các mục bên dưới giữ để tham khảo hướng mở rộng.
- **Actor:** HR (người có quyền payroll).
- **Nội dung cấu hình:**
  - **Thành phần lương**: mỗi khoản có `code` (không đổi sau khi tạo), tính chất (thu nhập chịu thuế /
    không chịu thuế / khấu trừ), có tính vào lương đóng BH không, thứ tự tính, kiểu tính (cố định, theo ngày
    công, theo giờ OT, % của khoản khác, nhập tay theo kỳ, lấy từ khoản nhập có mã).
  - **Tham số pháp lý có hiệu lực**: tỷ lệ BH người lao động 10,5% và doanh nghiệp 21,5%, trần đóng BH, lương
    tối thiểu vùng, giảm trừ gia cảnh, biểu thuế lũy tiến, hệ số OT tối thiểu 150/200/300%, ngày công chuẩn.
  - **Bảng tra**: biểu thuế, hệ số OT theo loại ngày, bảng quy đổi điểm KPI → hệ số thưởng.
- **Luồng:** HR soạn một **phiên bản bộ luật** (nháp) → chạy thử trên vài nhân viên mẫu → **phát hành** với
  ngày hiệu lực → bản đã phát hành chỉ đọc; muốn đổi thì tạo phiên bản mới.
- **Công thức mẫu:** Lương = Lương cơ bản × (Ngày công thực tế + Ngày nghỉ có lương) / Ngày công chuẩn +
  Phụ cấp + OT + Thưởng − BH − Thuế TNCN − Khấu trừ khác.
- **Nguyên tắc "đổi luật có ảnh hưởng code không":**

| Loại thay đổi | Ví dụ | Nằm ở đâu | Có phải sửa code? |
|---|---|---|---|
| Con số | Trần BHXH 46,8 → 50,6 triệu từ 01/7/2026; giảm trừ bản thân 15,5 triệu | Bảng tham số có hiệu lực | Không |
| Bảng tra | Biểu thuế 5 bậc mới; bảng điểm KPI → hệ số | Bảng con của phiên bản bộ luật | Không |
| Công thức nội bộ | Phụ cấp ăn trưa theo ngày công | Công thức chỉ dùng phép toán và biến được phép, kiểm tra khi lưu | Không |
| Cấu trúc luật | Cách tính thuế lũy tiến, cách áp trần/sàn BH | Code có unit test | Có, nhưng hiếm |

  Không cho HR viết biểu thức SpEL tự do (nguy cơ chèn mã). Biến gõ sai phải báo lỗi khi lưu, không âm thầm
  trả về 0 như một số phần mềm thương mại.

#### B7. Kỳ lương & bảng lương · `2.8` · Bắt buộc
- **Mục đích:** tính lương cho cả công ty theo tháng, kiểm tra, duyệt, rồi đóng băng.
- **Trạng thái kỳ:** Mở → Đã khóa công → Đã tính → Chờ duyệt → Đã duyệt → Đã phát hành → Đóng.
- **Luồng chính:**
  1. HR tạo kỳ lương tháng. Hệ thống kiểm tra điều kiện: bảng công kỳ đã chốt; còn đơn chờ duyệt thì cảnh báo.
  2. Hệ thống **chụp lại đầu vào** (bảng công đã chốt, lương hiệu lực từ A6, khoản nhập có mã như hệ số
     KPI, thưởng, phạt) và **phiên bản bộ luật** đang hiệu lực vào kỳ.
  3. Chạy tính theo lô cho toàn bộ hoặc một nhóm. Mỗi dòng phiếu lưu `code`, cơ sở, tỷ lệ, số tiền và cách
     tính, để giải thích được vì sao ra con số đó.
  4. HR rà soát, sửa đầu vào nếu cần rồi **tính lại** (được tính lại tùy ý trước khi duyệt).
  5. Gửi duyệt (A3) → duyệt xong thì **khóa**, không sửa được nữa.
- **Luồng phụ — điều chỉnh hồi tố:** có quyết định tăng lương hiệu lực từ một tháng đã đóng → kỳ đang mở
  tự sinh dòng **"Truy lĩnh"** (hoặc "Truy thu") bằng phần chênh, tính theo phiên bản luật của chính tháng
  cũ. Không mở lại kỳ cũ.
- **Tháng có mốc hiệu lực ở giữa** (hết thử việc ngày 15, luật đổi từ 01/7): chia kỳ thành các đoạn theo
  mốc và tính theo tỷ lệ ngày công từng đoạn.
- **Cần từ:** B5, B6, A6, C7 (hệ số KPI dạng khoản nhập).
- **Cung cấp cho:** B8, `PayrollQueryService` (C6: quỹ lương theo đơn vị).
- **Ngoài phạm vi:** chi trả qua ngân hàng, hạch toán kế toán, nộp BHXH/thuế thật, quyết toán thuế năm,
  tính ngược từ net ra gross.

#### B8. Phiếu lương · `2.9` · Bắt buộc
- **Mục đích:** nhân viên xem lương của mình theo từng kỳ và phản hồi.
- **Luồng:** kỳ được phát hành → nhân viên nhận thông báo → xem phiếu (từng khoản, cách tính) → bấm "Đúng"
  hoặc "Khiếu nại" kèm ghi chú trước hạn (học theo `ConfirmStatus`, `ComplainDeadline` của NCC) → HR xử lý;
  nếu sai thì sinh dòng điều chỉnh ở kỳ sau. Kỳ chưa phát hành thì nhân viên không xem được.
- **Nên có:** tải PDF; HR xuất bảng lương Excel.

> **Cụm B có dính tới KPI không?** Không đọc trực tiếp. KPI (C7) chốt kỳ đánh giá rồi **đưa sang một khoản
> nhập có mã** (ví dụ `KPI_COEF` hoặc `KPI_BONUS`) cho kỳ lương. B7 coi nó như mọi khoản thu nhập khác.
> Đường thứ hai là kết quả đánh giá thành **đề xuất điều chỉnh lương** (A7 → A6), và lương kỳ sau tự dùng
> mức mới. Nếu C7 bị cắt (thứ tự cắt số 2 trong `04`), cụm B không bị ảnh hưởng.

### 6C. Cụm C — Cơ cấu tổ chức, Dự án – Nguồn lực & Báo cáo

#### C1. Cơ cấu tổ chức · `1.3` · Bắt buộc
- **Mục đích:** khung cứng của công ty: văn phòng, phòng ban, team, chức vụ; ai là trưởng mỗi đơn vị.
- **Mô hình:** một công ty, **hai trục độc lập** gắn trên mỗi nhân viên (giống `Branch` / `Team` /
  `JobPosition` của NCC HRM-v2):

```
Công ty (một, không cần bảng)
├── Trục địa điểm:   Văn phòng (HN1, HN2, ĐN, HCM, Vinh...)        ── nhân viên làm việc ở đâu
└── Trục chuyên môn: Phòng ban ──► Team (Backend, QA...)           ── nhân viên thuộc chuyên môn nào
Thuộc tính của nhân viên: Chức vụ + cấp bậc (Developer – Senior)    ── không phải một tầng của cây
```

  - Văn phòng **không chứa** phòng ban: một team Backend có thể có người ở cả Hà Nội và Đà Nẵng. Lồng phòng
    ban vào văn phòng sẽ phải tạo lặp "Backend HN", "Backend ĐN".
  - **Team khác dự án:** team là nơi nhân viên "thuộc về" lâu dài; dự án là việc tạm thời, lấy người từ các
    team qua phân bổ (C5).
  - Không có cấp "khối". Công ty quy mô lớn hơn (ngân hàng, tập đoàn) cần khối thì thêm bảng `divisions` và
    cột `departments.division_id` sau, không ảnh hưởng dữ liệu cũ.
  - Quản lý trực tiếp **suy ra** từ tổ chức (trưởng team, nếu không có thì trưởng phòng), không lưu cột riêng.
  - Chi tiết bảng và cột: `docs/de-xuat/c3-c4-to-chuc-va-ham-dung-chung.md`.
- **Actor:** Admin/HR thiết lập; mọi người xem khung cây tổ chức (phòng ban, team, trưởng phòng); danh sách người
  theo phạm vi người xem (README `organization` mục 11).
- **Luồng:** tạo/sửa/ngừng dùng đơn vị → gán trưởng đơn vị → xem nhân viên theo văn phòng hoặc theo cây
  phòng ban → team.
- **Dữ liệu:** `offices`, `departments`, `teams`, `positions`.
- **Cung cấp cho:** tất cả qua `OrgQueryService` (`managerOf`, `subordinatesOf`, `officeOf`, `hrOf`).
- **Không thuộc C1:** việc đặt một người vào đơn vị (A5 lúc nhận việc, A7 lúc điều chuyển).

#### C2. Lịch làm việc văn phòng · `2.1` · Bắt buộc
- **Mục đích:** **luật thời gian của từng văn phòng**: giờ làm mặc định sáng/chiều (học theo `Branch` của
  NCC), ca linh hoạt nếu có, ngày làm việc trong tuần, ngày lễ theo văn phòng, dải IP văn phòng, mã vùng
  lương tối thiểu. Danh sách thiết bị kiosk của văn phòng do cụm B quản lý (B1).
- **Actor:** HR.
- **Cung cấp cho:** B1, B2, B5 qua `OfficeCalendarService` (giờ làm mặc định của văn phòng ở ngày D,
  ngày D có phải ngày lễ không, IP có thuộc văn phòng không).
- **Ranh giới với B2:** C2 giữ giờ **mặc định của văn phòng**. Giờ **riêng của một người** sau khi đổi
  giờ làm thuộc B2. Thứ tự áp dụng: giờ cá nhân có hiệu lực, nếu không có thì giờ văn phòng.
- **Không phải** lịch "ai làm việc gì ngày nào". Cái đó là phân bổ (C5) và nhật ký công việc (B4).

#### C3. Kỹ năng · `3.9` · Bắt buộc
- **Luồng:** HR khai danh mục kỹ năng → nhân viên tự khai kỹ năng và mức độ → cấp trên trên sơ đồ tổ chức (trưởng
  team, trưởng phòng; không cần role Manager) xác nhận hoặc chốt mức khác kèm lý do, HR dự phòng → tìm người theo kỹ
  năng. Luật chi tiết: `docs/policies/skill.md`.
- **Cung cấp cho:** C8.

#### C4. Dự án & thành viên · `3.1`, `3.2` · Bắt buộc
- **Mục đích:** danh sách dự án và ai đang ở trong dự án nào, vai trò gì.
- **Đặc tả chi tiết:** [`de-xuat/dieu-phoi-cong-viec.md`](de-xuat/dieu-phoi-cong-viec.md) (bản thống nhất, thay ghi chú cũ về `project_tasks`).
- **Luồng:** Trưởng phòng hoặc giám đốc tạo dự án (mã, tên, loại: theo giờ / trọn gói / ODC / sản phẩm / **đào tạo** / nội
  bộ; có tính phí khách không; văn phòng chủ quản; thời gian; PM) → PM quản lý danh sách task dùng cho nhật
  ký → PM xem thành viên và lịch nghỉ của họ → nhân viên xem "Dự án của tôi".
- **Dữ liệu:** `projects`, `project_members` (PM / thành viên / quan sát), `project_tasks`.
- **Cung cấp cho:** B4 (dự án, task, ai là PM), C5, C6, `AllocationQueryService`.

#### C5. Phân bổ nguồn lực · `3.4` · Bắt buộc
- **Mục đích:** **kế hoạch dùng người**: ai làm cho dự án nào, từ ngày nào đến ngày nào. Từ workload bước 3 (25/11,
  theo góp ý 17/11) **không nhập % thời gian**: tải của một người tính từ giờ task rải theo ngày đi làm, xếp ba vùng
  xanh (≤ 100%) / vàng (≤ 125%, cần thỏa thuận) / đỏ (> 125%, ngày > 12 giờ, tháng vượt > 40 giờ). Chi tiết: README
  module `project` mục 7.2, 8.
- **Luồng chính:**
  1. PM đề xuất: đưa người A vào dự án từ 01/12 đến 31/01 (có thể xem tải của A trong khoảng đó trước khi gửi).
  2. Gửi duyệt (A3) cho **Trưởng bộ phận đang quản lý người đó** và **PM** cùng lúc; đơn ghi tải của A lúc gửi.
  3. Duyệt → A thành thành viên dự án (C4) trong khoảng thời gian đó.
  4. Khi PM giao task cho A, hệ thống xem trước tải: vàng thì cảnh báo, đỏ thì PM phải xác nhận (không chặn).
- **Luồng phụ:** kết thúc sớm hoặc gia hạn phân bổ; xem lịch phân bổ của một người.
- **Ghi chú:** dự án đào tạo hoặc nội bộ có thể dùng quy trình duyệt một bước (xem điểm D5).

#### C6. Dashboard & báo cáo · `3.6` · Bắt buộc
- **Mục đích:** số liệu tổng hợp theo đúng phạm vi vai trò, **tính bằng luật**, không dùng AI.
- **Nội dung:**
  - Employee: chấm công hôm nay, phép còn, đơn đang chờ, phiếu lương gần nhất, dự án đang tham gia.
  - Manager: việc cần duyệt, ai nghỉ tuần này, tỉ lệ đi muộn của đội, mức sử dụng nhân lực của đội.
  - HR: biến động nhân sự, cơ cấu theo đơn vị, hợp đồng sắp hết hạn, chấm công toàn công ty, quỹ lương theo tháng.
  - Nguồn lực: mức sử dụng (phân bổ ở C5 so với giờ thực tế ở B4), người chưa có dự án (bench), tỉ lệ giờ
    tính phí, cảnh báo quá tải. Xuất Excel.
- **Cần từ:** `TimesheetQueryService`, `LeaveQueryService`, `PayrollQueryService` (B); `AllocationQueryService` (C5).

#### C7. Mục tiêu & đánh giá hiệu suất (KPI) · `3.3`, `3.5` · Có thể cắt
- **Mục đích:** đánh giá theo kỳ, gắn với chỉ tiêu đã đặt.
- **Luồng:** HR mở kỳ đánh giá, chọn mẫu chỉ tiêu (mỗi chỉ tiêu có trọng số, chỉ tiêu cần đạt, thang điểm)
  → nhân viên tự đánh giá → quản lý (và PM) chấm, mỗi bên một hệ số → HR khóa kỳ → điểm tổng và xếp loại.
- **Đầu ra:**
  - Sang lương: hệ số hoặc tiền thưởng dạng khoản nhập có mã cho một kỳ lương (B7).
  - Hoặc đề xuất thăng level / điều chỉnh lương (A7).
- **Thay mẫu KPI mới:** mỗi kỳ đánh giá gắn với một mẫu chỉ tiêu; đổi mẫu là tạo mẫu mới cho kỳ sau, kỳ cũ
  không bị ảnh hưởng. Bảng quy đổi điểm → hệ số nằm ở B6 và có hiệu lực theo ngày.

#### C8. Gợi ý nhân sự cho dự án (AI-3) · Nên có
- **Mục đích:** với yêu cầu "cần 2 Java Senior 50% ở Hà Nội tháng 12", xếp hạng ứng viên dựa trên kỹ năng
  (C3), phần trăm còn trống (C5), ngày nghỉ sắp tới (B2). Phần xếp hạng là code Java có test; LLM chỉ viết
  câu giải thích. Không bao giờ tự tạo phân bổ.

#### C9. Thông báo · `1.7` · Bắt buộc
- **Mục đích:** dịch vụ dùng chung: có việc cần duyệt, yêu cầu đã có kết quả, quên check-out, phiếu lương
  đã phát hành, kỳ đánh giá mở, hợp đồng sắp hết hạn.

---

## 7. Ranh giới giữa các cụm

### 7.1. Câu hỏi hay nhầm: việc này thuộc module nào?

| Việc | Thuộc | Không thuộc |
|---|---|---|
| Tạo phòng ban, team mới | C1 | |
| Xếp nhân viên mới vào team lúc nhận việc | A5 | C1 |
| Chuyển nhân viên sang team khác | A7 (có duyệt) | C1 |
| Thêm người vào dự án | C5 (đề xuất phân bổ có duyệt) → C4 | A5 |
| Đổi giờ làm mặc định của văn phòng | C2 | B2 |
| Một nhân viên xin đổi giờ làm | B2 | C2 |
| Khai ngày lễ | C2 | B3 |
| Lương cơ bản, phụ cấp cố định của một người | A6 | B6 |
| Tỷ lệ BH, biểu thuế, hệ số OT | B6 | A8 |
| Tính thưởng theo KPI | C7 tính điểm, B6 quy đổi, B7 trả tiền | |
| Ai là quản lý trực tiếp (người duyệt đơn) | C1: suy ra từ trưởng team, nếu không có thì trưởng phòng (`OrgQueryService.managerOf`) | A5, B2 |
| Giờ đã làm cho dự án | B4 | C5 |
| Phần trăm thời gian dự kiến cho dự án | C5 | B4 |

### 7.2. Điểm bàn giao (service public)

| Từ | Đến | Dữ liệu | Service | Bản thật chậm nhất (`04`) |
|---|---|---|---|---|
| A | Tất cả | Người đang đăng nhập, phạm vi dữ liệu | `CurrentUserProvider`, `DataScopeService` | 01/11 |
| C1 | Tất cả | Quản lý, cấp dưới, văn phòng | `OrgQueryService` | 01/11 |
| C2 | B1, B2, B5 | Giờ làm mặc định, ngày lễ, IP | `OfficeCalendarService` | 01/11 |
| A3 | B2, B4, C5, A7 | Duyệt | `ApprovalService` | 08/11 |
| C4 | B4 | Dự án, thành viên, task, PM | `AllocationQueryService` (hoặc service dự án riêng) | 08/11 |
| A6 | B7 | Lương hiệu lực theo ngày | `ContractQueryService` | 22/11 |
| B5, B2 | C6, C8, AI | Công theo ngày, nghỉ | `TimesheetQueryService`, `LeaveQueryService` | 15/11 |
| C7 | B7 | Hệ số / thưởng KPI theo kỳ | Khoản nhập có mã (`payroll_inputs`) | Khi làm C7 |
| B7 | C6 | Quỹ lương theo đơn vị | `PayrollQueryService` | 29/11 |
| B4 | C6 | Giờ thực tế theo dự án | `WorklogQueryService` (mới) | Khi làm B4 |

Trước ngày có bản thật, người dùng service code bằng **bản giả lập** có cùng chữ ký (`04` mục 5.1).

### 7.3. Thứ tự phụ thuộc khi làm

```
A1, A2 ─► C1 ─► C2 ─► B1 ─► B5 (ngày) ──────────────► B5 (chốt) ─► B7 ─► B8
                      │                                ▲            ▲
          A5 ─► B3 ─► B2 ─(cần A3 thật 08/11)──────────┘            │
                C4 ─► C5 ─► C6                         A6 ─────────┘
                C4 ─► B4 ───────────────────────────► C6
                C3 ─► C8                     C7 ─► (khoản nhập) ─► B7
```

Luồng **ít phụ thuộc nhất để bắt đầu ngay** là B1 Chấm công: chỉ cần A1 (đã có) và bản giả lập của
`OfficeCalendarService`.

---

## 8. Yêu cầu phi chức năng

| Nhóm | Yêu cầu | Chỉ tiêu đo được |
|---|---|---|
| **Hiệu năng** | Chạy lương theo lô | 1.000 người dưới 30 giây |
| | Dashboard HR | Dưới 2 giây trên seed 1.000 người |
| | Check-in đồng thời | 100 người check-in/phút không lỗi (kiểm thử k6) |
| | Nhận diện khuôn mặt | Dưới 1 giây mỗi ảnh trên máy demo |
| | Trợ lý AI | Dưới 5 giây mỗi câu trả lời hoặc gợi ý |
| **Bảo mật & quyền riêng tư** | Phạm vi dữ liệu kiểm tra ở backend cho mọi API, không chỉ ẩn trên giao diện | Test: Manager gọi API lấy dữ liệu người ngoài đội bị từ chối |
| | Lương là quyền riêng (`payroll.*`), không đi kèm Manager hay Admin | |
| | Khuôn mặt là dữ liệu sinh trắc học (dữ liệu cá nhân nhạy cảm): phải có xác nhận đồng ý khi đăng ký; ảnh không để ở kho công khai, chỉ đọc qua URL có hạn. Giai đoạn đầu chưa giới hạn ai xem ảnh; siết quyền xem ở giai đoạn sau | |
| | Kiểm tra IP chỉ là lớp phụ: sau proxy (Render, Vercel) IP thật do frontend gửi trong `X-Client-Ip`, chỉ tin khi có khóa chung (`05`); nếu VPN đi ra bằng IP văn phòng thì IP không phân biệt được người ở nhà. Bằng chứng địa điểm chính là thiết bị kiosk đã đăng ký | Test: header giả từ nguồn không tin cậy bị bỏ qua |
| | Mật khẩu băm; JWT có hạn; giới hạn tần suất đăng nhập | |
| | AI chỉ đọc qua service public, không tự viết SQL, không ghi log dữ liệu cá nhân | 15 câu "tấn công" lộ dữ liệu 0 lần (AI-4) |
| **Toàn vẹn & truy vết** | Thay đổi quan trọng có audit, audit không sửa/xóa | Sửa hồ sơ ra đúng 1 bản ghi audit |
| | Kỳ công/lương đã chốt bất biến; sửa sai bằng điều chỉnh kỳ sau | Phiếu tháng 6 không đổi sau khi phát hành luật tháng 7 |
| | Giờ chấm công lấy theo máy chủ, múi giờ `Asia/Ho_Chi_Minh` | |
| | Duyệt đồng thời không ghi đè nhau (khóa lạc quan) | |
| **Chính xác** | Tính lương khớp tính tay | 3–5 ca mẫu: đủ công, nghỉ phép, nghỉ không lương, OT, tăng lương giữa kỳ, các ngưỡng thuế 10/30/60/100 triệu |
| **Khả năng thay đổi** | Đổi tham số, biểu thuế, mẫu KPI không sửa code | Kịch bản demo đổi luật 01/7/2026 |
| | Chính sách có ngày hiệu lực, không ghi đè bản cũ | |
| **Chịu lỗi** | `face-service` hỏng thì check-in thường vẫn chạy; LLM lỗi thì báo lỗi rõ ràng, không treo trang | |
| | Bật/tắt từng tính năng AI bằng cờ cấu hình | |
| **Khả năng dùng** | Giao diện tiếng Việt; check-in dùng được trên trình duyệt điện thoại | Check-in tối đa 2 thao tác từ trang chủ |
| | Mỗi thông báo lỗi nói rõ phải làm gì | |
| **Triển khai & vận hành** | Chạy bằng Docker Compose ở máy, CI chặn PR lỗi, môi trường demo có HTTPS (camera cần HTTPS) | Xem `05-ha-tang-va-cloud.md` |
| **Lưu trữ** | Ước lượng ảnh chấm công: ảnh khoảng 15 KB × 2 lượt/ngày × 1.000 người × 22 ngày ≈ 660 MB/tháng. Thời hạn lưu là tham số (0 = không xóa); trên gói Supabase miễn phí (1 GB) bật thời hạn khi chạy seed lớn. Seed không sinh ảnh | Dung lượng thực tế khi demo chỉ gồm ảnh của người chấm thật |
| **Dữ liệu thử** | Seed `dev` khoảng 50 người, `demo` khoảng 1.000 người, 3 tháng chấm công, chạy lại không lỗi | |

---

## 9. Gợi ý biểu đồ cho báo cáo

Mỗi người viết chương phân tích – thiết kế – cài đặt của cụm mình (`04` mục 4.4). Bộ biểu đồ tối thiểu
cho mỗi cụm:

| Biểu đồ | Dùng cho | Cụm A | Cụm B | Cụm C |
|---|---|---|---|---|
| **Use case tổng quát** | Toàn hệ thống, 1 hình chung | Cả nhóm vẽ chung từ [mục 3](#3-mỗi-actor-làm-gì-trong-hệ-thống) | | |
| **Use case phân rã** | Mỗi module chính | A3, A5–A7 | B1, B2, B5, B7 | C1, C4–C5, C7 |
| **Hoạt động** (activity) | Luồng có rẽ nhánh, nhiều actor | Duyệt nhiều bước | Xin nghỉ; chốt công tháng; chạy lương | Đề xuất phân bổ |
| **Tuần tự** (sequence) | Luồng gọi qua nhiều thành phần | Đăng nhập + refresh token | Check-in khuôn mặt; duyệt đơn → cập nhật bảng công; chạy lương có snapshot | Gợi ý nhân sự có LLM |
| **Trạng thái** (state) | Đối tượng có vòng đời | Yêu cầu duyệt | Đơn từ; kỳ lương; nhật ký công việc | Phân bổ |
| **Gói** (package) | Cấu trúc module backend | Cả nhóm vẽ chung theo `modules/` và [mục 7.2](#72-điểm-bàn-giao-service-public) | | |
| **Thiết kế CSDL** (ERD) | Bảng của cụm | Bảng `users`, `employees`, `approval_*`... | Bảng công, đơn, phép, lương | Bảng tổ chức, dự án, phân bổ, KPI |
| **Giao diện** | Màn hình chính của từng luồng | Hộp duyệt, hồ sơ | Thẻ chấm công, form đơn, bảng công, bảng lương, phiếu lương | Cây tổ chức, dự án, phân bổ, dashboard |

Mỗi luồng trong [mục 6](#6-đặc-tả-từng-module) nên có một **kịch bản use case** dạng bảng: tên, actor,
tiền điều kiện, luồng chính, luồng thay thế/ngoại lệ, hậu điều kiện. Các bước "Luồng chính" ở mục 6 chính
là khung để viết kịch bản đó.

---

## 10. Các điểm cần chốt

Bổ sung vào `04` mục 7 sau khi thống nhất.

| # | Vấn đề | Đề xuất | Ảnh hưởng | Quyết định |
|---|---|---|---|---|
| D1 | Tên cụm và module | Dùng tên ở [mục 5](#5-ba-phân-vùng-và-tên-gọi-mới) và mã A/B/C ở mục 6; cập nhật menu frontend và `04` cho khớp | A, B, C | |
| D2 | Nhật ký công việc (B4) chưa có trong `04` (đang ở danh sách "Không làm") | Đưa vào, mức Nên có, cụm B làm sau B5 (Sprint 3); cụm C cung cấp dự án/task (C4). Bị cắt thì OT lấy từ đơn OT ở B2 | B, C | |
| D3 | Đơn đổi giờ làm chưa có mã việc | Gộp vào B2 (cùng khung đơn), lưu giờ làm cá nhân có hiệu lực ở cụm B; C2 chỉ giữ giờ mặc định văn phòng | B, C | |
| D4 | Giải trình công có trong đặc tả `.docx` nhưng thiếu trong `04` | Gộp vào B2 như một loại đơn | B | |
| D5 | Vào dự án có bắt buộc qua đề xuất phân bổ không | Có; dự án đào tạo/nội bộ dùng quy trình duyệt một bước | A, C | |
| D6 | Nguồn ngày công | Chấm công + đơn (như MISA/Base/Odoo), **không** lấy nhật ký công việc làm ngày công như NCC; nhật ký chỉ dùng cho OT, dự án và cảnh báo lệch | B | |
| D7 | KPI vào lương bằng đường nào | Chỉ qua khoản nhập có mã theo kỳ, hoặc đề xuất điều chỉnh lương (A7); KPI không đọc dữ liệu lương | B, C | |
| D8 | Thứ tự duyệt và khóa bảng lương | Duyệt xong mới khóa; trước duyệt tính lại tùy ý; sai sót sau khi phát hành thành điều chỉnh kỳ sau | A, B | |
| D9 | Ngày công chuẩn | Là tham số; mặc định theo số ngày làm việc thực tế của tháng | B | |
| D10 | Vùng lương tối thiểu và trần BHTN theo văn phòng | Thêm mã vùng vào `offices` (C1/C2); tra NĐ 293/2025 để gán vùng cho từng văn phòng | B, C | |
| D11 | Tham số pháp lý 2026 | Dùng làm "giả định mô phỏng", ghi rõ nguồn và ngày hiệu lực trong `docs/policies/payroll.md`; chưa đối chiếu Công báo | B | |
| D12 | `04` đang ghi "Không làm nhận diện 1:N" | Đổi: kiosk văn phòng nhận diện 1:N, giới hạn trong nhân viên của văn phòng đó; check-in cá nhân giữ 1:1 | B | Đã chốt 28/10 (Trường): làm cả hai; `04` đã sửa 29/10. Lọc theo văn phòng chưa làm |
| D13 | Mô hình tổ chức | Văn phòng và phòng ban → team là hai trục độc lập; chức vụ là thuộc tính; không có cấp khối; quản lý trực tiếp suy ra (theo `docs/de-xuat/c3-c4-to-chuc-va-ham-dung-chung.md`) | A, B, C | |
| D14 | Kho file dùng chung (`FileStorage`) | Đặt ở `infrastructure/storage`, cụm B làm trước vì B1 cần; dùng lại cho đính kèm đơn, scan hợp đồng (presigned URL cho file người dùng tải lên) | A, B | |

---

## Nguồn tham khảo

Báo cáo khảo sát đầy đủ (luồng, thực thể, bảng so sánh chéo, tham số lương 2026, link nguồn từng ý):
`Luồng nghiệp vụ HRM tham khảo.md`, hiện để ngoài repo tại `DoAn/reports/`. Nguồn chính:

- **NCC** (tool nội bộ mã nguồn mở, MIT): `github.com/ncc-erp/ncc-erp-timesheet`, `ncc-erp-hrm-v2`,
  `ncc-erp-project`. Các thực thể đã tham khảo: `Branch`, `MyTimesheet`, `AbsenceDayRequest/Detail`,
  `HistoryWorkingTime`, `Timekeeping`, `Payroll`, `Payslip`, `SalaryChangeRequest`.
- **MISA AMIS**: `helpamis.misa.vn` (Chấm công, Tiền lương, Đánh giá, Thông tin nhân sự).
- **Base.vn**: `help.base.vn` (HRM, Checkin, Schedule, Timeoff, Payroll, Goal).
- **1Office**: `1office.vn/support-docs` (Chấm công, Đơn từ, Bảng lương, KPI).
- **Odoo 17/18**: `odoo.com/documentation`, `github.com/odoo/odoo` (`hr_attendance`, `hr_holidays`,
  `hr_work_entry`), `github.com/OCA/payroll` (salary rule, payslip).
- **Mẫu thiết kế**: Martin Fowler, *Temporal Patterns* (Effectivity, Temporal Property, Snapshot,
  Retroactive Event).
- **Luật**: Bộ luật Lao động 2019 (OT, phép, lễ, thử việc); Luật Thuế TNCN 109/2025/QH15; NQ 110/2025
  (giảm trừ gia cảnh); NĐ 293/2025 (lương tối thiểu vùng); NĐ 161/2026 (lương cơ sở).
