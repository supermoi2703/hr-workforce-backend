# Module `organization` — Cơ cấu tổ chức

Module này trả lời câu hỏi **"người này thuộc đơn vị nào, sếp là ai?"**: văn phòng, phòng ban, team, chức vụ, trưởng
mỗi đơn vị, và các quan hệ suy ra từ đó (sếp trực tiếp, cấp dưới, HR văn phòng). Chủ sở hữu: Quang (việc 1.3).

> **Trạng thái (26/10/2026): đã có bảng tổ chức + API quản trị (mục 9); `OrgQueryService` vẫn là bản giả lập.**
> `OrgQueryService` đang chạy bằng `MockOrgQueryService` (một công ty mẫu trong bộ nhớ, mục 5). **Riêng các hàm
> `*Exists` đã đọc bảng thật** (đơn vị HR tạo qua API được công nhận ngay, mục 9.2); các hàm về nhân viên (`managerOf`,
> `subordinatesOf`, ...) vẫn chỉ biết công ty mẫu. Bản thật cần bảng `employees` (nhánh `shared-schema`), dự kiến
> **~29/10**; khi đó **interface giữ nguyên**, code của người gọi không phải sửa.
>
> Đặc tả bảng và cột: [`docs/de-xuat/c3-c4-to-chuc-va-ham-dung-chung.md`](../../../../../../../../docs/de-xuat/c3-c4-to-chuc-va-ham-dung-chung.md);
> nghiệp vụ: `docs/06-dac-ta-phan-vung-va-luong-nghiep-vu.md` mục C1.

---

## 1. Cấu trúc thư mục

```
organization/
├── constant/OrgConstants      mẫu mã đơn vị, múi giờ mặc định
├── controller/                Office-, Department-, Team-, PositionController (mục 9)
├── dto/request, dto/response  OfficeRequest, ... / OfficeResponse, ...
├── entity/                    Office, Department, Team, Position
├── enums/MinWageRegion        vùng lương tối thiểu I–IV
├── mapper/OrgMapper           MapStruct
├── repository/                *Repository, TeamSpecifications
└── service/
    ├── OrgQueryService        interface — service public cho module khác (Javadoc ghi đủ quy tắc)
    ├── ManagerResolver        luật suy ra sếp trực tiếp, dùng chung cho bản giả lập và bản thật
    ├── MockOrgQueryService    bản giả lập (@Service) — bị thay ở 1.3
    ├── OrgMockData            công ty mẫu của bản giả lập (id cố định)
    └── *AdminService          CRUD văn phòng, phòng ban, team, chức vụ (chỉ controller của module này gọi)
```

Migration: `V20261026_1__create_org_tables.sql`. Seed local: `scripts/dev/demo-org.sql` (mục 9.4). Còn lại của 1.3:
`OrgQueryServiceImpl`, gán trưởng đơn vị, cây tổ chức có nhân viên (mục 8).

---

## 2. Mô hình tổ chức (tóm tắt)

```
Trục địa điểm:   Văn phòng (HN, ĐN, ...)          ── nhân viên làm ở đâu      (employees.office_id)
Trục chuyên môn: Phòng ban ──► Team (không bắt buộc) ── nhân viên thuộc chuyên môn nào (department_id, team_id)
Thuộc tính:      Chức vụ (positions) + cấp bậc (employees.level)
```

- Văn phòng **không chứa** phòng ban: một team có thể có người ở nhiều văn phòng.
- **Không có cấp khối.** "Trưởng khối" = trưởng phòng.
- **Không có cột `manager_id`.** Sếp trực tiếp được **suy ra** (mục 4).
- PM, trưởng team, trưởng phòng, HR văn phòng **không phải role**: suy ra từ dữ liệu. Hệ thống chỉ có 4 role.

---

## 3. `OrgQueryService` — các hàm

