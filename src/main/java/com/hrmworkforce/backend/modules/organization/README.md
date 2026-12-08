# Module `organization` — Cơ cấu tổ chức

Module này trả lời câu hỏi **"người này thuộc đơn vị nào, sếp là ai?"**: văn phòng, phòng ban, team, chức vụ, trưởng
mỗi đơn vị, và các quan hệ suy ra từ đó (sếp trực tiếp, cấp dưới, HR văn phòng). Chủ sở hữu: Quang (việc 1.3).

> **Trạng thái (03/11/2026): bản thật.** Bảng tổ chức, API quản trị và gán trưởng đơn vị (mục 9); `OrgQueryService` đọc
> dữ liệu thật (`OrgQueryServiceImpl`); bộ máy duyệt tìm sếp theo sơ đồ thật (`ApprovalOrgDirectory`, mục 5); API cây tổ
> chức chỉ đọc cho màn hình `/organization` (mục 11). Khóa ngoại `employees` → bảng
> tổ chức đã có (05/11, `V20261105_1`). Còn lại: dùng lại đơn vị đã ngừng dùng trên giao diện, ảnh đại diện (mục 8).
>
> - Lý do các luật mới (Ban Giám đốc, bỏ qua người vắng dài, chặn ngừng dùng đơn vị còn người, lịch sử trưởng đơn vị) và
>   đề xuất cho module khác: [`docs/de-xuat/to-chuc-va-luat-duyet.md`](../../../../../../../../docs/de-xuat/to-chuc-va-luat-duyet.md).
> - Đặc tả bảng ban đầu: [`docs/de-xuat/c3-c4-to-chuc-va-ham-dung-chung.md`](../../../../../../../../docs/de-xuat/c3-c4-to-chuc-va-ham-dung-chung.md);
>   nghiệp vụ: `docs/06-dac-ta-phan-vung-va-luong-nghiep-vu.md` mục C1; ERD: `docs/07` mục A2.

---

## 1. Cấu trúc thư mục

```
organization/
├── constant/OrgConstants      mẫu mã đơn vị, múi giờ mặc định, BUSINESS_ZONE ("hôm nay" theo giờ Việt Nam)
├── controller/                Office-, Department-, Team-, PositionController (mục 9); OrgChartController (mục 11)
├── dto/request, dto/response  OfficeRequest, HeadAssignmentRequest, ... / OfficeResponse, HeadHistoryResponse,
│                              OrgChart*Response (cây tổ chức), ...
├── entity/                    Office, Department, Team, Position, OrgUnitHeadHistory
├── enums/                     MinWageRegion (vùng lương I–IV), OrgUnitType (DEPARTMENT, TEAM)
├── event/                     OrgUnitHeadChangedEvent (trưởng đơn vị vừa đổi)
├── mapper/OrgMapper           MapStruct
├── repository/                *Repository, TeamSpecifications
└── service/
    ├── OrgQueryService        interface — service public cho module khác (Javadoc ghi đủ quy tắc)
    ├── OrgQueryServiceImpl    bản thật: bảng tổ chức + hồ sơ nhân viên (qua EmployeeQueryService)
    ├── Leadership             trưởng còn hợp lệ của mọi đơn vị (mục 3, quy tắc 4), dùng chung với cây tổ chức
    ├── ManagerResolver        luật suy ra sếp trực tiếp, viết một lần (mục 4)
    ├── ApprovalOrgDirectory   nối bộ máy duyệt với sơ đồ tổ chức, bỏ qua người vắng dài (mục 5)
    ├── OrgUnitHeadService     gán trưởng phòng / trưởng team, lịch sử, audit, event
    ├── OrgChartService        cây tổ chức chỉ đọc cho màn hình /organization (mục 11)
    ├── OrgChartViewer         người xem được thấy ai trên cây tổ chức (mục 11)
    ├── WorkingEmployees       đọc nhân viên cho module này ("đang làm việc", "có mặt")
    ├── OrgUnitLookup          đơn vị còn dùng (cho *Exists)
    └── *AdminService          CRUD văn phòng, phòng ban, team, chức vụ (chỉ controller của module này gọi)
```

Migration: `V20261026_1__create_org_tables.sql`, `V20261030_1__add_executive_department_and_head_history.sql`. Seed local:
`scripts/dev/demo-org.sql`, `scripts/dev/demo-org-leads.sql` (mục 9.4). Bản giả của `OrgQueryService` cho unit test:
`src/test/.../organization/service/MockOrgQueryService` (mục 10).

---

## 2. Mô hình tổ chức (tóm tắt)

```
Trục địa điểm:   Văn phòng (HN, ĐN, ...)          ── nhân viên làm ở đâu      (employees.office_id)
Trục chuyên môn: Ban Giám đốc
                 Phòng ban ──► Team (không bắt buộc) ── nhân viên thuộc chuyên môn nào (department_id, team_id)
Thuộc tính:      Chức vụ (positions) + cấp bậc (employees.level)
```

- Văn phòng **không chứa** phòng ban: một team có thể có người ở nhiều văn phòng.
- **Không có cấp khối.** "Trưởng khối" = trưởng phòng.
- **Ban Giám đốc** là một phòng ban đặc biệt (`departments.is_executive`, tối đa một phòng): trưởng của nó là **giám đốc**,
  sếp của các trưởng phòng; thành viên (phó giám đốc, trợ lý) có sếp là giám đốc.
