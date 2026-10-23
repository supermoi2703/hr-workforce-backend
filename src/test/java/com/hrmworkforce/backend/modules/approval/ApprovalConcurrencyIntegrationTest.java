package com.hrmworkforce.backend.modules.approval;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApprovalSummary;
import com.hrmworkforce.backend.modules.approval.dto.StepSpec;
import com.hrmworkforce.backend.modules.approval.dto.SubmitApproval;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalMode;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.approval.service.ApprovalService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.ApprovalEventRecorder;
import com.hrmworkforce.backend.support.RecordingApprovalHandler;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Kịch bản cần commit thật: duyệt đồng thời (6), handler ném lỗi làm cả lần duyệt quay lại, submit ngoài transaction.
 * KHÔNG @Transactional (event AFTER_COMMIT và khóa dòng giữa 2 luồng chỉ có khi commit thật) → dọn dữ liệu thủ công
 * (người có email "apc.*@test.com").
 */
class ApprovalConcurrencyIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ApprovalService approvalService;
    @Autowired
    private RecordingApprovalHandler handler;
    @Autowired
    private ApprovalEventRecorder events;
    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private final UUID office = UUID.randomUUID();
    private User requester;
    private User first;
    private User second;

    @BeforeEach
    void setUp() {
        cleanUp();
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> {
            requester = people.person("apc.requester@test.com", RoleCodes.EMPLOYEE, office);
            first = people.person("apc.first@test.com", RoleCodes.MANAGER, office);
            second = people.person("apc.second@test.com", RoleCodes.MANAGER, office);
        });
    }

    @AfterEach
    void tearDown() {
        people.logout();
        cleanUp();
    }

    @Test
    void scenario6_concurrentApprovalsInAllStepCompleteExactlyOnce() throws Exception {
        UUID refId = UUID.randomUUID();
        ApprovalSummary submitted = submit(refId, ApprovalMode.ALL);

        List<Outcome> outcomes = approveConcurrently(submitted.id());

        assertThat(outcomes).allSatisfy(o -> assertThat(o.error()).isNull()); // chạy lần lượt nhờ khóa dòng
        assertThat(status(submitted.id())).isEqualTo("APPROVED");
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from approval_step_approvers a join approval_steps s on s.id = a.step_id
                where s.request_id = ? and a.decision = 'APPROVED'
                """, Integer.class, submitted.id())).isEqualTo(2); // không ghi đè quyết định của nhau
        assertThat(handler.count(refId, ApprovalStatus.APPROVED)).isEqualTo(1);
        assertThat(events.completedOf(submitted.id())).hasSize(1);
    }

    @Test
    void scenario6b_concurrentApprovalsInAnyStepLetOnlyOneWin() throws Exception {
        UUID refId = UUID.randomUUID();
        ApprovalSummary submitted = submit(refId, ApprovalMode.ANY);

        List<Outcome> outcomes = approveConcurrently(submitted.id());

        assertThat(outcomes).filteredOn(o -> o.error() == null).hasSize(1);
        assertThat(outcomes).filteredOn(o -> o.error() != null).singleElement()
                .satisfies(o -> assertThat(o.error()).isInstanceOf(BusinessException.class)
                        .extracting(ex -> ((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.APPROVAL_NOT_PENDING));
        assertThat(handler.count(refId, ApprovalStatus.APPROVED)).isEqualTo(1);
        assertThat(events.completedOf(submitted.id())).hasSize(1);
    }

    @Test
    void handlerFailureRollsBackTheDecision() {
        UUID refId = UUID.randomUUID();
        ApprovalSummary submitted = submit(refId, ApprovalMode.ANY);
        handler.failOnApprove(refId);

        people.login(first);
        assertThatThrownBy(() -> approvalService.approve(submitted.id(), null))
                .isInstanceOf(IllegalStateException.class);

        assertThat(status(submitted.id())).isEqualTo("PENDING");
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from approval_step_approvers a join approval_steps s on s.id = a.step_id
                where s.request_id = ? and a.decision = 'PENDING'
                """, Integer.class, submitted.id())).isEqualTo(2);
        assertThat(events.completedOf(submitted.id())).isEmpty();
    }

    @Test
    void submitRequiresTheCallersTransaction() {
        people.login(requester);
        assertThatThrownBy(() -> approvalService.submit(command(UUID.randomUUID(), ApprovalMode.ANY)))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    private ApprovalSummary submit(UUID refId, ApprovalMode mode) {
        people.login(requester);
        ApprovalSummary submitted = new TransactionTemplate(transactionManager)
                .execute(status -> approvalService.submit(command(refId, mode)));
        people.logout();
        return submitted;
    }

    private SubmitApproval command(UUID refId, ApprovalMode mode) {
        return new SubmitApproval(RecordingApprovalHandler.TYPE, refId, "Concurrent", null,
                List.of(StepSpec.specific("Two approvers", mode,
                        List.of(first.getEmployeeId(), second.getEmployeeId()))), List.of());
    }

    private record Outcome(ApprovalSummary result, Throwable error) {
    }

    /** Hai người bấm duyệt cùng lúc (mỗi luồng một SecurityContext và một transaction riêng). */
    private List<Outcome> approveConcurrently(UUID requestId) throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Outcome>> futures = new ArrayList<>();
            for (User approver : List.of(first, second)) {
                futures.add(pool.submit(() -> {
                    people.login(approver);
                    try {
                        ready.countDown();
                        go.await(5, TimeUnit.SECONDS);
                        return new Outcome(approvalService.approve(requestId, null), null);
                    } catch (RuntimeException ex) {
                        return new Outcome(null, ex);
                    } finally {
                        people.logout();
                    }
                }));
            }
            ready.await(5, TimeUnit.SECONDS);
            go.countDown();
            List<Outcome> outcomes = new ArrayList<>();
            for (Future<Outcome> future : futures) {
                outcomes.add(future.get(20, TimeUnit.SECONDS));
            }
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }

    private String status(UUID requestId) {
        return jdbcTemplate.queryForObject("select status from approval_requests where id = ?", String.class,
                requestId);
    }

    private void cleanUp() {
        handler.reset();
        events.reset();
        rolePermissionService.evictAll();
        jdbcTemplate.update("""
                delete from approval_requests where requester_user_id in
                    (select id from users where email like 'apc.%@test.com')
                """);
        jdbcTemplate.update("delete from users where email like 'apc.%@test.com'");
        jdbcTemplate.update("delete from employees where work_email like 'apc.%@test.com'");
    }
}