| Hàm | Trả về | Dùng ở |
|---|---|---|
| `managerOf(employeeId)` | `Optional<UUID>` sếp trực tiếp (mục 4) | Bộ máy duyệt (1.6), thông báo (1.7), KPI |
| `subordinatesOf(employeeId, directOnly)` | `Set<UUID>` cấp dưới trực tiếp / toàn bộ | Phạm vi `TEAM` (1.2), dashboard (3.6) |
| `officeOf(employeeId)` | `Optional<UUID>` văn phòng | Phạm vi `OFFICE` (1.2), chấm công (2.2) |
| `hrOf(employeeId)` | `Set<UUID>` HR đang làm việc cùng văn phòng | Round duyệt rỗng / đơn vượt ngưỡng → HR văn phòng |
| `departmentHeadOf(employeeId)` | `Optional<UUID>` trưởng phòng | Duyệt phân bổ (3.4): trưởng phòng + PM |
| `teamMembersOf(teamId)` | `Set<UUID>` thành viên, **gồm cả trưởng team** | Phạm vi, cây tổ chức |
| `officeExists`, `departmentExists`, `teamExists`, `positionExists` | `boolean` tồn tại và chưa ngừng dùng | Hồ sơ (1.4), điều chuyển (1.9) |

### Quy tắc chung (bản giả lập và bản thật đều giữ)

1. **Mọi id nhân viên là `employees.id`, không phải `users.id`.** Có `userId` thì đổi qua `users.employee_id` trước.
2. **Id không tồn tại → `Optional.empty()`, tập rỗng hoặc `false`**, không ném lỗi. Tham số `null` → `NullPointerException`.
3. **Nhân viên đã nghỉ việc (`TERMINATED`) không nằm trong tập kết quả nào.** `managerOf` vẫn tính được cho họ (xem lại đơn cũ).
   Các trạng thái còn lại của `EmployeeStatus` (`ONBOARDING`, `ACTIVE`, `ON_LEAVE`) đều được tính là đang làm việc. Riêng
   người **đứng duyệt** (trưởng team, trưởng phòng, HR) đang `ONBOARDING` / `ON_LEAVE` có coi như chỗ trống không: câu hỏi mở 7.
4. **Trưởng team / trưởng phòng đã nghỉ việc coi như chỗ trống.**
5. **Tập kết quả** (`Set`) không trùng, **không đảm bảo thứ tự**, không sửa được (immutable):
   - Cần hiển thị hoặc trả API theo thứ tự thì lấy tên qua `EmployeeQueryService` rồi **tự sắp xếp**; đừng trả thẳng `Set`
     ra JSON (thứ tự đổi giữa các lần chạy, test so sánh mảng JSON sẽ chập chờn).
   - Muốn thêm/bớt phần tử (ví dụ thêm chính mình vào danh sách được xem) thì chép ra `new HashSet<>(...)` trước;
     gọi `.add()` trên tập trả về ném `UnsupportedOperationException`.
   - **`contains(null)` ném `NullPointerException`** (tập bất biến của Java): ví dụ tài khoản admin không gắn nhân viên thì
     `employeeId()` rỗng; kiểm tra trước, đừng truyền `null`.
   - Tập rỗng thì trả kết quả rỗng luôn, không cần chạy truy vấn `IN (...)`.
6. **Tra cứu là "sự thật", không lọc người gửi.** `departmentHeadOf(Chi)` = Chi nếu Chi là trưởng phòng; `hrOf(Hà)` chứa
   Hà nếu Hà là HR. Chặn tự duyệt là việc của bộ máy duyệt. Riêng `managerOf` không bao giờ trả về chính người đó.
7. **Mọi hàm trả trạng thái hiện tại**, không theo ngày. Hệ quả:
   - Đơn đang chờ duyệt mà trưởng team đổi người: bộ máy duyệt tự quyết giữ người cũ hay chuyển người mới (câu hỏi 6).
   - Điều chuyển có ngày hiệu lực trong tương lai: chỉ đổi `office_id` / `department_id` / `team_id` **khi tới ngày**,
     nếu đổi sớm thì `managerOf`, `officeOf` sai từ hôm nay.
   - Cần "tổ chức tại ngày D" (báo cáo tháng trước, kỳ KPI) thì sẽ **thêm hàm mới** có tham số ngày, không đổi hàm cũ.

