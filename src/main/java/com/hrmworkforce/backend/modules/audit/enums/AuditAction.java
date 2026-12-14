package com.hrmworkforce.backend.modules.audit.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import static com.hrmworkforce.backend.modules.audit.enums.AuditCategory.ACCOUNT;
import static com.hrmworkforce.backend.modules.audit.enums.AuditCategory.ADMINISTRATION;
import static com.hrmworkforce.backend.modules.audit.enums.AuditCategory.AUTHENTICATION;
import static com.hrmworkforce.backend.modules.audit.enums.AuditCategory.WORKFLOW;

/**
 * Danh mục hành động được audit. Module mới thêm action của mình vào đây (kèm nhóm).
 * {@code selfVisible}: người dùng thấy action này trong "hoạt động của tôi" (GET /api/auth/activity).
 */
@Getter
@RequiredArgsConstructor
public enum AuditAction {

    // ===== Đăng nhập / phiên =====
    LOGIN_SUCCESS(AUTHENTICATION, true),
    LOGIN_FAILED(AUTHENTICATION, true),
    LOGIN_LOCKED_OUT(AUTHENTICATION, true),
    LOGOUT(AUTHENTICATION, true),
    LOGOUT_ALL(AUTHENTICATION, true),
    SESSION_REVOKED(AUTHENTICATION, true),
    SESSIONS_REVOKED_BY_ADMIN(AUTHENTICATION, true),
    REFRESH_TOKEN_REUSE_DETECTED(AUTHENTICATION, true),

    // ===== Kích hoạt / mật khẩu =====
    ACCOUNT_ACTIVATED(ACCOUNT, true),
    ACTIVATION_CODE_RESENT(ACCOUNT, false),
    GOOGLE_LINKED(ACCOUNT, true),
    PASSWORD_RESET_REQUESTED(ACCOUNT, true),
    PASSWORD_RESET(ACCOUNT, true),
    PASSWORD_CHANGED(ACCOUNT, true),
    PASSWORD_CHANGE_FAILED(ACCOUNT, true),

    // ===== Quản trị tài khoản =====
    USER_CREATED(ADMINISTRATION, false),
    USER_UPDATED(ADMINISTRATION, false),
    USER_LOCKED(ADMINISTRATION, true),
    USER_UNLOCKED(ADMINISTRATION, true),
    USER_DISABLED(ADMINISTRATION, true),
    USER_ENABLED(ADMINISTRATION, true),
    USER_ROLES_CHANGED(ADMINISTRATION, true),

    // ===== Cơ cấu tổ chức (target OFFICE, hoặc ORG_UNIT kèm meta "kind": DEPARTMENT / TEAM / POSITION) =====
    ORG_UNIT_CREATED(ADMINISTRATION, false),
    ORG_UNIT_UPDATED(ADMINISTRATION, false),
    ORG_UNIT_DEACTIVATED(ADMINISTRATION, false),
    ORG_UNIT_ACTIVATED(ADMINISTRATION, false),
    /** Gán / đổi / bỏ trưởng phòng hoặc trưởng team; meta "before", "after" là employees.id (null = trống). */
    ORG_UNIT_HEAD_CHANGED(ADMINISTRATION, false),

    // ===== Dự án (target PROJECT) =====
    PROJECT_CREATED(WORKFLOW, false),
    /** meta "before", "after": ảnh chụp các trường đã đổi. */
    PROJECT_UPDATED(WORKFLOW, false),
    PROJECT_CLOSED(WORKFLOW, false),
    /** Đổi PM (meta "before", "after" là employees.id) hoặc đổi % của PM (meta "percentBefore", "percentAfter"). */
    PROJECT_PM_CHANGED(WORKFLOW, false),
    PROJECT_OBSERVER_ADDED(WORKFLOW, false),
    PROJECT_OBSERVER_REMOVED(WORKFLOW, false),
    /** Đề xuất phân bổ đã duyệt được áp; meta "employeeId", "percent", "from", "to", "requestId". */
    ALLOCATION_APPLIED(WORKFLOW, false),
    /** Kết thúc sớm phân bổ, không qua duyệt; meta "employeeId", "lastDay". */
    ALLOCATION_ENDED(WORKFLOW, false),
    /** Danh mục nhóm công việc (target WORK_CATEGORY); meta "before" / "after", gồm cả "active". */
    WORK_CATEGORY_CREATED(ADMINISTRATION, false),
    WORK_CATEGORY_UPDATED(ADMINISTRATION, false),
    /** Xoá nhóm chưa có việc nào dùng; meta "before". */
    WORK_CATEGORY_DELETED(ADMINISTRATION, false),

