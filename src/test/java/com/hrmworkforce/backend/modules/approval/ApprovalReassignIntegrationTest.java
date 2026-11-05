package com.hrmworkforce.backend.modules.approval;

import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApprovalSummary;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApproverResponse;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.HistoryResponse;
import com.hrmworkforce.backend.modules.approval.dto.StepSpec;
import com.hrmworkforce.backend.modules.approval.dto.SubmitApproval;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalMode;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.approval.enums.ApproverAssignment;
import com.hrmworkforce.backend.modules.approval.enums.ApproverDecision;
import com.hrmworkforce.backend.modules.approval.enums.ApproverRule;
import com.hrmworkforce.backend.modules.approval.enums.HistoryAction;
import com.hrmworkforce.backend.modules.approval.service.ApprovalQueryService;
import com.hrmworkforce.backend.modules.approval.service.ApprovalService;
import com.hrmworkforce.backend.modules.organization.service.OrgUnitHeadService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.modules.user.service.UserAdminService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.RecordingApprovalHandler;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Giao lại bước đang chờ (C12): người duyệt bị khóa tài khoản, hoặc thôi làm trưởng đơn vị. Chạy qua API service thật
 * (UserAdminService.lock, OrgUnitHeadService.assignTeamLead) để kiểm tra cả listener. Sơ đồ tổ chức:
 * <pre>
 * Phòng PTPM (trưởng phòng: Chi, HN)
 * └── Team Backend (trưởng team: Bình, HN): An, Dũng (HN)
 * Ngoài phòng: Hà (HR, HN), Admin (không có hồ sơ)
 * </pre>
 */
