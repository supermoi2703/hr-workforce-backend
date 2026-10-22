package com.hrmworkforce.backend.modules.auth.controller;

import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.repository.AuditLogRepository;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Pool chỉ 2 kết nối, chờ tối đa 2 giây. Nếu login còn giữ kết nối trong lúc BCrypt chạy và audit khi sai
 * xin thêm kết nối thứ hai, 8 request song song sẽ chờ nhau → hết thời gian chờ → mất bản ghi audit.
 * (Context riêng vì đổi cấu hình pool.)
 */
@TestPropertySource(properties = {
        "spring.datasource.hikari.maximum-pool-size=2",
        "spring.datasource.hikari.connection-timeout=2000"
})
class LoginConnectionPoolIntegrationTest extends AbstractIntegrationTest {

    private static final int CONCURRENT = 8;

    @Autowired
    private AuditLogRepository auditRepository;

    @Test
    void concurrentFailedLoginsDoNotExhaustTheConnectionPool() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(CONCURRENT);
        try {
            List<Callable<Integer>> attempts = new ArrayList<>();
            for (int i = 0; i < CONCURRENT; i++) {
                String email = "pool.attempt" + i + "@test.com";
                attempts.add(() -> mockMvc.perform(post("/api/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .header(HttpHeaders.USER_AGENT, "JUnit")
                                .content("{\"email\":\"%s\",\"password\":\"WrongPassword1\"}".formatted(email)))
                        .andReturn().getResponse().getStatus());
            }

            long start = System.nanoTime();
            List<Future<Integer>> results = executor.invokeAll(attempts, 30, TimeUnit.SECONDS);
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

            for (Future<Integer> result : results) {
                assertThat(result.get()).isEqualTo(401);
            }
            assertThat(elapsedMs).as("không có request nào phải chờ kết nối tới timeout").isLessThan(10_000);
            // Mỗi lần sai đều ghi được audit (không bị mất vì hết kết nối)
            assertThat(auditRepository.findAll())
                    .filteredOn(log -> log.getAction() == AuditAction.LOGIN_FAILED)
                    .hasSize(CONCURRENT);
        } finally {
            executor.shutdownNow();
        }
    }
}
