# Module `dashboard`: Dashboard và xuất Excel (3.6)

Người làm: Quang. Đặc tả: `docs/04` mục 3.6, `docs/06` C6.

Đây là chỗ gặp nhau của cả hai luồng chính. Module chỉ đọc: số liệu tổng hợp theo đúng phạm vi của người xem, tính bằng
luật, không dùng AI. Module **không có bảng** và không đọc bảng của module khác, chỉ gọi service public.

## 1. Cấu trúc

```
dashboard/
├── controller/DashboardController     /api/dashboard/*
├── dto/DashboardDtos                  mọi DTO; số null = "chưa có dữ liệu"
├── service/
│   ├── MyDashboardService, TeamDashboardService, HrDashboardService, ResourceDashboardService   một service mỗi khối
│   ├── UtilizationCalculator, OverloadRule   luật thuần, có unit test (mục 3)
│   ├── DashboardPeople                lấy hồ sơ theo phạm vi + bộ lọc, dựng tên phòng / văn phòng theo lô
│   └── ResourceExcelExporter          file .xlsx (SXSSF)
└── spi/                               nguồn chưa có của module khác (mục 4)
```

## 2. Khối và ai thấy

Trang `/dashboard` mở cho mọi người. Frontend gọi `GET /api/dashboard/blocks` trước, rồi chỉ gọi API của các khối được trả
về. API của khối không được xem trả `403 FORBIDDEN`.

| Khối | API | Ai thấy | Nội dung |
|---|---|---|---|
| `ME` | `GET /me` | Mọi người | Đơn của tôi đang chờ, phép năm (cả năm, đã cộng tới nay, đã dùng, đang giữ, còn lại), tải của tôi theo tuần (4 tuần qua theo giờ log, 8 tuần từ tuần này theo kế hoạch), dự án hôm nay và tổng %, chấm công hôm nay, phiếu lương |
| `TEAM` | `GET /team` | Người có cấp dưới trên sơ đồ tổ chức (trưởng team, trưởng phòng, giám đốc), role nào cũng được | Đơn chờ tôi duyệt, ai nghỉ / WFH tuần này, kế hoạch 4 tuần của từng người, tỉ lệ đi muộn |
| `HR` | `GET /hr?officeId=&departmentId=` | `employee:read` phạm vi văn phòng hoặc cả công ty (HR văn phòng, HR toàn công ty, Admin) | Số người, người vào / nghỉ 12 tháng, tỉ lệ nghỉ việc, cơ cấu theo phòng, loại nhân sự, thâm niên, cấp bậc, văn phòng, hợp đồng hết hạn 60 ngày tới (cần thêm `contract:read`), tỉ lệ đi làm hôm nay, quỹ lương |
| `RESOURCES` | `GET /resources?officeId=&departmentId=&from=&to=` | Người xem được lịch phân bổ của ai đó ngoài mình (`AllocationScopeQuery`, cùng luật với `/allocations`) | Tỷ lệ sử dụng (utilization) kế hoạch / thực tế 4 tuần qua, bench, tính phí, quá tải, heatmap phòng × tuần, xu hướng theo tuần, top 8 dự án theo FTE |
| | `GET /resources/export` | Như trên | File `.xlsx`, một dòng mỗi người, cùng phạm vi và bộ lọc |

Phạm vi xem:

- **Khối Đội:** mọi cấp dưới, không gồm chính mình, chưa nghỉ việc.
- **Khối HR:** theo phạm vi `employee:read`. HR văn phòng chỉ thấy văn phòng mình, kể cả người đã nghỉ, để đếm biến động.
  Hợp đồng lọc thêm theo phạm vi `contract:read`.
- **Khối Nguồn lực:**
  - **HR văn phòng** chỉ thấy văn phòng mình.
  - **Trưởng team, trưởng phòng** thấy mình và cấp dưới.
  - **HR toàn công ty, Admin, giám đốc** thấy cả công ty.
  - Chỉ tính người `ACTIVE`: người nghỉ dài hạn không bị đếm là bench.

