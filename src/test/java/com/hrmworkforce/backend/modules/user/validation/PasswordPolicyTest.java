package com.hrmworkforce.backend.modules.user.validation;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PasswordPolicyTest {

    @ParameterizedTest
    @ValueSource(strings = {"Abcdefg1", "matkhau2026", "Mật khẩu 1"})
    void acceptsPasswordsWithLetterAndDigit(String password) {
        assertThat(PasswordPolicy.isValid(password)).isTrue();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"Abcde12", "abcdefgh", "12345678"})
    void rejectsTooShortOrMissingLetterOrDigit(String password) {
        assertThat(PasswordPolicy.isValid(password)).isFalse();
    }

    @Test
    void acceptsExactly72Bytes() {
        String password = "a1" + "x".repeat(70);

        assertThat(password.getBytes(StandardCharsets.UTF_8)).hasSize(72);
        assertThat(PasswordPolicy.isValid(password)).isTrue();
    }

    /** BCrypt bỏ qua phần sau byte thứ 72 → phải đếm theo byte UTF-8, không theo số ký tự. */
    @Test
    void rejectsVietnamesePasswordOver72BytesEvenIfUnder72Characters() {
        String password = "1" + "ệ".repeat(24); // 25 ký tự nhưng 1 + 24*3 = 73 byte

        assertThat(password.length()).isLessThan(72);
        assertThat(password.getBytes(StandardCharsets.UTF_8)).hasSize(73);
        assertThat(PasswordPolicy.isValid(password)).isFalse();
    }

    @Test
    void validateThrowsWeakPassword() {
        assertThatThrownBy(() -> PasswordPolicy.validate("short1"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.WEAK_PASSWORD);
    }
}
