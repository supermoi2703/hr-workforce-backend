# Module `approval`: bộ máy phê duyệt dùng chung

`06` A3: **một** cơ chế duyệt cho mọi loại yêu cầu (đơn nghỉ, WFH, đổi giờ làm, giải trình, phân bổ dự án, điều chuyển, điều chỉnh lương). Module nghiệp vụ **không tự làm luồng duyệt**.

Việc chia như sau:
- Module nghiệp vụ khai báo **các bước**.
- Bộ máy **tìm người duyệt**, giữ trạng thái và dòng thời gian.
- Khi có kết quả, bộ máy gọi lại module qua `ApprovalHandler`.

> **Trạng thái: bản thật.** Máy trạng thái (S3): gửi, duyệt / từ chối từng bước, rút, khóa, event, dòng thời gian.
> Tìm quản lý trực tiếp / trưởng phòng theo **sơ đồ tổ chức thật** qua `ApprovalOrgDirectory` (module organization của Quang, bỏ qua người đang vắng dài). Danh sách đơn của HR lọc theo phạm vi dữ liệu (1.2).

```
approval/
├── enums/        ApprovalType, ApprovalStatus, StepStatus, ApproverRule, ApprovalMode,
│                 ApproverDecision, ApproverAssignment, HistoryAction
├── entity/       ApprovalRequest, ApprovalStep, ApprovalStepApprover, ApprovalWatcher, ApprovalHistory (@Immutable)
├── repository/   ... + ApprovalSpecifications (inbox / mine / all)
├── spi/          ApprovalHandler, ApprovalOutcome   ← module nghiệp vụ implement
│                 OrgDirectory                       ← cấp trên trong tổ chức (bản cài đặt: organization.ApprovalOrgDirectory)
├── service/      ApprovalService       ← module khác gọi (submit, findActiveOrLatest, withdrawByModule)
│                 ApproverResolver      ← tìm người + chuỗi đẩy lên
│                 ApprovalQueryService  ← inbox, mine, all, detail + quyền xem
│                 ApprovalHandlerRegistry
├── event/        ApprovalStepStartedEvent, ApprovalCompletedEvent (AFTER_COMMIT), ApprovalEventLogger
├── controller/   ApprovalController    /api/approvals
├── mapper/, dto/
```

## 1. Mô hình dữ liệu

```mermaid
erDiagram
    approval_requests ||--|{ approval_steps : "request_id"
    approval_steps ||--o{ approval_step_approvers : "step_id"
    approval_requests ||--o{ approval_watchers : "request_id"
    approval_requests ||--o{ approval_history : "request_id"
    users ||--o{ approval_requests : "requester_user_id"
    employees |o--o{ approval_requests : "requester_employee_id"
    users ||--o{ approval_step_approvers : "approver_user_id"
    users ||--o{ approval_watchers : "user_id"

    approval_requests {
        uuid id PK
        varchar type "LEAVE, ALLOCATION..."
        uuid ref_id "id bản ghi ở module gốc"
        uuid requester_user_id FK
        uuid requester_employee_id FK
        uuid office_id "snapshot lúc gửi"
        varchar title "snapshot cho inbox"
        varchar summary
        varchar status "PENDING APPROVED REJECTED WITHDRAWN"
        int current_step_no
        timestamptz submitted_at
        timestamptz completed_at
    }
    approval_steps {
        uuid id PK
        int step_no
        varchar name
        varchar rule "DIRECT_MANAGER DEPARTMENT_HEAD OFFICE_HR SPECIFIC"
        varchar mode "ALL ANY"
        boolean requester_counts_as_approval
        uuid_array specific_employee_ids
        varchar status "WAITING IN_PROGRESS APPROVED REJECTED CANCELLED"
    }
    approval_step_approvers {
        uuid id PK
        uuid approver_user_id FK
        uuid approver_employee_id
        varchar decision "PENDING APPROVED REJECTED NOT_REQUIRED"
        varchar assignment "RULE ESCALATED_* REQUESTER_PRE_APPROVED"
        varchar comment
    }
    approval_history {
        uuid id PK
        int step_no
        varchar action
        uuid actor_user_id "null = hệ thống"
        jsonb metadata
    }
```

- **Mỗi bản ghi gốc chỉ có một yêu cầu đang chờ.** Index unique `(type, ref_id) WHERE status = 'PENDING'`. Gửi trùng thì nhận `409 APPROVAL_ALREADY_ACTIVE`.
- **Người duyệt lưu bằng `user_id`**, vì họ hành động qua tài khoản và Admin có thể không có hồ sơ nhân viên.
- **Người duyệt được chốt lúc bước bắt đầu.** Đổi tổ chức sau đó không làm thay đổi đơn đang chờ.
- **`approval_history` chỉ ghi thêm.** Đây là dòng thời gian hiện cho người tạo.

