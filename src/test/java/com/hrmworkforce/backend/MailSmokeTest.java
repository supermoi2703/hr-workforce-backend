package com.hrmworkforce.backend;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

/**
 * Test thủ công: gửi thử 1 email qua SMTP thật để kiểm tra cấu hình mail.
 * Chỉ chạy khi có biến môi trường MAIL_SMOKE_TO. Xóa file này sau khi P0 kiểm tra xong.
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "MAIL_SMOKE_TO", matches = ".+")
class MailSmokeTest {

    @Autowired
    private JavaMailSender mailSender;

    @Value("${spring.mail.username}")
    private String from;

    @Test
    void sendTestMail() {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(System.getenv("MAIL_SMOKE_TO"));
        message.setSubject("[HR Workforce] SMTP smoke test");
        message.setText("Nếu bạn nhận được email này, cấu hình SMTP của backend đã hoạt động.");
        mailSender.send(message);
    }
}
