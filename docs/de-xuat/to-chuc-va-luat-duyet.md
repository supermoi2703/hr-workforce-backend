# Đề xuất: tổ chức, luật duyệt và các câu hỏi còn mở

> Người viết: Quang · 30/10/2026 · Liên quan: `04` mục 7 (C8–C13), `07`, `docs/policies/approval.md`,
> README module `organization`, `approval`, `datascope`, `calendar`.
>
> - Phần thuộc module **organization** (Quang) **đã làm** trên nhánh `quangnn/feature/org-office`, ghi "Đã làm".
> - Phần thuộc module của **Cường** hoặc **Trường** là **đề xuất**: chủ module đọc, quyết định, sửa lại cho hợp. Mỗi mục
>   có "Muốn khác thì sửa ở đâu" để dễ điều chỉnh.
> - Chốt xong thì ghi vào cột "Quyết định" của `04` mục 7 và sửa file này (bảng ở mục 0).

Nhân vật ví dụ: **An** (thành viên team Backend, Hà Nội), **Bình** (trưởng team Backend), **Chi** (trưởng phòng PTPM),
**Hà** (HR văn phòng Hà Nội), **Lan** (PM dự án X, ở Đà Nẵng, role Employee).

## 0. Tóm tắt

| # | Nội dung | Chủ | Trạng thái |
|---|---|---|---|
| 1 | **Ban Giám đốc**: một phòng đặc biệt; giám đốc là sếp của các trưởng phòng | Quang | **Đã làm** |
| 2 | Người duyệt **vắng dài** (`ON_LEAVE`, `ONBOARDING`) bị bỏ qua khi tìm người duyệt; giám đốc vắng thì HR giao quyền tạm | Quang | **Đã làm** (phần ủy quyền: đề xuất cho Cường) |
| 3 | Bộ máy duyệt tìm người theo **người được đề xuất**, không theo người tạo đơn; không bỏ ghế người duyệt chỉ định | Cường | Đề xuất |
| 4 | **Phân bổ**: ai tạo, ai duyệt, nhập %, trường hợp PM đồng thời là trưởng phòng | Quang (3.4), Cường đồng ý ngoại lệ | **Đã làm** ở 3.4 (README `project` mục 8), trừ duyệt khi gán PM. Chỗ khác đề xuất: mục 11, dòng 08/11 |
| 5 | **Điều chuyển** cần cả bên nhận đồng ý | Cường (1.9) | Đề xuất |
| 6 | **HR toàn công ty** là một quyền riêng; HR mặc định chỉ thấy văn phòng mình | Cường (1.2) | Đề xuất |
| 7 | Đơn đang chờ khi tổ chức thay đổi | Cường; Quang phát event | Event **đã có**; phần tính lại: đề xuất |
| 8 | Người đã nghỉ việc không nằm trong phạm vi TEAM | Cường (1.2) | `subordinatesOf` đã loại họ |
| 9 | **Lịch sử tổ chức**: lịch sử trưởng đơn vị; lịch sử công tác; chụp lại lúc chốt kỳ | Quang / Cường / người chốt kỳ | Lịch sử trưởng đơn vị **đã làm** |
| 10 | Không thêm phó phòng; ủy quyền duyệt để sau | Cường | Đề xuất |
| 11 | Đơn vị còn nhân viên đang làm việc thì **không ngừng dùng được** | Quang | **Đã làm** |
| 12 | Chuyển team sang phòng khác: chưa làm; dùng lại mã: giữ như cũ | Quang | Giữ |
| 13 | **Lịch văn phòng**: ca cố định / linh hoạt, lễ và ngày làm bù nhập tay, thứ Bảy cấu hình được, ngày hiệu lực | Quang (2.1) + Trường | Đề xuất cho 2.1 |
| 14 | **"Hôm nay" theo giờ Việt Nam** | Cường (`ClockConfig`) + mọi module | Module tổ chức đã làm; đề xuất chung |
| 15 | **PM là Employee**: menu phân bổ hiện cho mọi người, nội dung theo vai trò | Quang (frontend, 3.4) | Đề xuất cho 3.4 |

---

## 1. Ban Giám đốc (đã làm)

