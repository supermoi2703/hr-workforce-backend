package com.hrmworkforce.backend.modules.transfer;

import com.hrmworkforce.backend.common.time.BusinessTime;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApprovalDetail;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApprovalSummary;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApproverResponse;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.HistoryResponse;
import com.hrmworkforce.backend.modules.approval.dto.StepSpec;
import com.hrmworkforce.backend.modules.approval.dto.SubmitApproval;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.approval.enums.ApproverAssignment;
import com.hrmworkforce.backend.modules.approval.enums.ApproverDecision;
import com.hrmworkforce.backend.modules.approval.enums.ApproverRule;
import com.hrmworkforce.backend.modules.approval.enums.HistoryAction;
import com.hrmworkforce.backend.modules.approval.service.ApprovalQueryService;
import com.hrmworkforce.backend.modules.approval.service.ApprovalService;
import com.hrmworkforce.backend.modules.transfer.dto.TransferDtos.CreateTransferRequest;
import com.hrmworkforce.backend.modules.transfer.dto.TransferDtos.CreatedTransfer;
import com.hrmworkforce.backend.modules.transfer.dto.TransferDtos.TransferResponse;
import com.hrmworkforce.backend.modules.transfer.enums.TransferStatus;
import com.hrmworkforce.backend.modules.transfer.service.TransferEffectiveJob;
import com.hrmworkforce.backend.modules.transfer.service.TransferService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.RecordingApprovalHandler;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import com.hrmworkforce.backend.support.TestTokens;
import jakarta.persistence.EntityManager;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Vòng đời điều chuyển (1.9): từ chối / rút, job tới ngày hiệu lực, nhân viên nghỉ việc, và đơn đang chờ khi người được
 * chuyển (hoặc quản lý của đơn) đổi đơn vị (C12). Sơ đồ như TransferControllerIntegrationTest.
 */
@Transactional
class TransferLifecycleIntegrationTest extends AbstractIntegrationTest {

    private final LocalDate today = LocalDate.now(BusinessTime.ZONE);
    private final UUID hanoi = UUID.randomUUID();
    private final UUID danang = UUID.randomUUID();
    private final UUID ptpm = UUID.randomUUID();
    private final UUID sales = UUID.randomUUID();
    private final UUID backend = UUID.randomUUID();
    private final UUID frontend = UUID.randomUUID();
    private final UUID position = UUID.randomUUID();
    private final UUID otherPosition = UUID.randomUUID();

    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestEmployeeFactory employees;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private ApprovalService approvalService;
    @Autowired
    private ApprovalQueryService approvalQueryService;
    @Autowired
    private TransferService transferService;
    @Autowired
    private TransferEffectiveJob effectiveJob;
    @Autowired
    private RecordingApprovalHandler recordingHandler;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private JsonMapper jsonMapper;
    @Autowired
    private EntityManager entityManager;

    private User chi;
    private User binh;
    private User minh;
    private User dung;
    private User an;
    private User lan;
    private User ha;
    private User admin;

    @BeforeEach
    void setUp() {
        recordingHandler.reset();
        rolePermissionService.evictAll();
        employees.ensureOrgUnits(hanoi, ptpm, backend, position);
        employees.ensureOrgUnits(hanoi, ptpm, frontend, otherPosition);
        employees.ensureOrgUnits(hanoi, sales, null, null);
        employees.ensureOrgUnits(danang, ptpm, null, null);
        chi = people.member("tl.chi@test.com", RoleCodes.MANAGER, ptpm, null, hanoi);
        binh = people.member("tl.binh@test.com", RoleCodes.MANAGER, ptpm, backend, hanoi);
        minh = people.member("tl.minh@test.com", RoleCodes.MANAGER, ptpm, frontend, hanoi);
        dung = people.member("tl.dung@test.com", RoleCodes.MANAGER, sales, null, hanoi);
        an = people.member("tl.an@test.com", RoleCodes.EMPLOYEE, ptpm, backend, hanoi);
        lan = people.member("tl.lan@test.com", RoleCodes.EMPLOYEE, ptpm, backend, hanoi);
        ha = people.member("tl.ha@test.com", RoleCodes.HR, ptpm, null, hanoi);
        admin = people.person("tl.admin@test.com", RoleCodes.ADMIN, null);
        people.department(ptpm, "PTPM", chi, false);
        people.department(sales, "Kinh doanh", dung, false);
        people.team(backend, "Backend", ptpm, binh);
        people.team(frontend, "Frontend", ptpm, minh);
    }