- **Không có cột `manager_id`.** Sếp trực tiếp được **suy ra** (mục 4).
- PM, trưởng team, trưởng phòng, giám đốc **không phải role**: suy ra từ dữ liệu. Hệ thống có 5 role (`ADMIN`, `HR`,
  `HR_COMPANY`, `MANAGER`, `EMPLOYEE`). HR văn phòng là role `HR` với phạm vi văn phòng. Phân biệt các khái niệm:
  `docs/08-vai-tro-va-phan-quyen.md`.

---

## 3. `OrgQueryService` — các hàm

| Hàm | Trả về | Dùng ở |
|---|---|---|
| `managerOf(employeeId)` | `Optional<UUID>` sếp trực tiếp (mục 4) | Bộ máy duyệt (1.6), thông báo (1.7), KPI |
| `subordinatesOf(employeeId, directOnly)` | `Set<UUID>` cấp dưới trực tiếp / toàn bộ | Phạm vi `TEAM` (1.2), xác nhận kỹ năng (3.9), dashboard (3.6) |
| `officeOf(employeeId)` | `Optional<UUID>` văn phòng | Phạm vi `OFFICE` (1.2), chấm công (2.2) |
| `hrOf(employeeId)` | `Set<UUID>` HR đang làm việc cùng văn phòng (tài khoản ACTIVE role HR) | Bước HR văn phòng |
| `departmentHeadOf(employeeId)` | `Optional<UUID>` trưởng phòng | Duyệt phân bổ (3.4): trưởng phòng + PM |
| `teamMembersOf(teamId)` | `Set<UUID>` thành viên, **gồm cả trưởng team** | Phạm vi, cây tổ chức |
| `headOfDepartment(departmentId)` | `Optional<UUID>` trưởng phòng hợp lệ của phòng đó | Quyền của trưởng phòng chủ quản (3.1) |
| `departmentsHeadedBy(employeeId)` | `Set<UUID>` phòng ban người đó đứng đầu | Ai được tạo dự án cho phòng nào (3.1) |
| `directorId()` | `Optional<UUID>` giám đốc | Quyền của giám đốc trên dự án (3.1) |
| `departmentRefs(ids)`, `officeRefs(ids)`, `teamRefs(ids)` | `Map<UUID, OrgUnitRefResponse>` mã, tên, kể cả đơn vị đã ngừng dùng | Hiển thị đơn vị ở module khác |
| `activeOffices()` | `List<OrgUnitRefResponse>` văn phòng đang dùng, theo tên | Trợ lý phân bổ AI khớp "ở Hà Nội" với một văn phòng |
| `officeExists`, `departmentExists`, `teamExists`, `positionExists` | `boolean` tồn tại và chưa ngừng dùng | Hồ sơ (1.4), điều chuyển (1.9) |

### Quy tắc chung

1. **Mọi id nhân viên là `employees.id`, không phải `users.id`.** Có `userId` thì đổi qua `users.employee_id` trước.
2. **Id không tồn tại → `Optional.empty()`, tập rỗng hoặc `false`**, không ném lỗi. Tham số `null` → `NullPointerException`.
3. **Nhân viên đã nghỉ việc (`TERMINATED`) không nằm trong tập kết quả nào.** `managerOf` vẫn tính được cho họ (xem lại đơn
   cũ). `ONBOARDING`, `ACTIVE`, `ON_LEAVE` đều tính là đang làm việc: đây là **sơ đồ tổ chức**. Người vắng dài chỉ bị bỏ qua
   khi bộ máy duyệt tìm người duyệt (mục 5).
4. **Trưởng team / trưởng phòng / giám đốc không còn hợp lệ thì coi như chỗ trống**: đã nghỉ việc, hoặc không còn thuộc đơn
   vị mình đứng đầu (đã điều chuyển đi mà chưa ai gán lại).
5. **Tập kết quả** (`Set`) không trùng, **không đảm bảo thứ tự**, không sửa được (immutable):
   - Cần hiển thị hoặc trả API theo thứ tự thì lấy tên qua `EmployeeQueryService` rồi **tự sắp xếp**; đừng trả thẳng `Set`
     ra JSON (thứ tự đổi giữa các lần chạy).
   - Muốn thêm/bớt phần tử thì chép ra `new HashSet<>(...)` trước; gọi `.add()` trên tập trả về ném
     `UnsupportedOperationException`.
   - **`contains(null)` ném `NullPointerException`**: kiểm tra `null` trước khi hỏi.
6. **Tra cứu là "sự thật", không lọc người gửi.** `departmentHeadOf(Chi)` = Chi nếu Chi là trưởng phòng; `hrOf(Hà)` chứa
   Hà nếu Hà là HR. Chặn tự duyệt là việc của bộ máy duyệt. Riêng `managerOf` không bao giờ trả về chính người đó.
