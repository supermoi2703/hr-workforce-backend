package com.hrmworkforce.backend.modules.approval;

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
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.RecordingApprovalHandler;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Không bao giờ tự duyệt: người tạo nằm trong bước thì được thay bằng cấp trên
 * (quản lý → trưởng phòng → HR cùng văn phòng → HR toàn công ty → ADMIN), trừ khi bước khai báo
 * requesterCountsAsApproval. Mỗi test tự dựng đúng những người cần (DB không có user seed sẵn).
 */
@Transactional
class ApproverEscalationIntegrationTest extends AbstractIntegrationTest {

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
    private JdbcTemplate jdbc;

    private final UUID hanoi = UUID.randomUUID();
    private final UUID danang = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        handler.reset();
        rolePermissionService.evictAll();
        /*
         Người nhận chuyển cấp là "mọi HR/ADMIN đang hoạt động": tài khoản do test không chạy trong giao dịch để lại làm
         danh sách dài thêm tùy thứ tự chạy (CI fail ở #70, #73). Vô hiệu chúng trong giao dịch của test này, rollback sau.
         */
        jdbc.update("""
                update users set status = 'DISABLED' where status = 'ACTIVE' and id in (
                    select ur.user_id from user_roles ur join roles r on r.id = ur.role_id
                    where r.code in ('HR', 'HR_COMPANY', 'ADMIN'))
                """);
    }

    @AfterEach
    void tearDown() {
        people.logout();
        handler.reset();
        rolePermissionService.evictAll();
    }

    @Test
    void hrRequesterIsReplacedByAnotherHrOfTheSameOffice() {
        User chi = people.person("esc.chi@test.com", RoleCodes.HR, danang);
        User hoa = people.person("esc.hoa@test.com", RoleCodes.HR, danang);
        people.person("esc.hanoi-hr@test.com", RoleCodes.HR, hanoi);

        ApprovalSummary submitted = submit(chi, StepSpec.of("Office HR", ApproverRule.OFFICE_HR));

        assertThat(approvers(chi, submitted)).extracting(ApproverResponse::userId, ApproverResponse::assignment)
                .containsExactly(Tuple.tuple(hoa.getId(), ApproverAssignment.RULE));
    }

    @Test
    void onlyHrOfTheOfficeIsEscalatedToCompanyHr() {
        User chi = people.person("esc.chi@test.com", RoleCodes.HR, danang);
        User hanoiHr = people.person("esc.hanoi-hr@test.com", RoleCodes.HR, hanoi);

        ApprovalSummary submitted = submit(chi, StepSpec.of("Office HR", ApproverRule.OFFICE_HR));

        assertThat(approvers(chi, submitted)).extracting(ApproverResponse::userId, ApproverResponse::assignment)
                .containsExactly(Tuple.tuple(hanoiHr.getId(), ApproverAssignment.ESCALATED_REQUESTER_IS_APPROVER));
        assertThat(timeline(chi, submitted)).filteredOn(h -> h.action() == HistoryAction.ESCALATED)
                .singleElement()
                .satisfies(h -> assertThat(h.metadata()).containsEntry("reason", "ESCALATED_REQUESTER_IS_APPROVER"));
    }

    @Test
    void onlyHrOfTheCompanyIsEscalatedToAdmin() {
        User chi = people.person("esc.chi@test.com", RoleCodes.HR, danang);
        User admin = people.person("esc.admin@test.com", RoleCodes.ADMIN, null); // Admin không có hồ sơ

        ApprovalSummary submitted = submit(chi, StepSpec.of("Office HR", ApproverRule.OFFICE_HR));

        assertThat(approvers(chi, submitted)).extracting(ApproverResponse::userId)
                .containsExactly(admin.getId());
        people.login(admin);
        assertThat(approvalService.approve(submitted.id(), null).status()).isEqualTo(ApprovalStatus.APPROVED);
    }

    @Test
    void requesterInAnAllStepIsReplacedBySuperiorNotAutoApproved() {
        User pm = people.person("esc.pm@test.com", RoleCodes.EMPLOYEE, hanoi);
        User head = people.person("esc.head@test.com", RoleCodes.MANAGER, hanoi);
        User hr = people.person("esc.hr@test.com", RoleCodes.HR, hanoi);

        ApprovalSummary submitted = submit(pm, specific("Head + PM", ApprovalMode.ALL, head, pm));

        assertThat(approvers(pm, submitted)).extracting(ApproverResponse::userId, ApproverResponse::assignment)
                .containsExactlyInAnyOrder(
                        Tuple.tuple(head.getId(), ApproverAssignment.RULE),
                        Tuple.tuple(hr.getId(), ApproverAssignment.ESCALATED_REQUESTER_IS_APPROVER));

        people.login(head);
        assertThat(approvalService.approve(submitted.id(), null).status()).isEqualTo(ApprovalStatus.PENDING);
        people.login(hr);
        assertThat(approvalService.approve(submitted.id(), null).status()).isEqualTo(ApprovalStatus.APPROVED);
    }

    @Test
    void escalatedGroupCountsAsOneSeat() {
        User pm = people.person("esc.pm@test.com", RoleCodes.EMPLOYEE, hanoi);
        User head = people.person("esc.head@test.com", RoleCodes.MANAGER, hanoi);
        User hr1 = people.person("esc.hr1@test.com", RoleCodes.HR, hanoi);
        User hr2 = people.person("esc.hr2@test.com", RoleCodes.HR, hanoi);

        ApprovalSummary submitted = submit(pm, specific("Head + PM", ApprovalMode.ALL, head, pm));

        people.login(hr1);
        approvalService.approve(submitted.id(), null);
        people.login(head);
        assertThat(approvalService.approve(submitted.id(), null).status()).isEqualTo(ApprovalStatus.APPROVED);
        assertThat(approvers(pm, submitted)).filteredOn(a -> a.userId().equals(hr2.getId()))
                .singleElement()
                .satisfies(a -> assertThat(a.decision()).isEqualTo(ApproverDecision.NOT_REQUIRED));
    }

    @Test
    void declaredRequesterApprovalCountsWithoutEscalation() {
        User pm = people.person("esc.pm@test.com", RoleCodes.EMPLOYEE, hanoi);
        User head = people.person("esc.head@test.com", RoleCodes.MANAGER, hanoi);
        people.person("esc.hr@test.com", RoleCodes.HR, hanoi);

        ApprovalSummary submitted = submit(pm,
                specific("Head + PM", ApprovalMode.ALL, head, pm).withRequesterApproval());

        assertThat(approvers(pm, submitted))
                .extracting(ApproverResponse::userId, ApproverResponse::assignment, ApproverResponse::decision)
                .containsExactlyInAnyOrder(
                        Tuple.tuple(pm.getId(), ApproverAssignment.REQUESTER_PRE_APPROVED, ApproverDecision.APPROVED),
                        Tuple.tuple(head.getId(), ApproverAssignment.RULE, ApproverDecision.PENDING));

        people.login(head);
        assertThat(approvalService.approve(submitted.id(), null).status()).isEqualTo(ApprovalStatus.APPROVED);
    }

    @Test
    void stepSatisfiedByRequesterAloneCompletesImmediately() {
        User pm = people.person("esc.pm@test.com", RoleCodes.EMPLOYEE, hanoi);
        User hr = people.person("esc.hr@test.com", RoleCodes.HR, hanoi);

        ApprovalSummary submitted = submit(pm, specific("PM", ApprovalMode.ANY, pm).withRequesterApproval(),
                StepSpec.of("Office HR", ApproverRule.OFFICE_HR));

        assertThat(submitted.currentStepNo()).isEqualTo(2);
        people.login(hr);
        assertThat(approvalService.approve(submitted.id(), null).status()).isEqualTo(ApprovalStatus.APPROVED);
    }

    @Test
    void requesterWithoutProfileIsEscalatedToCompanyHr() {
        User admin = people.person("esc.admin@test.com", RoleCodes.ADMIN, null);
        User hr = people.person("esc.hr@test.com", RoleCodes.HR, hanoi);

        ApprovalSummary submitted = submit(admin, StepSpec.of("Office HR", ApproverRule.OFFICE_HR));

        assertThat(approvers(admin, submitted)).extracting(ApproverResponse::userId, ApproverResponse::assignment)
                .containsExactly(Tuple.tuple(hr.getId(), ApproverAssignment.ESCALATED_NO_APPROVER));
    }

    private ApprovalSummary submit(User who, StepSpec... steps) {
        people.login(who);
        return approvalService.submit(new SubmitApproval(RecordingApprovalHandler.TYPE, UUID.randomUUID(),
                "Escalation test", null, List.of(steps), List.of()));
    }

    private static StepSpec specific(String name, ApprovalMode mode, User... approvers) {
        return StepSpec.specific(name, mode, Arrays.stream(approvers).map(User::getEmployeeId).toList());
    }

    private List<ApproverResponse> approvers(User requester, ApprovalSummary submitted) {
        people.login(requester);
        return queryService.detail(submitted.id()).steps().getFirst().approvers();
    }

    private List<HistoryResponse> timeline(User requester, ApprovalSummary submitted) {
        people.login(requester);
        return queryService.detail(submitted.id()).timeline();
    }
}