Bộ lọc `officeId` / `departmentId` chỉ thu hẹp trong phạm vi, không mở rộng phạm vi.

## 3. Luật tính

**Tỷ lệ sử dụng theo kế hoạch** (utilization kế hoạch, `UtilizationCalculator`):

- **Ngày tính:** ngày làm việc theo lịch văn phòng (`CapacityService.availability`).
- **% một ngày:** tổng % các dòng phân bổ phủ ngày đó, lấy từ `AllocationQueryService`. Từ workload bước 3 (README module
  `project` mục 7.2) **% không còn nhập tay mà tính ra**: mỗi (người, dự án, tuần) một dòng, % = giờ task của dự án đó rải
  vào tuần ÷ năng lực tuần của người đó (đã trừ nghỉ). Nên trong một tuần, % mỗi ngày bằng nhau:
  - dự án đã đóng không tính;
  - dòng PM không có ngày kết thúc chỉ tính tới ngày kết thúc dự kiến của dự án;
  - dự án đang tham gia mà chưa có việc vẫn có dòng 0%.
- `ResourceDashboardService` đọc `WorkloadService.workload` **một lần** cho cả tập người, rồi lấy cả % theo dự án (qua
  `AllocationQueryService.allocationsOf(workloads, …)`) lẫn vùng tải của từng người từ đó.
- **Kế hoạch của một khoảng:** trung bình % của các ngày làm việc trong khoảng.
- **Số tổng hợp** (phòng, đội, cả khối): trung bình cộng của từng người.
- **Phần tính phí:** phần % nằm ở dự án có cờ `billable`.
- **Khoảng xem:** mặc định 8 tuần từ thứ Hai tuần này, tối đa 182 ngày.

**Tỷ lệ sử dụng thực tế** (utilization thực tế, `actualPercent`): giờ log ÷ năng lực, tức ngày làm việc trừ nghỉ đã duyệt,
mỗi ngày 8 giờ, chỉ tính ngày người đó còn ở công ty.

- **Kỳ: 4 tuần trọn đã qua** (thứ Hai cách đây 4 tuần → Chủ nhật tuần trước, `UtilizationCalculator.actualPeriod`), trả
  ở `actualFrom`, `actualTo`. **Không** theo `[from, to]`: khoảng xem mặc định là các tuần tới, mà giờ log chỉ có ở ngày đã
  qua, nên tính trên đúng khoảng đó thì người log đủ vẫn ra vài phần trăm.
- Kế hoạch (các tuần đang xem) và thực tế (4 tuần qua) vì vậy là **hai kỳ khác nhau**; giao diện ghi rõ kỳ của thực tế.
- Tính mọi dòng log (chưa có nộp / duyệt tuần, 3.15). Log vượt giờ chuẩn (làm thêm) làm số vượt 100%.
- Số tổng hợp: trung bình cộng từng người, như kế hoạch. Khối Đội có số từng người; file Excel cột "Thực tế 4 tuần qua (%)".

**Bench:** người không có giờ task đã lên lịch nào trong khoảng. Khối hiện kèm 3 kỹ năng (đã xác nhận trước, rồi mức cao
hơn) và `unscheduledMinutes`: giờ việc chưa lên lịch (không có hạn, không trong sprint), để không kết luận vội là rảnh.

**Quá tải và cần thỏa thuận** (`OverloadRule`, theo ba vùng của README module `project` mục 7.2):

- **Quá tải** (`overloadedCount`, danh sách `overloaded`) = vùng **đỏ**: có tuần tải trên 125% năng lực, có ngày quá 12 giờ
  (không tính phần quá hạn), giờ vượt trong một tháng quá 40, hoặc còn việc mà không còn năng lực. Mỗi người kèm lý do
  (`reasons`), các tuần không xanh (`overWeeks`), % tuần nặng nhất (`maxDailyPercent`, giữ tên cũ) và `firstOverDay` (ngày
  đầu tiên quá 12 giờ, không có thì thứ Hai của tuần đầu tiên không xanh).