    // ===== Hồ sơ nhân viên (target EMPLOYEE) =====
    EMPLOYEE_CREATED(ADMINISTRATION, false),
    /** meta "changes": {trường: {before, after}}, chỉ các trường đổi. */
    EMPLOYEE_UPDATED(ADMINISTRATION, false),
    /** meta "from", "to", "terminationDate", "reason". */
    EMPLOYEE_STATUS_CHANGED(ADMINISTRATION, false),
    /** meta "fields": tên các trường đổi, KHÔNG ghi giá trị. */
    EMPLOYEE_SENSITIVE_UPDATED(ADMINISTRATION, false),
    /** Tài khoản có sẵn được gắn vào hồ sơ (target user, meta "employeeId"). */
    USER_LINKED_TO_EMPLOYEE(ADMINISTRATION, false),

    // ===== Hợp đồng (target CONTRACT). KHÔNG ghi số tiền: chỉ id, ngày, lý do, tên trường đổi =====
    CONTRACT_CREATED(ADMINISTRATION, false),
    CONTRACT_UPDATED(ADMINISTRATION, false),
    CONTRACT_ENDED(ADMINISTRATION, false),
    CONTRACT_DELETED(ADMINISTRATION, false),
    CONTRACT_SALARY_ADDED(ADMINISTRATION, false),
    CONTRACT_SALARY_UPDATED(ADMINISTRATION, false),
    CONTRACT_SALARY_DELETED(ADMINISTRATION, false),

    // ===== Điều chuyển (target TRANSFER, gắn với nhân viên). Hồ sơ đổi ghi thêm EMPLOYEE_UPDATED (reason TRANSFER) =====
    TRANSFER_CREATED(ADMINISTRATION, false),
    /** Hồ sơ đã đổi sang đơn vị mới. Không nằm trong tab Lịch sử: EMPLOYEE_UPDATED đã có trước / sau. */
    TRANSFER_APPLIED(ADMINISTRATION, false),
    /** meta "reason": MANUAL (HR hủy, kèm "note"), EMPLOYEE_TERMINATED, ORG_UNIT_UNAVAILABLE. */
    TRANSFER_CANCELLED(ADMINISTRATION, false),

    // ===== Bảng tin nội bộ (target ANNOUNCEMENT). Không gắn nhân viên: bài đăng thuộc công ty =====
    ANNOUNCEMENT_CREATED(ADMINISTRATION, false),
    /** meta "changes": tên các trường đã đổi (không ghi nội dung bài). */
    ANNOUNCEMENT_UPDATED(ADMINISTRATION, false),
    ANNOUNCEMENT_PUBLISHED(ADMINISTRATION, false),
    ANNOUNCEMENT_REMOVED(ADMINISTRATION, false),
    // Loại bài (target ANNOUNCEMENT_CATEGORY). meta "changes": tên các trường đổi, gồm cả "active"
    ANNOUNCEMENT_CATEGORY_CREATED(ADMINISTRATION, false),
    ANNOUNCEMENT_CATEGORY_UPDATED(ADMINISTRATION, false),

    // ===== Kỹ năng =====
    // Danh mục: target SKILL
    SKILL_CREATED(ADMINISTRATION, false),
    SKILL_UPDATED(ADMINISTRATION, false),
    SKILL_DEACTIVATED(ADMINISTRATION, false),
    SKILL_ACTIVATED(ADMINISTRATION, false),
    // Kỹ năng của nhân viên: target EMPLOYEE, meta "skill" (mã), "before" / "after" (mức)
    EMPLOYEE_SKILL_DECLARED(WORKFLOW, false),
    EMPLOYEE_SKILL_REMOVED(WORKFLOW, false),
    EMPLOYEE_SKILL_CONFIRMED(WORKFLOW, false),

    // ===== Quản trị role =====
    ROLE_CREATED(ADMINISTRATION, false),
    ROLE_UPDATED(ADMINISTRATION, false),
    ROLE_DELETED(ADMINISTRATION, false),

    // ===== Chính sách =====
    POLICY_UPDATED(ADMINISTRATION, false),
    POLICY_VALUE_DELETED(ADMINISTRATION, false),

