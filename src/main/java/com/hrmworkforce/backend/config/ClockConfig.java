package com.hrmworkforce.backend.config;

import com.hrmworkforce.backend.common.time.BusinessTime;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class ClockConfig {

    /**
     * Inject Clock thay vì gọi Instant.now() trực tiếp để test cố định được thời gian.
     * Múi giờ Việt Nam: {@code LocalDate.now(clock)} là ngày nghiệp vụ (UTC thì lệch một ngày từ 0h đến 7h sáng).
     * {@code clock.instant()} không phụ thuộc múi giờ.
     */
    @Bean
    public Clock clock() {
        return Clock.system(BusinessTime.ZONE);
    }
}