- **Cần thỏa thuận** (`needsAgreementCount`) = vùng **vàng** (tuần 100–125%): không đếm vào quá tải; PM thỏa thuận với nhân
  viên (làm nhanh hơn hoặc OT).
- Khối đội và file Excel có `zone` từng người (Excel: cột "Vùng"); khối đội xếp đỏ, vàng lên đầu.
- Trần cũ `project.allocation_max_percent` không còn được đọc; `limitPercent` luôn 100.

**HR:**

- **Số người đang làm:** người đã tới ngày vào và chưa qua ngày nghỉ việc (ngày nghỉ việc là ngày làm cuối). Số của mọi
  tháng đã qua được đếm lại từ ngày vào / ngày nghỉ trên hồ sơ.
- **Tỉ lệ nghỉ việc 12 tháng:** số người nghỉ ÷ trung bình số người đầu kỳ và hiện tại.
- **Cơ cấu** (`HeadcountMix`, tính trên người đang làm). Nhóm cố định luôn đủ và theo thứ tự, kể cả nhóm 0 người, để màu
  trên frontend không đổi theo dữ liệu:
  - loại nhân sự;
  - thâm niên theo năm tròn: dưới 1, 1–3, 3–5, từ 5 năm;
  - cấp bậc 5 nhóm: Intern + Fresher, Junior, Middle, Senior, Lead + Principal;
  - văn phòng: đông nhất trước, quá 5 thì gộp `OTHER`.
- **Không có cơ cấu theo loại hợp đồng:** `ContractQueryService.contractOn` chỉ đọc từng người.

**Top dự án** (`UtilizationCalculator.projectShares`):
- FTE của một người ở một dự án = trung bình % (tính từ task) các ngày làm việc trong khoảng ÷ 100. FTE của dự án là tổng
  FTE của mọi người.
- Tính từ dữ liệu phân bổ đã đọc, không truy vấn thêm.

## 4. Nguồn của module khác (`spi/`)

**Đã có:** `TimesheetSource`, cài bằng `TimesheetQuerySource`. Bản này đọc dòng bảng công đã lưu qua
`TimesheetQueryService` (chỉ đọc, không tính lại). Phần đếm nằm trong `TimesheetRates`, có unit test.

- **Đi muộn của đội** (khối Đội, `lateness`): tính **từ ngày 1 tháng này tới hôm nay**, cùng kỳ với báo cáo công tháng
  (`docs/policies/attendance.md` mục 4).
  - Tỉ lệ = số ngày đi muộn ÷ số ngày có đi làm, cộng cả đội. Kèm số lượt đi muộn và số người có ít nhất một lần muộn,
    để biết cả đội hay chỉ một người.
  - Ngày có đi làm: ngày làm việc có lần chấm vào. Đi muộn: có phút muộn, hoặc trạng thái LATE / LATE_EARLY (muộn từ giây
    đầu tiên, theo luật chấm công).
  - Không có ngày đi làm nào: `null`, frontend hiện "Chưa có bảng công".
- **Chấm công hôm nay** (khối HR, `attendanceToday`): đếm người theo nhóm thay vì một tỉ lệ, để HR biết ngay ai cần xem.
  - Người phải làm: hôm nay là ngày làm việc theo lịch văn phòng, không nghỉ cả ngày có đơn đã duyệt, không nghỉ dài hạn
    (`ON_LEAVE`). Hai nhóm nghỉ này đếm riêng (`onLeave`).
  - Người phải làm chia thành: có mặt (đã chấm vào), WFH (ngày WFH đã duyệt, đã chấm, hoặc bảng công đã cho REMOTE khi
    chính sách không yêu cầu chấm), chưa chấm công. `late` là số người đi muộn trong những người đã chấm.
  - Số tính lúc gọi API (`asOf`), frontend ghi "tính tới HH:mm". Không tự làm mới: mở lại trang là có số mới. "Chưa chấm
    công" lúc đầu giờ gồm cả người chưa tới giờ vào làm, người xem tự hiểu theo giờ ghi kèm.
  - Không ai phải làm (ngày nghỉ của mọi văn phòng trong phạm vi): `null`.
