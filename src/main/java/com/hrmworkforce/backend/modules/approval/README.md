# Module `approval`: bộ máy phê duyệt dùng chung

`06` A3: **một** cơ chế duyệt cho mọi loại yêu cầu (đơn nghỉ, WFH, đổi giờ làm, giải trình, phân bổ dự án, điều chuyển, điều chỉnh lương). Module nghiệp vụ **không tự làm luồng duyệt**.

Việc chia như sau:
- Module nghiệp vụ khai báo **các bước**.
- Bộ máy **tìm người duyệt**, giữ trạng thái và dòng thời gian.
- Khi có kết quả, bộ máy gọi lại module qua `ApprovalHandler`.

> **Trạng thái: bản thật.** Máy trạng thái (S3): gửi, duyệt / từ chối từng bước, rút, khóa, event, dòng thời gian.
> Tìm quản lý trực tiếp / trưởng phòng theo **sơ đồ tổ chức thật** qua `ApprovalOrgDirectory` (module organization của Quang, bỏ qua người đang vắng dài). Danh sách đơn của HR lọc theo phạm vi dữ liệu (1.2).
> 1.6.1: người duyệt tính theo **người được đề xuất** (`subjectEmployeeId`), bước `ALL` không bỏ ghế, luật PM kiêm trưởng phòng (mục 3), tự giao lại khi người duyệt bị khóa / thôi làm trưởng (mục 3.1).

