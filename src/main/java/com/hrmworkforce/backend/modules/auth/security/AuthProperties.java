package com.hrmworkforce.backend.modules.auth.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Cấu hình phiên đăng nhập (app.auth.*).
 *
 * @param refreshTokenTtl     thời hạn refresh token, gia hạn trượt mỗi lần refresh
 * @param refreshReuseGrace   thời gian ân hạn cho token vừa bị xoay vòng (nhiều tab cùng refresh)
 * @param maxSessionsPerUser  số phiên hoạt động tối đa mỗi user, vượt quá thì thu hồi phiên cũ nhất
 * @param sessionRetention    phiên hết hạn/bị thu hồi quá thời gian này sẽ bị job dọn dẹp xóa
 * @param cookie              thuộc tính cookie refresh_token
 * @param loginLimit          giới hạn đăng nhập (không khai báo → dùng mặc định)
 */
@ConfigurationProperties("app.auth")
public record AuthProperties(
        Duration refreshTokenTtl,
        Duration refreshReuseGrace,
        int maxSessionsPerUser,
        Duration sessionRetention,
        Cookie cookie,
        LoginLimit loginLimit
) {

    public AuthProperties {
        requirePositive(refreshTokenTtl, "app.auth.refresh-token-ttl");
        requirePositive(sessionRetention, "app.auth.session-retention");
        if (refreshReuseGrace == null || refreshReuseGrace.isNegative()) {
            throw new IllegalStateException("app.auth.refresh-reuse-grace must be zero or positive");
        }
        if (maxSessionsPerUser < 1) {
            throw new IllegalStateException("app.auth.max-sessions-per-user must be at least 1");
        }
        cookie = cookie == null ? new Cookie(true) : cookie;
        loginLimit = loginLimit == null ? LoginLimit.DEFAULT : loginLimit;
    }

    /**
     * @param secure cờ Secure của cookie; localhost vẫn hoạt động với Secure=true trên Chrome/Firefox
     */
    public record Cookie(boolean secure) {
    }

    /**
     * Giới hạn đăng nhập (app.auth.login-limit.*). Thuộc tính nào bằng 0 / không khai báo → giá trị mặc định.
     *
     * @param emailMaxFailures         số lần sai tối đa mỗi email trong failureWindow (mặc định 5)
     * @param ipMaxFailures            số lần sai tối đa mỗi IP trong failureWindow (mặc định 50 — văn phòng dùng chung IP)
     * @param failureWindow            cửa sổ đếm lần sai (mặc định 15 phút)
     * @param ipMaxRequestsPerMinute   tổng request /login mỗi IP mỗi phút (mặc định 300 — chỉ chống flood; đặt rộng
     *                                 vì cả văn phòng dùng chung IP, chống dò mật khẩu đã có 2 bộ đếm lần sai)
     * @param oauth2AuthorizePerMinute số lần bắt đầu đăng nhập Google mỗi IP mỗi phút (mặc định 60)
     */
    public record LoginLimit(int emailMaxFailures, int ipMaxFailures, Duration failureWindow,
                             int ipMaxRequestsPerMinute, int oauth2AuthorizePerMinute) {

        static final LoginLimit DEFAULT = new LoginLimit(5, 50, Duration.ofMinutes(15), 300, 60);

        public LoginLimit {
            emailMaxFailures = orDefault(emailMaxFailures, 5, "email-max-failures");
            ipMaxFailures = orDefault(ipMaxFailures, 50, "ip-max-failures");
            ipMaxRequestsPerMinute = orDefault(ipMaxRequestsPerMinute, 300, "ip-max-requests-per-minute");
            oauth2AuthorizePerMinute = orDefault(oauth2AuthorizePerMinute, 60, "oauth2-authorize-per-minute");
            if (failureWindow == null) {
                failureWindow = Duration.ofMinutes(15);
            }
            requirePositive(failureWindow, "app.auth.login-limit.failure-window");
        }

        private static int orDefault(int value, int defaultValue, String name) {
            if (value < 0) {
                throw new IllegalStateException("app.auth.login-limit." + name + " must be positive");
            }
            return value == 0 ? defaultValue : value;
        }
    }

    private static void requirePositive(Duration value, String name) {
        if (value == null || value.isNegative() || value.isZero()) {
            throw new IllegalStateException(name + " must be a positive duration");
        }
    }
}