**Vấn đề.** Trước đây chuỗi sếp dừng ở trưởng phòng: đơn nghỉ của Chi không có sếp, bộ máy duyệt đẩy cho **HR văn phòng
duyệt**. Ngoài đời HR không có quyền quản lý trưởng phòng, trưởng phòng báo cáo cho ban giám đốc. Hơn nữa
`employees.department_id` là bắt buộc, nên giám đốc cũng phải thuộc một phòng.

**Các cách đã cân nhắc.**

| Cách | Chi phí | Kết luận |
|---|---|---|
| Giữ nguyên (trưởng phòng → HR) | 0 | Sai thực tế |
| **Phòng "Ban Giám đốc"** đánh dấu `departments.is_executive` | 1 cột, 1 nhánh trong `ManagerResolver` | **Chọn** |
| Cây phòng ban nhiều cấp (`parent_id`, khối) | Đệ quy, chống vòng lặp, giao diện cây | Quá sức cho thời gian còn lại; làm sau được |
| Giám đốc văn phòng (`offices.head_employee_id`) | Lệch quyết định 19/10; team có người ở nhiều văn phòng thì chuỗi sếp rối | Không làm |

**Luật.** Chuỗi sếp: thành viên team → trưởng team → trưởng phòng → **giám đốc** (trưởng phòng Ban Giám đốc) → không có.
Cấp nào trống thì lên cấp kế tiếp. Thành viên Ban Giám đốc (phó giám đốc, trợ lý) có sếp là giám đốc. Tối đa một phòng
được đánh dấu (DB bảo đảm).

**Cách dùng.** HR tạo phòng `BGD` với `"executive": true` (`POST /api/departments`), xếp giám đốc, phó giám đốc, trợ lý vào
phòng đó, rồi gán giám đốc làm trưởng phòng (`PUT /api/departments/{id}/head`).

**Ảnh hưởng tới người khác.**
- Bộ máy duyệt (Cường): đơn của trưởng phòng giờ tới giám đốc. Code không phải đổi.
- Phạm vi dữ liệu (Cường, 1.2): khi chuyển TEAM sang `subordinatesOf`, giám đốc có role MANAGER sẽ thấy **cả công ty**
  (cấp dưới tính bắc cầu). Lương vẫn là quyền riêng.
- Seed (Trường, 0.5): cần một phòng Ban Giám đốc có giám đốc; giám đốc mang role MANAGER.
- Tài liệu cần sửa: README `approval` mục 3 (đoạn "Giám đốc văn phòng ... `offices.head_employee_id`"), `06` dòng 79.

**Muốn khác thì sửa ở đâu.** Bỏ hẳn: bỏ dấu `executive` của phòng, mọi thứ quay về luật cũ (trưởng phòng không có sếp).
Đổi luật: `ManagerResolver` (một chỗ, có `ManagerResolverTest`). Cần nhiều cấp (khối): thêm `departments.parent_id`, sửa
`ManagerResolver` và `OrgQueryServiceImpl`.

## 2. Người duyệt vắng dài (đã làm) và giám đốc vắng

**Luật.** `OrgQueryService` vẫn trả **sơ đồ thật**: Bình đang nghỉ thai sản vẫn là trưởng team. Riêng khi **bộ máy duyệt
tìm người duyệt** (`ApprovalOrgDirectory`, thay `StubOrgDirectory`), người đang `ON_LEAVE` hoặc `ONBOARDING` bị bỏ qua và
đơn đi tiếp lên cấp trên.

**Lý do.** Theo README `employee`, `ON_LEAVE` là nghỉ dài (thai sản, không lương): chờ họ là đơn kẹt hàng tháng. Nghỉ phép
ngắn không đổi trạng thái hồ sơ nên không bị ảnh hưởng (đơn chờ vài ngày; người duyệt vẫn duyệt từ xa được).