    @AfterEach
    void tearDown() {
        people.logout();
        recordingHandler.reset();
        rolePermissionService.evictAll();
    }

    // ===== Từ chối, rút =====

    @Test
    void rejectionAndWithdrawalLeaveTheProfileAlone() {
        CreatedTransfer rejected = proposeByHr(an, ptpm, frontend, position, today);
        people.login(chi);
        approvalService.reject(rejected.transfer().approvalRequestId(), "Chưa phù hợp");
        assertThat(statusOf(rejected)).isEqualTo(TransferStatus.REJECTED);

        // Bị từ chối thì đề xuất lại được; người tạo rút khi còn chờ
        CreatedTransfer withdrawn = proposeByHr(an, ptpm, frontend, position, today);
        people.login(ha);
        approvalService.withdraw(withdrawn.transfer().approvalRequestId(), "Đổi ý");
        assertThat(statusOf(withdrawn)).isEqualTo(TransferStatus.WITHDRAWN);

        assertThat(teamOf(an)).isEqualTo(backend);
    }

    // ===== Job tới ngày hiệu lực =====

    @Test
    void theJobCancelsATransferWhoseTargetIsGoneAndKeepsGoing() {
        LocalDate effective = today.plusDays(10);
        CreatedTransfer toSales = proposeByHr(an, sales, null, position, effective);
        approveAs(binh, toSales);
        approveAs(dung, toSales);
        CreatedTransfer toFrontend = proposeByHr(lan, ptpm, frontend, position, effective);
        approveAs(chi, toFrontend);
        assertThat(statusOf(toSales)).isEqualTo(TransferStatus.APPROVED);
        assertThat(statusOf(toFrontend)).isEqualTo(TransferStatus.APPROVED);

        jdbcTemplate.update("update departments set active = false where id = ?", sales);
        entityManager.flush();
        entityManager.clear();

        assertThat(transferService.applyDueTransfers(effective)).isEqualTo(2);

        TransferResponse cancelled = transferOf(toSales);
        assertThat(cancelled.status()).isEqualTo(TransferStatus.CANCELLED);
        assertThat(cancelled.cancelReason()).isEqualTo("ORG_UNIT_UNAVAILABLE");
        assertThat(departmentOf(an)).isEqualTo(ptpm); // Phòng cũ giữ nguyên
        assertThat(statusOf(toFrontend)).isEqualTo(TransferStatus.APPLIED); // đề xuất khác vẫn chạy
        assertThat(teamOf(lan)).isEqualTo(frontend);
    }

    @Test
    void theScheduledJobAppliesATransferWhoseDateHasArrived() {
        CreatedTransfer proposed = proposeByHr(an, ptpm, frontend, position, today.plusDays(1));
        approveAs(chi, proposed);
        assertThat(statusOf(proposed)).isEqualTo(TransferStatus.APPROVED);
        assertThat(effectiveJob.run()).isZero(); // ngày mai mới có hiệu lực

        // Ngày hiệu lực tới (giả lập bằng cách lùi ngày): job hằng ngày đổi hồ sơ
        jdbcTemplate.update("update employee_transfers set effective_date = ? where id = ?", today,
                proposed.transfer().id());
        entityManager.flush();
        entityManager.clear();
        assertThat(effectiveJob.run()).isEqualTo(1);

        assertThat(statusOf(proposed)).isEqualTo(TransferStatus.APPLIED);
        assertThat(teamOf(an)).isEqualTo(frontend);
        assertThat(effectiveJob.run()).isZero(); // chạy lại không làm gì
    }

