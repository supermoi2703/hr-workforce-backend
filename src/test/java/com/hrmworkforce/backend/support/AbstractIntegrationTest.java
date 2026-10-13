package com.hrmworkforce.backend.support;

import com.hrmworkforce.backend.infrastructure.mail.MailService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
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
@Import(TestcontainersConfiguration.class)
public abstract class AbstractIntegrationTest {

    @Autowired
    protected MockMvc mockMvc;

    @MockitoBean
    protected MailService mailService;
}
