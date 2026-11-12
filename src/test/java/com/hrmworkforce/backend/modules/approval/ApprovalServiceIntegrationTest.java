package com.hrmworkforce.backend.modules.approval;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApprovalDetail;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApprovalSummary;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApproverResponse;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.HistoryResponse;
import com.hrmworkforce.backend.modules.approval.dto.StepSpec;
import com.hrmworkforce.backend.modules.approval.dto.SubmitApproval;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalMode;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.enums.ApproverAssignment;
import com.hrmworkforce.backend.modules.approval.enums.ApproverDecision;
import com.hrmworkforce.backend.modules.approval.enums.ApproverRule;
import com.hrmworkforce.backend.modules.approval.enums.HistoryAction;
import com.hrmworkforce.backend.modules.approval.enums.StepStatus;
import com.hrmworkforce.backend.modules.approval.service.ApprovalHandlerRegistry;
import com.hrmworkforce.backend.modules.approval.service.ApprovalQueryService;
import com.hrmworkforce.backend.modules.approval.service.ApprovalService;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.repository.AuditLogRepository;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.RecordingApprovalHandler;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Bảy kịch bản của bộ máy duyệt + các ràng buộc. Chạy trong transaction của test (rollback sau test).
 * Kịch bản đồng thời (6) và handler ném lỗi nằm ở ApprovalConcurrencyIntegrationTest (cần commit thật).
 * Mọi người ở văn phòng HANOI: lead và pm là người duyệt chỉ định, hr1 / hr2 là HR văn phòng.
 */
@Transactional
class ApprovalServiceIntegrationTest extends AbstractIntegrationTest {

    private static final ApprovalType TYPE = RecordingApprovalHandler.TYPE;

    @Autowired
    private ApprovalService approvalService;
    @Autowired
    private ApprovalQueryService queryService;
    @Autowired
    private ApprovalHandlerRegistry handlerRegistry;
    @Autowired
    private RecordingApprovalHandler handler;
    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private AuditLogRepository auditRepository;

    private final UUID hanoi = UUID.randomUUID();
    private User requester;
    private User lead;
    private User pm;
    private User hr1;
    private User hr2;
    private User outsider;

    @BeforeEach
    void setUp() {
        handler.reset();
        rolePermissionService.evictAll();
        requester = people.person("ap.requester@test.com", RoleCodes.EMPLOYEE, hanoi);
        lead = people.person("ap.lead@test.com", RoleCodes.MANAGER, hanoi);
        pm = people.person("ap.pm@test.com", RoleCodes.EMPLOYEE, hanoi);
        hr1 = people.person("ap.hr1@test.com", RoleCodes.HR, hanoi);
        hr2 = people.person("ap.hr2@test.com", RoleCodes.HR, hanoi);
        outsider = people.person("ap.outsider@test.com", RoleCodes.EMPLOYEE, UUID.randomUUID());
    }

    @AfterEach
    void tearDown() {
        people.logout();
        handler.reset();
        rolePermissionService.evictAll();
    }

    // ===== 7 kịch bản =====

    @Test
    void scenario1_singleStepApproved() {
        UUID refId = UUID.randomUUID();
        ApprovalSummary submitted = submit(requester, refId, specific("Lead", ApprovalMode.ANY, lead));

        assertThat(submitted.status()).isEqualTo(ApprovalStatus.PENDING);
        assertThat(submitted.currentStepNo()).isEqualTo(1);

        people.login(lead);
        ApprovalSummary approved = approvalService.approve(submitted.id(), "OK");

        assertThat(approved.status()).isEqualTo(ApprovalStatus.APPROVED);
        assertThat(approved.completedAt()).isNotNull();
        assertThat(handler.outcomesOf(refId)).singleElement().satisfies(outcome -> {
            assertThat(outcome.status()).isEqualTo(ApprovalStatus.APPROVED);
            assertThat(outcome.decidedByUserId()).isEqualTo(lead.getId());
            assertThat(outcome.requesterEmployeeId()).isEqualTo(requester.getEmployeeId());
        });
        assertThat(auditRepository.findAll()).extracting(log -> log.getAction())
                .contains(AuditAction.APPROVAL_SUBMITTED, AuditAction.APPROVAL_APPROVED);
    }

