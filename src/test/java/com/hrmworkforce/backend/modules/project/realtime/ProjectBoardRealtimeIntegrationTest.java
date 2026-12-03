package com.hrmworkforce.backend.modules.project.realtime;

import com.hrmworkforce.backend.modules.employee.repository.EmployeeRepository;
import com.hrmworkforce.backend.modules.notification.realtime.StompAuthInterceptor;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.event.TaskBoardChangedEvent;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 Kênh realtime của bảng việc (R1). Test chạy trong transaction của test (rollback cuối test) nên "commit" được mô phỏng
 bằng TransactionSynchronizationUtils.triggerAfterCommit(): đúng thứ Spring gọi khi commit thật; rollback thì không gọi.
 Lan là PM, An là thành viên, Dung ngoài dự án.
 */
@Transactional
class ProjectBoardRealtimeIntegrationTest extends AbstractIntegrationTest {

    @MockitoBean
    private SimpMessagingTemplate messagingTemplate;
    @Autowired
    private OrgTestData org;
    @Autowired
    private TestUserFactory users;
    @Autowired
    private TestEmployeeFactory employeeFactory;
    @Autowired
    private EmployeeRepository employeeRepository;
    @Autowired
    private ProjectMemberRepository memberRepository;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private ApplicationEventPublisher publisher;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private StompAuthInterceptor interceptor;
    @Autowired
    private Clock clock;

    private String lanToken;
    private String anToken;
    private String dungToken;
    private UUID project;
    private String destination;

    @BeforeEach
    void setUp() throws Exception {
        LocalDate today = LocalDate.now(clock.withZone(OrgConstants.BUSINESS_ZONE));
        UUID hn = org.office("RTHN");
        UUID dev = org.department("RTDEV", false);
        UUID sales = org.department("RTSALE", false);
        UUID chi = org.employee("Chi", hn, dev, null);
        UUID lan = org.employee("Lan", hn, sales, null);
        UUID an = org.employee("An", hn, dev, null);
        UUID dung = org.employee("Dung", hn, sales, null);
        org.head(dev, chi);
        String chiToken = token("chi@rt.test", RoleCodes.MANAGER, chi);
        lanToken = token("lan@rt.test", RoleCodes.EMPLOYEE, lan);
        anToken = token("an@rt.test", RoleCodes.EMPLOYEE, an);
        dungToken = token("dung@rt.test", RoleCodes.EMPLOYEE, dung);

        project = UUID.fromString(read(send(post("/api/projects"), chiToken, """
                {"code": "RT", "name": "Realtime", "type": "INTERNAL", "billable": false, "ownerDepartmentId": "%s",
                 "officeId": "%s", "pmEmployeeId": "%s", "pmAllocationPercent": 50, "startDate": "%s"}
                """.formatted(dev, hn, lan, today.minusDays(30))).andExpect(status().isCreated()), "$.data.id"));
        ProjectMember row = new ProjectMember();
        row.setProjectId(project);
        row.setEmployeeId(an);
        row.setRole(ProjectRole.MEMBER);
        row.setAllocationPercent(50);
        row.setFromDate(today.minusDays(30));
        memberRepository.saveAndFlush(row);
        destination = "/topic/projects/" + project + "/board";
    }

    // ===== Đẩy tín hiệu

    @Test
    @DisplayName("RT-1 đổi trạng thái một việc: sau commit có đúng một tín hiệu tới kênh board của dự án")
    void rt1_statusChangePushesOneSignalAfterCommit() throws Exception {
        ResultActions created = send(post("/api/projects/" + project + "/tasks"), lanToken, "{\"title\": \"Việc\"}");
        String id = read(created, "$.data.card.id");
        int version = read(created, "$.data.card.version");
        send(post("/api/tasks/" + id + "/transitions"), lanToken,
                "{\"to\": \"IN_PROGRESS\", \"version\": %d}".formatted(version)).andExpect(status().isOk());

        verify(messagingTemplate, never()).convertAndSend(any(String.class), any(Object.class));
        TransactionSynchronizationUtils.triggerAfterCommit();

        ArgumentCaptor<String> sent = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(messagingTemplate, times(1)).convertAndSend(sent.capture(), payload.capture());
        assertThat(sent.getValue()).isEqualTo(destination);
        assertThat(payload.getValue()).isEqualTo(new ProjectBoardPushListener.BoardSignal(project.toString()));
    }

