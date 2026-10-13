package com.hrmworkforce.backend.modules.auth.enums;

/**
 * Mục đích của OTP. Mỗi mục đích có key Redis riêng và được đưa vào HMAC, nên mã của mục đích này
 * không dùng được cho mục đích khác.
 */
public enum OtpPurpose {
    ACTIVATION("activation"),
    PASSWORD_RESET("password-reset");

    /** Đoạn dùng trong key Redis, vd otp:activation:{userId}. */
    private final String key;

    OtpPurpose(String key) {
        this.key = key;
    }

    public String key() {
        return key;
    }
}
