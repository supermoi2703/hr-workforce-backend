package com.hrmworkforce.backend.modules.organization.constant;

import java.util.Locale;

/**
 * Hằng số dùng chung cho văn phòng, phòng ban, team, chức vụ.
 */
public final class OrgConstants {

    /**
     * Mã đơn vị nhận từ API: 2-20 ký tự, chữ, số, gạch ngang hoặc gạch dưới (ví dụ hn1, PTPM, BACKEND).
     * Lưu dạng viết HOA ({@link #normalizeCode}); database có CHECK cùng định dạng (chỉ chữ HOA).
     */
    public static final String CODE_REGEX = "^[A-Za-z0-9][A-Za-z0-9_-]{1,19}$";
    public static final String CODE_MESSAGE =
            "must be 2-20 characters: letters, digits, '-' or '_', starting with a letter or digit";

    /** Múi giờ mặc định của văn phòng (đặc tả C4). */
    public static final String DEFAULT_TIMEZONE = "Asia/Ho_Chi_Minh";

    private OrgConstants() {
    }

    /** "hn1" và "HN1" là một mã: luôn lưu và so sánh dạng viết HOA. */
    public static String normalizeCode(String code) {
        return code.toUpperCase(Locale.ROOT);
    }
}