7. **Mọi hàm trả trạng thái hiện tại.** Hệ quả:
   - Điều chuyển có ngày hiệu lực trong tương lai: chỉ đổi `office_id` / `department_id` / `team_id` **khi tới ngày**.
   - Ai làm trưởng phòng / trưởng team trong quá khứ: bảng `org_unit_head_history` (API lịch sử, mục 9.2). Cần hàm "tại
     ngày D" thì **thêm hàm mới**, không đổi hàm cũ.
8. **Không cache:** mỗi lần gọi đọc lại bảng tổ chức và hồ sơ. `subordinatesOf` của giám đốc đọc cả công ty (~1.000 người).
   Nếu chậm khi `DataScopeService` gọi mỗi request thì cache, và xóa cache khi nghe `OrgUnitHeadChangedEvent` cùng event đổi
   hồ sơ nhân viên.

---

## 4. Luật suy ra sếp trực tiếp (`ManagerResolver`)

```mermaid
flowchart TD
    A[Nhân viên X] --> G{X là giám đốc?}
    G -- Có --> N[Không có sếp]
    G -- Không --> B{X là trưởng phòng<br/>của phòng mình?}
    B -- Có --> D1["Sếp = giám đốc<br/>(rỗng nếu chưa có Ban Giám đốc)"]
    B -- Không --> C{X thuộc team có trưởng team<br/>hợp lệ, và trưởng team ≠ X?}
    C -- Có --> T[Sếp = trưởng team]
    C -- Không --> D{Phòng có trưởng hợp lệ?}
    D -- Có --> H[Sếp = trưởng phòng]
    D -- Không --> D1
```

- "Không" ở bước team gồm: X là trưởng team, X không thuộc team, team chưa có trưởng, trưởng team không còn hợp lệ.
- Thành viên Ban Giám đốc: trưởng phòng của họ là giám đốc, nên sếp là giám đốc.
- `subordinatesOf(X, true)` định nghĩa ngược lại: những người đang làm việc có `managerOf(e) == X`.
  `subordinatesOf(X, false)` lấy tiếp nhiều tầng; của giám đốc là cả công ty.
- **Hệ quả:** người có role **Manager phải là trưởng team, trưởng phòng hoặc giám đốc**, nếu không thì "đội của họ" rỗng.
- **Chiều ngược lại không bắt buộc:** gán trưởng không kiểm tra role, nên trưởng team có thể chỉ là Employee. Việc làm
  **với cấp dưới của mình** (duyệt đơn, xác nhận kỹ năng) tính theo sơ đồ nên người đó vẫn làm được; quyền **dùng chức
  năng / xem rộng** (tìm người toàn công ty, xem cả văn phòng) vẫn theo role. Đề xuất chung: `docs/04` mục 7, C14.
- Muốn đổi luật: chỉ sửa `ManagerResolver` (có `ManagerResolverTest`), cả bản thật lẫn bản giả trong test cùng theo.

---

## 5. Bộ máy duyệt: `ApprovalOrgDirectory`

Bộ máy duyệt của Cường hỏi cấp trên qua interface `approval.spi.OrgDirectory`. Module này cài `ApprovalOrgDirectory`
(`@Primary`, thay `StubOrgDirectory` luôn rỗng):

| Hàm của `OrgDirectory` | Kết quả |
|---|---|
| `managerOf(e)` | `OrgQueryService.managerOf(e)`, nhưng **bỏ qua người đang vắng dài** (`ON_LEAVE`, `ONBOARDING`) và đi tiếp lên cấp trên |
| `departmentHeadOf(e)` | Trưởng phòng của `e` (bỏ qua người vắng dài như trên); **rỗng nếu chính `e` là trưởng phòng** (hợp đồng của `OrgDirectory`) |

Ví dụ: Bình (trưởng team) nghỉ thai sản → đơn của An tới Chi; Chi cũng nghỉ dài → tới giám đốc; không còn ai → bộ máy duyệt
đẩy lên HR văn phòng như cũ. Nghỉ phép ngắn không đổi trạng thái hồ sơ nên đơn vẫn chờ người duyệt (duyệt từ xa được).
Giám đốc nghỉ dài mà muốn phó giám đốc duyệt thay: HR gán phó giám đốc làm trưởng Ban Giám đốc trong thời gian đó.

**Lưu ý cho module gửi duyệt:** quy tắc `DIRECT_MANAGER` / `DEPARTMENT_HEAD` của bộ máy duyệt tính theo **người tạo đơn**.
Đơn mà người tạo khác người được đề xuất (phân bổ, điều chuyển) thì tự tính người duyệt theo người được đề xuất rồi truyền
bằng `SPECIFIC`, và bảo đảm luôn có người (đề xuất sửa bộ máy duyệt: `docs/de-xuat/to-chuc-va-luat-duyet.md` mục 3).

---

## 6. Lưu ý cho người gọi (Cường, Trường)

1. **Inject interface** `OrgQueryService`, đừng inject `OrgQueryServiceImpl`.
2. **Test tự động:**
   - Unit test: `Mockito.mock(OrgQueryService.class)`.
   - Integration test cần dữ liệu thật: tạo văn phòng, phòng, team bằng repository của module này, rồi tạo nhân viên đúng
     các id đó và gán trưởng (xem `OrgTestData` trong test của module này). `TestEmployeeFactory` dùng id tổ chức ngẫu nhiên:
     với nhân viên đó, mọi hàm về sếp trả rỗng, bộ máy duyệt đẩy lên HR như trước.