    @Test
    void scenario2_sequentialStepsStartOneAfterAnother() {
        ApprovalSummary submitted = submit(requester, UUID.randomUUID(),
                specific("Lead", ApprovalMode.ANY, lead), StepSpec.of("Office HR", ApproverRule.OFFICE_HR));

        people.login(hr1);
        assertThat(inbox()).isEmpty(); // bước 2 chưa bắt đầu

        people.login(lead);
        assertThat(inbox()).extracting(ApprovalSummary::id).containsExactly(submitted.id());
        ApprovalSummary afterLead = approvalService.approve(submitted.id(), null);
        assertThat(afterLead.status()).isEqualTo(ApprovalStatus.PENDING);
        assertThat(afterLead.currentStepNo()).isEqualTo(2);
        assertThat(afterLead.currentStepName()).isEqualTo("Office HR");
        assertThat(inbox()).isEmpty();

        people.login(hr1);
        assertThat(inbox()).extracting(ApprovalSummary::id).containsExactly(submitted.id());
        assertThat(approvalService.approve(submitted.id(), null).status()).isEqualTo(ApprovalStatus.APPROVED);
        people.login(hr2);
        assertThat(inbox()).isEmpty();
    }

    @Test
    void scenario3_parallelAllNeedsEveryApprover() {
        UUID refId = UUID.randomUUID();
        ApprovalSummary submitted = submit(requester, refId, specific("Lead + PM", ApprovalMode.ALL, lead, pm));

        people.login(lead);
        assertThat(approvalService.approve(submitted.id(), null).status()).isEqualTo(ApprovalStatus.PENDING);
        assertThat(handler.outcomesOf(refId)).isEmpty();

        people.login(pm);
        assertThat(approvalService.approve(submitted.id(), null).status()).isEqualTo(ApprovalStatus.APPROVED);
        assertThat(handler.count(refId, ApprovalStatus.APPROVED)).isEqualTo(1);
    }

    @Test
    void scenario3b_parallelAnyNeedsOneApprover() {
        ApprovalSummary submitted = submit(requester, UUID.randomUUID(),
                specific("Lead or PM", ApprovalMode.ANY, lead, pm));

        people.login(pm);
        assertThat(approvalService.approve(submitted.id(), null).status()).isEqualTo(ApprovalStatus.APPROVED);

        assertThat(approvers(submitted.id(), 1))
                .anySatisfy(a -> {
                    assertThat(a.userId()).isEqualTo(lead.getId());
                    assertThat(a.decision()).isEqualTo(ApproverDecision.NOT_REQUIRED);
                });
    }

    @Test
    void scenario4_oneRejectionRejectsTheWholeRequest() {
        UUID refId = UUID.randomUUID();
        ApprovalSummary submitted = submit(requester, refId,
                specific("Lead", ApprovalMode.ANY, lead), StepSpec.of("Office HR", ApproverRule.OFFICE_HR));

        people.login(lead);
        ApprovalSummary rejected = approvalService.reject(submitted.id(), "Dự án đang gấp");

        assertThat(rejected.status()).isEqualTo(ApprovalStatus.REJECTED);
        ApprovalDetail detail = detail(submitted.id());
        assertThat(detail.steps()).extracting(s -> s.status())
                .containsExactly(StepStatus.REJECTED, StepStatus.CANCELLED);
        assertThat(handler.outcomesOf(refId)).singleElement().satisfies(outcome -> {
            assertThat(outcome.status()).isEqualTo(ApprovalStatus.REJECTED);
            assertThat(outcome.comment()).isEqualTo("Dự án đang gấp");
        });
    }

    @Test
    void scenario5_emptyStepIsEscalatedToOfficeHr() {
        // OrgDirectory bản giả lập chưa biết quản lý → bước DIRECT_MANAGER không có ai
        ApprovalSummary submitted = submit(requester, UUID.randomUUID(),
                StepSpec.of("Direct manager", ApproverRule.DIRECT_MANAGER));

        assertThat(approvers(submitted.id(), 1))
                .extracting(ApproverResponse::userId, ApproverResponse::assignment)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(hr1.getId(), ApproverAssignment.ESCALATED_NO_APPROVER),
                        org.assertj.core.groups.Tuple.tuple(hr2.getId(), ApproverAssignment.ESCALATED_NO_APPROVER));
        assertThat(timeline(submitted.id())).extracting(HistoryResponse::action)
                .containsExactly(HistoryAction.SUBMITTED, HistoryAction.STEP_STARTED, HistoryAction.ESCALATED);