## 2. Vòng đời

```mermaid
stateDiagram-v2
    [*] --> PENDING : submit (bắt đầu bước 1)
    PENDING --> PENDING : duyệt, bước chưa đủ / sang bước kế
    PENDING --> APPROVED : bước cuối đủ → handler.onApproved
    PENDING --> REJECTED : MỘT người từ chối → handler.onRejected
    PENDING --> WITHDRAWN : người tạo / module gốc rút → handler.onWithdrawn
```

- **Các bước chạy tuần tự.** Bước sau chỉ bắt đầu khi bước trước đã đủ.
- **`ANY`:** một người duyệt là đủ, những người còn lại chuyển `NOT_REQUIRED`. **`ALL`:** cần đủ mọi người.
- **Từ chối** ở bất kỳ bước nào → cả yêu cầu `REJECTED`, các bước sau chuyển `CANCELLED`. **Từ chối bắt buộc có lý do.**
- **Không sửa đơn đang chờ.** Muốn sửa thì rút rồi gửi lại.
- **Hủy đơn đã duyệt** là một yêu cầu **mới** (ví dụ `LEAVE_CANCEL`), không sửa yêu cầu cũ.
- **Đồng thời:** mọi quyết định khóa dòng `approval_requests` (`SELECT … FOR UPDATE`). Hai người bấm duyệt cùng lúc sẽ chạy lần lượt, nên yêu cầu chỉ kết thúc một lần, handler và event cũng chỉ chạy một lần.
- **Bấm hai lần** → `409 APPROVAL_ALREADY_DECIDED`.

## 3. Tìm người duyệt và không bao giờ tự duyệt

| Quy tắc | Người duyệt |
|---|---|
| `SPECIFIC` | Tài khoản ACTIVE của các nhân viên truyền vào |
| `OFFICE_HR` | User role HR, ACTIVE, có hồ sơ ở **văn phòng của người tạo** (gồm cả người mang thêm `HR_COMPANY`) |
| `DIRECT_MANAGER` | Quản lý trực tiếp theo sơ đồ tổ chức: trưởng team → trưởng phòng → giám đốc (Ban Giám đốc). Người đang vắng dài (`ON_LEAVE`, `ONBOARDING`) được thay bằng cấp trên của họ |
| `DEPARTMENT_HEAD` | Trưởng phòng (vắng dài thì cấp trên của trưởng phòng); rỗng nếu chính người tạo là trưởng phòng |

**Người tạo nằm trong bước duyệt:**
- **Mặc định:** bỏ người tạo ra. Nếu bước là `ALL`, hoặc không còn ai, thì **chỗ của họ được thay bằng cấp trên** (`ESCALATED_REQUESTER_IS_APPROVER`).
- **Bước khai báo `requesterCountsAsApproval`:** người tạo được ghi là `APPROVED` sẵn (`REQUESTER_PRE_APPROVED`). Chỉ dùng khi việc tạo yêu cầu đã là sự đồng ý của người đó, ví dụ PM tạo đề xuất phân bổ cho dự án của mình.

**Quy tắc không tìm được ai** → đẩy lên (`ESCALATED_NO_APPROVER`).

**Chuỗi đẩy lên:** quản lý của người tạo → trưởng phòng → HR cùng văn phòng → HR toàn công ty → ADMIN.
- Luôn bỏ qua người tạo và những người đã có trong bước.
- Lấy **mức đầu tiên có người**. Nếu mức đó có nhiều người thì tất cả cùng nhận, và **một người duyệt là đủ** (cả nhóm tính là một chỗ, kể cả trong bước `ALL`).
- Mỗi lần đẩy lên ghi `ESCALATED` vào dòng thời gian, kèm `reason` và `approverUserIds`.

| Tình huống | Ai duyệt |
|---|---|
| HR Đà Nẵng tự xin nghỉ (bước `OFFICE_HR`) | HR Đà Nẵng khác. Không còn ai thì HR văn phòng khác. Không còn HR nào thì ADMIN |
| PM tạo phân bổ, bước `ALL` gồm [trưởng phòng, PM], **không** khai báo | Trưởng phòng + cấp trên của PM (quản lý trực tiếp của PM) |
| Như trên, **có** khai báo `requesterCountsAsApproval` | Chỉ trưởng phòng (PM được ghi là đã đồng ý) |
| Admin không có hồ sơ gửi yêu cầu | HR toàn công ty |

> **Giám đốc:** không có "giám đốc văn phòng". Cấp cao nhất là trưởng **Ban Giám đốc** (phòng có `departments.is_executive`): là quản lý trực tiếp của các trưởng phòng, nên đơn của trưởng phòng tới giám đốc (`docs/de-xuat/to-chuc-va-luat-duyet.md` mục 1).