3. **Thử bằng tay ở local:** chạy `demo-org.sql` → `demo-accounts.sql` → `demo-org-leads.sql` (mục 9.4). Demo Manager là
   trưởng team demo, đơn của Demo Employee tới Demo Manager.
4. **Đổi `userId` → `employeeId`.** Mọi hàm ở đây nhận `employeeId`. Người đang đăng nhập: `CurrentUserProvider.employeeId()`
   (`Optional`, rỗng với tài khoản chưa gắn hồ sơ như Admin).
5. **Cần thêm hàm?** Mở PR hoặc báo Quang. Thêm hàm mới thì an toàn; đổi chữ ký hàm đang có là đổi hợp đồng, phải báo mọi
   người dùng. Nguy hiểm nhất là **đổi nghĩa** mà không đổi chữ ký (code vẫn biên dịch, chạy sai), nên mọi thay đổi quy tắc ở
   mục 3, 4, 5 đều phải ghi vào README này và báo nhóm.
6. **Nghe khi trưởng đơn vị đổi:** `OrgUnitHeadChangedEvent` (phát trong transaction; dùng `@TransactionalEventListener` nếu
   cần chắc đã commit). Ví dụ: bộ máy duyệt tính lại bước đang chờ người cũ.
7. **Dữ liệu seed (0.5, Trường) phải giữ các điều kiện sau**, nếu không kết quả sẽ rỗng hoặc sai:
   - người có role Manager là trưởng team, trưởng phòng hoặc giám đốc;
   - trưởng team là thành viên team của mình (`team_id` = team đó); trưởng phòng thuộc phòng của mình;
   - có một phòng Ban Giám đốc (`is_executive = true`) với giám đốc là trưởng phòng;
   - mỗi văn phòng có ít nhất một HR đang làm việc (`hrOf` không rỗng);
   - team thuộc đúng phòng của các thành viên (`teams.department_id` = `employees.department_id`);
   - gán trưởng bằng API thì có lịch sử; ghi thẳng bằng SQL thì không có (chấp nhận được với seed).

---

## 7. Câu hỏi mở

| # | Câu hỏi | Trạng thái (30/10) |
|---|---|---|
| 1 | Người duyệt lưu bằng `employeeId` hay `userId`? | **Đã trả lời:** bảng duyệt lưu cả hai; `OrgDirectory` nhận `employeeId` |
| 2 | Người duyệt trùng người gửi thì sao? | **Đã trả lời:** `approval.md` mục 3 (đẩy lên cấp trên) |
| 3 | `hrOf` rỗng thì ai duyệt? | **Đã trả lời:** `approval.md` mục 3–4 (HR khác cùng văn phòng → HR văn phòng khác → Admin) |
| 4 | Phân biệt HR toàn công ty và HR văn phòng bằng gì? | **Đề xuất** (Cường, 1.2): quyền riêng "xem toàn công ty"; HR mặc định `OFFICE` |
| 5 | Vòng phụ thuộc `DataScopeService` ↔ `OrgQueryService` | **Đã giải quyết:** `EmployeeQueryService`, `UserDirectoryService` không lọc phạm vi |
| 6 | Đơn đang chờ khi tổ chức đổi | **Đề xuất** (Cường): giữ người đã giao; tính lại khi người đó không còn hợp lệ hoặc người được đề xuất đổi đơn vị. Event đổi trưởng đã có |
| 7 | Người duyệt `ONBOARDING` / `ON_LEAVE` | **Đã làm:** bỏ qua khi tìm người duyệt (mục 5) |
| 8 | Người đã nghỉ trong phạm vi TEAM | **Đã làm** phía này: `subordinatesOf` không tính họ; HR vẫn xem được |
| 9 | Hàm "employeeId có role HR" | **Đã có:** `UserDirectoryService.activeAccountsWithRole` |
| 10 | Có cần tổ chức tại ngày D? | **Đã làm một phần:** lịch sử trưởng đơn vị. Đề xuất: lịch sử công tác ở 1.9 (Cường), module chốt kỳ tự chụp dữ liệu |
| 11 | Phó phòng / người thay trưởng phòng | **Không thêm:** dùng luật vắng dài (mục 5) + giao quyền tạm bằng API gán trưởng |
| 12 | Đơn vị còn nhân viên có được ngừng dùng? | **Đã làm:** chặn (mục 9.3) |
| 13 | Chuyển team sang phòng khác | **Giữ:** chưa hỗ trợ; cách làm tay ở đề xuất mục 6 |
| 14 | Dùng lại mã đơn vị đã ngừng dùng | **Giữ:** mã không trùng nhưng sửa được, đổi mã đơn vị cũ thì dùng lại được |

Lý do từng câu: [`docs/de-xuat/to-chuc-va-luat-duyet.md`](../../../../../../../../docs/de-xuat/to-chuc-va-luat-duyet.md) mục 6.

---

## 8. Việc còn lại của 1.3

- **Khóa ngoại** `employees` → `offices` / `departments` / `teams` / `positions` (và `org_unit_head_history.employee_id` →
  `employees`): cần sửa `TestEmployeeFactory` (đang dùng id tổ chức ngẫu nhiên) cùng lúc, nên làm cùng Cường.