    // ===== Nhân viên nghỉ việc =====

    @Test
    void terminationWithdrawsAPendingTransferAndCancelsAnApprovedOne() throws Exception {
        // Chỉ đổi chức vụ (cả hai vẫn ở Backend): bước 1 là quản lý trực tiếp, HR tạo nên bước HR đã đồng ý sẵn
        CreatedTransfer pending = proposeByHr(an, ptpm, backend, otherPosition, today.plusDays(5));
        CreatedTransfer approved = proposeByHr(lan, ptpm, backend, otherPosition, today.plusDays(10));
        approveAs(binh, approved);
        assertThat(statusOf(approved)).isEqualTo(TransferStatus.APPROVED);

        terminate(an);
        terminate(lan);

        assertThat(statusOf(pending)).isEqualTo(TransferStatus.WITHDRAWN);
        assertThat(requestOf(pending.transfer().approvalRequestId()).status()).isEqualTo(ApprovalStatus.WITHDRAWN);
        TransferResponse cancelled = transferOf(approved);
        assertThat(cancelled.status()).isEqualTo(TransferStatus.CANCELLED);
        assertThat(cancelled.cancelReason()).isEqualTo("EMPLOYEE_TERMINATED");
        assertThat(transferService.applyDueTransfers(today.plusDays(10))).isZero();
    }

    // ===== Đơn đang chờ khi tổ chức đổi (C12) =====

    @Test
    void aPendingRequestAboutTheMovedEmployeeGoesToTheNewManager() {
        UUID pendingRequest = submitAsAn();
        assertThat(approversOf(pendingRequest)).extracting(ApproverResponse::userId).containsExactly(binh.getId());

        CreatedTransfer proposed = proposeByHr(an, ptpm, frontend, position, today); // Backend (Bình) → Frontend (Minh)
        approveAs(chi, proposed);

        assertThat(approversOf(pendingRequest))
                .extracting(ApproverResponse::userId, ApproverResponse::assignment, ApproverResponse::decision)
                .containsExactlyInAnyOrder(
                        Tuple.tuple(binh.getId(), ApproverAssignment.RULE, ApproverDecision.NOT_REQUIRED),
                        Tuple.tuple(minh.getId(), ApproverAssignment.RULE, ApproverDecision.PENDING));
        assertThat(timelineOf(pendingRequest)).filteredOn(h -> h.action() == HistoryAction.REASSIGNED)
                .singleElement()
                .satisfies(h -> assertThat(h.metadata()).containsEntry("reason", "SUBJECT_MOVED"));
    }

    @Test
    void aPendingRequestTakesTheNewOfficeOfTheMovedEmployee() {
        UUID pendingRequest = submitAsAn();
        assertThat(requestOf(pendingRequest).officeId()).isEqualTo(hanoi);

        CreatedTransfer proposed = proposeByHr(an, danang, ptpm, backend, position, today);
        approveAs(binh, proposed);

        assertThat(jdbcTemplate.queryForObject("select office_id from employees where id = ?", UUID.class,
                an.getEmployeeId())).isEqualTo(danang);
        assertThat(requestOf(pendingRequest).officeId()).isEqualTo(danang);
        // Quản lý trực tiếp không đổi (vẫn team Backend của Bình) nên người duyệt giữ nguyên
        assertThat(approversOf(pendingRequest)).extracting(ApproverResponse::userId, ApproverResponse::decision)
                .containsExactly(Tuple.tuple(binh.getId(), ApproverDecision.PENDING));
    }

