package com.hrmworkforce.backend.modules.skill.constant;

import java.util.Locale;

/**
 * Hằng số của module kỹ năng. Thang mức 1–5: docs/policies/skill.md.
 */
public final class SkillConstants {

    /**
     * Mã kỹ năng nhận từ API: 2-50 ký tự, chữ, số, gạch ngang hoặc gạch dưới (ví dụ JAVA, SPRING_BOOT, ENGLISH).
     * Lưu dạng viết HOA ({@link #normalizeCode}); database có CHECK cùng định dạng.
     */
    public static final String CODE_REGEX = "^[A-Za-z0-9][A-Za-z0-9_-]{1,49}$";
    public static final String CODE_MESSAGE =
            "must be 2-50 characters: letters, digits, '-' or '_', starting with a letter or digit";

    public static final int MIN_LEVEL = 1;
    public static final int MAX_LEVEL = 5;

    /** Số yêu cầu kỹ năng tối đa trong một lần tìm. */
    public static final int MAX_SEARCH_REQUIREMENTS = 10;

    /** Số ký tự tối thiểu của từ khóa tên / mã khi tìm người. */
    public static final int MIN_SEARCH_KEYWORD = 2;

    private SkillConstants() {
    }

    /** "java" và "JAVA" là một mã: luôn lưu và so sánh dạng viết HOA. */
    public static String normalizeCode(String code) {
        return code.trim().toUpperCase(Locale.ROOT);
    }
}