```
approval/
├── enums/        ApprovalType, ApprovalStatus, StepStatus, ApproverRule, ApprovalMode,
│                 ApproverDecision, ApproverAssignment, HistoryAction
├── entity/       ApprovalRequest, ApprovalStep, ApprovalStepApprover, ApprovalWatcher, ApprovalHistory (@Immutable)
├── repository/   ... + ApprovalSpecifications (inbox / mine / all)
├── spi/          ApprovalHandler, ApprovalOutcome   ← module nghiệp vụ implement
│                 OrgDirectory                       ← cấp trên trong tổ chức (bản cài đặt: organization.ApprovalOrgDirectory)
├── listener/     ApprovalReassignListener ← khóa tài khoản / đổi trưởng đơn vị → giao lại bước đang chờ
├── service/      ApprovalService       ← module khác gọi (submit, findActiveOrLatest, withdrawByModule)
│                 ApproverResolver      ← tìm người + chuỗi đẩy lên
│                 ApprovalQueryService  ← inbox, mine, all, detail + quyền xem
│                 ApprovalHandlerRegistry
├── event/        ApprovalStepStartedEvent, ApprovalReassignedEvent, ApprovalCompletedEvent (AFTER_COMMIT), ApprovalEventLogger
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
    employees |o--o{ approval_requests : "subject_employee_id"
    users ||--o{ approval_step_approvers : "approver_user_id"
    users ||--o{ approval_watchers : "user_id"

    approval_requests {
        uuid id PK
        varchar type "LEAVE, ALLOCATION..."
        uuid ref_id "id bản ghi ở module gốc"
        uuid requester_user_id FK
        uuid requester_employee_id FK
        uuid subject_employee_id FK "người được đề xuất"
        uuid office_id "văn phòng người được đề xuất lúc gửi"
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
        varchar assignment "RULE ESCALATED_REQUESTER/SUBJECT_IS_APPROVER ESCALATED_NO_APPROVER REQUESTER_PRE_APPROVED"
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
- **Người duyệt được chốt lúc bước bắt đầu.** Đổi tổ chức sau đó không làm thay đổi đơn đang chờ, trừ khi người đã giao không còn duyệt được (mục 3.1).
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

**Người được đề xuất** (`subjectEmployeeId`): người mà đơn nói về. Ví dụ:
- PM Lan tạo đề xuất phân bổ An: người được đề xuất là An.
- HR tạo điều chuyển cho An: người được đề xuất là An.

Module không truyền thì người được đề xuất là người tạo, như đơn nghỉ hay đổi giờ. Các quy tắc và chuỗi đẩy lên **tính theo người được đề xuất**. Luật "không tự duyệt" vẫn so với người tạo.

| Quy tắc | Người duyệt |
|---|---|
| `SPECIFIC` | Tài khoản ACTIVE của các nhân viên truyền vào. **Mỗi id là một ghế** |
| `OFFICE_HR` | User role HR, ACTIVE, có hồ sơ ở **văn phòng của người được đề xuất** (gồm cả người mang thêm `HR_COMPANY`) |
| `DIRECT_MANAGER` | Quản lý trực tiếp của người được đề xuất theo sơ đồ tổ chức: trưởng team → trưởng phòng → giám đốc (Ban Giám đốc). Người đang vắng dài (`ON_LEAVE`, `ONBOARDING`) được thay bằng cấp trên của họ |
| `DEPARTMENT_HEAD` | Trưởng phòng của người được đề xuất (vắng dài thì cấp trên của trưởng phòng); rỗng nếu chính người đó là trưởng phòng |

**Người được đề xuất (khác người tạo) không bao giờ duyệt đơn về chính mình.** Ví dụ HR Mai được điều chuyển và bước là `OFFICE_HR`:
- Mai bị bỏ ra khỏi bước.
- Nếu bước là `ALL`, hoặc không còn ai, thì đẩy lên (`ESCALATED_SUBJECT_IS_APPROVER`).

**Người tạo nằm trong bước duyệt:**
- **Mặc định:** bỏ người tạo ra. Nếu bước là `ALL`, hoặc không còn ai, thì **chỗ của họ được thay bằng cấp trên** (`ESCALATED_REQUESTER_IS_APPROVER`).
- **Bước khai báo `requesterCountsAsApproval`:** người tạo được ghi là `APPROVED` sẵn (`REQUESTER_PRE_APPROVED`). Chỉ dùng khi việc tạo yêu cầu đã là sự đồng ý của người đó, ví dụ PM tạo đề xuất phân bổ cho dự án của mình.

**Quy tắc không tìm được ai** → đẩy lên (`ESCALATED_NO_APPROVER`).

**Không bỏ ghế:** bước `ALL` có ghế `SPECIFIC` không có tài khoản đang hoạt động thì đẩy lên (`ESCALATED_NO_APPROVER`), không âm thầm bỏ ghế đó. Ví dụ [trưởng phòng không có tài khoản, PM đã đồng ý sẵn] không được duyệt xong chỉ với PM. Bước `ANY` còn người là đủ.

**Một người giữ nhiều ghế** (luật PM kiêm trưởng phòng, `docs/de-xuat/to-chuc-va-luat-duyet.md` mục 4):

| Chi (trưởng phòng PTPM, PM dự án X) tạo đề xuất phân bổ… | Ghế `[trưởng phòng, PM]` + `withRequesterApproval()` | Kết quả |
|---|---|---|
| **An** (người khác) | `[Chi, Chi]` | **Cho qua:** Chi đồng ý sẵn cho cả hai ghế. Dòng `APPROVED` trên dòng thời gian có `seats: 2` |
| **Chính Chi** (`subjectEmployeeId` = Chi) | `[Chi, Chi]` | Đồng ý sẵn chỉ tính **một ghế** (phía dự án). Ghế phía nhân sự đẩy lên cấp trên của Chi, tức **giám đốc** |

**Chuỗi đẩy lên:** quản lý của người được đề xuất → trưởng phòng của họ → HR văn phòng của họ → HR toàn công ty → ADMIN.
- Luôn bỏ qua người tạo, người được đề xuất và những người đã có trong bước.
- Lấy **mức đầu tiên có người**. Nếu mức đó có nhiều người thì tất cả cùng nhận, và **một người duyệt là đủ** (cả nhóm tính là một chỗ, kể cả trong bước `ALL`).
- Mỗi lần đẩy lên ghi `ESCALATED` vào dòng thời gian, kèm `reason` và `approverUserIds`.

| Tình huống | Ai duyệt |
|---|---|
| HR Đà Nẵng tự xin nghỉ (bước `OFFICE_HR`) | HR Đà Nẵng khác. Không còn ai thì HR văn phòng khác. Không còn HR nào thì ADMIN |
| PM tạo phân bổ, bước `ALL` gồm [trưởng phòng, PM], **không** khai báo | Trưởng phòng + cấp trên của PM (quản lý trực tiếp của PM) |
| Như trên, **có** khai báo `requesterCountsAsApproval` | Chỉ trưởng phòng (PM được ghi là đã đồng ý) |
| Admin không có hồ sơ gửi yêu cầu | HR toàn công ty |
| Lan (PM, Đà Nẵng) tạo đề xuất cho An (Hà Nội), bước `OFFICE_HR` | HR Hà Nội (văn phòng của An) |
| HR tạo điều chuyển cho An, bước `DIRECT_MANAGER` | Trưởng team của An (không phải sếp của HR) |

> **Giám đốc:** không có "giám đốc văn phòng". Cấp cao nhất là trưởng **Ban Giám đốc** (phòng có `departments.is_executive`): là quản lý trực tiếp của các trưởng phòng, nên đơn của trưởng phòng tới giám đốc (`docs/de-xuat/to-chuc-va-luat-duyet.md` mục 1).

### 3.1. Giao lại tự động khi người duyệt không còn duyệt được (C12)

Bước đang chờ **giữ người đã giao**, để ổn định và dễ trả lời "vì sao Bình duyệt". Chỉ tính lại khi người đã giao không còn duyệt được:

| Khi nào | Event | Áp dụng cho bước |
|---|---|---|
| Tài khoản người duyệt bị khóa / vô hiệu hóa | `UserAccessRevokedEvent` (module user) | Mọi quy tắc, kể cả `SPECIFIC` |
| Người duyệt thôi làm trưởng phòng / trưởng team | `OrgUnitHeadChangedEvent` (module organization) | Quy tắc tổ chức. **Không** đụng bước `SPECIFIC`, vì người module chỉ định (ví dụ PM) vẫn giữ |
| Hồ sơ người duyệt chuyển `ON_LEAVE` (vắng dài) | `EmployeeStatusChangedEvent` (module employee, 1.4) | Như trên (quy tắc tổ chức, không đụng `SPECIFIC`). Lý do `EMPLOYEE_UNAVAILABLE` |
| Hồ sơ người duyệt chuyển `TERMINATED` | Tài khoản bị khóa → `UserAccessRevokedEvent` | Mọi quy tắc (như khóa tài khoản) |
| **Người được đề xuất** đổi đơn vị (điều chuyển có hiệu lực, 1.9) | `EmployeeTransferredEvent` (module employee) | Yêu cầu đang chờ **về người này** lấy văn phòng mới và tính lại bước đang chờ theo tổ chức mới. Lý do `SUBJECT_MOVED`. Không đụng bước `SPECIFIC` |
| **Người duyệt** được điều chuyển, không còn là quản lý hợp lệ (1.9) | Cũng `EmployeeTransferredEvent` | Như thôi làm trưởng đơn vị: lý do `UNIT_HEAD_CHANGED` |

**Cách tính lại:**
1. Tính lại danh sách người duyệt của bước theo tổ chức hiện tại.
2. Người cũ vẫn nằm trong danh sách (ví dụ còn làm trưởng đơn vị khác) → giữ nguyên.
3. Người cũ không còn trong danh sách:
   - Dòng của họ chuyển `NOT_REQUIRED`, những người mới được thêm vào bước.
   - Dòng thời gian ghi `REASSIGNED`, metadata `{reason: ACCOUNT_REVOKED | UNIT_HEAD_CHANGED | EMPLOYEE_UNAVAILABLE | SUBJECT_MOVED, fromUserIds, toUserIds}`.
   - Phát `ApprovalReassignedEvent` để gửi thông báo cho người mới.
4. **Ghế của người cũ không bị bỏ.** Bước `ALL` vẫn cần người thay ghế đó; bước `ANY` còn người khác đang chờ thì chỉ bỏ người cũ.
5. Người đã quyết định rồi thì không bị động tới.

**Thời điểm chạy:** listener chạy **đồng bộ, cùng transaction** với thao tác khóa tài khoản / đổi trưởng đơn vị, nên cả hai cùng commit hoặc cùng quay lại.

**Chưa làm:**
- Đơn vị trước đó trống trưởng nay có trưởng: đơn đang ở cấp trên vẫn giữ.
- Nút "giao lại" thủ công cho HR.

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

**Phân bổ dự án (Quang 3.4):** trưởng phòng và PM cùng duyệt. PM tạo đề xuất thì coi như PM đã đồng ý. Truyền **người được phân bổ** làm `subjectEmployeeId` (constructor 7 tham số), để chuỗi đẩy lên và HR văn phòng tính theo phía An.
```java
approvalService.submit(new SubmitApproval(ApprovalType.ALLOCATION, allocation.getId(), title, reason,
        List.of(StepSpec.specific("Trưởng phòng + PM", ApprovalMode.ALL, List.of(departmentHeadId, pmEmployeeId))
                .withRequesterApproval()),
        List.of(anEmployeeId),   // An theo dõi được đơn (không truyền thì An không xem được)
        anEmployeeId));          // người được đề xuất
