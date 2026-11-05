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
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.RecordingApprovalHandler;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Người duyệt tính theo NGƯỜI ĐƯỢC ĐỀ XUẤT (subjectEmployeeId), không bỏ ghế, và luật PM kiêm trưởng phòng
 * (docs/de-xuat/to-chuc-va-luat-duyet.md mục 3, 4). Sơ đồ tổ chức thật:
 * <pre>
 * Ban Giám đốc (giám đốc: Hùng, HN)
 * Phòng PTPM (trưởng phòng: Chi, HN)
 * └── Team Backend (trưởng team: Bình, HN): An (HN)
 * Ngoài phòng: Hà (HR, HN), Nga (HR, ĐN), Lan (PM, ĐN)
 * </pre>
 */
@Transactional
class ApproverSubjectIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ApprovalService approvalService;
    @Autowired
    private ApprovalQueryService queryService;
    @Autowired
    private RecordingApprovalHandler handler;
    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestEmployeeFactory employees;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private EmployeeQueryService employeeQueryService;

    private final UUID hanoi = UUID.randomUUID();
    private final UUID danang = UUID.randomUUID();
    private User hung;
    private User chi;
    private User binh;
    private User an;
    private User ha;
    private User nga;
    private User lan;
    private User admin;

    @BeforeEach
    void setUp() {
        handler.reset();
        rolePermissionService.evictAll();
        UUID bgd = UUID.randomUUID();
        UUID ptpm = UUID.randomUUID();
        UUID backend = UUID.randomUUID();
        hung = people.member("sub.hung@test.com", RoleCodes.MANAGER, bgd, null, hanoi);
        chi = people.member("sub.chi@test.com", RoleCodes.MANAGER, ptpm, null, hanoi);
        binh = people.member("sub.binh@test.com", RoleCodes.MANAGER, ptpm, backend, hanoi);
        an = people.member("sub.an@test.com", RoleCodes.EMPLOYEE, ptpm, backend, hanoi);
        ha = people.person("sub.ha@test.com", RoleCodes.HR, hanoi);
        nga = people.person("sub.nga@test.com", RoleCodes.HR, danang);
        lan = people.person("sub.lan@test.com", RoleCodes.EMPLOYEE, danang);
        admin = people.person("sub.admin@test.com", RoleCodes.ADMIN, null);
        people.department(bgd, "Ban Giám đốc", hung, true);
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
    void requestOfTheRequesterKeepsThemAsSubject() {
        ApprovalSummary submitted = submit(an, null, StepSpec.of("Manager", ApproverRule.DIRECT_MANAGER));

        assertThat(submitted.subjectEmployeeId()).isEqualTo(an.getEmployeeId());
        assertThat(approvers(submitted)).extracting(ApproverResponse::userId).containsExactly(binh.getId());
    }

    @Test
    void hrSubmittingForAnEmployeeGoesToThatEmployeesManager() {
        ApprovalSummary submitted = submit(ha, an, StepSpec.of("Manager", ApproverRule.DIRECT_MANAGER));

        assertThat(submitted.subjectEmployeeId()).isEqualTo(an.getEmployeeId());
        assertThat(submitted.officeId()).isEqualTo(hanoi);
        assertThat(approvers(submitted)).extracting(ApproverResponse::userId, ApproverResponse::assignment)
                .containsExactly(Tuple.tuple(binh.getId(), ApproverAssignment.RULE));
    }

    @Test
    void summaryCarriesTheSubjectNameOnlyForRequestsAboutSomeoneElse() {
        ApprovalSummary forAn = submit(ha, an, StepSpec.of("Manager", ApproverRule.DIRECT_MANAGER));
        ApprovalSummary own = submit(an, null, StepSpec.of("Manager", ApproverRule.DIRECT_MANAGER));
        String anName = employeeQueryService.findById(an.getEmployeeId()).orElseThrow().fullName();

        people.login(admin);
        assertThat(queryService.detail(forAn.id()).request().subjectName()).isEqualTo(anName);
        assertThat(queryService.all(null, null, null, PageRequest.of(0, 20)).getContent())
                .filteredOn(summary -> summary.id().equals(forAn.id()))
                .extracting(ApprovalSummary::subjectName).containsExactly(anName);
        // Đơn của chính người tạo: giao diện đã có tên người tạo, không tra thêm
        assertThat(queryService.detail(own.id()).request().subjectName()).isNull();
    }

    @Test
    void crossOfficeRequestUsesTheSubjectsOfficeHr() {
        ApprovalSummary submitted = submit(lan, an, StepSpec.of("Office HR", ApproverRule.OFFICE_HR));

        assertThat(approvers(submitted)).extracting(ApproverResponse::userId).containsExactly(ha.getId()); // không phải Nga
    }

    @Test
    void escalationFollowsTheSubjectSide() {
        // Chi là trưởng phòng: DEPARTMENT_HEAD rỗng → cấp trên của Chi (giám đốc), không phải phía Lan (HR Đà Nẵng)
        ApprovalSummary submitted = submit(lan, chi, StepSpec.of("Head", ApproverRule.DEPARTMENT_HEAD));

        assertThat(approvers(submitted)).extracting(ApproverResponse::userId, ApproverResponse::assignment)
                .containsExactly(Tuple.tuple(hung.getId(), ApproverAssignment.ESCALATED_NO_APPROVER));
    }

    @Test
    void subjectNeverApprovesARequestAboutThemself() {
        // Hà là HR duy nhất ở Hà Nội và là người được đề xuất → không tự duyệt; đẩy lên theo chuỗi của Hà: phòng của
        // Hà không có trưởng phòng → giám đốc
        ApprovalSummary submitted = submit(binh, ha, StepSpec.of("Office HR", ApproverRule.OFFICE_HR));

        assertThat(approvers(submitted)).extracting(ApproverResponse::userId, ApproverResponse::assignment)
                .containsExactly(Tuple.tuple(hung.getId(), ApproverAssignment.ESCALATED_SUBJECT_IS_APPROVER));
    }

    @Test
    void unknownSubjectIsRejected() {
        people.login(ha);
        assertThatThrownBy(() -> approvalService.submit(command(UUID.randomUUID(),
                StepSpec.of("Manager", ApproverRule.DIRECT_MANAGER))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void allStepNeverDropsASeatWithoutAccount() {
        // Trưởng phòng chỉ định không có tài khoản: không được duyệt xong chỉ với PM (Lan, đã đồng ý sẵn)
        UUID headWithoutAccount = employees.create("sub.no-account@test.com", null, hanoi).getId();
        ApprovalSummary submitted = submit(lan, an, StepSpec.specific("Head + PM", ApprovalMode.ALL,
                List.of(headWithoutAccount, lan.getEmployeeId())).withRequesterApproval());

        assertThat(submitted.status()).isEqualTo(ApprovalStatus.PENDING);
        assertThat(approvers(submitted)).extracting(ApproverResponse::userId, ApproverResponse::assignment)
                .containsExactlyInAnyOrder(
                        Tuple.tuple(lan.getId(), ApproverAssignment.REQUESTER_PRE_APPROVED),
                        Tuple.tuple(binh.getId(), ApproverAssignment.ESCALATED_NO_APPROVER)); // quản lý của An
    }

    @Test
    void headWhoIsAlsoPmAllocatingSomeoneElsePassesWithBothSeatsRecorded() {
        ApprovalSummary submitted = submit(chi, an, StepSpec.specific("Head + PM", ApprovalMode.ALL,
                List.of(chi.getEmployeeId(), chi.getEmployeeId())).withRequesterApproval());

        assertThat(submitted.status()).isEqualTo(ApprovalStatus.APPROVED);
        assertThat(timeline(submitted)).filteredOn(h -> h.action() == HistoryAction.APPROVED)
                .singleElement()
                .satisfies(h -> assertThat(h.metadata())
                        .containsEntry("assignment", "REQUESTER_PRE_APPROVED")
                        .containsEntry("seats", 2));
    }

    @Test
    void headAllocatingThemselfGoesToTheirSuperior() {
        ApprovalSummary submitted = submit(chi, chi, StepSpec.specific("Head + PM", ApprovalMode.ALL,
                List.of(chi.getEmployeeId(), chi.getEmployeeId())).withRequesterApproval());

        assertThat(submitted.status()).isEqualTo(ApprovalStatus.PENDING);
        assertThat(approvers(submitted))
                .extracting(ApproverResponse::userId, ApproverResponse::assignment, ApproverResponse::decision)
                .containsExactlyInAnyOrder(
                        Tuple.tuple(chi.getId(), ApproverAssignment.REQUESTER_PRE_APPROVED, ApproverDecision.APPROVED),
                        Tuple.tuple(hung.getId(), ApproverAssignment.ESCALATED_REQUESTER_IS_APPROVER,
                                ApproverDecision.PENDING));

        people.login(hung);
        assertThat(approvalService.approve(submitted.id(), null).status()).isEqualTo(ApprovalStatus.APPROVED);
    }

    @Test
    void readAllScopeIncludesRequestsAboutPeopleOfTheOffice() {
        ApprovalSummary submitted = submit(lan, an, StepSpec.of("Office HR", ApproverRule.OFFICE_HR));

        people.login(ha); // HR Hà Nội: đơn về An (Hà Nội) do Lan (Đà Nẵng) tạo
        assertThat(queryService.all(null, null, null, PageRequest.of(0, 20)).getContent())
                .extracting(ApprovalSummary::id).contains(submitted.id());
        people.login(nga); // HR Đà Nẵng: đơn do Lan (Đà Nẵng) tạo
        assertThat(queryService.all(null, null, null, PageRequest.of(0, 20)).getContent())
                .extracting(ApprovalSummary::id).contains(submitted.id());
    }

    private ApprovalSummary submit(User requester, User subject, StepSpec... steps) {
        people.login(requester);
        return approvalService.submit(command(subject == null ? null : subject.getEmployeeId(), steps));
    }

    private static SubmitApproval command(UUID subjectEmployeeId, StepSpec... steps) {
        return new SubmitApproval(RecordingApprovalHandler.TYPE, UUID.randomUUID(), "Subject test", null,
                List.of(steps), List.of(), subjectEmployeeId);
    }

    /** Admin (phạm vi ALL) xem chi tiết: người được đề xuất không tự động xem được đơn. */
    private List<ApproverResponse> approvers(ApprovalSummary submitted) {
        people.login(admin);
        return queryService.detail(submitted.id()).steps().getFirst().approvers();
    }

    private List<HistoryResponse> timeline(ApprovalSummary submitted) {
        people.login(admin);
        return queryService.detail(submitted.id()).timeline();
    }
}