| Giám đốc vắng kiểu gì | Đơn của trưởng phòng đi đâu | Ngoài đời |
|---|---|---|
| Nghỉ ngắn, công tác (hồ sơ vẫn `ACTIVE`) | **Chờ** giám đốc (duyệt từ xa). Gấp thì rút đơn, liên hệ HR (`approval.md` mục 8) | Như vậy |
| Nghỉ dài (`ON_LEAVE`) | Bỏ qua giám đốc → không còn cấp trên → bộ máy duyệt đẩy lên HR văn phòng | Công ty ra quyết định giao quyền |
| Có giao quyền | HR gán phó giám đốc làm trưởng Ban Giám đốc trong thời gian vắng, rồi gán lại. Đơn đang chờ chuyển theo nếu làm mục 7 | Đúng thủ tục "giao quyền" |

**Đề xuất cho Cường (khi còn thời gian):** ủy quyền duyệt có thời hạn ("phó giám đốc duyệt thay từ 01/12 đến 15/12") và tự
đẩy lên khi quá hạn. Cả hai đang ở mục "Chưa áp dụng" của `approval.md`.

**Muốn khác thì sửa ở đâu.** Danh sách trạng thái "vắng": `WorkingEmployees.isPresent` (module organization). Muốn tự chuyển
cho người thay mà không cần HR gán: thêm cột "người thay" cho phòng / team (câu 11 cũ), sửa `ApprovalOrgDirectory`.

## 3. Bộ máy duyệt tìm người theo người được đề xuất (đề xuất cho Cường)

**Vấn đề.** Trong `ApproverResolver`, các quy tắc `DIRECT_MANAGER`, `DEPARTMENT_HEAD`, `OFFICE_HR` và chuỗi đẩy lên đều tính
theo **người tạo đơn** (`Requester`). Đơn nghỉ thì đúng vì An tự tạo. Nhưng:
- **Phân bổ:** Lan (PM, Đà Nẵng) tạo đề xuất cho An (Hà Nội). `DEPARTMENT_HEAD` ra trưởng phòng **của Lan**; nếu cần đẩy lên
  thì đi theo sếp của Lan rồi HR Đà Nẵng. Đúng ra phải là phía An.
- **Điều chuyển (1.9):** HR hoặc quản lý tạo cho An, nhưng "quản lý hiện tại" phải là của An.
- **Bỏ ghế:** bước `SPECIFIC` mode `ALL` gồm [trưởng phòng của An, Lan] có `requesterCountsAsApproval`. Nếu trưởng phòng không
  có tài khoản đang hoạt động, ghế đó bị bỏ lặng lẽ, chỉ còn Lan (đã ghi đồng ý sẵn): **đề xuất được duyệt chỉ với PM**.

**Đề xuất.**
1. Thêm trường **không bắt buộc** `subjectEmployeeId` ("người được đề xuất") vào `SubmitApproval`; để trống = người tạo. Code
   gửi đơn nghỉ không phải sửa.
2. Migration mới: `approval_requests.subject_employee_id` (+ văn phòng của người đó lúc gửi; `office_id` hiện là văn phòng
   người tạo).
3. `ApproverResolver`: quy tắc và chuỗi đẩy lên tính theo người được đề xuất; luật "không tự duyệt" vẫn so với người tạo.
4. Bước `ALL` có người chỉ định mà không tìm được tài khoản: **đẩy lên**, không bỏ ghế.
5. Thêm test: phân bổ khác văn phòng, điều chuyển do HR tạo.

**Trong lúc chờ:** module phân bổ (3.4) tự tính người duyệt theo An (`departmentHeadOf(An)`, trống thì giám đốc / HR của An)
và truyền bằng `SPECIFIC`, bảo đảm phía An luôn có người. Cách này vẫn đúng sau khi Cường sửa.

## 4. Phân bổ (đề xuất cho 3.4)

