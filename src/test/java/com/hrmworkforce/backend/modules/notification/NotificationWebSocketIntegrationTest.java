package com.hrmworkforce.backend.modules.notification;

import com.hrmworkforce.backend.infrastructure.mail.MailService;
import com.hrmworkforce.backend.modules.notification.enums.NotificationType;
import com.hrmworkforce.backend.modules.notification.service.NotificationParams;
import com.hrmworkforce.backend.modules.notification.service.NotificationService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
import com.hrmworkforce.backend.support.TestcontainersConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.converter.JacksonJsonMessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import java.lang.reflect.Type;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Kênh realtime thật (server chạy cổng ngẫu nhiên): xác thực lúc CONNECT, mỗi người chỉ nhận tín hiệu của mình.
 * Context riêng (RANDOM_PORT) nên giữ đúng một lớp test này.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class NotificationWebSocketIntegrationTest {

    @LocalServerPort
    private int port;
    @MockitoBean
    private MailService mailService;
    @Autowired
    private NotificationService notificationService;
    @Autowired
    private TestUserFactory users;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private WebSocketStompClient client;
    private User an;
    private User binh;

    @BeforeEach
    void setUp() {
        cleanUp();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            an = users.create("ntfws.an@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
            binh = users.create("ntfws.binh@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        });
        client = new WebSocketStompClient(new StandardWebSocketClient());
        client.setMessageConverter(new JacksonJsonMessageConverter());
    }

    @AfterEach
    void tearDown() {
        client.stop();
        cleanUp();
    }

    @Test
    void subscriberReceivesOnlyOwnUnreadCountAfterCommit() throws Exception {
        BlockingQueue<Map<?, ?>> anInbox = subscribe(connect(tokens.bearer(an)));
        BlockingQueue<Map<?, ?>> binhInbox = subscribe(connect(tokens.bearer(binh)));

        notificationService.notifyUsers(NotificationType.APPROVAL_PENDING, List.of(an.getId()),
                NotificationParams.of("title", "Nghỉ phép"), "/approvals/x");

        Map<?, ?> signal = anInbox.poll(5, TimeUnit.SECONDS);
        assertThat(signal).isNotNull();
        assertThat(((Number) signal.get("unreadCount")).longValue()).isEqualTo(1);
        assertThat(binhInbox.poll(1, TimeUnit.SECONDS)).isNull();
    }

    @Test
    void connectWithoutValidTokenIsRejected() {
        assertThatThrownBy(() -> connect(null)).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> connect("Bearer not-a-jwt")).isInstanceOf(Exception.class);
    }

    @Test
    void subscribingToAnotherDestinationIsRejected() throws Exception {
        StompSession session = connect(tokens.bearer(an));
        session.subscribe("/queue/notifications-user" + binh.getId(), new Collector(new LinkedBlockingQueue<>()));

        // Server trả ERROR và đóng phiên
        for (int i = 0; i < 50 && session.isConnected(); i++) {
            TimeUnit.MILLISECONDS.sleep(100);
        }
        assertThat(session.isConnected()).isFalse();
    }

    private StompSession connect(String bearer) throws Exception {
        StompHeaders connectHeaders = new StompHeaders();
        if (bearer != null) {
            connectHeaders.add("Authorization", bearer);
        }
        return client.connectAsync("ws://localhost:" + port + "/ws", new WebSocketHttpHeaders(), connectHeaders,
                new StompSessionHandlerAdapter() {
                }).get(5, TimeUnit.SECONDS);
    }

    private BlockingQueue<Map<?, ?>> subscribe(StompSession session) throws InterruptedException {
        BlockingQueue<Map<?, ?>> inbox = new LinkedBlockingQueue<>();
        session.subscribe("/user/queue/notifications", new Collector(inbox));
        TimeUnit.MILLISECONDS.sleep(300); // SUBSCRIBE tới server trước khi gửi
        return inbox;
    }

    private record Collector(BlockingQueue<Map<?, ?>> inbox) implements StompFrameHandler {
        @Override
        public Type getPayloadType(StompHeaders headers) {
            return Map.class;
        }

        @Override
        public void handleFrame(StompHeaders headers, Object payload) {
            inbox.add((Map<?, ?>) payload);
        }
    }

    private void cleanUp() {
        jdbc.update("delete from users where email like 'ntfws.%@test.com'");
    }
}
