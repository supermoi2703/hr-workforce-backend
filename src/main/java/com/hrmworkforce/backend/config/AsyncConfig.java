package com.hrmworkforce.backend.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.aop.interceptor.AsyncUncaughtExceptionHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.AsyncConfigurer;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionHandler;

/**
 * Bật @Async. Executor "mailExecutor" dành cho gửi email (SMTP chậm 1-5s, không chặn request).
 */
@Slf4j
@Configuration
@EnableAsync
public class AsyncConfig implements AsyncConfigurer {

    public static final String MAIL_EXECUTOR = "mailExecutor";

    @Bean(name = MAIL_EXECUTOR)
    public Executor mailExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("mail-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        executor.setRejectedExecutionHandler(discardAndLog());
        executor.initialize();
        return executor;
    }

    /**
     * Hàng đợi đầy (SMTP chậm / lỗi kéo dài): ghi log rồi BỎ mail thay vì ném RejectedExecutionException.
     * Mail được gửi từ listener AFTER_COMMIT — ném lỗi ở đó làm request trả 500 dù nghiệp vụ đã commit.
     * Log không ghi người nhận (dữ liệu cá nhân).
     */
    static RejectedExecutionHandler discardAndLog() {
        return (task, pool) -> log.error("Mail queue is full ({} queued, {} active): an email was dropped",
                pool.getQueue().size(), pool.getActiveCount());
    }

    /** Lỗi trong method @Async trả về void không có ai bắt → ghi log thay vì mất dấu. */
    @Override
    public AsyncUncaughtExceptionHandler getAsyncUncaughtExceptionHandler() {
        return (ex, method, params) -> log.error("Async task {} failed", method.getName(), ex);
    }
}
