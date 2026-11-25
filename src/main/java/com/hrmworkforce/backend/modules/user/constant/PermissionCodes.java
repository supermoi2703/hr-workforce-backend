package com.hrmworkforce.backend.modules.user.constant;

/**
 * Mã permission dạng {@code resource:action}, khớp với bảng permissions.
 * Thêm permission mới: thêm hằng số ở đây + migration INSERT (và gán cho ADMIN).
 */
public final class PermissionCodes {

    public static final String USER_READ = "user:read";
    public static final String USER_CREATE = "user:create";
    public static final String USER_UPDATE = "user:update";
    public static final String USER_LOCK = "user:lock";

    public static final String ROLE_READ = "role:read";
    public static final String ROLE_ASSIGN = "role:assign";
    public static final String ROLE_MANAGE = "role:manage";

    public static final String SESSION_READ_ALL = "session:read-all";

    public static final String AUDIT_READ = "audit:read";

    // Xem/tải file của người khác (module file). Chủ file luôn xem được file của mình.
    public static final String FILE_READ_ALL = "file:read-all";

    public static final String POLICY_READ = "policy:read";
    public static final String POLICY_MANAGE = "policy:manage";

    public static final String APPROVAL_READ_ALL = "approval:read-all";

    // Chấm công khuôn mặt (modules attendance, face).
    public static final String ATTENDANCE_PUNCH = "attendance:punch";
    public static final String ATTENDANCE_READ = "attendance:read";
    public static final String ATTENDANCE_KIOSK = "attendance:kiosk";
    public static final String KIOSK_MANAGE = "kiosk:manage";
    public static final String FACE_MANAGE = "face:manage";

    // Lịch văn phòng: ngày lễ, ngày làm bù (module calendar).
    public static final String CALENDAR_MANAGE = "calendar:manage";

    // Tạo / sửa / ngừng dùng văn phòng, phòng ban, team, chức vụ (module organization). Xem thì không cần permission.
    public static final String ORG_MANAGE = "org:manage";

    // Kỹ năng (module skill). Xem danh mục và tự khai kỹ năng của mình thì không cần permission.
    public static final String SKILL_MANAGE = "skill:manage";
    // Xác nhận / sửa kỹ năng người khác, trong phạm vi DataScopeService (TEAM = cấp dưới mọi tầng theo sơ đồ tổ chức)
    public static final String SKILL_VERIFY = "skill:verify";
    // Xem kỹ năng người khác, tìm nhân viên theo kỹ năng (toàn công ty)
    public static final String SKILL_READ = "skill:read";

    // Hồ sơ nhân viên (module employee), trong phạm vi DataScopeService. Hồ sơ của chính mình: /api/employees/me
    public static final String EMPLOYEE_READ = "employee:read";
    public static final String EMPLOYEE_MANAGE = "employee:manage";
    // CCCD, mã số thuế, BHXH, ngân hàng, người phụ thuộc (không cấp cho Manager)
    public static final String EMPLOYEE_SENSITIVE = "employee:sensitive";
    // Đề xuất điều chuyển văn phòng / phòng ban / team / chức vụ (module transfer), trong phạm vi DataScopeService
    public static final String EMPLOYEE_TRANSFER = "employee:transfer";

    // Bảng tin nội bộ (module announcement). read: mọi role, chỉ thấy bài thuộc đối tượng nhận của mình.
    // manage: HR (chỉ văn phòng mình), HR_COMPANY, ADMIN (mọi đối tượng nhận), theo data_scope của role
    public static final String ANNOUNCEMENT_READ = "announcement:read";
    public static final String ANNOUNCEMENT_MANAGE = "announcement:manage";

    // Hợp đồng và lịch sử lương (module contract), trong phạm vi DataScopeService. Của chính mình: /api/contracts/me
    public static final String CONTRACT_READ = "contract:read";
    public static final String CONTRACT_MANAGE = "contract:manage";

    // Dự án (module project). Quyền trên từng dự án theo vai trò trong dự án và sơ đồ tổ chức, không theo role.
    public static final String PROJECT_READ = "project:read";
    // Gỡ rối: thao tác trên mọi dự án khi không có trưởng phòng, giám đốc (chỉ ADMIN)
    public static final String PROJECT_MANAGE = "project:manage";
    // Sửa danh mục nhóm công việc dùng khi tạo việc (chỉ ADMIN)
    public static final String WORK_CATEGORY_MANAGE = "work-category:manage";
    // Xem % phân bổ của người tham gia dự án (HR)
    public static final String ALLOCATION_READ = "allocation:read";

    // Trợ lý hỏi đáp chính sách (module ai, AI-2). Lab: ADMIN, HR; qua cổng đánh giá mới gán thêm cho mọi vai trò.
    public static final String AI_POLICY_QA = "ai:policy-qa";

    // Báo cáo làm thêm giờ của mọi người trong phạm vi dữ liệu (module overtime, HR). PM và nhân viên không cần.
    public static final String OVERTIME_READ = "overtime:read";

    // KPI (module kpi): HR xem KPI trong phạm vi dữ liệu; HR công ty chuyển giai đoạn kỳ, tính lại, mở khóa có lý do.
    // PM chấm và sếp trực tiếp xem / sửa / khóa không cần quyền (xét theo vai trò trong dự án / tổ chức).
    public static final String KPI_READ = "kpi:read";
    public static final String KPI_MANAGE = "kpi:manage";

    private PermissionCodes() {
    }
}