    @Test
    @DisplayName("RT-2 transaction rollback: không gửi tín hiệu nào")
    void rt2_rollbackSendsNothing() {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        assertThatThrownBy(() -> template.executeWithoutResult(status -> {
            publisher.publishEvent(new TaskBoardChangedEvent(project));
            throw new IllegalStateException("lỗi sau khi ghi việc");
        })).isInstanceOf(IllegalStateException.class);

        verify(messagingTemplate, never()).convertAndSend(any(String.class), any(Object.class));
    }

    @Test
    @DisplayName("RT-3 một transaction đổi 3 việc cùng dự án: chỉ gửi một lần")
    void rt3_threeTasksInOneTransactionSendOnce() throws Exception {
        for (int i = 0; i < 3; i++) {
            send(post("/api/projects/" + project + "/tasks"), lanToken, "{\"title\": \"Việc " + i + "\"}")
                    .andExpect(status().isCreated());
        }
        TransactionSynchronizationUtils.triggerAfterCommit();
        verify(messagingTemplate, times(1)).convertAndSend(any(String.class), any(Object.class));

        // Commit thật qua TransactionTemplate: ba sự kiện cùng dự án vẫn chỉ ra một tín hiệu
        clearInvocations(messagingTemplate);
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        template.executeWithoutResult(status -> {
            for (int i = 0; i < 3; i++) {
                publisher.publishEvent(new TaskBoardChangedEvent(project));
            }
        });
        verify(messagingTemplate, times(1)).convertAndSend(any(String.class), any(Object.class));
    }

    // ===== Quyền subscribe

    @Test
    @DisplayName("RT-4 thành viên subscribe được kênh board; người ngoài, đích lạ bị từ chối; kênh thông báo vẫn cho")
    void rt4_subscriptionIsGuarded() {
        Principal an = connect(anToken);
        Principal dung = connect(dungToken);

        assertThatCode(() -> subscribe(an, destination)).doesNotThrowAnyException();
        assertThatThrownBy(() -> subscribe(dung, destination)).isInstanceOf(MessagingException.class);
        assertThatThrownBy(() -> subscribe(an, "/topic/other")).isInstanceOf(MessagingException.class);
        assertThatCode(() -> subscribe(dung, "/user/queue/notifications")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("RT-5 UUID sai định dạng trong đích: từ chối bằng MessagingException, không lỗi 500")
    void rt5_malformedProjectIdIsRejected() {
        Principal an = connect(anToken);

        assertThatThrownBy(() -> subscribe(an, "/topic/projects/not-a-uuid/board")).isInstanceOf(MessagingException.class);
        assertThatThrownBy(() -> subscribe(an, "/topic/projects//board")).isInstanceOf(MessagingException.class);
        assertThatThrownBy(() -> subscribe(an, "/topic/projects/board")).isInstanceOf(MessagingException.class);
        assertThatThrownBy(() -> subscribe(an, "/topic/projects/" + UUID.randomUUID() + "/board"))
                .isInstanceOf(MessagingException.class);
    }

    // ===== Hỗ trợ

    // Chạy CONNECT qua interceptor thật để lấy Authentication y như lúc nối thật
    private Principal connect(String bearer) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.addNativeHeader("Authorization", bearer);
        accessor.setLeaveMutable(true);
        Message<byte[]> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        interceptor.preSend(message, null);
        return accessor.getUser();
    }

    private void subscribe(Principal user, String path) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setSessionId("s1");
        accessor.setSubscriptionId("sub-1");
        accessor.setDestination(path);
        accessor.setUser(user);
        interceptor.preSend(MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders()), null);
    }

    private String token(String email, String role, UUID employeeId) {
        var user = users.create(email, UserStatus.ACTIVE, role);
        return tokens.bearer(employeeFactory.link(user, employeeRepository.findById(employeeId).orElseThrow()));
    }

    private static <T> T read(ResultActions result, String path) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), path);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String token, String json) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, token);
        if (json != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return mockMvc.perform(request);
    }
}
