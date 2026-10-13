package com.hrmworkforce.backend.infrastructure.mail;

import com.hrmworkforce.backend.config.AppProperties;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;

/**
 * Gửi email HTML (Thymeleaf template trong templates/mail/) kèm bản text thuần.
 * Gọi ĐỒNG BỘ; nơi gọi tự quyết định chạy bất đồng bộ (@Async) hay không.
 */
@Service
@RequiredArgsConstructor
public class MailService {

    private static final Locale MAIL_LOCALE = Locale.ENGLISH;

    private final JavaMailSender mailSender;
    private final SpringTemplateEngine templateEngine;
    private final AppProperties appProperties;

    /**
     * @param templateName tên template không có đuôi, ví dụ "mail/account-activation"
     * @param plainText    nội dung text thuần cho trình đọc mail không hỗ trợ HTML
     */
    public void send(String to, String subject, String templateName, Map<String, Object> variables, String plainText) {
        String html = templateEngine.process(templateName, new Context(MAIL_LOCALE, variables));
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            helper.setFrom(appProperties.mail().from());
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(plainText, html);
            mailSender.send(message);
        } catch (MessagingException ex) {
            throw new MailPreparationException("Cannot build email to " + to, ex);
        }
    }

    public static class MailPreparationException extends MailException {
        public MailPreparationException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
