# Phiếu việc D: API lương, duyệt, phát hành, phiếu của tôi, thắc mắc

Điều kiện đầu: PR #43 (`truongnd/feature/payroll-core`) đã merge vào main, hoặc làm trên nhánh con của nó. Đọc `docs/agent/README.md` và `docs/agent/STATE.md` trước.

## Nguồn đặc tả (đặc tả thắng khi mâu thuẫn)
`modules/payroll/README.md`, `docs/policies/payroll-formula.md`; ở máy Trường (ngoài repo) `D:\WorkSpace\DoAn\research_notes\`: `dac-ta-luong-v1.md` (mục 4 vòng đời, mục 5 phiếu PR-30..34, mục 6 quyền PR-40..43), `thiet-ke-giao-dien-luong.md` (màn M-L2..M-L8 và API đề xuất).

## Đã có để dùng lại
`PayrollPeriodService` (open, lock, approve, publish, close, revokeApproval, beginCalculation...), `PayrollInputService`, `PayrollCalculationService.calculate`, entity và repository payroll, quyền `payroll:read/manage/approve/config`, mẫu handler duyệt: `AttendanceExplanationApprovalHandler` (module timesheet) và `ApprovalHandler` (module approval), mẫu controller: `TimesheetPeriodController`.

## Chia bước (mỗi bước làm xong, test xanh, rồi mới sang bước sau)

| Bước | Nội dung | File chính (tối đa 3) |
|---|---|---|
| D1 | `PayrollController`: danh sách kỳ, mở kỳ, chốt sang LOCKED, tính lương, trạng thái kỳ, bảng lương theo kỳ (phân trang phía server, lọc phòng ban, cảnh báo), chi tiết một phiếu | PayrollController, PayrollDtos, PayrollQueryService |
| D2 | API khoản nhập: thêm, sửa, xóa, danh sách theo kỳ và nhân viên (OT, KPI, thưởng, ADJUST) | PayrollInputController, PayrollInputDtos |
| D3 | Duyệt: thêm `ApprovalType.PAYROLL_APPROVAL` (chỉ thêm giá trị enum), `PayrollApprovalHandler` (một bước, người duyệt khác người gửi, quyền `payroll:approve`), API gửi duyệt, thu hồi duyệt, phát hành | PayrollApprovalHandler, PayrollSubmissionService |
| D4 | Phiếu lương của tôi (chỉ kỳ PUBLISHED hoặc CLOSED, ngược lại 404; xem phiếu người khác thì ghi audit), Đúng hoặc Thắc mắc, HR xử lý thắc mắc (Chấp nhận tạo ADJUST kỳ sau, Từ chối cần lý do), đóng kỳ | PayslipController, PayslipFeedbackService |

## Kịch bản test (rút từ đặc tả, thêm ca nếu thiếu)
- Quyền: nhân viên không xem được bảng lương; HR chỉ đọc; HR_COMPANY quản lý; admin không đọc lương; người gửi không tự duyệt được.
- Phiếu của tôi: kỳ chưa phát hành trả 404; hết hạn thắc mắc coi như không thắc mắc; xem phiếu của người khác bị chặn.
- Trạng thái: không nhảy cóc, không tính lại khi đang chờ duyệt, thu hồi duyệt cần lý do.
- Thắc mắc: chấp nhận thì tạo ADJUST kỳ sau (kỳ chưa APPROVED); chưa xử lý hết thì không đóng kỳ được.
- Bảng lương 1.000 người phân trang phía server, không trả hết một lần.
- Mỗi endpoint kiểm bằng vai trò thiếu quyền, không chỉ trường hợp thành công.

## Quyết định khi làm (Trường chốt 16/11)
- D1: tính lương chạy đồng bộ, trả 200 kèm số phiếu, cảnh báo, lỗi (không làm 202 kèm tiến trình).
- D1: bảng lương sắp theo `employee_id` (mã nhân viên ở module employee, không join); `size` kẹp tối đa 100; `officeId` ngoài phạm vi trả 403; phiếu ngoài phạm vi trả 404; HR văn phòng thấy tổng quỹ kỳ là null.
- D1: lọc phòng ban đọc id qua `EmployeeQueryService.search`; gọn hơn khi có `idsInDepartment` (hỏi Cường, đi cùng việc #4).
- D2: làm theo phiếu, mỗi lần một dòng (thêm, sửa, xóa, danh sách); chưa làm `PUT` lưu nhiều dòng của M-L3.
- D3: người duyệt dùng `ApproverRule.SPECIFIC` (mode ANY) với các tài khoản ACTIVE của vai trò `HR_COMPANY`, bỏ người gửi; không còn ai thì 409 `PAYROLL_NO_APPROVER`. Lý do: module approval chưa có luật theo quyền; vai trò tự tạo có `payroll:approve` chưa được giao đơn (muốn có thì hỏi Cường thêm luật theo quyền). Duyệt và trả lại dùng `/api/approvals/{id}/approve|reject`; không chặn gửi duyệt kỳ 0 phiếu; chưa làm `approval-summary`.
- D4: phản hồi dùng enum có sẵn `CONFIRM`/`DISPUTE` (thiết kế ghi AGREE/QUESTION); kỳ đích ADJUST đã duyệt trả `PAYROLL_PERIOD_LOCKED_FOR_INPUT` (thiết kế ghi TARGET_PERIOD_APPROVED); chỉ `HR_COMPANY` xử lý thắc mắc (HR văn phòng 403); chi tiết thắc mắc không trả số tiền, FE mở phiếu qua API D1 (có audit). Calculator chưa sinh dòng BH phía công ty nên phiếu nhân viên chưa có gì để lọc; khi thêm thì phải chốt cách đánh dấu dòng đó.

## Nghiệm thu
`./mvnw -B -Dmaven.repo.local=D:/DevCache/maven-repo -Dtest='com.hrmworkforce.backend.modules.payroll.**,ErdDocumentationTest,*Permission*,*Role*,com.hrmworkforce.backend.modules.approval.**' test` xanh; Docker đã tắt; báo cáo theo mẫu ở `docs/agent/README.md`.

## Không làm trong phiếu này
Giao diện; mail phiếu; cổng KPI thật; đơn OT; sửa code module người khác. Không ghi số tiền vào log.
