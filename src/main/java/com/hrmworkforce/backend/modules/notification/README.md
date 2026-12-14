# Module `notification` — Thông báo trong ứng dụng (1.7)

Người sở hữu: Quang. Đặc tả: `docs/06` C9. Bảng: `notifications` (ERD ở `docs/07`, mục A3).

Module trả lời câu hỏi **"có gì mới liên quan tới tôi?"**: chuông trên header của frontend. Module **không** gửi email.

> **Trạng thái (12/11):** bảng, API, nghe event của bộ máy duyệt / kỹ năng / dự án, job hợp đồng sắp hết hạn, job nhắc quên check-out, job dọn,
> kênh realtime WebSocket (STOMP).

## 1. Cấu trúc

```
notification/
├── enums/NotificationType         loại thông báo (frontend dịch theo loại)
├── entity/Notification, repository/NotificationRepository
├── service/NotificationService    ← PUBLIC cho mọi module: notifyUsers / notifyEmployees
├── service/NotificationQueryService  chuông của người đang đăng nhập: xem, đếm, đánh dấu đã đọc
├── service/NotificationParams     ghép tham số (nhận null)
├── listener/                      Approval-, Skill-, ProjectNotificationListener
├── job/                           ContractExpiryReminderJob, MissingCheckoutReminderJob (08:00), NotificationCleanupJob (03:45)
├── realtime/                      WebSocketConfig (/ws), StompAuthInterceptor, StompSubscriptionGuard, NotificationPushListener
├── event/NotificationsCreatedEvent
└── controller/NotificationController   /api/notifications
```

## 2. Loại thông báo, người nhận

Lưu **loại + tham số** (`params` jsonb), không lưu câu đã dịch: frontend ghép câu theo ngôn ngữ người xem
(`Notifications.types.<TYPE>` ở `messages/*.json`).

| Loại | Từ đâu | Người nhận | Tham số | Link |
|---|---|---|---|---|
| `APPROVAL_PENDING` | `ApprovalStepStartedEvent` | người duyệt của bước | requestId, approvalType, title | `/approvals/{id}` |
| `APPROVAL_REASSIGNED` | `ApprovalReassignedEvent` | người duyệt mới | như trên | như trên |
| `APPROVAL_COMPLETED` | `ApprovalCompletedEvent` | người tạo + người theo dõi, **trừ người vừa thao tác** | + status, comment | như trên |
| `SKILL_DECLARED` | `EmployeeSkillDeclaredEvent` | **một nhóm**, theo chuỗi dự phòng: quản lý trực tiếp (`OrgQueryService.managerOf`); không có quản lý thì HR văn phòng (`hrOf`); văn phòng chưa có HR thì HR toàn công ty (role `HR_COMPANY`). Không gồm người khai. Có quản lý mà tài khoản bị khóa thì không chuyển sang HR | employeeId, employeeName, skillCode, level | `/skills?tab=pending` |
| `SKILL_CONFIRMED` | `EmployeeSkillConfirmedEvent` | nhân viên (trừ khi tự mình) | skillCode, selfLevel, confirmedLevel, note | `/skills?tab=mine` |
| `ALLOCATION_ENDED` | `AllocationChangedEvent` có `ended = true` | người được phân bổ | projectCode, lastDay | `/projects/{code}?tab=members` |
| `PROJECT_MANAGER_ASSIGNED` / `_REMOVED` | `ProjectManagerChangedEvent` | PM mới / PM cũ | projectCode, effectiveFrom | `/projects/{code}` |
| `CONTRACT_EXPIRING` | job 08:00 | HR văn phòng (`OrgQueryService.hrOf`) | contractId, employeeId, employeeName, contractNumber, endDate | `/contracts` |
| `MISSING_CHECKOUT` | job 08:00 | nhân viên còn dòng công chưa kết thúc trong 7 ngày gần nhất (trừ hôm nay) | workDate | `/timesheets` |
| `TIMESHEET_DISPUTE_SENT` | Nhân viên gửi thắc mắc bảng công | HR cùng văn phòng, trừ người gửi. Khi không còn người nhận ở văn phòng, báo tài khoản đang hoạt động có role `HR_COMPANY`, trừ người gửi | employeeName, month | `/timesheets/periods?month=yyyy-MM` |
| `TIMESHEET_DISPUTE_HANDLED` | HR trả lời thắc mắc bảng công | tài khoản đang hoạt động của nhân viên gửi thắc mắc | month | `/timesheets?month=yyyy-MM` |
| `TIMESHEET_OFFICE_REOPENED` | HR toàn công ty trả lại công văn phòng | Tài khoản HR đang hoạt động ở văn phòng đó | officeName, month, reason | `/timesheets/periods?month=yyyy-MM` |
| `TIMESHEET_OFFICES_CLOSED` | Văn phòng cuối cùng chốt công | Tài khoản `HR_COMPANY` đang hoạt động | month | `/timesheets/periods?month=yyyy-MM` |
| `ANNOUNCEMENT_PUBLISHED` | `AnnouncementPublishedEvent` | người xem được bài, đúng luật của bảng tin: `COMPANY` mọi nhân viên, `OFFICE` cùng văn phòng, `DEPARTMENT` cùng phòng ban; **trừ người đăng** | announcementId, title | `/announcements/{id}` |
| `WORKLOG_DELETED` | `WorklogDeletedEvent` (`WorklogListeners`, module `worklog`) | người log, khi người quản lý việc (PM, trưởng phòng chủ quản, giám đốc, Admin) xoá log của họ; tự xoá thì không báo | taskKey, workDate, minutes, deletedByName | `/projects/{code}?tab=list&task={key}` |
| `FACE_ENROLLED` | `FaceEnrollmentService.enroll` (đăng ký hoặc đăng ký lại khuôn mặt) | tài khoản đang hoạt động của chính nhân viên, **trừ người đang thao tác**; chưa có tài khoản thì không báo. Khóa chống trùng gồm `enrolledAt` nên đăng ký lại vẫn được báo | photoCount | `/attendance/face-consent` |

