# Module `calendar` — Lịch làm việc văn phòng

Module này giữ **luật thời gian của từng văn phòng**: giờ làm mặc định sáng/chiều, ngày nghỉ hằng tuần, ngày lễ, dải IP
văn phòng, múi giờ. Phần giờ làm và ngày lễ: Trường (#16, việc 2.1); dải IP văn phòng: chấm công B1. Người dùng chính:
chấm công (2.2), bảng công (2.3), đơn nghỉ (2.5).

> **01/12 (O1): ngày đặc biệt và quyền sửa**
>
> | Loại (`kind`) | Nghĩa | Ảnh hưởng công / lương |
> |---|---|---|
> | `HOLIDAY` | Ngày lễ, nghỉ bù: không làm, vẫn hưởng lương | Có (`DayType.HOLIDAY`) |
> | `WORKDAY` | Ngày làm bù (vd thứ Bảy) | Có (`DayType.WORKING_DAY`) |
> | `EVENT` | Sự kiện chỉ để xem (vd "Khám sức khỏe (sáng)") | **Không**: bị bỏ qua khi tính loại ngày, không đè lễ chung |
>
> Xem: mọi người đã đăng nhập. Sửa (`calendar:manage`): phạm vi `ALL` (HR_COMPANY, ADMIN) sửa mọi dòng; phạm vi `OFFICE`
> (HR văn phòng) chỉ dòng của văn phòng mình, không sửa dòng chung (`officeId` null). Trang FE: `/office-calendar`.
> Nghỉ nửa ngày chưa hỗ trợ (hướng phát triển); buổi đó HR điều chỉnh công.

> **Trạng thái (30/10/2026): đã có bản thật phần giờ làm và ngày lễ** (`OfficeCalendarServiceImpl`, Trường làm theo
> thống nhất với Quang; nhánh `feature/work-schedule`). Bản giả lập chuyển sang `src/test`. IP văn phòng vẫn hoãn:
> tạm giữ cách của bản giả lập (mạng nội bộ = văn phòng).
>
> Luật đã chốt (thay đề xuất ở mục 7): **không có ca linh hoạt**; thứ Hai–Sáu làm việc, thứ Bảy / Chủ nhật nghỉ;
> nghỉ trưa cố định 12:00–13:00, một ngày 8 giờ, nên lịch chỉ cần **giờ bắt đầu**. Giờ bắt đầu mặc định là tham số
> `calendar.work_start` (theo văn phòng, có ngày hiệu lực, HR sửa qua API chính sách). Ngày lễ / nghỉ bù / làm bù HR
> nhập ở `calendar_special_days`. Giờ riêng của nhân viên: module `timesheet`. Chi tiết: `docs/policies/attendance.md`.
>
> Nghiệp vụ: `docs/06-dac-ta-phan-vung-va-luong-nghiep-vu.md` mục C2 và B1.

---

## 1. Cấu trúc thư mục

```
calendar/
├── controller/CalendarSpecialDayController   /api/calendar/special-days (đọc: đã đăng nhập; ghi: calendar:manage)
├── dto/WorkSchedule                 loại ngày + giờ làm sáng/chiều; WorkSchedule.ofStart(dayType, giờ bắt đầu)
├── entity/CalendarSpecialDay        ngày lễ / nghỉ bù (HOLIDAY), ngày làm bù (WORKDAY); office_id null = mọi văn phòng
├── enums/DayType, SpecialDayKind
└── service/
    ├── OfficeCalendarService        interface — service public cho module khác (thêm schedulesOf theo khoảng ngày)
    ├── OfficeCalendarServiceImpl    bản thật
    └── CalendarSpecialDayService    HR thêm / xóa ngày đặc biệt
```

---

## 2. `OfficeCalendarService` — các hàm

| Hàm | Trả về | Dùng để |
|---|---|---|
| `scheduleOf(officeId, date)` | `Optional<WorkSchedule>`: `dayType` + `morningStart`, `morningEnd`, `afternoonStart`, `afternoonEnd` | Tính đi muộn / về sớm, ngày công, nửa ngày nghỉ |
| `isHoliday(officeId, date)` | `boolean` | Bỏ ngày lễ khi tính số ngày nghỉ; hệ số OT |
| `isOfficeIp(officeId, ipAddress)` | `boolean` | Check-in cá nhân tại văn phòng (`06` B1) |
| `zoneOf(officeId)` | `Optional<ZoneId>` | Đổi thời điểm máy chủ (UTC) sang giờ / ngày địa phương |

`DayType`:

| Giá trị | Nghĩa |
|---|---|
| `WORKING_DAY` | Ngày làm việc |
| `WEEKLY_OFF` | Ngày nghỉ hằng tuần của văn phòng |
| `HOLIDAY` | Ngày lễ; **lễ trùng ngày nghỉ hằng tuần vẫn là `HOLIDAY`** |

### Quy tắc chung (bản giả lập và bản thật đều giữ)

1. **`officeId` là `offices.id`.** Văn phòng không tồn tại → `Optional.empty()` hoặc `false`, không ném lỗi. Tham số
   `null` → `NullPointerException`.
2. **`date` là ngày theo giờ địa phương của văn phòng.** Đổi `Instant` của máy chủ trước:
   `LocalDate date = instant.atZone(zoneOf(officeId).orElseThrow()).toLocalDate();`
   **Đừng dùng `LocalDate.now()` / `LocalDate.now(clock)` trực tiếp:** bean `Clock` của dự án là UTC (`ClockConfig`), máy
   chủ cloud cũng chạy UTC, nên từ 00:00 đến 07:00 giờ Việt Nam sẽ ra **ngày hôm trước**. Dùng
   `LocalDate.now(clock.withZone(zone))`.
3. **`WorkSchedule` luôn có giờ, kể cả ngày nghỉ** (đó là giờ mặc định của văn phòng). Xem `dayType()` /
   `isWorkingDay()` trước khi dùng giờ.
4. **Chỉ có giờ mặc định của văn phòng.** Giờ riêng của một nhân viên sau khi xin đổi giờ làm thuộc module đơn từ (B2,
   Trường). Thứ tự áp dụng: **giờ cá nhân có hiệu lực → nếu không có thì giờ văn phòng ở đây** (`06` C2, D3).
5. **`ipAddress` là IP thật của người dùng.** Sau proxy (Render, Vercel) IP thật do `vercel.json` gửi trong
   `X-Client-Ip`, chỉ tin khi có khóa chung (`docs/05`); lấy IP là việc của người gọi (`06` mục 8). Dùng
   `common/web/ClientIpResolver` (đã có trên `main`, "nơi duy nhất lấy IP của client"), đừng tự đọc header. Chuỗi không phải IP,
   kể cả tên miền (`localhost`, `example.com`) → `false`; **không bao giờ phân giải DNS**. Chuỗi rỗng → `false`.

---

## 3. Ví dụ: check-in lúc 08:45 thứ Hai ở văn phòng HN

```mermaid
sequenceDiagram
    participant A as Chấm công (Trường)
    participant O as OrgQueryService
    participant C as OfficeCalendarService
    A->>O: officeOf(An)
    O-->>A: HN
    A->>C: zoneOf(HN)
    C-->>A: Asia/Ho_Chi_Minh → hôm nay = thứ Hai 26/10
    A->>C: isOfficeIp(HN, "192.168.1.20")
    C-->>A: true
    A->>C: scheduleOf(HN, 26/10)
    C-->>A: WORKING_DAY, 08:30–12:00, 13:30–17:30
    Note over A: (giờ cá nhân của An nếu có ưu tiên hơn)<br/>08:45 > 08:30 → đi muộn 15 phút
```

Kết luận "đi muộn bao nhiêu phút", "có tính công không" là **luật chấm công của Trường**, không nằm ở module này.

---

## 4. Ranh giới với module khác

| Việc | Ở đâu |
|---|---|
| Giờ làm mặc định, ngày nghỉ hằng tuần, ngày lễ, dải IP, múi giờ của văn phòng | **calendar** (Quang) |
| Văn phòng có tồn tại không, nhân viên ở văn phòng nào | `OrgQueryService` (Quang) |
| Giờ làm riêng của một người (đơn đổi giờ làm), đi muộn có phép | Đơn từ B2 (Trường) |
| Thiết bị kiosk của văn phòng | Chấm công B1 (Trường) |
| Ai làm việc gì ngày nào | Phân bổ (Quang, 3.4), nhật ký công việc (Trường, B4) |

---

## 5. Bản giả lập: giá trị cố định

Mọi văn phòng có thật trong `OrgQueryService` (giai đoạn giả lập: HN, ĐN) dùng chung lịch sau. **Đây là dữ liệu chạy
thử, không phải chính sách.** Chính sách thật ghi ở `docs/policies/office.md` và do HR khai ở 2.1.

| Mục | Giá trị giả lập | Nguồn |
|---|---|---|
| Giờ làm | 08:30–12:00, 13:30–17:30 | Ví dụ văn phòng Đà Nẵng trong `06` mục 4 |
| Ngày nghỉ hằng tuần | Thứ Bảy, Chủ nhật | Giả lập |
| Ngày lễ | 01/01/2026, 30/04/2026, 01/05/2026, 02/09/2026, 01/01/2027 | Vài ngày lễ dương lịch cố định; **chưa có** Tết, Giỗ Tổ, ngày nghỉ bù |
| IP văn phòng | Loopback (`127.0.0.1`, `::1`), `0.0.0.0`, link-local, dải nội bộ `10/8`, `172.16/12`, `192.168/16`, `fc00::/7` (`InetAddressMatchers.matchInternal()` của Spring Security) | Để chạy local / mạng LAN được |
| Múi giờ | `Asia/Ho_Chi_Minh` | |

Ứng dụng in cảnh báo `OfficeCalendarService is the in-memory MOCK` khi khởi động cho tới khi có bản thật.

---

## 6. Lưu ý cho người gọi (Trường)

1. **Inject interface** `OfficeCalendarService`, đừng inject `MockOfficeCalendarService`.
2. **Test tự động: tự giả lập interface** với giờ làm và ngày lễ mình cần, đừng dựa vào 08:30 hay danh sách lễ ở mục 5
   (lịch thật sẽ khác, và bản giả lập bị bỏ khỏi `src/main` ở 2.1).
   ```java
   OfficeCalendarService calendar = Mockito.mock(OfficeCalendarService.class);
   when(calendar.zoneOf(officeId)).thenReturn(Optional.of(ZoneId.of("Asia/Ho_Chi_Minh")));
   when(calendar.scheduleOf(officeId, day)).thenReturn(Optional.of(new WorkSchedule(DayType.WORKING_DAY,
           LocalTime.of(9, 0), LocalTime.of(12, 0), LocalTime.of(13, 0), LocalTime.of(18, 0))));
   ```
3. **Bản giả lập coi mọi IP mạng nội bộ là IP văn phòng**, nên chạy local luôn "ở văn phòng". Muốn thử nhánh "không ở
   văn phòng" thì giả lập `isOfficeIp` trả `false` trong test.
   **Ngược lại trên staging (Render):** người dùng đến từ IP công cộng nên bản giả lập luôn trả `false`, check-in "ở văn
   phòng" sẽ bị từ chối cho tới khi có 2.1 và HR khai dải IP thật. Dùng cờ tắt kiểm tra IP mà `06` B1 đã nêu ("có cờ tắt
   khi dev") cho môi trường demo.
4. **Cần thêm thông tin** (ví dụ khung giờ ca linh hoạt, số giờ chuẩn một ngày)? Báo Quang. Mức ảnh hưởng của từng kiểu
   thay đổi:

   | Thay đổi phía Quang | Code chỉ **đọc** `WorkSchedule` | Code **tạo** `WorkSchedule` (test của bạn) |
   |---|---|---|
   | Thêm hàm mới vào `OfficeCalendarService` | Không ảnh hưởng | Chỉ ảnh hưởng ai tự viết lớp cài đặt interface |
   | Thêm trường vào `WorkSchedule` | Không ảnh hưởng | Không ảnh hưởng: **Quang giữ constructor cũ** (gán giá trị mặc định cho trường mới) |
   | Thêm giá trị vào `DayType` (ví dụ ngày nghỉ bù) | `switch` không có `default` sẽ báo lỗi biên dịch — cố ý, để bạn xử lý loại ngày mới | — |
   | Đổi tên / xóa trường, đổi kiểu trả về | Hỏng | Hỏng → chỉ làm khi cả nhóm đồng ý |

---

## 7. Câu hỏi mở

| # | Câu hỏi | Ai quyết | Ảnh hưởng |
|---|---|---|---|
| 1 | Ca linh hoạt (`FLEXIBLE`, `04` việc 2.1): khung giờ vào, số giờ tối thiểu một ngày? | Quang + Trường (`office.md`, `flexible-hours.md`) | Thêm trường vào `WorkSchedule` |
| 2 | Ngày lễ trùng cuối tuần có nghỉ bù không; ai sinh ngày nghỉ bù? | Quang + Trường | `HOLIDAY` / ngày bù ở 2.1 |
| 3 | Văn phòng có làm sáng thứ Bảy không? **Nên chốt sớm**: nếu có, ngày đó chỉ có buổi sáng, `WorkSchedule` phải cho phép thiếu buổi chiều → ảnh hưởng cách Trường tính công (2.3) | Nhóm (`office.md`) | Hình dạng `WorkSchedule` |
| 4 | Đổi giờ làm của văn phòng có **ngày hiệu lực** (đổi từ 01/12 không làm sai bảng công tháng 11)? | Quang (2.1) | Bảng giờ làm có `effective_from` |

**Đề xuất trả lời (30/10, chờ Trường góp ý; chi tiết `docs/de-xuat/to-chuc-va-luat-duyet.md` mục 7, 8):**
1. Ca linh hoạt = vào trong một khung (ví dụ 8:00–9:00) + làm đủ số giờ (ví dụ 8 giờ, không tính nghỉ trưa). Ca cố định:
   vào / ra đúng giờ, ở lại muộn không bù đi muộn.
2. Ngày lễ, ngày nghỉ bù và **ngày làm bù** (thứ Bảy đi làm) do **HR nhập tay** mỗi năm theo thông báo của Nhà nước, không tự
   tính (Tết âm lịch, hoán đổi ngày thay đổi từng năm).
3. Mặc định không làm thứ Bảy, nhưng giờ làm khai **theo từng thứ trong tuần** để cấu hình được.
4. Có: giờ làm của văn phòng có `effective_from`.

Thêm: "hôm nay" của chấm công theo múi giờ văn phòng (`zoneOf`); ngày cấp công ty theo `Asia/Ho_Chi_Minh` (đồng hồ hệ thống
là UTC).

---

## 8. Kế hoạch bản thật (2.1, hạn 01/11)

- Bảng của Quang cho giờ làm theo văn phòng (có ngày hiệu lực), ngày lễ theo văn phòng, dải IP (CIDR) theo văn phòng;
  màn hình `/office-calendar` (Admin, HR).
- Bản thật kiểm tra IP theo dải CIDR đã khai, vẫn không phân giải DNS.
- `MockOfficeCalendarService` chuyển sang `src/test` hoặc xóa **trong cùng PR** (tránh hai bean cùng loại).
