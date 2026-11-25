package com.hrmworkforce.backend.modules.project.ai;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Đăng ký cấu hình của trợ lý phân bổ AI. Cổng LLM do module {@code ai} tạo, ở đây chỉ dùng lại. */
@Configuration
@EnableConfigurationProperties(AllocationAiProperties.class)
public class AllocationAiConfig {
}