- **Dữ liệu đủ không:** mỗi lần chấm đều tính lại bảng công ngày đó (`TimesheetPunchListener`), nên ngày có đi làm luôn
  có dòng. Ngày không có dòng là ngày không ai chấm, vốn không vào phép đếm.
- **Quên chấm ra chờ quyết** (khối HR, `missingOut`): số ngày bảng công `MISSING_OUT` chưa có công, đúng điều kiện hàng
  chờ của module timesheet (`MissingOutDecisionService.pending`, #40). Những ngày này chặn chốt công.
  - Khoảng: từ ngày 1 **tháng trước** tới hôm nay, tách `thisMonth` / `previousMonth`, vì trang xử lý
    `/attendance/missing-out` xem theo tháng và kỳ tháng trước thường chưa chốt vào đầu tháng. Ngày cũ hơn mà vẫn chờ
    (kỳ đó không chốt được) không được đếm: giới hạn đã biết, rất hiếm.
  - Chỉ có khi người xem có `attendance:manage`; người tính là người của khối (gồm cả người đã nghỉ, vì ngày của họ vẫn
    phải quyết) giao với phạm vi của quyền đó. Không có quyền thì `null`.

- **Lương** (`PayrollQuerySource` qua `PayrollFundQueryService`): chỉ đọc kỳ đã phát hành (`PUBLISHED`, `CLOSED`).
  - Quỹ lương (khối HR) = tổng Gross từng tháng trong 12 tháng của người trong khối, **gồm cả người đã nghỉ** (họ vẫn có
    phiếu tháng cũ). Cần `payroll:read`; không có quyền hoặc chưa có kỳ nào phát hành trong khoảng thì `null`.
  - Phiếu gần nhất (khối Của tôi) = Net của phiếu mới nhất đã phát hành, không cần quyền vì là phiếu của chính mình.

- **Giờ log** (`WorklogQuerySource` qua `WorklogQueryService` của module `worklog`): tổng phút log của từng người trong
  kỳ thực tế, đọc một lần cho cả tập người. Tập người đã lọc theo quyền xem của khối nên không kiểm quyền thêm.

Mọi nguồn đã có bản thật; không còn ô "Chờ dữ liệu" do thiếu nguồn. Thêm nguồn mới thì viết một `@Component` cài đặt
interface trong `dashboard/spi`, không phải sửa service của dashboard.

Thẻ "chấm công hôm nay" của chính mình gọi thẳng `TimesheetService.of(me, hôm nay, hôm nay)`: chỉ một người, giống khi mở
trang bảng công.

## 5. Hiệu năng

Mục tiêu là dưới 2 giây với 1.000 người. Cách làm:

- Mọi dữ liệu đọc **theo lô cho cả tập người**: hồ sơ, phân bổ (`allocationsOf(Collection)`), dự án (`findAll`), lịch văn
  phòng, nghỉ phép, việc đang mở, kỹ năng của bench. Không có vòng lặp gọi DB từng người.
- Phần tính trong bộ nhớ chạy trên số người × số ngày (1.000 × 182).
- File Excel ghi theo luồng (`SXSSFWorkbook`, giữ 200 dòng trong bộ nhớ).
- Ảnh đại diện (`PersonRef.avatarUrl`, link hạn khoảng 10 phút, `null` = chưa có ảnh): **không** ký cho cả phạm vi
  (có thể là cả công ty, cả người đã nghỉ). `DashboardPeople.Refs.withAvatars` ký một lần cho đúng người có tên trong
  response: quá tải và chưa có việc (Nguồn lực), cả đội (Đội), hợp đồng sắp hết đã cắt (Nhân sự). File Excel không có
  ảnh.
- Đo trên seed 1.000 người: `scripts/dev/demo-1000-people.sql`.