    @Test
    void aPendingRequestWaitingForATransferredManagerMovesUp() {
        UUID pendingRequest = submitAsAn(); // đang chờ Bình, trưởng team Backend

        // Bình chuyển sang team Frontend: không còn là trưởng hợp lệ của Backend
        CreatedTransfer proposed = proposeByHr(binh, ptpm, frontend, position, today);
        approveAs(chi, proposed);

        assertThat(approversOf(pendingRequest))
                .extracting(ApproverResponse::userId, ApproverResponse::assignment, ApproverResponse::decision)
                .containsExactlyInAnyOrder(
                        Tuple.tuple(binh.getId(), ApproverAssignment.RULE, ApproverDecision.NOT_REQUIRED),
                        Tuple.tuple(chi.getId(), ApproverAssignment.RULE, ApproverDecision.PENDING));
        assertThat(timelineOf(pendingRequest)).filteredOn(h -> h.action() == HistoryAction.REASSIGNED)
                .singleElement()
                .satisfies(h -> assertThat(h.metadata()).containsEntry("reason", "UNIT_HEAD_CHANGED"));
    }

    // ===== Tiện ích =====

    private CreatedTransfer proposeByHr(User employee, UUID department, UUID team, UUID positionId, LocalDate date) {
        return proposeByHr(employee, hanoi, department, team, positionId, date);
    }

    private CreatedTransfer proposeByHr(User employee, UUID office, UUID department, UUID team, UUID positionId,
                                        LocalDate date) {
        people.login(ha);
        try {
            return transferService.create(new CreateTransferRequest(employee.getEmployeeId(), office, department, team,
                    positionId, date, "Điều chuyển theo kế hoạch"));
        } finally {
            people.logout();
        }
    }

    private void approveAs(User approver, CreatedTransfer proposed) {
        people.login(approver);
        approvalService.approve(proposed.transfer().approvalRequestId(), null);
        people.logout();
    }

    /** An gửi một yêu cầu cần quản lý trực tiếp duyệt (đang chờ Bình). */
    private UUID submitAsAn() {
        people.login(an);
        try {
            return approvalService.submit(new SubmitApproval(RecordingApprovalHandler.TYPE, UUID.randomUUID(),
                    "Yêu cầu của An", null, List.of(StepSpec.of("Manager", ApproverRule.DIRECT_MANAGER)), List.of()))
                    .id();
        } finally {
            people.logout();
        }
    }

    private void terminate(User employee) throws Exception {
        Map<String, Object> body = Map.of("status", "TERMINATED", "terminationDate", today.toString(),
                "version", jdbcTemplate.queryForObject("select version from employees where id = ?", Long.class,
                        employee.getEmployeeId()));
        mockMvc.perform(post("/api/employees/" + employee.getEmployeeId() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(ha))
                        .contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(body)))
                .andExpect(status().isOk());
    }

    private TransferResponse transferOf(CreatedTransfer created) {
        people.login(ha);
        try {
            entityManager.flush();
            entityManager.clear();
            return transferService.get(created.transfer().id());
        } finally {
            people.logout();
        }
    }

    private TransferStatus statusOf(CreatedTransfer created) {
        return transferOf(created).status();
    }

    private ApprovalDetail detailOf(UUID requestId) {
        people.login(admin);
        try {
            return approvalQueryService.detail(requestId);
        } finally {
            people.logout();
        }
    }

    private ApprovalSummary requestOf(UUID requestId) {
        return detailOf(requestId).request();
    }

    private List<ApproverResponse> approversOf(UUID requestId) {
        return detailOf(requestId).steps().getFirst().approvers();
    }

    private List<HistoryResponse> timelineOf(UUID requestId) {
        return detailOf(requestId).timeline();
    }

    private UUID teamOf(User user) {
        return jdbcTemplate.queryForObject("select team_id from employees where id = ?", UUID.class,
                user.getEmployeeId());
    }

    private UUID departmentOf(User user) {
        return jdbcTemplate.queryForObject("select department_id from employees where id = ?", UUID.class,
                user.getEmployeeId());
    }
}