- Màn hình frontend `/organization` đã có (repo frontend, `src/features/organization`): cây tổ chức (API mục 11) và quản
  trị ngay trên cây cho người có `org:manage` (thêm / sửa phòng ban, team; đổi trưởng; ngừng dùng; API mục 9.2). Còn thiếu:
  **dùng lại đơn vị đã ngừng dùng** (đơn vị đó không còn trên cây; cần danh sách có `?includeInactive=true`), quản trị văn
  phòng và chức vụ trên giao diện.
- ✅ **Ảnh đại diện trên cây tổ chức** (làm 08/12, dùng ảnh hồ sơ của Cường BE #79): `avatarUrl` ở mục 11.2, 11.4.
  Thiết kế đã chốt (giữ để tra):
  - Hồ sơ lưu `avatar_file_id` trỏ `stored_files` (loại file `AVATAR` đã dự kiến ở README `file` mục 2.2, 2.4), không
    lưu cột `avatar_url`: kho file riêng tư, xem ảnh phải xin link có hạn.
  - `EmployeeAvatarService.urlsOf` (module employee) lấy link xem ảnh cho **nhiều** nhân viên một lần, để `/members` (tới 100 người) không
    xin link từng người.
  - API mục 11 thêm `avatarUrl` (có thể `null`) vào `OrgChartMemberResponse` và `OrgChartPersonResponse`; frontend truyền
    vào `imageUrl` ở bảng người, ô trưởng đơn vị, ô thành viên.
  - **Không** dùng ảnh đăng ký chấm công khuôn mặt (module `face`) làm ảnh đại diện: đó là dữ liệu sinh trắc chỉ dùng để
    nhận diện, còn cây tổ chức thì mọi nhân viên đều thấy một phần (người cùng phòng, trưởng các phòng; mục 11 chỉ trả
    cột danh bạ).
- Nếu chậm: cache `subordinatesOf` (mục 3, quy tắc 8).

---

## 9. Bảng tổ chức và API quản trị

### 9.1. Bảng

Mọi bảng đơn vị có `code` (unique) và `active`.

| Bảng | Cột riêng | Ghi chú |
|---|---|---|
| `offices` | `name`, `city`, `address`, `timezone` (mặc định `Asia/Ho_Chi_Minh`), `min_wage_region` (`I`–`IV`, cho phép trống) | Trục địa điểm, độc lập với phòng ban |
| `departments` | `name`, `head_employee_id`, `is_executive` | Trưởng phòng; Ban Giám đốc (tối đa một phòng) |
| `teams` | `name`, `department_id` → `departments` (FK), `lead_employee_id` | Trưởng team |
| `positions` | `name` | Chức danh, không kèm cấp bậc |
| `org_unit_head_history` | `unit_type` (`DEPARTMENT` / `TEAM`), `unit_id`, `employee_id`, `valid_from`, `valid_to` | Ai làm trưởng từ ngày nào đến ngày nào (giờ Việt Nam); `valid_to` = ngày cuối còn giữ, `null` = đang giữ; mỗi đơn vị tối đa một dòng đang mở |

Không xóa đơn vị: chỉ **ngừng dùng** (`active = false`), vì hồ sơ, đơn từ cũ vẫn tham chiếu tới.

### 9.2. API

Bốn nhóm giống nhau: `/api/offices`, `/api/departments`, `/api/teams`, `/api/positions`.

| Method | Đường dẫn | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/api/<nhóm>` | Đã đăng nhập | **Mặc định chỉ đơn vị đang dùng**; `?includeInactive=true` lấy cả đơn vị đã ngừng dùng. Sắp theo `code`, không phân trang. Team lọc thêm `?departmentId=` |
| GET | `/api/<nhóm>/{id}` | Đã đăng nhập | Không có → `404 RESOURCE_NOT_FOUND` |
| POST | `/api/<nhóm>` | `org:manage` | `201` |
| PUT | `/api/<nhóm>/{id}` | `org:manage` | Gửi đủ các trường; sửa được cả `code`. Phòng ban: `executive` bỏ trống thì giữ nguyên |
| POST | `/api/<nhóm>/{id}/deactivate` | `org:manage` | Đã ngừng dùng rồi thì trả về như cũ, không ghi audit |
| POST | `/api/<nhóm>/{id}/activate` | `org:manage` | Như trên |
| PUT | `/api/departments/{id}/head` | `org:manage` | Body `{"employeeId": "..."}`; `null` = bỏ trống. Gán lại đúng người đang giữ thì không làm gì |
| PUT | `/api/teams/{id}/lead` | `org:manage` | Như trên |
| GET | `/api/departments/{id}/head-history`, `/api/teams/{id}/lead-history` | Đã đăng nhập | Mới nhất trước: `employeeId`, `employeeCode`, `fullName`, `validFrom`, `validTo` |

- Permission **`org:manage`**: ADMIN và HR (06 mục C1: "Admin/HR thiết lập"). Ai xem được gì trên cây: mục 11.
- Mã đơn vị: 2–20 ký tự, chữ, số, `-`, `_`. Gửi chữ thường cũng được: backend **tự viết hoa** khi lưu và khi kiểm tra trùng.
  Database có `CHECK` cùng định dạng.
- `timezone`: chỉ nhận tên vùng IANA (`Asia/Ho_Chi_Minh`), không nhận độ lệch cố định (`+07:00`).
- Phòng ban có thêm `executive` (Ban Giám đốc) trong request và response.
- Audit: `ORG_UNIT_CREATED|UPDATED|DEACTIVATED|ACTIVATED`, target `OFFICE` hoặc `ORG_UNIT` (kèm `metadata.kind`); sửa thì có
  `before` / `after`. Gán trưởng: `ORG_UNIT_HEAD_CHANGED`, `metadata.before` / `after` là `employees.id` (`null` = trống).
- Gán trưởng: ghi `org_unit_head_history` (người cũ giữ tới hôm qua, người mới từ hôm nay; đổi lại trong cùng ngày thì
  thay luôn khoảng vừa mở) và phát `OrgUnitHeadChangedEvent`.

### 9.3. Luật

| Luật | Lỗi |
|---|---|
| Trùng mã trong cùng bảng | `409 ORG_CODE_EXISTS` |
| `timezone` không phải IANA id | `400 INVALID_TIMEZONE` |
| Tạo team với `departmentId` không tồn tại | `400 DEPARTMENT_NOT_FOUND` |
| Tạo team / dùng lại team trong phòng ban đã ngừng dùng | `409 DEPARTMENT_INACTIVE` |
| Ngừng dùng phòng ban còn team đang dùng | `409 DEPARTMENT_HAS_ACTIVE_TEAMS` |
| Sửa team mà đổi `departmentId` | `409 TEAM_DEPARTMENT_IMMUTABLE` |
| Ngừng dùng văn phòng / phòng / team còn người đang làm việc, hoặc chức vụ còn người giữ (người đã nghỉ việc không tính) | `409 ORG_UNIT_HAS_EMPLOYEES` (message có số người) |
| Đánh dấu Ban Giám đốc khi đã có phòng khác | `409 EXECUTIVE_DEPARTMENT_EXISTS` |
| Ngừng dùng Ban Giám đốc (phải bỏ đánh dấu trước) | `409 EXECUTIVE_DEPARTMENT_IN_USE` |
| Gán trưởng: nhân viên không tồn tại | `400 ORG_HEAD_NOT_FOUND` |
| Gán trưởng: nhân viên không `ACTIVE` | `409 ORG_HEAD_NOT_ACTIVE` |
| Gán trưởng: nhân viên không thuộc phòng / không là thành viên team | `409 ORG_HEAD_NOT_MEMBER` |
| Gán trưởng cho đơn vị đã ngừng dùng | `409 DEPARTMENT_INACTIVE` / `409 TEAM_INACTIVE` |

**Luật nào là tạm thời?** Khi chưa chốt, module chọn cách **chặt hơn**: nới ra về sau chỉ là sửa một điều kiện trong
service, còn siết lại khi dữ liệu đã lộn xộn thì phải dọn dữ liệu trước.

| Luật | Chốt hay tạm | Nới ra về sau |
|---|---|---|
| Không xóa, chỉ ngừng dùng | Chốt (hồ sơ, đơn cũ cần tham chiếu) | Thêm API xóa đơn vị chưa ai tham chiếu (cho đơn vị tạo nhầm) |
| Phòng còn team đang dùng thì không ngừng dùng được | Tạm | "Tắt phòng thì tắt luôn các team": sửa `DepartmentAdminService` |
| Đơn vị còn người thì không ngừng dùng được | Đề xuất câu 12 | Bỏ điều kiện trong `*AdminService.setActive` |
| Không chuyển team sang phòng khác | Tạm, câu 13 | Thêm API "chuyển team" riêng; bảng không đổi |
| Mã đã ngừng dùng không dùng lại được | Tạm, câu 14 | Migration đổi `UNIQUE (code)` thành unique index `WHERE active` |
| Chỉ người `ACTIVE` mới được gán làm trưởng | Tạm | Sửa `OrgUnitHeadService.requireAssignable` |

- Thành viên team phải cùng phòng với team (mục 6, ý 7), nên chuyển team kéo theo điều chuyển cả thành viên (A7).
- Hai người cùng sửa một đơn vị cùng lúc thì người lưu sau ghi đè (PUT chưa gửi `version`). Chấp nhận vì dữ liệu tổ chức ít
  khi sửa.

### 9.4. Seed local

| Script | Chạy khi | Làm gì |
|---|---|---|
| `scripts/dev/demo-org.sql` | **Trước** `demo-accounts.sql` | Bốn đơn vị mã `DEMO` với id cố định `…d001` (văn phòng), `…d002` (phòng), `…d003` (chức vụ), `…d004` (team thuộc `…d002`) |
| `scripts/dev/demo-accounts.sql` (Cường) | Sau script trên | Tài khoản demo, hồ sơ trong các đơn vị trên |
| `scripts/dev/demo-org-leads.sql` | **Sau** `demo-accounts.sql` | Demo Manager làm trưởng team `…d004` (kèm lịch sử) |
| `scripts/dev/demo-org-chart.sql` | Bất kỳ lúc nào sau khi app tạo bảng (độc lập với ba script trên) | Công ty mẫu cho màn hình `/organization`: 3 văn phòng, 5 phòng (có Ban Giám đốc), 6 team, 40 hồ sơ; gắn `employee@` / `manager@` / `hr@test.com` nếu có. Trưởng ghi thẳng bằng SQL, không có lịch sử |

- Chạy lại không lỗi. Là script dev, **không phải migration**: không đưa dữ liệu demo lên staging. Dữ liệu tổ chức thật
  (10 văn phòng) thuộc bộ sinh seed 0.5. Test: `DemoOrgScriptTest` (ba script đầu), `DemoOrgChartScriptTest`
  (`demo-org-chart.sql`).

---

## 10. Bản giả trong test: công ty mẫu

`MockOrgQueryService` + `OrgMockData` (trong `src/test`, **không phải** Spring bean) giữ công ty mẫu dùng từ giai đoạn giả
lập, để unit test luật ở mức không cần database (`MockOrgQueryServiceTest`). Công ty mẫu không có Ban Giám đốc.

```
Phòng PTPM ── trưởng phòng: Chi
├── Team Backend ── trưởng team: Bình: An (HN), Lan (ĐN), Khoa (HN, đã nghỉ việc)
├── Team Kiểm thử ── trưởng team: Dũng (ĐN): Em (ĐN)
├── Team Mobile ── chưa có trưởng: Giang (HN)
└── Minh (HN) ── không thuộc team
Phòng HCNS ── trưởng phòng: Hà (HN, HR): Nga (ĐN, HR)
```

Bản thật được kiểm tra trên công ty dựng trong DB (có Ban Giám đốc): `OrgQueryServiceImplIntegrationTest`.

---

## 11. API cây tổ chức (màn hình `/organization`)

Chỉ đọc. **Mọi người đã đăng nhập** đều xem được **khung** (06 C1: "mọi người xem cây tổ chức"): phòng ban, team, trưởng
phòng. **Người** và **số người** thì theo phạm vi người xem (`OrgChartViewer`, quyết định 11/2026: nhân viên thử việc không
nên thấy danh bạ cả công ty):

| Người xem | Thấy đủ người của |
|---|---|
| ADMIN, HR_COMPANY (`employee:read` phạm vi ALL) | Cả công ty |
| HR (phạm vi OFFICE) | Văn phòng mình + phòng ban mình |
| MANAGER (phạm vi TEAM) | Cấp dưới theo sơ đồ (`subordinatesOf`) + phòng ban mình |
| Nhân viên khác, kể cả thử việc | Phòng ban mình |

Cộng thêm, ai cũng thấy **trưởng phòng còn hợp lệ của mọi phòng** (kể cả giám đốc), và **trưởng team của mọi team có ít
nhất một người mình thấy** (để tuyến báo cáo của người đó đúng). Thành viên và số người của đơn vị ngoài phạm vi thì
**không**. Tài khoản chưa gắn hồ sơ: chỉ thấy các trưởng phòng.

- Đơn vị mà người xem không thấy hết người: `restricted = true`, các số người là `null`. `lead` của team chỉ có khi người
  xem thấy trưởng team; team `restricted` có `lead = null` thì có thể là bị ẩn chứ không chắc là chỗ trống. Số người ở gốc
  và ở `/offices` cũng `null` nếu không thấy hết.
- `/members` (kể cả `keyword`) chỉ trả người trong phạm vi: đơn vị ngoài phạm vi chỉ còn trưởng phòng, không trả 403.
- Ô chọn người của khu dự án **không** dùng `/members` mà dùng `GET /api/projects/people` (module project): tìm cả công ty
  nhưng chỉ cho `project:manage`, giám đốc, trưởng phòng, PM; từ khóa ≥ 2 ký tự, tối đa 10 người. Code trong module khác
  cần tìm cả công ty thì gọi `OrgChartService.searchDirectory` sau khi tự kiểm tra quyền.
- Chỉ trả **cột danh bạ**: mã, họ tên, email công việc, chức vụ, văn phòng, phòng ban, team, có phải trưởng không. **Không**
  trả cấp bậc, loại nhân viên, trạng thái (ví dụ nghỉ dài), ngày vào làm, thông tin cá nhân. Muốn thêm cột thì cân nhắc lại
  điểm này trước.

| Method | Đường dẫn | Trả về |
|---|---|---|
| GET | `/api/org-chart` | Cây phòng ban → team, kèm trưởng và số người. `?officeId=` = cây của một văn phòng |
| GET | `/api/org-chart/offices` | Văn phòng đang dùng kèm số người, sắp theo mã |
| GET | `/api/org-chart/members` | Người của một nút trên cây, phân trang |

### 11.1. Luật chung

- "Người" = nhân viên **đang làm việc**: mọi trạng thái trừ `TERMINATED` (gồm `ONBOARDING`, `ON_LEAVE`), giống
  `OrgQueryService`.
- **Trưởng** là trưởng **còn hợp lệ** (mục 3, quy tắc 4), tính cùng một chỗ với `managerOf` (`Leadership`): đã nghỉ việc
  hoặc không còn thuộc đơn vị thì hiện là trống (`null`). API quản trị (mục 9.2) vẫn trả id đã gán, để HR thấy cần gán lại.
- Chỉ đơn vị **đang dùng**. Đọc lại mỗi lần gọi, không cache (~1.000 người, ~100 team).
- Người thuộc phòng ban đã ngừng dùng hoặc không có trong bảng (dữ liệu lệch, hết khi có khóa ngoại ở mục 8) không nằm dưới
  phòng nào trên cây, nhưng vẫn được tính trong `employeeCount` ở gốc và vẫn tìm được qua `/members` (`officeId`,
  `keyword`).

### 11.2. `GET /api/org-chart`

```json
{
  "employeeCount": 12,
  "departments": [
    {
      "id": "…", "code": "BGD", "name": "Ban Giám đốc", "executive": true,
      "head": { "id": "…", "employeeCode": "NV00001", "fullName": "…", "avatarUrl": null },
      "employeeCount": 3, "withoutTeamCount": 3, "directStaffCount": 2, "restricted": false, "teams": []
    },
    {
      "id": "…", "code": "PTPM", "name": "Phòng Phát triển phần mềm", "executive": false,
      "head": { "id": "…", "employeeCode": "NV00004", "fullName": "…", "avatarUrl": "https://…" },
      "employeeCount": 9, "withoutTeamCount": 2, "directStaffCount": 1, "restricted": false,
      "teams": [{ "id": "…", "code": "BACKEND", "name": "Team Backend", "lead": null, "employeeCount": 7,
                  "restricted": false }]
    }
  ]
}
```

- Ban Giám đốc trước, còn lại theo mã; team theo mã.
- `head` / `lead` có `avatarUrl`: link xem **ảnh hồ sơ** (có hạn ngắn, `presign-ttl` 10 phút), `null` nếu chưa có ảnh.
  Xin link một lần cho cả cây (`EmployeeAvatarService.urlsOf`, module employee) và chỉ cho người đã được thấy: trưởng
  team bị ẩn thì không xin link.
- `employeeCount` của phòng gồm cả trưởng phòng và người trong các team. `withoutTeamCount` = người của phòng không thuộc
  team nào **đang dùng** của phòng (gồm người còn trỏ tới team đã ngừng dùng hoặc team của phòng khác), để ai thuộc phòng
  cũng hiện ở một nút. Dữ liệu đúng thì `employeeCount` = tổng `employeeCount` các team + `withoutTeamCount`.
- `directStaffCount` = `withoutTeamCount` trừ trưởng phòng (nếu trưởng phòng nằm trong nhóm đó): số người hiện **dưới** ô
  trưởng phòng trên sơ đồ, để không đếm trưởng phòng hai lần.
- `?officeId=`: chỉ đếm người của văn phòng đó và **bỏ** phòng / team không có ai ở đó. Trưởng vẫn hiện dù làm ở văn phòng
  khác (trưởng là của cả đơn vị). Văn phòng không tồn tại → `404 RESOURCE_NOT_FOUND`; đã ngừng dùng → cây rỗng.

### 11.3. `GET /api/org-chart/offices`

`[{ "id", "code", "name", "city", "employeeCount" }]`: chỉ văn phòng đang dùng, sắp theo mã. `employeeCount = null` nếu
người xem không thấy hết người ở văn phòng đó.

### 11.4. `GET /api/org-chart/members`

| Tham số | Ý nghĩa |
|---|---|
| `departmentId`, `teamId`, `officeId` | Lọc theo đơn vị, kết hợp với nhau (AND). Để trống = không lọc; id không tồn tại → trang rỗng |
| `withoutTeam=true` | Nút "trực thuộc phòng" của `departmentId` (cùng định nghĩa với `withoutTeamCount`). Thiếu `departmentId` hoặc có `teamId` → `400 VALIDATION_ERROR` |
| `keyword` | Mã nhân viên hoặc một phần họ tên, không phân biệt hoa thường (có phân biệt dấu) |
| `page`, `size` | Mặc định `size=50`, tối đa 100. **`sort` bị bỏ qua** |

- Thứ tự cố định: **trưởng phòng** (kể cả giám đốc) → **trưởng team** → còn lại theo **họ tên, bảng chữ cái tiếng Việt**
  (Ă, Â sau A; Đ sau D), rồi theo mã nhân viên.
- Mỗi dòng: `id`, `employeeCode`, `fullName`, `workEmail`; `position`, `office`, `department`, `team` dạng
  `{ "id", "code", "name" }` (`null` nếu không có); `departmentHead`, `teamLead` (trưởng còn hợp lệ của đơn vị mình);
  `avatarUrl` như mục 11.2 (một lần ký link cho cả trang, chỉ người đã qua lọc phạm vi).

**Cách màn hình dùng:** tải `/api/org-chart` (và `/api/org-chart/offices` cho chế độ xem theo văn phòng) một lần; mở một nút
thì gọi `/members` với `teamId`, hoặc `departmentId` + `withoutTeam=true` cho nút "trực thuộc phòng"; đang xem theo văn phòng
thì thêm `officeId`. Ô tìm người: `/members?keyword=`.

Màn hình dùng các API này: repo frontend, `src/features/organization` (thao tác quản trị trên trang gọi API mục 9.2).

Test: `OrgChartIntegrationTest`.