| Điểm | Đề xuất | Lý do |
|---|---|---|
| Ai tạo đề xuất | PM của dự án (xin người) hoặc **trưởng phòng** của nhân viên (đưa người đang rảnh vào dự án). Nhân viên không tự đề xuất | Phân bổ là quyết định dùng người, cần hai bên: bên sở hữu người, bên cần người (`00` mục 6) |
| Ai duyệt | Trưởng phòng của nhân viên + PM, cần cả hai (như `approval.md` 2.2). Bên nào tạo thì coi như bên đó đã đồng ý | Thực tế chỉ còn một người duyệt |
| Trưởng team | Chỉ nhận thông báo, không duyệt | Trưởng team không có quyền điều người giữa các team |
| Vừa là PM vừa là trưởng phòng của nhân viên | **Cho qua**, ghi rõ trong dòng thời gian. **Cần Cường đồng ý** (ngoại lệ thứ hai của luật "không tự duyệt") | Hai bên cần đồng thuận là cùng một người; đẩy lên HR chỉ thêm thủ tục |
| Phòng của nhân viên trống trưởng, hoặc trưởng phòng vắng dài | Phía nhân viên đi lên theo sơ đồ (bỏ qua người vắng dài): giám đốc, không có thì HR văn phòng của nhân viên (không phải phía PM) | Xem mục 3 |
| PM nghỉ ngắn | Chờ PM, như mọi đơn khác | Hiếm khi gặp: phần lớn đề xuất do chính PM tạo, nên phía PM đã đồng ý sẵn. Chỉ xảy ra khi trưởng phòng tạo đề xuất |
| PM vắng dài (`ON_LEAVE`, `ONBOARDING`) hoặc tài khoản bị khóa | Phía dự án chuyển cho **người chỉ định PM** (nếu 3.1 lưu và người đó còn có mặt), không có thì **trưởng phòng của PM** (`departmentHeadOf(PM)`, bỏ qua người vắng dài, trống thì giám đốc). **Không** dùng "trưởng phòng ở văn phòng của PM" (phòng ban không gắn với văn phòng), cũng không dùng sếp trực tiếp của PM (có thể chỉ là trưởng team, không liên quan dự án) | Trưởng phòng có thẩm quyền và thường nắm các dự án của phòng. Ví dụ: Lan vắng → Chi; nếu An cũng ở PTPM thì Chi duyệt cả hai phía. Lâu dài: dự án có PM vắng dài thì **đổi PM** (3.1) |
| Ai được tạo dự án và chỉ định PM (chốt ở 3.1) | Đề xuất: chỉ trưởng phòng hoặc giám đốc; lưu người chỉ định khi gán PM | Người chỉ định PM là "người giao dự án" thật, là người dự phòng tự nhiên nhất khi PM vắng |
| Trưởng phòng tự đưa **chính mình** vào dự án (kiến trúc sư, cố vấn, làm PM) | Phía nhân sự: **giám đốc** duyệt (không tự duyệt, đẩy lên cấp trên). Phía dự án: PM (nếu là người khác) | Thời gian của trưởng phòng là tài nguyên của công ty, cấp trên cần biết. Khác trường hợp "PM đồng thời là trưởng phòng" ở trên: luật "cho qua" chỉ áp dụng khi phân bổ **người khác**; người được phân bổ là chính người tạo thì phía nhân sự luôn đi lên |
| Thời gian của PM | **Gán PM (3.1) cũng là một phân bổ**: có %, từ ngày, đến ngày, tính vào giới hạn 100%. Việc trưởng phòng / giám đốc chỉ định PM chính là sự đồng ý; PM thuộc phòng khác thì thêm trưởng phòng của PM duyệt; trưởng phòng tự làm PM thì giám đốc duyệt | Không ghi thì hệ thống tưởng PM còn trống 100% (PM khác xin trùng), dashboard tính PM là đang rảnh |

Tóm tắt ai duyệt:

| Người tạo | Người được phân bổ | Phía nhân sự | Phía dự án |
|---|---|---|---|
| PM | An | Trưởng phòng của An | Đã đồng ý (PM tạo) |
| Trưởng phòng | An (người trong phòng) | Đã đồng ý | PM |
| Trưởng phòng, đồng thời là PM | An | Cho qua (cùng một người) | Cho qua |
| Trưởng phòng | Chính mình | Giám đốc | PM (nếu là người khác) |
| Nhân viên | Chính mình | Không được tạo | |
| Bảo đảm mỗi phía có người | Module phân bổ tự tính người duyệt của **cả hai phía** trước khi gửi, truyền bằng `SPECIFIC`; phía nào không tìm được ai thì đi lên tới HR văn phòng của người được phân bổ | Tránh lỗi "bỏ ghế" ở mục 3 (đề xuất qua chỉ với một bên) |
| Nhập % | Bội số của 5, từ 5 đến 100 | Ngoài đời dùng 25 / 50 / 75 / 100; % không phụ thuộc giờ làm của từng văn phòng |
| Tăng / giảm theo giai đoạn | Kết thúc sớm phân bổ cũ, tạo phân bổ mới | Đúng luồng "kết thúc sớm, gia hạn" (`06` C5) |
| Kiểm tra ≤ 100% | Lúc tạo: tính cả đề xuất đang chờ (giống phép "tạm giữ"). Lúc duyệt xong: kiểm tra lại. Ngưỡng trong `PolicySettings` | Hai PM không cùng xin 60% của An |