---

## 4. Luật suy ra sếp trực tiếp (`ManagerResolver`)

```mermaid
flowchart TD
    A[Nhân viên X] --> B{X là trưởng phòng<br/>của phòng mình?}
    B -- Có --> N[Không có sếp]
    B -- Không --> C{X thuộc team có trưởng team<br/>còn làm việc, và trưởng team ≠ X?}
    C -- Có --> T[Sếp = trưởng team]
    C -- Không --> D["Sếp = trưởng phòng<br/>(rỗng nếu phòng chưa có trưởng)"]
```

- "Không" ở bước 2 gồm: X là trưởng team, X không thuộc team, team chưa có trưởng hoặc trưởng team đã nghỉ việc.
- `subordinatesOf(X, true)` định nghĩa ngược lại: những người đang làm việc có `managerOf(e) == X`.
  `subordinatesOf(X, false)` lấy tiếp nhiều tầng.
- **Hệ quả:** người có role **Manager phải là trưởng team hoặc trưởng phòng**, nếu không thì "đội của họ" rỗng. Seed và
  màn hình gán trưởng đơn vị (1.3) cần giữ điều này.

---

## 5. Bản giả lập: công ty mẫu

Id có dạng `00000000-0000-0000-<nhóm>-<số>`: nhóm `0001` văn phòng, `0002` phòng ban, `0003` team, `0004` chức vụ,
`0005` nhân viên. Hằng số nằm trong `OrgMockData`.

```
Văn phòng:  HN …0001-000000000001          ĐN …0001-000000000002

Phòng PTPM (…0002-…01) ── trưởng phòng: Chi
├── Team Backend (…0003-…01) ── trưởng team: Bình
│     ├── An    (HN)
│     ├── Lan   (ĐN)           ← cùng team, khác văn phòng
│     └── Khoa  (HN, đã nghỉ việc)
├── Team Kiểm thử (…0003-…02) ── trưởng team: Dũng (ĐN)
│     └── Em    (ĐN)
├── Team Mobile (…0003-…03) ── chưa có trưởng team
│     └── Giang (HN)
└── Minh (HN) ── không thuộc team

Phòng HCNS (…0002-…02) ── trưởng phòng: Hà (HN, role HR)
└── Nga (ĐN, role HR)
```

| Nhân viên | Id (`0005-…`) | Văn phòng | Phòng / team | `managerOf` | Ghi chú |
|---|---|---|---|---|---|
| An | `…000000000001` | HN | PTPM / Backend | Bình | Thành viên team |
| Bình | `…000000000002` | HN | PTPM / Backend | Chi | Trưởng team Backend |
| Chi | `…000000000003` | HN | PTPM / — | — | Trưởng phòng PTPM |
| Hà | `…000000000004` | HN | HCNS / — | — | Trưởng phòng HCNS, role HR |
| Lan | `…000000000005` | ĐN | PTPM / Backend | Bình | Khác văn phòng với trưởng team |
| Minh | `…000000000006` | HN | PTPM / — | Chi | Không thuộc team |
| Dũng | `…000000000007` | ĐN | PTPM / Kiểm thử | Chi | Trưởng team Kiểm thử |
| Em | `…000000000008` | ĐN | PTPM / Kiểm thử | Dũng | Thành viên team |
| Giang | `…000000000009` | HN | PTPM / Mobile | Chi | Team chưa có trưởng |
| Khoa | `…000000000010` | HN | PTPM / Backend | Bình | **Đã nghỉ việc** |
| Nga | `…000000000011` | ĐN | HCNS / — | Hà | Role HR |

Kết quả mong đợi khác (có test trong `MockOrgQueryServiceTest`):