## 4. Dùng ở module nghiệp vụ

**Gửi yêu cầu**: gọi trong **cùng transaction** lưu bản ghi gốc (`MANDATORY`). Gọi ngoài transaction sẽ báo lỗi.

```java
@Service
@RequiredArgsConstructor
class LeaveRequestService {
    private final ApprovalService approvalService;
    private final PolicySettings policySettings;

    @Transactional
    public LeaveRequest create(CreateLeaveRequest cmd) {
        LeaveRequest leave = leaveRepository.save(...);           // tạm giữ phép ở đây
        List<StepSpec> steps = new ArrayList<>(List.of(StepSpec.of("Quản lý trực tiếp", ApproverRule.DIRECT_MANAGER)));
        int hrFrom = policySettings.getInt("approval.leave_hr_step_min_days", officeId, leave.getStartDate());
        if (leave.getDays() >= hrFrom) {
            steps.add(StepSpec.of("HR văn phòng", ApproverRule.OFFICE_HR));
        }
        approvalService.submit(new SubmitApproval(ApprovalType.LEAVE, leave.getId(),
                "Nghỉ phép %s ngày (%s - %s)".formatted(...), cmd.reason(), steps, pmEmployeeIds /* watcher */));
        return leave;
    }
}
```

**Phân bổ dự án (Quang 3.4):** trưởng phòng và PM cùng duyệt. PM tạo đề xuất thì coi như PM đã đồng ý.
```java
StepSpec.specific("Trưởng phòng + PM", ApprovalMode.ALL, List.of(departmentHeadId, pmEmployeeId))
        .withRequesterApproval()
```

**Áp kết quả**: implement `ApprovalHandler` (mỗi loại có đúng một handler).
```java
@Component
class LeaveApprovalHandler implements ApprovalHandler {
    public ApprovalType type() { return ApprovalType.LEAVE; }
    public void onApproved(ApprovalOutcome o) { /* trừ phép, tính lại công */ }
    public void onRejected(ApprovalOutcome o) { /* trả phép tạm giữ */ }
    public void onWithdrawn(ApprovalOutcome o) { /* trả phép tạm giữ */ }
}
```
- Handler chạy **trong cùng transaction** với lần duyệt cuối. Ném exception (ví dụ không đủ phép) thì **cả quyết định quay lại** và yêu cầu vẫn `PENDING`.
- **Không gửi email trong handler.** Thông báo nghe `ApprovalStepStartedEvent` / `ApprovalCompletedEvent` bằng `@TransactionalEventListener(AFTER_COMMIT)` + `@Async`.
- Loại chưa có handler → `submit` báo `IllegalStateException`. Hai handler cùng loại → app không khởi động.

**Hàm khác:**
- `findActiveOrLatest(type, refId)`: trạng thái yêu cầu của một bản ghi, dùng để hiện ở màn hình của module.
- `withdrawByModule(type, refId, reason)`: module tự rút khi bản ghi gốc bị hủy. Chạy trong transaction của module, không kiểm tra quyền.

**Khi nghỉ đột xuất được duyệt sau** (bù đơn): quy tắc "xin trước N ngày" / "xin bù tối đa N ngày" là của module leave (đọc từ `PolicySettings`), không thuộc bộ máy này. Việc xóa phạt đi muộn / vắng do module chấm công tính lại trong `onApproved`.

## 5. API `/api/approvals`

| Method | Đường dẫn | Ai | Ghi chú |
|---|---|---|---|
| GET | `/inbox?type=` | Đăng nhập | Yêu cầu chờ **tôi** quyết định ở bước hiện tại |
| GET | `/mine?status=&type=` | Đăng nhập | Yêu cầu tôi đã gửi |
| GET | `?type=&status=&officeId=` | `approval:read-all` | Mọi yêu cầu trong phạm vi dữ liệu (HR văn phòng: văn phòng mình) |
| GET | `/{id}` | Người liên quan | Các bước, người duyệt, quyết định, dòng thời gian |
| POST | `/{id}/approve` | Người duyệt bước hiện tại | Body `{"comment": "..."}` không bắt buộc |
| POST | `/{id}/reject` | Người duyệt bước hiện tại | Body `{"comment": "..."}` **bắt buộc** |
| POST | `/{id}/withdraw` | Người tạo | Body `{"reason": "..."}` không bắt buộc |