Quy tắc đáng nhớ:

- **Không báo cho người vừa thao tác.** Tự rút đơn của mình thì không nhận "đơn đã rút". Module rút hộ (đổi PM, đóng dự
  án, nghỉ việc, đổi ngày nghỉ…) thì người tạo **vẫn** được báo. Vì vậy `ApprovalCompletedEvent` có thêm
  `actorUserId` và `comment` (lý do từ chối / rút).
- **Phân bổ bắt đầu / đổi mức không có thông báo riêng.** Việc đó luôn qua duyệt; người được phân bổ và quản lý trực
  tiếp là người theo dõi nên đã nhận `APPROVAL_COMPLETED`. Chỉ kết thúc phân bổ (không qua duyệt) mới báo riêng.
- Điều chuyển (1.9), nghỉ phép, WFH, đổi ca: đều qua bộ máy duyệt nên đã có `APPROVAL_*`, không nghe event riêng.
- Chỉ tài khoản **đang hoạt động** mới nhận (`notifyEmployees` đổi employeeId → userId qua
  `UserDirectoryService.activeAccountsOfEmployees`).

## 3. Cách nghe event, độ an toàn

Mọi listener: `@TransactionalEventListener(AFTER_COMMIT)` + `@Transactional(REQUIRES_NEW)` + try/catch chỉ ghi log
(giống `TimesheetLeaveListener`). Nghĩa là:

- Thông báo chỉ được tạo khi nghiệp vụ **đã commit**; nghiệp vụ quay lại thì không có thông báo.
- Lỗi khi tạo thông báo **không bao giờ** làm hỏng nghiệp vụ.
- Không `@Async`, test cũng đơn giản. Không có `dedupKey` thì mọi người nhận ghi bằng **một lô JDBC** (bài toàn công ty,
  phát hành phiếu lương: khoảng 1.000 dòng); có `dedupKey` thì ghi từng dòng để biết dòng nào bị bỏ vì trùng.

Module khác gọi `NotificationService` **trong transaction của mình** thì thông báo lưu / quay lại cùng nghiệp vụ.

## 4. Realtime (WebSocket / STOMP)

- Socket chỉ báo **"có thông báo mới" + số chưa đọc** (`{unreadCount}`); nội dung vẫn lấy qua REST. Mất kết nối chỉ
  làm chuông chậm hơn, không mất thông báo (đã nằm trong DB). Frontend vẫn hỏi lại theo chu kỳ để dự phòng.
- Endpoint `/ws` (WebSocket thuần, không SockJS). Trình duyệt không gửi được header khi bắt tay nên handshake để mở ở
  `SecurityConfig`; xác thực ở frame `CONNECT` bằng header `Authorization: Bearer <access token>`, kiểm y như REST.
- Client chỉ được `SUBSCRIBE /user/queue/notifications`, không được `SEND`. Đích khác → server trả ERROR, đóng phiên.
- Module khác mở thêm kênh bằng cách cài `StompSubscriptionGuard` (`supports(đích)`, `allowed(user, đích)`); không guard nào
  cho phép thì từ chối như trên. Broker có thêm tiền tố `/topic` cho loại kênh này. Hiện có một kênh:
  `/topic/projects/{id}/board` (bảng việc, module project, xem `project/README.md` mục 7.8).