| Gọi | Kết quả |
|---|---|
| `subordinatesOf(Chi, true)` | Bình, Dũng, Giang, Minh |
| `subordinatesOf(Chi, false)` | Bình, Dũng, Giang, Minh, An, Lan, Em (không có Khoa) |
| `subordinatesOf(Bình, true)` | An, Lan |
| `hrOf(An)` / `hrOf(Lan)` / `hrOf(Hà)` | Hà / Nga / Hà |
| `departmentHeadOf(An)` / `departmentHeadOf(Chi)` | Chi / Chi |
| `teamMembersOf(Backend)` | Bình, An, Lan |

---

## 6. Lưu ý cho người gọi (Cường, Trường)

1. **Inject interface** `OrgQueryService`, đừng inject `MockOrgQueryService`: lớp giả lập sẽ biến mất ở 1.3.
2. **Test tự động: tự giả lập interface**, không dựa vào công ty mẫu ở mục 5 (công ty mẫu bị bỏ khỏi `src/main` ở 1.3).
   ```java
   // unit test
   OrgQueryService org = Mockito.mock(OrgQueryService.class);
   when(org.managerOf(employeeId)).thenReturn(Optional.of(managerId));

   // integration test (@SpringBootTest): khai báo ở lớp test
   @MockitoBean OrgQueryService orgQueryService;
   ```
   Lưu ý: `@MockitoBean` riêng ở một lớp sẽ tạo Spring context mới (chậm hơn), xem `support/AbstractIntegrationTest`.
3. **Thử bằng tay trong giai đoạn giả lập:** bản giả lập chỉ biết các id ở mục 5, nên nhân viên thật trong bảng
   `employees` đều là "id lạ" (mọi hàm trả rỗng: đơn rơi về HR văn phòng, phạm vi TEAM rỗng). Muốn thấy dữ liệu, gắn tài
   khoản mẫu với nhân viên giả lập **trên database local**. Có khóa ngoại `users.employee_id → employees.id` (migration
   `V20261022_1__create_employees.sql`) nên phải thêm dòng `employees` trùng id giả lập trước:
   ```sql
   -- 1. Thêm nhân viên trùng id giả lập (An, Bình, Hà); cột tổ chức dùng id ở mục 5
   INSERT INTO employees (id, full_name, work_email, office_id, department_id, team_id, position_id,
                          level, employment_type, status, hire_date)
   VALUES ('00000000-0000-0000-0005-000000000001', 'An (giả lập)', 'an.mock@test.com',
           '00000000-0000-0000-0001-000000000001', '00000000-0000-0000-0002-000000000001',
           '00000000-0000-0000-0003-000000000001', '00000000-0000-0000-0004-000000000001',
           'SENIOR', 'FULL_TIME', 'ACTIVE', DATE '2024-01-01'),
          ('00000000-0000-0000-0005-000000000002', 'Bình (giả lập)', 'binh.mock@test.com',
           '00000000-0000-0000-0001-000000000001', '00000000-0000-0000-0002-000000000001',
           '00000000-0000-0000-0003-000000000001', '00000000-0000-0000-0004-000000000001',
           'LEAD', 'FULL_TIME', 'ACTIVE', DATE '2022-01-01'),
          ('00000000-0000-0000-0005-000000000004', 'Hà (giả lập)', 'ha.mock@test.com',
           '00000000-0000-0000-0001-000000000001', '00000000-0000-0000-0002-000000000002',
           NULL, '00000000-0000-0000-0004-000000000004',
           'SENIOR', 'FULL_TIME', 'ACTIVE', DATE '2021-01-01')
   ON CONFLICT (id) DO NOTHING;

   -- 2. Gắn tài khoản mẫu
   UPDATE users SET employee_id = '00000000-0000-0000-0005-000000000001' WHERE email = 'employee@test.com'; -- An
   UPDATE users SET employee_id = '00000000-0000-0000-0005-000000000002' WHERE email = 'manager@test.com';  -- Bình (trưởng team)
   UPDATE users SET employee_id = '00000000-0000-0000-0005-000000000004' WHERE email = 'hr@test.com';       -- Hà (HR HN)

   -- 3. Gỡ ra khi xong (gỡ tài khoản trước, rồi mới xóa nhân viên)
   UPDATE users SET employee_id = NULL WHERE email IN ('employee@test.com', 'manager@test.com', 'hr@test.com');
   DELETE FROM employees WHERE id::text LIKE '00000000-0000-0000-0005-%';
   ```
   Database chưa có bảng `employees` thì bỏ bước 1. **Không chạy trên staging.** Ở 1.3, id thật đến từ seed, các id trên
   không còn ý nghĩa và phải gỡ trước khi chạy seed.
