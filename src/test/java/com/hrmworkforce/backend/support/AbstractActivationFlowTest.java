package com.hrmworkforce.backend.support;

import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Lớp cha cho test luồng tạo tài khoản / kích hoạt.
 * <p>
 * KHÔNG dùng @Transactional: listener gửi OTP chạy AFTER_COMMIT, mà transaction của test luôn rollback nên
 * listener sẽ không bao giờ chạy. Thay vào đó dữ liệu được dọn thủ công sau mỗi test
 * (user có email "p5.*@test.com", key Redis otp:* và ratelimit:*).
 */
public abstract class AbstractActivationFlowTest extends AbstractIntegrationTest {

    protected static final String TEMPLATE = "mail/account-activation";

    @Autowired
    protected TestUserFactory users;
    @Autowired
    protected TestTokens tokens;
    @Autowired
    protected JdbcTemplate jdbcTemplate;
    @Autowired
    protected RedisTestCleaner redisCleaner;
    @Autowired
    protected RolePermissionService rolePermissionService;

    @BeforeEach
    void cleanBefore() {
        cleanUp();
    }

    @AfterEach
    void cleanAfter() {
        cleanUp();
    }

    private void cleanUp() {
        jdbcTemplate.update("delete from users where email like 'p5.%@test.com'");
        redisCleaner.deleteByPattern("otp:*", "ratelimit:*");
        rolePermissionService.evictAll();
    }

    protected ResultActions createUser(String bearer, String json) throws Exception {
        return mockMvc.perform(post("/api/users")
                .header(HttpHeaders.AUTHORIZATION, bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    protected ResultActions activate(String email, String otp, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/activation")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"otp\":\"%s\",\"password\":\"%s\"}".formatted(email, otp, password)));
    }

    protected ResultActions resendPublic(String email) throws Exception {
        return mockMvc.perform(post("/api/auth/activation/resend")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\"}".formatted(email)));
    }

    /** Chờ email kích hoạt (gửi bất đồng bộ) và lấy OTP mới nhất từ biến truyền vào template. */
    protected String awaitOtp(String email) {
        return awaitOtp(email, TEMPLATE);
    }

    /** Chờ email dùng template này và lấy OTP mới nhất (vd "mail/password-reset-code"). */
    @SuppressWarnings("unchecked")
    protected String awaitOtp(String email, String template) {
        ArgumentCaptor<Map<String, Object>> variables = ArgumentCaptor.forClass(Map.class);
        verify(mailService, timeout(5000).atLeastOnce())
                .send(eq(email), anyString(), eq(template), variables.capture(), anyString());
        List<Map<String, Object>> all = variables.getAllValues();
        return (String) all.getLast().get("otp");
    }

    /**
     * Đúng N email kích hoạt đã gửi tới địa chỉ này. Dùng after() (đợi hết thời gian rồi mới đếm) thay vì timeout()
     * (trả về ngay khi đủ N) để bắt được cả trường hợp có email thừa gửi muộn.
     */
    protected void verifyMailCount(String email, int expected) {
        verifyMailCount(email, TEMPLATE, expected);
    }

    protected void verifyMailCount(String email, String template, int expected) {
        verify(mailService, after(1500).times(expected))
                .send(eq(email), anyString(), eq(template), org.mockito.ArgumentMatchers.anyMap(), anyString());
    }

    protected void verifyAnyMailSent(String email, String template) {
        verify(mailService, timeout(5000).atLeastOnce())
                .send(eq(email), anyString(), eq(template), org.mockito.ArgumentMatchers.anyMap(), anyString());
    }
}