- Chỉ nhận Origin trong `app.cors.allowed-origins`. Frontend nối **thẳng** tới backend (biến `NEXT_PUBLIC_WS_URL`),
  vì Vercel không chuyển tiếp WebSocket.
- Heartbeat 25 giây hai chiều để proxy (Render) không cắt kết nối đang im.
- Chỉ đẩy (và đếm chưa đọc) cho người **đang có phiên** (`SimpUserRegistry`). Người offline không tốn truy vấn; lần mở
  chuông sau tải lại qua REST. Bài bảng tin toàn công ty (khoảng 1.000 người nhận) nhờ vậy không đếm 1.000 lần.
- **Giới hạn:**
  - Broker trong bộ nhớ, đủ cho **một** instance. Chạy nhiều instance thì phải chuyển sang broker relay / Redis.
  - Token chỉ kiểm lúc nối: tài khoản bị khóa vẫn nhận số đếm tới khi rớt kết nối (dữ liệu vẫn qua REST đã kiểm
    quyền).

## 5. API và cách module khác dùng

| Method | Path | Ghi chú |
|---|---|---|
| GET | `/api/notifications?unreadOnly=false&page=0&size=20` | mới nhất trước (bỏ qua `sort`) |
| GET | `/api/notifications/unread-count` | `{count}` |
| POST | `/api/notifications/{id}/read` | 204; bấm lại vẫn 204; của người khác → 404 |
| POST | `/api/notifications/read-all` | 204 |

Ai đăng nhập cũng dùng được, chỉ thấy của mình.

Module khác gửi thông báo:

```java
notificationService.notifyEmployees(NotificationType.PAYSLIP_PUBLISHED, List.of(employeeId),
        NotificationParams.of("period", "2026-11"), "/payslips/2026-11");
// Job nhắc theo lịch: thêm dedupKey để chạy lại không gửi trùng
notificationService.notifyUsers(type, userIds, params, link, "PAYSLIP_PUBLISHED:" + payslipId);
```

Thêm loại mới: thêm vào `NotificationType` (kèm javadoc tham số), thêm câu `Notifications.types.<TYPE>` ở **cả**
`messages/en.json` và `messages/vi.json` của frontend, thêm dòng vào bảng mục 2.

## 6. Chưa làm / cần chốt

- **Nhắc quên check-out (`MISSING_CHECKOUT`):** đã làm. Module không đọc bảng `timesheet_days`; dùng hàm public
  `TimesheetQueryService.missingCheckouts(day)` (đã có, tính cả dòng hôm qua còn `IN_PROGRESS`). Job
  `MissingCheckoutReminderJob` chạy 08:00 (`app.notification.missing-checkout-cron`), duyệt N ngày gần nhất tính từ hôm qua lùi
  về trước (`app.notification.missing-checkout-lookback-days`, mặc định 7, khớp hạn giải trình 7 ngày); với mỗi ngày gọi
  `missingCheckouts(ngày)` rồi gửi `MISSING_CHECKOUT` (workDate của ngày đó) với dedupKey `MISSING_CHECKOUT:<ngày>`. Vì vậy sáng thứ Hai
  vẫn nhắc được thứ Sáu; mỗi người chỉ nhận một thông báo cho mỗi ngày thiếu giờ ra dù job chạy nhiều lần; ngày cũ hơn N ngày, hôm nay và
  tương lai không nhắc. Server ngủ lúc 08:00 thì lượt sau tự bù trong cửa sổ N ngày.
- **Luật tự đặt, chờ nhóm chốt:** giờ nhắc 08:00; giữ thông báo đã đọc 90 ngày (`app.notification.read-retention`);
  hợp đồng sắp hết hạn báo HR văn phòng, mỗi hợp đồng một lần.
- Thông báo `APPROVAL_PENDING` không tự mất khi người khác đã duyệt (bước ANY) hay đơn bị rút; bấm vào thì trang đơn
  hiện trạng thái thật.
- Gửi email.
- **Bảng tin:** admin không có hồ sơ nhân viên không nhận thông báo bài toàn công ty (người nhận lấy theo hồ sơ
  nhân viên, như luật xem bài).

## 7. Test

| Lớp | Nội dung |
|---|---|
| `NotificationIntegrationTest` | Event → thông báo (người nhận, tham số, link); nghiệp vụ quay lại thì không có thông báo; không báo người vừa thao tác; chống trùng; dọn; API chỉ thấy của mình, 404 khi đụng của người khác, cần đăng nhập |
| `NotificationWebSocketIntegrationTest` | Server cổng thật: nối có / không có token, chỉ nhận tín hiệu của mình, đích khác bị đóng phiên. Context riêng (`RANDOM_PORT`), giữ đúng một lớp |
