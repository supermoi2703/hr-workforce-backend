package com.hrmworkforce.backend.modules.user.validation;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;

import java.nio.charset.StandardCharsets;

/**
 * Quy tắc mật khẩu: 8-72 ký tự, có ít nhất 1 chữ cái và 1 chữ số.
 * <p>
 * Giới hạn trên là 72 <b>byte</b> UTF-8 vì BCrypt bỏ qua phần vượt quá 72 byte mà không báo lỗi.
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 8;
    public static final int MAX_BYTES = 72;

    private PasswordPolicy() {
    }

    public static boolean isValid(String password) {
        if (password == null || password.length() < MIN_LENGTH) {
            return false;
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            return false;
        }
        boolean hasLetter = password.chars().anyMatch(Character::isLetter);
        boolean hasDigit = password.chars().anyMatch(Character::isDigit);
        return hasLetter && hasDigit;
    }

    public static void validate(String password) {
        if (!isValid(password)) {
            throw new BusinessException(ErrorCode.WEAK_PASSWORD);
        }
    }
}
