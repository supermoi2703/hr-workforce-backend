package com.hrmworkforce.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cấu hình chung (app.*): URL frontend (dùng để tạo link trong email) và người gửi email.
 */
@ConfigurationProperties("app")
public record AppProperties(String frontendUrl, Mail mail) {

    public AppProperties {
        if (frontendUrl == null || frontendUrl.isBlank()) {
            throw new IllegalStateException("app.frontend-url is required");
        }
        frontendUrl = frontendUrl.endsWith("/") ? frontendUrl.substring(0, frontendUrl.length() - 1) : frontendUrl;
        if (mail == null || mail.from() == null || mail.from().isBlank()) {
            throw new IllegalStateException("app.mail.from is required");
        }
    }

    /** @param from ví dụ "HR Workforce &lt;no-reply@congty.com&gt;" */
    public record Mail(String from) {
    }
}