@Transactional
class ApprovalReassignIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ApprovalService approvalService;
    @Autowired
    private ApprovalQueryService queryService;
    @Autowired
    private RecordingApprovalHandler handler;
    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private UserAdminService userAdminService;
    @Autowired
    private OrgUnitHeadService orgUnitHeadService;
    @Autowired
    private CurrentUserProvider currentUser;

    private final UUID hanoi = UUID.randomUUID();
    private final UUID backend = UUID.randomUUID();
    private User chi;
    private User binh;
    private User an;
    private User dung;
    private User ha;
    private User admin;

    @BeforeEach
    void setUp() {
        handler.reset();
        rolePermissionService.evictAll();
        UUID ptpm = UUID.randomUUID();
        chi = people.member("rea.chi@test.com", RoleCodes.MANAGER, ptpm, null, hanoi);
        binh = people.member("rea.binh@test.com", RoleCodes.MANAGER, ptpm, backend, hanoi);
        an = people.member("rea.an@test.com", RoleCodes.EMPLOYEE, ptpm, backend, hanoi);
        dung = people.member("rea.dung@test.com", RoleCodes.MANAGER, ptpm, backend, hanoi);
        ha = people.person("rea.ha@test.com", RoleCodes.HR, hanoi);
        admin = people.person("rea.admin@test.com", RoleCodes.ADMIN, null);
        people.department(ptpm, "PTPM", chi, false);
        people.team(backend, "Backend", ptpm, binh);
    }

    @AfterEach
    void tearDown() {
        people.logout();
        handler.reset();
        rolePermissionService.evictAll();
    }

    @Test
    void lockingTheApproverMovesThePendingStepUpTheChain() {
        ApprovalSummary submitted = submit(StepSpec.of("Manager", ApproverRule.DIRECT_MANAGER));

        lock(binh);

        assertThat(approvers(submitted))
                .extracting(ApproverResponse::userId, ApproverResponse::assignment, ApproverResponse::decision)
                .containsExactlyInAnyOrder(
                        Tuple.tuple(binh.getId(), ApproverAssignment.RULE, ApproverDecision.NOT_REQUIRED),
                        Tuple.tuple(chi.getId(), ApproverAssignment.ESCALATED_NO_APPROVER, ApproverDecision.PENDING));
        assertThat(timeline(submitted)).filteredOn(h -> h.action() == HistoryAction.REASSIGNED)
                .singleElement()
                .satisfies(h -> assertThat(h.metadata())
                        .containsEntry("reason", "ACCOUNT_REVOKED")
                        .containsEntry("fromUserIds", List.of(binh.getId().toString()))
                        .containsEntry("toUserIds", List.of(chi.getId().toString())));

        people.login(chi);
        assertThat(approvalService.approve(submitted.id(), null).status()).isEqualTo(ApprovalStatus.APPROVED);
    }

    @Test
    void anyStepWithAnotherApproverOnlyDropsTheLockedOne() {
        ApprovalSummary submitted = submit(specific(ApprovalMode.ANY, binh, chi));

        lock(binh);

        assertThat(approvers(submitted)).extracting(ApproverResponse::userId, ApproverResponse::decision)
                .containsExactlyInAnyOrder(
                        Tuple.tuple(binh.getId(), ApproverDecision.NOT_REQUIRED),
                        Tuple.tuple(chi.getId(), ApproverDecision.PENDING));
    }

    @Test
    void allStepKeepsTheSeatOfTheLockedApprover() {
        ApprovalSummary submitted = submit(specific(ApprovalMode.ALL, binh, chi));
        people.login(chi);
        approvalService.approve(submitted.id(), null);

        lock(binh);

        // Chỗ của Bình không bị bỏ: chuỗi đẩy lên của An (Bình bị khóa, Chi đã có trong bước) → HR văn phòng
        assertThat(approvers(submitted))
                .extracting(ApproverResponse::userId, ApproverResponse::assignment, ApproverResponse::decision)
                .containsExactlyInAnyOrder(
                        Tuple.tuple(binh.getId(), ApproverAssignment.RULE, ApproverDecision.NOT_REQUIRED),
                        Tuple.tuple(chi.getId(), ApproverAssignment.RULE, ApproverDecision.APPROVED),
                        Tuple.tuple(ha.getId(), ApproverAssignment.ESCALATED_NO_APPROVER, ApproverDecision.PENDING));
        people.login(ha);
        assertThat(approvalService.approve(submitted.id(), null).status()).isEqualTo(ApprovalStatus.APPROVED);
    }

    @Test
    void decidedApproverIsNotTouched() {
        ApprovalSummary submitted = submit(StepSpec.of("Manager", ApproverRule.DIRECT_MANAGER),
                StepSpec.of("Office HR", ApproverRule.OFFICE_HR));
        people.login(binh);
        approvalService.approve(submitted.id(), null);

        lock(binh);

        assertThat(timeline(submitted)).extracting(HistoryResponse::action).doesNotContain(HistoryAction.REASSIGNED);
    }

    @Test
    void newTeamLeadTakesOverThePendingDirectManagerStep() {
        ApprovalSummary submitted = submit(StepSpec.of("Manager", ApproverRule.DIRECT_MANAGER));

        people.login(admin);
        orgUnitHeadService.assignTeamLead(backend, dung.getEmployeeId());

        assertThat(approvers(submitted)).extracting(ApproverResponse::userId, ApproverResponse::decision)
                .containsExactlyInAnyOrder(
                        Tuple.tuple(binh.getId(), ApproverDecision.NOT_REQUIRED),
                        Tuple.tuple(dung.getId(), ApproverDecision.PENDING));
        assertThat(timeline(submitted)).filteredOn(h -> h.action() == HistoryAction.REASSIGNED)
                .singleElement()
                .satisfies(h -> assertThat(h.metadata()).containsEntry("reason", "UNIT_HEAD_CHANGED"));
    }

    @Test
    void specificStepIsKeptWhenTheHeadChanges() {
        ApprovalSummary submitted = submit(specific(ApprovalMode.ANY, binh));

        people.login(admin);
        orgUnitHeadService.assignTeamLead(backend, dung.getEmployeeId());

        assertThat(approvers(submitted)).extracting(ApproverResponse::userId, ApproverResponse::decision)
                .containsExactly(Tuple.tuple(binh.getId(), ApproverDecision.PENDING));
    }

    private ApprovalSummary submit(StepSpec... steps) {
        people.login(an);
        return approvalService.submit(new SubmitApproval(RecordingApprovalHandler.TYPE, UUID.randomUUID(),
                "Reassign test", null, List.of(steps), List.of()));
    }

    private static StepSpec specific(ApprovalMode mode, User... approvers) {
        return StepSpec.specific("Specific", mode, Arrays.stream(approvers).map(User::getEmployeeId).toList());
    }

    private void lock(User user) {
        people.login(admin);
        userAdminService.lock(currentUser.require(), user.getId());
    }

    private List<ApproverResponse> approvers(ApprovalSummary submitted) {
        people.login(admin);
        return queryService.detail(submitted.id()).steps().getFirst().approvers();
    }

    private List<HistoryResponse> timeline(ApprovalSummary submitted) {
        people.login(admin);
        return queryService.detail(submitted.id()).timeline();
    }
}
