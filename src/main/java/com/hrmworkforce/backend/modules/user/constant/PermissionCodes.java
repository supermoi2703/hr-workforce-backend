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
    public static final String FACE_MANAGE = "face:manage";

    // Lịch văn phòng: ngày lễ, ngày làm bù (module calendar).
    public static final String CALENDAR_MANAGE = "calendar:manage";

    // Tạo / sửa / ngừng dùng văn phòng, phòng ban, team, chức vụ (module organization). Xem thì không cần permission.
    public static final String ORG_MANAGE = "org:manage";

    private PermissionCodes() {
    }
}