- Danh sách hỗ trợ `page`, `size`, `sort`. Mặc định `submittedAt,desc`.
- **Tên người** (để giao diện không phải tra theo id): `requesterName` (danh sách, chi tiết, kết quả duyệt / từ chối / rút),
  `approvers[].displayName` và `timeline[].actorName` (chi tiết). Lấy từ `users.display_name` qua
  `UserDirectoryService.displayNames`, **một truy vấn** cho cả trang / cả chi tiết, kể cả tài khoản đã khóa. `null` khi
  không tra được; `actorName` luôn `null` khi `actorUserId` là `null` (việc của hệ thống). Kết quả `submit()` trả cho
  module gốc không kèm tên.
- **Ai được xem một yêu cầu:** người tạo, người duyệt ở bất kỳ bước nào, người theo dõi, người có `approval:read-all` **trong phạm vi dữ liệu của mình** (tính theo người tạo đơn): HR văn phòng thấy đơn của người cùng văn phòng; HR toàn công ty (`HR_COMPANY`) và ADMIN thấy mọi đơn. Người khác nhận `404 APPROVAL_NOT_FOUND`, không trả 403, để không lộ là yêu cầu có tồn tại.
- **Tạo yêu cầu không có API chung.** Module gốc gọi `submit()` trong API của nó.

| Mã lỗi | HTTP | Khi nào |
|---|---|---|
| `APPROVAL_NOT_FOUND` | 404 | Không tồn tại hoặc không được xem |
| `NOT_CURRENT_APPROVER` | 403 | Xem được nhưng không phải người duyệt của bước hiện tại |
| `APPROVAL_ALREADY_DECIDED` | 409 | Đã quyết định rồi (bấm 2 lần) |
| `APPROVAL_NOT_PENDING` | 409 | Yêu cầu đã kết thúc / đã rút |
| `APPROVAL_ALREADY_ACTIVE` | 409 | Bản ghi đã có yêu cầu đang chờ |
| `FORBIDDEN` | 403 | Rút yêu cầu của người khác |

**Audit** (nhóm `WORKFLOW`, giữ 365 ngày, đổi qua `app.audit.retention.workflow`): `APPROVAL_SUBMITTED`, `APPROVAL_APPROVED`, `APPROVAL_REJECTED`, `APPROVAL_WITHDRAWN`. Từng quyết định của từng bước nằm ở `approval_history`.

## 6. Ngoài phạm vi (chưa làm)

- Ủy quyền duyệt khi người duyệt nghỉ, và tự đẩy lên khi quá hạn chưa duyệt.
- Gửi thông báo / email và bảng `notifications` (Quang, 1.7). S3 chỉ phát event và ghi log.
- Người duyệt bị khóa tài khoản sau khi đã được giao: đơn vẫn chờ người đó. Cần cơ chế giao lại khi làm ủy quyền.

## 7. Test

| Test | Kiểm tra |
|---|---|
| `ApprovalServiceIntegrationTest` | 7 kịch bản: một bước; nhiều bước tuần tự; `ALL` cần đủ người (và `ANY` chỉ cần một); một người từ chối là từ chối cả yêu cầu; bước rỗng → HR văn phòng; rút đơn. Kèm các ràng buộc: gửi trùng, bấm 2 lần, quyền duyệt, loại chưa có handler, người theo dõi |
| `ApprovalConcurrencyIntegrationTest` | (6) Hai người duyệt đồng thời: `ALL` thì cả hai quyết định đều được giữ, `ANY` thì một thắng một nhận 409. Handler và event chỉ chạy một lần. Handler ném lỗi → cả quyết định quay lại. `submit` ngoài transaction → lỗi |
| `ApproverEscalationIntegrationTest` | Không tự duyệt; chuỗi đẩy lên tới HR văn phòng khác / ADMIN; nhóm đẩy lên tính là một chỗ; `requesterCountsAsApproval` |
| `ApprovalControllerIntegrationTest` | Inbox, mine, detail; người ngoài nhận 404; `read-all` theo phạm vi (HR văn phòng khác không thấy, `HR_COMPANY` thấy); từ chối thiếu lý do → 400; rút đơn |

- Test dùng `RecordingApprovalHandler` (loại `SALARY_ADJUSTMENT`, chỉ có trong test) và `TestApprovalPeople` (tạo người + đăng nhập giả lập).
- Khi có handler thật cho `SALARY_ADJUSTMENT`, đổi `RecordingApprovalHandler.TYPE` sang loại chưa có handler.

**Thử bằng tay:** hiện chưa có module nghiệp vụ nào gọi `submit`, nên chưa tạo được yêu cầu qua Postman. Khi module leave (Trường) có `POST /api/leave-requests`:
1. Đăng nhập người duyệt → `GET /api/approvals/inbox`.
2. Gọi `POST /api/approvals/{id}/approve`.
3. Người tạo gọi `GET /api/approvals/{id}` để xem dòng thời gian.
4. Admin gọi `GET /api/audit-logs?action=APPROVAL_APPROVED`.