4. **Đổi `userId` → `employeeId`.** Mọi hàm ở đây nhận `employeeId`. Người đang đăng nhập: dùng
   `CurrentUserProvider.employeeId()` (`Optional`, rỗng với tài khoản chưa gắn hồ sơ như Admin; nhánh
   `cuongvv/features/shared-schema` đã đưa `employeeId` vào JWT). Nếu bộ máy duyệt lưu người duyệt bằng `userId` thì cần
   một hàm đổi **cả loạt** `employeeId → userId` ở module `user`.
5. **Ứng dụng in cảnh báo `OrgQueryService is the in-memory MOCK` khi khởi động** cho tới khi có bản thật.
6. **Cần thêm hàm?** Mở PR hoặc báo Quang. Thêm hàm mới thì an toàn; đổi chữ ký hàm đang có là đổi hợp đồng, phải báo
   mọi người dùng. Nguy hiểm nhất là **đổi nghĩa** mà không đổi chữ ký (code vẫn biên dịch, chạy sai), nên mọi thay đổi quy
   tắc ở mục 3 đều phải ghi vào README này và báo nhóm.
7. **Dữ liệu seed (0.5, Trường) phải giữ các điều kiện sau**, nếu không kết quả sẽ rỗng hoặc sai:
   - người có role Manager là trưởng team hoặc trưởng phòng;
   - trưởng team là thành viên team của mình (`team_id` = team đó); trưởng phòng thuộc phòng của mình;
   - mỗi văn phòng có ít nhất một HR đang làm việc (`hrOf` không rỗng);
   - team thuộc đúng phòng của các thành viên (`teams.department_id` = `employees.department_id`).

---

## 7. Câu hỏi mở