```
- **Người được đề xuất không tự động xem được đơn.** Muốn cho họ xem thì truyền vào `watcherEmployeeIds`. Điều chuyển hay điều chỉnh lương thường không muốn lộ sớm.
- **Constructor 6 tham số cũ** vẫn dùng được: người được đề xuất là người tạo.
- `ApprovalSummary.subjectEmployeeId`, `officeId` và `ApprovalOutcome.subjectEmployeeId` cho biết đơn về ai.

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
- **Không gửi email trong handler.** Thông báo (module `notification`) nghe `ApprovalStepStartedEvent` / `ApprovalReassignedEvent` / `ApprovalCompletedEvent` bằng `@TransactionalEventListener(AFTER_COMMIT)` trong transaction riêng: lỗi thông báo không làm hỏng lần duyệt. `ApprovalCompletedEvent` mang `actorUserId` (không báo cho chính người vừa rút / quyết định) và `comment` (lý do).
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
| GET | `?type=&status=&officeId=` | `approval:read-all` | Mọi yêu cầu trong phạm vi dữ liệu: HR văn phòng thấy đơn do người văn phòng mình tạo **hoặc** về người văn phòng mình. `officeId` là văn phòng của người được đề xuất |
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
- **`subjectName`**: họ tên người được đề xuất (`employees.full_name` qua `EmployeeQueryService.findByIds`, một truy vấn
  cho cả trang), **chỉ khi** đơn về người khác người tạo (điều chuyển, phân bổ). Đơn của chính người tạo → `null`, vì
  giao diện đã có `requesterName`. Mốc `REASSIGNED` chỉ có `fromUserIds` / `toUserIds`: tên của họ nằm sẵn ở
  `approvers[].displayName` của bước đó (người cũ ở lại với `NOT_REQUIRED`, người mới được thêm vào).
- **Ai được xem một yêu cầu:** người tạo, người duyệt ở bất kỳ bước nào, người theo dõi, người có `approval:read-all` **trong phạm vi dữ liệu của mình** (tính theo người tạo hoặc người được đề xuất): HR văn phòng thấy đơn do người cùng văn phòng tạo hoặc về người cùng văn phòng; HR toàn công ty (`HR_COMPANY`) và ADMIN thấy mọi đơn. Người được đề xuất **không** tự động xem được. Người khác nhận `404 APPROVAL_NOT_FOUND`, không trả 403, để không lộ là yêu cầu có tồn tại.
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
- Gửi email. Thông báo trong ứng dụng đã có ở module `notification` (1.7); bộ máy chỉ phát event.
- Phần còn thiếu của giao lại tự động: xem mục 3.1.

## 7. Test

| Test | Kiểm tra |
|---|---|
| `ApprovalServiceIntegrationTest` | 7 kịch bản: một bước; nhiều bước tuần tự; `ALL` cần đủ người (và `ANY` chỉ cần một); một người từ chối là từ chối cả yêu cầu; bước rỗng → HR văn phòng; rút đơn. Kèm các ràng buộc: gửi trùng, bấm 2 lần, quyền duyệt, loại chưa có handler, người theo dõi |
| `ApprovalConcurrencyIntegrationTest` | (6) Hai người duyệt đồng thời: `ALL` thì cả hai quyết định đều được giữ, `ANY` thì một thắng một nhận 409. Handler và event chỉ chạy một lần. Handler ném lỗi → cả quyết định quay lại. `submit` ngoài transaction → lỗi |
| `ApproverEscalationIntegrationTest` | Không tự duyệt; chuỗi đẩy lên tới HR văn phòng khác / ADMIN; nhóm đẩy lên tính là một chỗ; `requesterCountsAsApproval` |
| `ApproverSubjectIntegrationTest` | Trên sơ đồ tổ chức thật (có Ban Giám đốc): người duyệt và chuỗi đẩy lên theo người được đề xuất (HR tạo cho An, đơn khác văn phòng); người được đề xuất không tự duyệt; `subjectEmployeeId` không tồn tại → lỗi; bước `ALL` không bỏ ghế; PM kiêm trưởng phòng: phân bổ người khác thì cho qua (`seats: 2`), phân bổ chính mình thì giám đốc duyệt; `read-all` theo người được đề xuất |
| `ApprovalReassignIntegrationTest` | Khóa tài khoản người duyệt (qua `UserAdminService.lock`) → giao lại lên chuỗi; bước `ANY` chỉ bỏ người bị khóa; bước `ALL` giữ ghế; người đã quyết định không bị động tới; đổi trưởng team (qua `OrgUnitHeadService`) → trưởng mới nhận; bước `SPECIFIC` giữ nguyên |
| `ApprovalControllerIntegrationTest` | Inbox, mine, detail; người ngoài nhận 404; `read-all` theo phạm vi (HR văn phòng khác không thấy, `HR_COMPANY` thấy); từ chối thiếu lý do → 400; rút đơn |

- Test dùng `RecordingApprovalHandler` (loại `SALARY_ADJUSTMENT`, chỉ có trong test) và `TestApprovalPeople` (tạo người + đăng nhập giả lập).
- Khi có handler thật cho `SALARY_ADJUSTMENT`, đổi `RecordingApprovalHandler.TYPE` sang loại chưa có handler.

**Thử bằng tay:** chạy `scripts/dev/demo-org.sql`, `demo-accounts.sql`, `demo-org-leads.sql` ở DB local.
1. `employee@demo.local` tạo đơn: `POST /api/leave-requests` hoặc `POST /api/shift-change-requests` (module của Trường).
2. `manager@demo.local` (trưởng team demo) → `GET /api/approvals/inbox`, rồi `POST /api/approvals/{id}/approve`.
3. Người tạo gọi `GET /api/approvals/{id}` để xem dòng thời gian.
4. **Giao lại:** tạo đơn mới, Admin khóa `manager@demo.local` (`POST /api/users/{id}/lock`). Đơn chuyển lên người kế tiếp trong chuỗi, và dòng thời gian có `REASSIGNED`.
5. Admin gọi `GET /api/audit-logs?action=APPROVAL_APPROVED`.