## 5. Điều chuyển cần bên nhận (đề xuất cho Cường, 1.9)

`06` A7 ghi "quản lý hiện tại → HR xác nhận", thiếu **bên nhận**. Ngoài đời bên nhận phải đồng ý (chỗ ngồi, việc giao).
Đề xuất:
- Bước 1, cần cả hai: quản lý hiện tại + trưởng phòng nơi đến (nếu đổi phòng). Đổi team trong cùng phòng: chỉ trưởng phòng.
- Bước 2: HR xác nhận ngày hiệu lực.
- Hồ sơ chỉ đổi `office_id` / `department_id` / `team_id` **khi tới ngày hiệu lực** (đổi sớm thì `managerOf` sai từ hôm nay).

## 6. Các câu hỏi còn mở (README `organization` mục 7)

| Câu | Đề xuất | Lý do | Ai |
|---|---|---|---|
| 4. HR toàn công ty khác HR văn phòng thế nào | HR mặc định phạm vi `OFFICE`. "Xem toàn công ty" là **quyền riêng** (giống `approval:read-all`), gán qua role tự tạo (ví dụ "HR tổng") | Quyền tối thiểu; HR chi nhánh không cần xem lương văn phòng khác. HR trụ sở (trưởng phòng Nhân sự, lương) mới cần | Cường (1.2) |
| 6. Đơn đang chờ khi tổ chức đổi | Bước đang chờ **giữ người đã giao**. Bước sau tự tìm theo tổ chức mới (đã đúng). Chỉ tính lại bước đang chờ khi: người được giao không còn duyệt được (nghỉ việc, khóa tài khoản, thôi làm trưởng) **hoặc** chính người được đề xuất đổi đơn vị. HR có nút "giao lại" dự phòng | Ổn định, dễ trả lời "vì sao Bình duyệt", không kẹt lâu. Tính lại tự động bằng event: `OrgUnitHeadChangedEvent` (**đã có**), event đổi trạng thái / điều chuyển (module employee) | Cường |
| 7. Người duyệt `ON_LEAVE` / `ONBOARDING` | Bỏ qua khi tìm người duyệt (mục 2) | | **Đã làm** |
| 8. Người đã nghỉ trong phạm vi TEAM | Không tính; HR vẫn xem được | Quyền tối thiểu; việc cuối của người nghỉ (chốt công, lương) là của HR | `subordinatesOf` đã loại; Cường dùng ở 1.2 |
| 10. Tổ chức tại ngày D | (a) **Lịch sử trưởng đơn vị**: bảng `org_unit_head_history` (**đã làm**). (b) **Lịch sử công tác** của nhân viên có ngày hiệu lực ở 1.9 (`00` yêu cầu). (c) Module chốt kỳ (KPI, bảng công, lương) **tự chụp** phòng, team, người đánh giá lúc chốt | Đủ cho báo cáo tháng, quý; dữ liệu quá khứ không mất. Không dựng "cả cây tại ngày D" | Quang / Cường / người chốt kỳ |
| 11. Phó phòng | Không thêm. Dùng mục 2 (bỏ qua người vắng dài) và giao quyền tạm | Khái niệm mới tốn công cả ba người | — |
| 12. Đơn vị còn nhân viên có được ngừng dùng | **Chặn** (`409 ORG_UNIT_HAS_EMPLOYEES`, báo số người), áp dụng cả văn phòng, phòng, team, chức vụ. Người đã nghỉ việc không tính | Đơn vị "không tồn tại" mà còn người thì `*Exists` sai, đơn tới trưởng của đơn vị đã giải thể. Ngoài đời giải thể phòng cũng có quyết định điều chuyển trước | **Đã làm** |
| 13. Chuyển team sang phòng khác | Chưa làm. Cách làm được ngay: đổi mã team cũ (`BACKEND` → `BACKEND-CU`), tạo team mới, điều chuyển từng người, gán trưởng, ngừng dùng team cũ. Nếu cần: "điều chuyển hàng loạt" ở 1.9 | Hiếm, không có trong kịch bản demo, đụng hồ sơ | Nhóm |
| 14. Dùng lại mã đơn vị | Giữ: mã không trùng, sửa được | Đổi mã đơn vị cũ là dùng lại được | — |