| # | Câu hỏi | Hỏi ai | Ảnh hưởng |
|---|---|---|---|
| 1 | `ApprovalService` lưu người duyệt bằng `employeeId` hay `userId`? (Hàm ở đây trả `employeeId`.) | Cường | Chỗ đổi id |
| 2 | Người duyệt trùng người gửi (ví dụ đề xuất phân bổ Chi, mà Chi là trưởng phòng) thì bỏ qua bước đó hay đẩy lên? | Cường | 1.6, 3.4 |
| 3 | `hrOf` rỗng (văn phòng chưa có HR, hoặc HR tự gửi đơn) thì ai duyệt: HR toàn công ty hay Admin? | Cường | 1.6 |
| 4 | Phân biệt HR toàn công ty và HR văn phòng bằng gì? (`hrOf` hiện là "role HR + cùng văn phòng", nên HR toàn công ty ngồi ở HN cũng nằm trong `hrOf` của người HN.) | Cường | `hrOf`, phạm vi `OFFICE`/`ALL` |
| 5 | **Tránh vòng phụ thuộc:** bản thật gọi `EmployeeQueryService` (và một hàm "ai có role HR" ở module `user`). Nếu các service đó lại inject `DataScopeService` → `OrgQueryService` thì Spring không khởi động được. Đề nghị: `EmployeeQueryService` và hàm tra role **không lọc theo phạm vi**; lọc phạm vi làm ở controller / service nghiệp vụ. | Cường + Quang | 1.2, 1.3, 1.4 |
| 6 | Đơn đang chờ duyệt khi tổ chức thay đổi (đổi trưởng team, điều chuyển): giữ người duyệt cũ hay tính lại? | Cường | 1.6, 1.9 |
| 7 | Người đứng duyệt đang `ONBOARDING` / `ON_LEAVE` (ví dụ trưởng team nghỉ thai sản) có coi như chỗ trống để đơn chuyển lên cấp trên không? | Cường | `managerOf`, `departmentHeadOf`, `hrOf` |
| 8 | Phạm vi TEAM: `idsInTeam` hiện **có** tính người đã nghỉ việc, `subordinatesOf` **không**. Khi 1.2 chuyển sang `subordinatesOf`, Manager có cần xem lịch sử của người đã nghỉ không? Nếu cần thì thêm hàm riêng, không đổi nghĩa hàm cũ. | Cường | 1.2 |
| 9 | Bản thật `hrOf` cần một hàm ở module `user` trả "các `employeeId` có role HR" (không lọc phạm vi). Hiện chưa có. | Cường | 1.3 |
| 10 | **Có cần "tổ chức tại ngày D" không?** (KPI theo kỳ 3.3, báo cáo tháng trước 3.6: "tháng 9 ai là trưởng phòng", "team thuộc phòng nào lúc đó".) Bảng hiện chỉ lưu trạng thái hôm nay; thêm lịch sử về sau thì dữ liệu trước đó không khôi phục được (trừ dựng lại từ audit). **Nên chốt trước khi làm phần 2 của 1.3** | Cả nhóm | 1.3, 3.3, 3.6 |
| 11 | Có cần phó phòng / "quyền trưởng phòng" (người duyệt thay khi trưởng phòng nghỉ dài) không? Hiện mỗi phòng / team chỉ một trưởng (một cột). Liên quan câu 7 | Cường + Quang | 1.3, 1.6 |
| 12 | Đơn vị còn nhân viên đang làm việc: **chặn** ngừng dùng, hay cho ngừng dùng rồi HR điều chuyển dần? | Cả nhóm | 1.3, 1.9 |
| 13 | Có cần chuyển team sang phòng khác (tái cơ cấu) không? Nếu có: chuyển luôn thành viên, có cần duyệt (A7) không? Hiện bị chặn (mục 9.3) | Cả nhóm | 1.3, 1.9 |
| 14 | Mã của đơn vị đã ngừng dùng có được dùng lại cho đơn vị mới không? Hiện **không** (một mã luôn chỉ một đơn vị, báo cáo cũ không nhầm) | Cả nhóm | 1.3 |

**Lưu ý giai đoạn giả lập:** `DataScopeService` của Cường đang đọc bảng `employees` thật nên chạy đúng với seed. **Chưa nên
chuyển sang `OrgQueryService` trước khi có bản thật 1.3**: bản giả lập chỉ biết 11 người mẫu, phạm vi TEAM của người dùng thật
sẽ rỗng.

---

## 8. Kế hoạch bản thật (1.3, ~29/10)

- ✅ (26/10) Bảng `offices`, `departments`, `teams`, `positions` (Quang) theo đặc tả đề xuất, có cột `active`; cột
  sang `employees` để `uuid`, chưa có khóa ngoại. CRUD + API quản trị: mục 9.
- Còn lại: gán trưởng phòng / trưởng team (kiểm tra người được gán thuộc đúng phòng / team và đang làm việc), chặn
  ngừng dùng đơn vị còn nhân viên, cây tổ chức có nhân viên ("theo văn phòng" và "theo phòng ban → team"), migration
  thêm khóa ngoại `employees` → bảng tổ chức. Tất cả cần bảng `employees`.
- `OrgQueryServiceImpl` đọc bảng tổ chức và gọi `EmployeeQueryService` của Cường (nhân viên thuộc văn phòng, phòng,
  team nào; ai có role HR), **dùng lại `ManagerResolver`**.
- `MockOrgQueryService` và `OrgMockData` chuyển sang `src/test` (bản giả cho unit test) hoặc xóa, **trong cùng PR** —
  Spring không khởi động được nếu có hai bean `OrgQueryService`.
