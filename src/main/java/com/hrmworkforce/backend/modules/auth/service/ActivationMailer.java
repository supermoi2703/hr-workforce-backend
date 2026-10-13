package com.hrmworkforce.backend.modules.auth.service;

import com.hrmworkforce.backend.config.AppProperties;
import com.hrmworkforce.backend.config.AsyncConfig;
import com.hrmworkforce.backend.infrastructure.mail.MailService;
import com.hrmworkforce.backend.modules.auth.security.ActivationProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Map;

/**
 * Gửi email OTP kích hoạt BẤT ĐỒNG BỘ (SMTP chậm, không chặn request). Lỗi chỉ ghi log:
 * tài khoản vẫn PENDING, HR / nhân viên có thể gửi lại mã.
 * Tách thành bean riêng vì @Async không có tác dụng khi gọi method trong cùng class.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ActivationMailer {

    static final String TEMPLATE = "mail/account-activation";
    static final String SUBJECT = "Activate your HR Workforce account";

    private final MailService mailService;
    private final AppProperties appProperties;
    private final ActivationProperties activationProperties;

    @Async(AsyncConfig.MAIL_EXECUTOR)
    public void send(String email, String displayName, String otp) {
        String activationUrl = UriComponentsBuilder.fromUriString(appProperties.frontendUrl())
                .path("/activate")
                .queryParam("email", email)
                .encode()
                .toUriString();
        long ttlMinutes = Math.max(1, activationProperties.otpTtl().toMinutes());

        Map<String, Object> variables = Map.of(
                "displayName", displayName,
                "email", email,
                "otp", otp,
                "ttlMinutes", ttlMinutes,
                "activationUrl", activationUrl);
        String plainText = """
                Hello %s,

                Your HR Workforce activation code is: %s
                It expires in %d minutes.

                Activate your account: %s

                Never share this code with anyone. If you did not expect this email, ignore it.
                """.formatted(displayName, otp, ttlMinutes, activationUrl);

        try {
            mailService.send(email, SUBJECT, TEMPLATE, variables, plainText);
            log.info("Activation email sent to {}", email);
        } catch (RuntimeException ex) {
            log.error("Failed to send activation email to {}", email, ex);
        }
    }
}
