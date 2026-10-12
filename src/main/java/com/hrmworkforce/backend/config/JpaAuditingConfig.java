package com.hrmworkforce.backend.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.AuditorAware;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

import java.util.Optional;
import java.util.UUID;

@Configuration
@EnableJpaAuditing(auditorAwareRef = "auditorAware")
public class JpaAuditingConfig {

    /**
     * Trả về id của user đang thao tác để điền created_by / updated_by.
     * TODO(P2): lấy userId từ SecurityContext sau khi có JWT.
     */
    @Bean
    public AuditorAware<UUID> auditorAware() {
        return Optional::empty;
    }
}