## 7. Lịch văn phòng (đề xuất cho 2.1, cần Trường góp ý)

| Điểm | Đề xuất |
|---|---|
| Ca **cố định** (`FIXED`) | Vào / ra đúng giờ, ví dụ 8:30–17:30, nghỉ trưa 12:00–13:00. Đến 8:45 là đi muộn 15 phút (ở lại muộn không bù) |
| Ca **linh hoạt** (`FLEXIBLE`) | Vào trong một khung (ví dụ 8:00–9:00) và làm đủ số giờ (ví dụ 8 giờ, không tính nghỉ trưa). Đến 8:30 về 17:30 là bình thường; đến 9:15 là đi muộn; về sớm hơn đủ giờ là thiếu giờ |
| Giờ riêng của một người | Sau khi xin đổi giờ (B2, Trường) thì ưu tiên hơn giờ văn phòng |
| Ngày lễ, ngày nghỉ bù, ngày làm bù | **HR nhập tay** mỗi năm theo thông báo của Nhà nước (Tết âm lịch, hoán đổi ngày làm việc thay đổi từng năm). Hai loại: "ngày nghỉ" (lễ, nghỉ bù) và "ngày làm bù" (ví dụ thứ Bảy đi làm). Áp dụng cho mọi văn phòng ở Việt Nam hoặc riêng một văn phòng |
| Thứ Bảy | Mặc định nghỉ, nhưng giờ làm khai **theo từng thứ trong tuần** để văn phòng nào làm sáng thứ Bảy thì cấu hình được |
| Ngày hiệu lực | Giờ làm của văn phòng có `effective_from`: đổi từ 01/12 thì tháng 11 vẫn tính theo giờ cũ |
| Tài liệu | Ghi vào `docs/policies/office.md` (Quang) và `flexible-hours.md` (Trường) |

## 8. "Hôm nay" theo giờ Việt Nam (đề xuất chung)

`ClockConfig` trả `Clock.systemUTC()`, nên `LocalDate.now(clock)` lệch một ngày từ 0h đến 7h sáng giờ Việt Nam (test
`PolicyControllerIntegrationTest.pastDatesAndValuesInEffectCannotChange` đỏ trong khung giờ này; 0h–7h HR còn sửa được giá
trị chính sách đã có hiệu lực từ hôm nay).

- **Ngày nghiệp vụ cấp công ty** (ngày hiệu lực chính sách, kỳ lương, ngày bắt đầu giữ chức) theo `Asia/Ho_Chi_Minh`. Module
  tổ chức đã dùng `OrgConstants.BUSINESS_ZONE`. Đề xuất Cường sửa ở một chỗ: `ClockConfig` dùng múi giờ này, hoặc thêm
  hằng số dùng chung.
- **Chấm công, bảng công** theo múi giờ của văn phòng (`offices.timezone`, `OfficeCalendarService.zoneOf`), như Trường đang
  làm.
- Thời điểm (`Instant`: lúc bấm chấm công, lúc duyệt) vẫn lưu UTC, không đổi.

## 9. PM là Employee: menu và quyền (đề xuất cho 3.4)