- Bản thật phải cho đúng các kết quả ở mục 5 khi nạp cùng dữ liệu.
- ✅ (26/10) `departments`, `teams`, `positions` có cột `active` (giống `offices`) để `*Exists` đúng nghĩa "chưa ngừng
  dùng".
- Hiệu năng: `DataScopeService` gọi `subordinatesOf` gần như mọi request. Tính bằng một truy vấn (không gọi lặp từng tầng);
  nếu cache thì phải xóa cache khi đổi trưởng đơn vị **và** khi nhân viên đổi văn phòng / phòng / team / trạng thái (việc
  của module employee → cần Spring event từ Cường).

---

## 9. Bảng tổ chức và API quản trị (1.3, phần không cần `employees`)

### 9.1. Bảng

Migration `V20261026_1__create_org_tables.sql`, cột theo đặc tả đề xuất mục 2. Mọi bảng có `code` (unique) và `active`.

| Bảng | Cột riêng | Ghi chú |
|---|---|---|
| `offices` | `name`, `city`, `address`, `timezone` (mặc định `Asia/Ho_Chi_Minh`), `min_wage_region` (`I`–`IV`, cho phép trống) | Trục địa điểm, độc lập với phòng ban |
| `departments` | `name`, `head_employee_id` | Trưởng phòng; **chưa gán được qua API** (cần `employees`) |
| `teams` | `name`, `department_id` → `departments` (FK), `lead_employee_id` | Trưởng team; **chưa gán được qua API** |
| `positions` | `name` | Chức danh, không kèm cấp bậc |

Không xóa đơn vị: chỉ **ngừng dùng** (`active = false`), vì hồ sơ, đơn từ cũ vẫn tham chiếu tới.

### 9.2. API

Bốn nhóm giống nhau: `/api/offices`, `/api/departments`, `/api/teams`, `/api/positions`.

