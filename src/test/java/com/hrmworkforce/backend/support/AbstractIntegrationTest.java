package com.hrmworkforce.backend.support;

import com.hrmworkforce.backend.infrastructure.mail.MailService;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Lớp cha cho integration test: full Spring context + Postgres/Redis Testcontainers + MockMvc.
 * Các test kế thừa dùng chung một context (và một bộ container) để chạy nhanh.
 * <p>
 * MailService luôn được mock ở đây (không gửi mail thật). Khai báo ở lớp cha để mọi test dùng CHUNG một context;
 * mock riêng ở từng class sẽ tạo context mới (kèm bộ container mới).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({TestcontainersConfiguration.class, FakeAiConfiguration.class})
public abstract class AbstractIntegrationTest {

    @Autowired
    protected MockMvc mockMvc;

    @MockitoBean
    protected MailService mailService;

    @Autowired
    private RedisTestCleaner rateLimitCleaner;

    /**
     * Mọi test dùng chung IP 127.0.0.1 và một Redis container: bộ đếm giới hạn đăng nhập của test trước
     * sẽ làm test sau bị 429 nếu không dọn.
     */
    @AfterEach
    void clearLoginRateLimits() {
        rateLimitCleaner.deleteByPattern("ratelimit:login:*", "ratelimit:oauth2-authorize:*", "ratelimit:ai:*");
    }

    @Autowired
    private JdbcTemplate auditJdbc;
    @Autowired
    private PlatformTransactionManager auditTransactionManager;

    /**
     * Audit ghi bằng recordIndependent (REQUIRES_NEW) đã commit thật, không rollback theo transaction của test.
     * Xóa trong transaction RIÊNG: @AfterEach của test @Transactional chạy bên trong transaction của test,
     * xóa ở đó sẽ bị rollback theo.
     */
    @AfterEach
    void clearAuditLogs() {
        TransactionTemplate tx = new TransactionTemplate(auditTransactionManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.executeWithoutResult(status -> auditJdbc.update("delete from audit_logs"));
    }
}