- Menu **Phân bổ** (`/allocations`) hiện cho mọi người (hiện chỉ Admin, HR, Manager). Nội dung theo vai trò:
  nhân viên xem **phân bổ đã duyệt** của mình (chỉ xem); PM thêm đề xuất mình tạo và đề xuất cần mình duyệt; trưởng phòng
  thêm phân bổ của người trong phòng; HR, Admin theo phạm vi. Backend luôn tự kiểm tra quyền.
  **Đã làm (12/11), khác đề xuất:** trang chỉ xem lịch phân bổ của một người (đã duyệt + đang chờ). PM không xem được
  người ở dự án khác (đề xuất mình tạo xem ở tab Nhân sự của dự án); trưởng team cũng xem được team mình. Chi tiết: README
  module project mục 8.6.
- "Đơn của tôi" (nghỉ phép, điều chuyển) vẫn ở trang **Phê duyệt** (`/approvals`, Cường).
- PM chỉ xem **ngày nghỉ** (không xem lý do) của thành viên dự án mình, trong thời gian dự án. Cần chốt với Cường cách kiểm
  tra quyền (phạm vi "theo dự án" chưa có trong `DataScopeService`).

## 10. Việc của từng người

**Quang (đã làm trên nhánh `org-office`):** Ban Giám đốc; `OrgQueryServiceImpl`; `ApprovalOrgDirectory`; API gán trưởng
phòng / trưởng team + lịch sử + audit + event; chặn ngừng dùng đơn vị còn người; `scripts/dev/demo-org-leads.sql`; ERD `07`.
**Còn lại:** ~~API cây tổ chức~~ (đã làm 03/11: `/api/org-chart`, README `organization` mục 11); khóa ngoại `employees` → bảng tổ chức (cần sửa `TestEmployeeFactory` đang dùng id ngẫu nhiên:
làm cùng Cường); 2.1 theo mục 7; 3.4 theo mục 4, 9.

**Cường:** mục 3 (`subjectEmployeeId`, không bỏ ghế); đồng ý ngoại lệ ở mục 4; mục 5; câu 4, 6, 8 ở mục 6; mục 8
(`ClockConfig`); ủy quyền duyệt (mục 2) nếu còn thời gian; sửa README `approval` mục 3 (giám đốc văn phòng); xóa
`StubOrgDirectory` nếu muốn.

**Trường:** góp ý mục 7, viết `flexible-hours.md`; seed 0.5 giữ các điều kiện ở README `organization` mục 6 ý 7, thêm phòng
Ban Giám đốc; xóa dòng 79 "Giám đốc văn phòng" ở `06`.

## 11. Lịch sử

| Ngày | Thay đổi | Người |
|---|---|---|
| 30/10/2026 | Bản đầu. Làm phần của module organization (mục 1, 2, 6 câu 7, 10a, 12) | Quang |
| 30/10/2026 | Mục 4: luật khi PM vắng (ngắn: chờ; dài: quản lý trực tiếp của PM; lâu dài: đổi PM) và bảo đảm mỗi phía duyệt có người | Quang |
| 30/10/2026 | Mục 4: PM vắng dài thì chuyển cho người chỉ định PM, không có thì trưởng phòng của PM (thay "quản lý trực tiếp của PM"); đề xuất chỉ trưởng phòng / giám đốc được chỉ định PM | Quang |
| 30/10/2026 | Mục 4: trưởng phòng tự phân bổ chính mình (giám đốc duyệt); gán PM cũng là một phân bổ; bảng tóm tắt ai duyệt | Quang |
| 08/11/2026 | Mục 4 làm ở 3.4. Khác đề xuất: (1) PM vắng dài thì trưởng phòng **chủ quản** rồi giám đốc duyệt phía dự án, vì 3.1 đã chốt trưởng phòng chủ quản có quyền trên dự án; (2) tăng / giảm theo giai đoạn không cần kết thúc phân bổ cũ trước: mỗi đề xuất đặt % cho một khoảng ngày, ngoài khoảng giữ nguyên; kết thúc sớm làm trực tiếp, không cần duyệt; (3) gán PM chỉ bị chặn khi vượt trần, chưa có bước trưởng phòng của PM hay giám đốc duyệt. Ngưỡng ở `PolicySettings` như đề xuất: khóa `project.allocation_max_percent`, mặc định 100 | Quang |