    // ===== Phê duyệt (từng quyết định của từng bước nằm ở approval_history) =====
    APPROVAL_SUBMITTED(WORKFLOW, false),
    APPROVAL_APPROVED(WORKFLOW, false),
    APPROVAL_REJECTED(WORKFLOW, false),
    APPROVAL_WITHDRAWN(WORKFLOW, false),

    // ===== Kỳ công (target TIMESHEET_PERIOD). meta "month", "employees", "days", "changedDays"; KHÔNG ghi tiền =====
    TIMESHEET_PERIOD_LOCKED(WORKFLOW, false),
    TIMESHEET_OFFICE_CLOSED(WORKFLOW, false),
    TIMESHEET_OFFICE_REOPENED(WORKFLOW, false),

    // ===== Lương (target PAYROLL_PERIOD, PAYROLL_INPUT). KHÔNG ghi số tiền, giờ OT, hệ số hay nội dung tự do =====
    // meta "month".
    PAYROLL_PERIOD_OPENED(WORKFLOW, false),
    // meta "month", "from", "to".
    PAYROLL_PERIOD_STATUS_CHANGED(WORKFLOW, false),
    // Target PAYROLL_PERIOD; meta "month", "includeHistory", "rows"; người được lọc là subject nếu có.
    PAYROLL_INPUT_VIEWED(WORKFLOW, false),
    // Target PAYROLL_INPUT; meta "month", "code", "employeeId"; sửa thêm "replaces" (id dòng cũ).
    PAYROLL_INPUT_CREATED(WORKFLOW, false),
    PAYROLL_INPUT_UPDATED(WORKFLOW, false),
    PAYROLL_INPUT_DELETED(WORKFLOW, false),
    // Target PAYROLL_PERIOD; meta "month", "payslips", "warnings", "errors". KHÔNG ghi số tiền.
    PAYROLL_CALCULATED(WORKFLOW, false),
    // Xem bảng hoặc tổng quỹ (target PAYROLL_PERIOD; meta "month", "view", "officeId"). KHÔNG ghi số tiền.
    PAYROLL_SHEET_VIEWED(WORKFLOW, false),
    // Xem phiếu lương của người khác (target PAYROLL_PERIOD; meta "month"; nhân viên được xem là subject). KHÔNG ghi số tiền.
    PAYSLIP_VIEWED(WORKFLOW, false),
    // Gửi bảng lương đi duyệt (target PAYROLL_PERIOD; meta "month", "approvalRequestId"). KHÔNG ghi số tiền.
    PAYROLL_SUBMITTED(WORKFLOW, false),
    // HR xử lý thắc mắc phiếu lương (target PAYROLL_PERIOD; meta "month", "complaintId", "decision"). KHÔNG ghi số tiền.
    PAYROLL_COMPLAINT_RESOLVED(WORKFLOW, false),
    // Xếp hàng gửi mail phiếu lương (target PAYROLL_PERIOD; meta "month", "scope" ALL/IDS/RETRY, "queued"). KHÔNG ghi số tiền.
    PAYROLL_MAIL_QUEUED(WORKFLOW, false),
    // Xuất bảng lương ra Excel (target PAYROLL_PERIOD; meta "month", bộ lọc "officeId", "departmentId", "hasWarning",
    // "warningTypeApplied", "searchApplied", và "rows"). KHÔNG ghi số tiền.
    PAYROLL_SHEET_EXPORTED(WORKFLOW, false),

    // ===== KPI (target KPI_PERIOD, KPI_REVIEW). KHÔNG ghi hệ số hay số tiền: chỉ tháng, trạng thái, lý do =====
    // HR công ty chuyển giai đoạn kỳ (target KPI_PERIOD; meta "month", "from", "to").
    KPI_PERIOD_STATUS_CHANGED(WORKFLOW, false),
    // HR công ty mở lại tháng đã khóa (target KPI_PERIOD; meta "month", "reason").
    KPI_PERIOD_UNLOCKED(WORKFLOW, false),
    // Sếp trực tiếp sửa / bỏ sửa hệ số (target KPI_REVIEW; nhân viên là subject; meta "month", "cleared", "reason").
    KPI_REVIEW_ADJUSTED(WORKFLOW, false),
    // Sếp trực tiếp khóa KPI của cấp dưới (target KPI_REVIEW; meta "month").
    KPI_REVIEW_LOCKED(WORKFLOW, false),
    // HR công ty mở khóa KPI của một người (target KPI_REVIEW; meta "month", "reason").
    KPI_REVIEW_UNLOCKED(WORKFLOW, false);

    private final AuditCategory category;
    private final boolean selfVisible;
}
