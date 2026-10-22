package com.hrmworkforce.backend.modules.auth.service;

import com.hrmworkforce.backend.common.util.EmailUtils;
import com.hrmworkforce.backend.config.AppProperties;
import com.hrmworkforce.backend.config.AsyncConfig;
import com.hrmworkforce.backend.infrastructure.mail.MailService;
import com.hrmworkforce.backend.modules.auth.security.OtpProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Map;

/**
 * Email của module auth, gửi BẤT ĐỒNG BỘ (SMTP chậm, không chặn request). Lỗi chỉ ghi log.
 * Tách thành bean riêng vì @Async không có tác dụng khi gọi method trong cùng class.
 * Nội dung email viết bằng tiếng Anh.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuthMailer {

    static final String ACTIVATION_TEMPLATE = "mail/account-activation";
    static final String PASSWORD_RESET_TEMPLATE = "mail/password-reset-code";
    static final String PASSWORD_CHANGED_TEMPLATE = "mail/password-changed";

    private static final DateTimeFormatter UTC_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").withZone(ZoneOffset.UTC);

    private final MailService mailService;
    private final AppProperties appProperties;
    private final OtpProperties otpProperties;

    @Async(AsyncConfig.MAIL_EXECUTOR)
    public void sendActivationCode(String email, String displayName, String otp) {
        String url = frontendUrl("/activate", email);
        long ttlMinutes = ttlMinutes();
        String plainText = """
                Hello %s,

                Your HR Workforce activation code is: %s
                It expires in %d minutes.

                Activate your account: %s

                Never share this code with anyone. If you did not expect this email, ignore it.
                """.formatted(displayName, otp, ttlMinutes, url);
        send(email, "Activate your HR Workforce account", ACTIVATION_TEMPLATE, Map.of(
                "displayName", displayName, "email", email, "otp", otp,
                "ttlMinutes", ttlMinutes, "activationUrl", url), plainText);
    }

    @Async(AsyncConfig.MAIL_EXECUTOR)
    public void sendPasswordResetCode(String email, String displayName, String otp) {
        String url = frontendUrl("/forgot-password", email);
        long ttlMinutes = ttlMinutes();
        String plainText = """
                Hello %s,

                Your HR Workforce password reset code is: %s
                It expires in %d minutes.

                Reset your password: %s

                If you did not request this, ignore this email - your password will not change.
                """.formatted(displayName, otp, ttlMinutes, url);
        send(email, "Reset your HR Workforce password", PASSWORD_RESET_TEMPLATE, Map.of(
                "displayName", displayName, "otp", otp, "ttlMinutes", ttlMinutes, "resetUrl", url), plainText);
    }

    @Async(AsyncConfig.MAIL_EXECUTOR)
    public void sendPasswordChanged(String email, String displayName, Instant changedAt, String ipAddress) {
        String time = UTC_FORMAT.format(changedAt);
        String ip = ipAddress == null ? "unknown" : ipAddress;
        String plainText = """
                Hello %s,

                The password of your HR Workforce account was changed at %s from IP address %s.
                All other sessions have been signed out.

                If this wasn't you, contact HR immediately.
                """.formatted(displayName, time, ip);
        send(email, "Your HR Workforce password was changed", PASSWORD_CHANGED_TEMPLATE, Map.of(
                "displayName", displayName, "changedAt", time, "ipAddress", ip), plainText);
    }

    private void send(String to, String subject, String template, Map<String, Object> variables, String plainText) {
        try {
            mailService.send(to, subject, template, variables, plainText);
            log.info("Email '{}' sent to {}", template, EmailUtils.mask(to));
        } catch (RuntimeException ex) {
            log.error("Failed to send email '{}' to {}", template, EmailUtils.mask(to), ex);
        }
    }

    private String frontendUrl(String path, String email) {
        return UriComponentsBuilder.fromUriString(appProperties.frontendUrl())
                .path(path)
                .queryParam("email", email)
                .encode()
                .toUriString();
    }

    private long ttlMinutes() {
        return Math.max(1, otpProperties.ttl().toMinutes());
    }
}
