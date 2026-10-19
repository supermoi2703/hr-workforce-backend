package com.hrmworkforce.backend.config;

import org.junit.jupiter.api.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThatCode;

class AsyncConfigTest {

    @Test
    void fullQueueDropsTheTaskInsteadOfThrowing() throws Exception {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(1);
        executor.setRejectedExecutionHandler(AsyncConfig.discardAndLog());
        executor.initialize();
        CountDownLatch release = new CountDownLatch(1);
        try {
            executor.execute(() -> await(release)); // đang chạy
            executor.execute(() -> await(release)); // nằm trong hàng đợi (đầy)

            // Mặc định (AbortPolicy) sẽ ném TaskRejectedException ở đây
            assertThatCode(() -> executor.execute(() -> { })).doesNotThrowAnyException();
        } finally {
            release.countDown();
            executor.shutdown();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