        people.login(hr2);
        assertThat(approvalService.approve(submitted.id(), null).status()).isEqualTo(ApprovalStatus.APPROVED);
    }

    @Test
    void scenario7_requesterWithdrawsPendingRequest() {
        UUID refId = UUID.randomUUID();
        ApprovalSummary submitted = submit(requester, refId, specific("Lead", ApprovalMode.ANY, lead));

        people.login(requester);
        assertThat(approvalService.withdraw(submitted.id(), "Đổi kế hoạch").status())
                .isEqualTo(ApprovalStatus.WITHDRAWN);
        assertThat(handler.count(refId, ApprovalStatus.WITHDRAWN)).isEqualTo(1);

        people.login(lead);
        assertThat(inbox()).isEmpty();
        assertError(() -> approvalService.approve(submitted.id(), null), ErrorCode.APPROVAL_NOT_PENDING);
    }

    // ===== Ràng buộc =====

    @Test
    void onlyOnePendingRequestPerRecord() {
        UUID refId = UUID.randomUUID();
        submit(requester, refId, specific("Lead", ApprovalMode.ANY, lead));

        assertError(() -> submit(requester, refId, specific("Lead", ApprovalMode.ANY, lead)),
                ErrorCode.APPROVAL_ALREADY_ACTIVE);
    }

    @Test
    void approvingTwiceIsRejected() {
        ApprovalSummary submitted = submit(requester, UUID.randomUUID(),
                specific("Lead + PM", ApprovalMode.ALL, lead, pm));

        people.login(lead);
        approvalService.approve(submitted.id(), null);
        assertError(() -> approvalService.approve(submitted.id(), null), ErrorCode.APPROVAL_ALREADY_DECIDED);
    }

    @Test
    void onlyCurrentApproversCanDecide() {
        ApprovalSummary submitted = submit(requester, UUID.randomUUID(), specific("Lead", ApprovalMode.ANY, lead));

        people.login(outsider); // không liên quan → như không tồn tại
        assertError(() -> approvalService.approve(submitted.id(), null), ErrorCode.APPROVAL_NOT_FOUND);

        people.login(hr1); // xem được (approval:read-all) nhưng không phải người duyệt
        assertError(() -> approvalService.approve(submitted.id(), null), ErrorCode.NOT_CURRENT_APPROVER);

        people.login(requester);
        assertError(() -> approvalService.approve(submitted.id(), null), ErrorCode.NOT_CURRENT_APPROVER);

        people.login(lead);
        assertError(() -> approvalService.withdraw(submitted.id(), null), ErrorCode.FORBIDDEN);
    }

    @Test
    void typeWithoutHandlerCannotBeSubmitted() {
        // Loại nào chưa có handler thì mới thử được; module nào thêm handler thì loại đó rời khỏi danh sách này
        ApprovalType unhandled = Arrays.stream(ApprovalType.values()).filter(type -> {
            try {
                handlerRegistry.require(type);
                return false;
            } catch (IllegalStateException ex) {
                return true;
            }
        }).findFirst().orElse(null);
        Assumptions.assumeTrue(unhandled != null, "Mọi loại yêu cầu đã có handler");

        people.login(requester);
        assertThatThrownBy(() -> approvalService.submit(new SubmitApproval(unhandled, UUID.randomUUID(),
                "Unhandled", null, List.of(specific("Lead", ApprovalMode.ANY, lead)), List.of())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("No ApprovalHandler");
    }

    @Test
    void watchersCanViewButNotDecide() {
        people.login(requester);
        ApprovalSummary submitted = approvalService.submit(new SubmitApproval(TYPE, UUID.randomUUID(), "Leave",
                null, List.of(specific("Lead", ApprovalMode.ANY, lead)), List.of(outsider.getEmployeeId())));

        people.login(outsider);
        assertThat(queryService.detail(submitted.id()).watcherUserIds()).containsExactly(outsider.getId());
        assertError(() -> approvalService.approve(submitted.id(), null), ErrorCode.NOT_CURRENT_APPROVER);
    }

    // ===== Tiện ích =====

    private ApprovalSummary submit(User who, UUID refId, StepSpec... steps) {
        people.login(who);
        return approvalService.submit(new SubmitApproval(TYPE, refId, "Request " + refId, null, List.of(steps),
                List.of()));
    }

    private static StepSpec specific(String name, ApprovalMode mode, User... approvers) {
        return StepSpec.specific(name, mode, java.util.Arrays.stream(approvers).map(User::getEmployeeId).toList());
    }

    private List<ApprovalSummary> inbox() {
        return queryService.inbox(null, Pageable.unpaged()).getContent();
    }

    private ApprovalDetail detail(UUID id) {
        people.login(requester);
        return queryService.detail(id);
    }

    private List<ApproverResponse> approvers(UUID id, int stepNo) {
        return detail(id).steps().get(stepNo - 1).approvers();
    }

    private List<HistoryResponse> timeline(UUID id) {
        return detail(id).timeline();
    }

    private static void assertError(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call).isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(code);
    }
}