| Method | Đường dẫn | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/api/<nhóm>` | Đã đăng nhập | **Mặc định chỉ đơn vị đang dùng** (cho ô chọn); `?includeInactive=true` lấy cả đơn vị đã ngừng dùng (màn hình quản trị). Sắp theo `code`, không phân trang. Team lọc thêm `?departmentId=` |
| GET | `/api/<nhóm>/{id}` | Đã đăng nhập | Không có → `404 RESOURCE_NOT_FOUND` |
| POST | `/api/<nhóm>` | `org:manage` | `201` |
| PUT | `/api/<nhóm>/{id}` | `org:manage` | Gửi đủ các trường (thay toàn bộ); sửa được cả `code` |
| POST | `/api/<nhóm>/{id}/deactivate` | `org:manage` | Đã ngừng dùng rồi thì trả về như cũ, không ghi audit |
| POST | `/api/<nhóm>/{id}/activate` | `org:manage` | Như trên |

- Permission mới **`org:manage`**: ADMIN và HR (06 mục C1: "Admin/HR thiết lập; mọi người xem cây tổ chức").
- Mã đơn vị: 2–20 ký tự, chữ, số, `-`, `_` (ví dụ `HN1`, `PTPM`, `BACKEND`). Gửi chữ thường cũng được: backend **tự viết
  hoa** khi lưu và khi kiểm tra trùng (`hn1` và `HN1` là một mã). Database có `CHECK` cùng định dạng, nên seed ghi thẳng
  bằng SQL cũng phải dùng mã viết hoa.
- `timezone`: chỉ nhận tên vùng IANA (`Asia/Ho_Chi_Minh`, `Asia/Tokyo`), không nhận độ lệch cố định (`+07:00`), vì độ lệch
  không theo được giờ mùa hè của văn phòng ở nước ngoài.
- `OrgQueryService.officeExists` / `departmentExists` / `teamExists` / `positionExists` trả `true` cho đơn vị **đang dùng**
  trong bảng thật (hoặc id của công ty mẫu, trong giai đoạn giả lập). Ngừng dùng qua API thì trả `false` ngay.
- Mỗi lần tạo / sửa / ngừng dùng / dùng lại ghi audit: `ORG_UNIT_CREATED|UPDATED|DEACTIVATED|ACTIVATED`, target
  `OFFICE` hoặc `ORG_UNIT` (kèm `metadata.kind` = `DEPARTMENT` / `TEAM` / `POSITION`); sửa thì có `before` / `after`.

### 9.3. Luật

| Luật | Lỗi |
|---|---|
| Trùng mã trong cùng bảng | `409 ORG_CODE_EXISTS` |
| `timezone` không phải IANA id | `400 INVALID_TIMEZONE` |
| Tạo team với `departmentId` không tồn tại | `400 DEPARTMENT_NOT_FOUND` |
| Tạo team / dùng lại team trong phòng ban đã ngừng dùng | `409 DEPARTMENT_INACTIVE` |
| Ngừng dùng phòng ban còn team đang dùng | `409 DEPARTMENT_HAS_ACTIVE_TEAMS` |
| Sửa team mà đổi `departmentId` | `409 TEAM_DEPARTMENT_IMMUTABLE` |

**Luật nào là tạm thời?** Khi chưa chốt, module chọn cách **chặt hơn**: nới ra về sau chỉ là sửa một điều kiện trong
service, còn siết lại khi dữ liệu đã lộn xộn thì phải dọn dữ liệu trước.

| Luật | Chốt hay tạm | Nới ra về sau |
|---|---|---|
| Không xóa, chỉ ngừng dùng | Chốt (hồ sơ, đơn cũ cần tham chiếu) | Thêm API xóa đơn vị chưa ai tham chiếu (cho đơn vị tạo nhầm) |
| Phòng còn team đang dùng thì không ngừng dùng được | Tạm | Đổi thành "tắt phòng thì tắt luôn các team": sửa `DepartmentAdminService` |
| Không chuyển team sang phòng khác | Tạm, câu hỏi 13 | Thêm API "chuyển team" riêng; bảng không đổi |
| Mã đã ngừng dùng không dùng lại được | Tạm, câu hỏi 14 | Migration đổi `UNIQUE (code)` thành unique index `WHERE active` |
| Chưa chặn ngừng dùng khi còn nhân viên | Chưa làm, câu hỏi 12 | TODO trong `*AdminService`, cần `EmployeeQueryService` |

- Thành viên team phải cùng phòng với team (mục 6, ý 7), nên chuyển team kéo theo điều chuyển cả thành viên (A7).
- Chức vụ đã ngừng dùng: người đang giữ vẫn giữ, chỉ không chọn được cho hồ sơ mới (`positionExists = false`).
- Hai người cùng sửa một đơn vị cùng lúc thì người lưu sau ghi đè (PUT chưa gửi `version`). Chấp nhận vì dữ liệu tổ chức ít
  khi sửa; cần thì thêm trường `version` (không bắt buộc) vào request.

### 9.4. Seed local: `scripts/dev/demo-org.sql`

Tạo bốn đơn vị mã `DEMO` với **đúng các id cố định** mà `scripts/dev/demo-accounts.sql` (Cường, nhánh `shared-schema`)
đang dùng:

| Đơn vị | Id |
|---|---|
| Văn phòng | `00000000-0000-0000-0000-00000000d001` |
| Phòng ban | `00000000-0000-0000-0000-00000000d002` |
| Chức vụ | `00000000-0000-0000-0000-00000000d003` |
| Team (thuộc phòng `…d002`) | `00000000-0000-0000-0000-00000000d004` |

- Chạy **trước** `demo-accounts.sql` (khi có khóa ngoại, hồ sơ demo cần đơn vị có sẵn). Chạy lại không lỗi.
- Là script dev, **không phải migration**: không đưa dữ liệu demo lên staging. Dữ liệu tổ chức thật (10 văn phòng) thuộc
  bộ sinh seed 0.5.
- Chưa gán trưởng team: khi có `employees`, Demo Manager phải là trưởng team `…d004`, nếu không đội của họ rỗng (mục 4).
