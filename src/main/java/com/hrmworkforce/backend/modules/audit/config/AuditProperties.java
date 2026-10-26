package com.hrmworkforce.backend.modules.audit.config;

import com.hrmworkforce.backend.modules.audit.enums.AuditCategory;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Cấu hình audit (app.audit.*). Không khai báo → dùng mặc định.
 *
 * @param retention thời gian giữ theo nhóm
 */
@ConfigurationProperties("app.audit")
public record AuditProperties(Retention retention) {

    public AuditProperties {
        retention = retention == null ? new Retention(null, null, null, null) : retention;
    }

    /**
     * @param authentication đăng nhập / đăng xuất / phiên (mặc định 180 ngày)
     * @param account        kích hoạt, mật khẩu, liên kết Google (mặc định 365 ngày)
     * @param administration quản trị tài khoản / role (mặc định 365 ngày)
     * @param workflow       gửi / duyệt / từ chối / rút yêu cầu (mặc định 365 ngày)
     */
    public record Retention(Duration authentication, Duration account, Duration administration,
                            Duration workflow) {

        public Retention {
            authentication = orDefault(authentication, Duration.ofDays(180), "authentication");
            account = orDefault(account, Duration.ofDays(365), "account");
            administration = orDefault(administration, Duration.ofDays(365), "administration");
            workflow = orDefault(workflow, Duration.ofDays(365), "workflow");
        }

        public Duration of(AuditCategory category) {
            return switch (category) {
                case AUTHENTICATION -> authentication;
                case ACCOUNT -> account;
                case ADMINISTRATION -> administration;
                case WORKFLOW -> workflow;
            };
        }

        private static Duration orDefault(Duration value, Duration defaultValue, String name) {
            if (value == null) {
                return defaultValue;
            }
            if (value.isNegative() || value.isZero()) {
                throw new IllegalStateException("app.audit.retention." + name + " must be a positive duration");
            }
            return value;
        }
    }
}
