package com.hrmworkforce.backend.modules.project.constant;

import java.util.Locale;

/**
 * Hằng số của module dự án.
 */
public final class ProjectConstants {

    /** Mã dự án nhận từ API: 2-10 ký tự, bắt đầu bằng chữ cái. Lưu dạng viết HOA; database có CHECK cùng định dạng. */
    public static final String CODE_REGEX = "^[A-Za-z][A-Za-z0-9]{1,9}$";
    public static final String CODE_MESSAGE = "must be 2-10 letters or digits, starting with a letter";

    /** % thời gian dành cho dự án là bội số của 5, từ 5 đến 100 (to-chuc-va-luat-duyet.md mục 4). */
    public static final int MIN_ALLOCATION_PERCENT = 5;
    public static final int MAX_ALLOCATION_PERCENT = 100;
    public static final int ALLOCATION_PERCENT_STEP = 5;

    /** "Sắp kết thúc": còn từ 0 tới số ngày này tới ngày kết thúc dự kiến. Khớp {@code ENDING_SOON_DAYS} của frontend. */
    public static final int ENDING_SOON_DAYS = 14;

    private ProjectConstants() {
    }

    /** "hrm" và "HRM" là một mã: luôn lưu và so sánh dạng viết HOA. */
    public static String normalizeCode(String code) {
        return code.trim().toUpperCase(Locale.ROOT);
    }

    public static boolean isValidAllocationPercent(int percent) {
        return percent >= MIN_ALLOCATION_PERCENT && percent <= MAX_ALLOCATION_PERCENT
                && percent % ALLOCATION_PERCENT_STEP == 0;
    }
}
