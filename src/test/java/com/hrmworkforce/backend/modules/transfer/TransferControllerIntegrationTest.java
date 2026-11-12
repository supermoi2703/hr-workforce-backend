package com.hrmworkforce.backend.modules.transfer;

import com.hrmworkforce.backend.common.time.BusinessTime;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApprovalDetail;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApprovalSummary;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApproverResponse;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.approval.enums.ApproverAssignment;
import com.hrmworkforce.backend.modules.approval.enums.ApproverDecision;
import com.hrmworkforce.backend.modules.approval.service.ApprovalQueryService;
import com.hrmworkforce.backend.modules.approval.service.ApprovalService;
import com.hrmworkforce.backend.modules.transfer.service.TransferService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import com.hrmworkforce.backend.support.TestTokens;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Điều chuyển (1.9): đề xuất, bước duyệt theo loại thay đổi, ngày hiệu lực, phạm vi và quyền. Sơ đồ:
 * <pre>
 * Hà Nội: Phòng PTPM (trưởng phòng: Chi)
 *           ├── Team Backend (trưởng team: Bình): An, Lan
 *           └── Team Frontend (trưởng team: Minh)
 *         Phòng Kinh doanh (trưởng phòng: Dũng)
 *         HR Hà (HR Hà Nội)
 * Đà Nẵng: HR Đà Nẵng (HR), HR Tổng (HR + HR_COMPANY)
 * </pre>
 */
@Transactional
class TransferControllerIntegrationTest extends AbstractIntegrationTest {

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
    private RoleRepository roleRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private ApprovalService approvalService;
    @Autowired
    private ApprovalQueryService approvalQueryService;
    @Autowired
    private TransferService transferService;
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
    private User hrDanang;
    private User hrCompany;
    private User admin;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        employees.ensureOrgUnits(hanoi, ptpm, backend, position);
        employees.ensureOrgUnits(hanoi, ptpm, frontend, otherPosition);
        employees.ensureOrgUnits(hanoi, sales, null, null);
        employees.ensureOrgUnits(danang, ptpm, null, null);
        chi = people.member("tf.chi@test.com", RoleCodes.MANAGER, ptpm, null, hanoi);
        binh = people.member("tf.binh@test.com", RoleCodes.MANAGER, ptpm, backend, hanoi);
        minh = people.member("tf.minh@test.com", RoleCodes.MANAGER, ptpm, frontend, hanoi);
        dung = people.member("tf.dung@test.com", RoleCodes.MANAGER, sales, null, hanoi);
        an = people.member("tf.an@test.com", RoleCodes.EMPLOYEE, ptpm, backend, hanoi);
        lan = people.member("tf.lan@test.com", RoleCodes.EMPLOYEE, ptpm, backend, hanoi);
        ha = people.member("tf.ha@test.com", RoleCodes.HR, ptpm, null, hanoi);
        hrDanang = people.member("tf.hr-dn@test.com", RoleCodes.HR, ptpm, null, danang);
        hrCompany = people.member("tf.hr-company@test.com", RoleCodes.HR, ptpm, null, danang);
        hrCompany.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        userRepository.saveAndFlush(hrCompany);
        admin = people.person("tf.admin@test.com", RoleCodes.ADMIN, null);
        people.department(ptpm, "PTPM", chi, false);
        people.department(sales, "Kinh doanh", dung, false);
        people.team(backend, "Backend", ptpm, binh);
        people.team(frontend, "Frontend", ptpm, minh);
    }

    @AfterEach
    void tearDown() {
        people.logout();
        rolePermissionService.evictAll();
    }

    // ===== Luồng duyệt theo loại thay đổi =====

    @Test
    void teamChangeInTheSameDepartmentGoesToTheDepartmentHeadThenHr() throws Exception {
        Proposed proposed = propose(binh, body(an, hanoi, ptpm, frontend, positionOf(an), today))
                .created();

        // Bình (trưởng team) đề xuất: bước 1 là trưởng phòng, Bình không nằm trong bước nên không đồng ý thay được
        assertThat(approversOf(proposed, 0)).extracting(ApproverResponse::userId, ApproverResponse::decision)
                .containsExactly(Tuple.tuple(chi.getId(), ApproverDecision.PENDING));
        assertThat(teamOf(an)).isEqualTo(backend); // chưa duyệt xong: hồ sơ giữ nguyên

        approveAs(chi, proposed);
        assertThat(requestOf(proposed).status()).isEqualTo(ApprovalStatus.PENDING);
        assertThat(approversOf(proposed, 1)).extracting(ApproverResponse::userId, ApproverResponse::decision)
                .containsExactly(Tuple.tuple(ha.getId(), ApproverDecision.PENDING));
        approveAs(ha, proposed);

        // Hiệu lực hôm nay nên duyệt xong là hồ sơ đổi ngay, và chỉ có một bản ghi EMPLOYEE_UPDATED
        assertThat(teamOf(an)).isEqualTo(frontend);
        showTransfer(ha, proposed.transferId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPLIED"))
                .andExpect(jsonPath("$.data.appliedOn").value(today.toString()))
                .andExpect(jsonPath("$.data.from.teamId").value(backend.toString()))
                .andExpect(jsonPath("$.data.to.teamId").value(frontend.toString()));
        entityManager.flush();
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from audit_logs where action = 'EMPLOYEE_UPDATED' and target_id = ?
                and metadata ->> 'reason' = 'TRANSFER'
                """, Integer.class, an.getEmployeeId().toString())).isEqualTo(1);
    }

    @Test
    void departmentChangeNeedsTheCurrentManagerAndTheReceivingHeadAndWaitsForTheDate() throws Exception {
        LocalDate effective = today.plusDays(10);
        Proposed proposed = propose(binh, body(an, hanoi, sales, null, positionOf(an), effective)).created();

        // Bình là quản lý hiện tại và là người tạo: đã đồng ý sẵn. Dũng (trưởng phòng nơi đến) phải duyệt
        assertThat(approversOf(proposed, 0))
                .extracting(ApproverResponse::userId, ApproverResponse::assignment, ApproverResponse::decision)
                .containsExactlyInAnyOrder(
                        Tuple.tuple(binh.getId(), ApproverAssignment.REQUESTER_PRE_APPROVED, ApproverDecision.APPROVED),
                        Tuple.tuple(dung.getId(), ApproverAssignment.RULE, ApproverDecision.PENDING));
        approveAs(dung, proposed);
        approveAs(ha, proposed);

        // Duyệt xong nhưng chưa tới ngày: hồ sơ chưa đổi
        assertThat(departmentOf(an)).isEqualTo(ptpm);
        showTransfer(ha, proposed.transferId()).andExpect(jsonPath("$.data.status").value("APPROVED"));

        assertThat(transferService.applyDueTransfers(today.plusDays(9))).isZero();
        assertThat(transferService.applyDueTransfers(effective)).isEqualTo(1);
        assertThat(departmentOf(an)).isEqualTo(sales);
        assertThat(teamOf(an)).isNull();
        showTransfer(ha, proposed.transferId()).andExpect(jsonPath("$.data.status").value("APPLIED"));
        assertThat(transferService.applyDueTransfers(effective)).isZero(); // chạy lại không đổi thêm
    }

    @Test
    void anHrProposalCountsAsTheHrConfirmation() throws Exception {
        Proposed proposed = propose(ha, body(an, hanoi, ptpm, backend, otherPosition, today)).created();

        // Chỉ đổi chức vụ: bước 1 là quản lý trực tiếp (Bình); HR là người tạo nên bước HR đã đồng ý sẵn
        assertThat(approversOf(proposed, 0)).extracting(ApproverResponse::userId)
                .containsExactly(binh.getId());
        approveAs(binh, proposed);

        assertThat(requestOf(proposed).status()).isEqualTo(ApprovalStatus.APPROVED);
        assertThat(jdbcTemplate.queryForObject("select position_id from employees where id = ?", UUID.class,
                an.getEmployeeId())).isEqualTo(otherPosition);
    }

    @Test
    void theApprovalShowsWhatChangesInPlainWords() throws Exception {
        Proposed proposed = propose(binh, body(an, hanoi, sales, null, positionOf(an), today.plusDays(10))).created();

        ApprovalSummary request = requestOf(proposed);
        assertThat(request.title()).startsWith("Điều chuyển · NV");
        assertThat(request.summary()).contains("Phòng ban: PTPM → Kinh doanh", "Team: Backend → —", "Hiệu lực: ",
                "Lý do: Mở rộng");
        assertThat(request.summary()).doesNotContain("Văn phòng:", "Chức vụ:"); // chỉ các trường đổi
        assertThat(request.subjectEmployeeId()).isEqualTo(an.getEmployeeId());
    }

    // ===== Quy tắc =====

    @Test
    void theProposalIsValidated() throws Exception {
        propose(binh, body(an, hanoi, ptpm, backend, positionOf(an), today)).expect(status().isBadRequest(),
                "TRANSFER_NO_CHANGE");
        propose(binh, body(an, UUID.randomUUID(), ptpm, backend, positionOf(an), today))
                .expect(status().isBadRequest(), "EMPLOYEE_ORG_UNIT_INVALID");
        propose(binh, body(an, hanoi, sales, backend, positionOf(an), today)) // Backend thuộc PTPM, không thuộc Kinh doanh
                .expect(status().isBadRequest(), "EMPLOYEE_ORG_UNIT_INVALID");
        propose(binh, body(an, hanoi, ptpm, frontend, positionOf(an), today.minusDays(1)))
                .expect(status().isBadRequest(), "TRANSFER_INVALID_DATE");
        Map<String, Object> noReason = body(an, hanoi, ptpm, frontend, positionOf(an), today);
        noReason.put("reason", " ");
        propose(binh, noReason).expect(status().isBadRequest(), "VALIDATION_ERROR");
    }

    @Test
    void onlyOneOpenProposalPerEmployee() throws Exception {
        propose(binh, body(an, hanoi, ptpm, frontend, positionOf(an), today.plusDays(5))).created();

        propose(binh, body(an, hanoi, sales, null, positionOf(an), today.plusDays(8)))
                .expect(status().isConflict(), "TRANSFER_ALREADY_OPEN");
    }

    @Test
    void nobodyProposesAMoveForThemselves() throws Exception {
        propose(ha, body(ha, hanoi, ptpm, frontend, positionOf(ha), today)).expect(status().isForbidden(),
                "TRANSFER_SELF");
    }

    @Test
    void onlyWorkingEmployeesCanBeTransferred() throws Exception {
        jdbcTemplate.update("update employees set status = 'ONBOARDING' where id = ?", an.getEmployeeId());
        jdbcTemplate.update("update employees set status = 'TERMINATED', termination_date = hire_date where id = ?",
                lan.getEmployeeId());
        entityManager.clear(); // hồ sơ trong persistence context vẫn là bản cũ

        propose(ha, body(an, hanoi, ptpm, frontend, positionOf(an), today)).expect(status().isConflict(),
                "TRANSFER_EMPLOYEE_ONBOARDING");
        propose(ha, body(lan, hanoi, ptpm, frontend, positionOf(lan), today)).expect(status().isConflict(),
                "EMPLOYEE_TERMINATED");
    }

    @Test
    void proposalsFollowTheDataScopeAndPermission() throws Exception {
        propose(an, body(lan, hanoi, ptpm, frontend, positionOf(lan), today)).expect(status().isForbidden(), null);
        propose(hrDanang, body(an, hanoi, ptpm, frontend, positionOf(an), today))
                .expect(status().isNotFound(), "EMPLOYEE_NOT_FOUND");
        propose(minh, body(an, hanoi, ptpm, frontend, positionOf(an), today)) // An không thuộc đội của Minh
                .expect(status().isNotFound(), "EMPLOYEE_NOT_FOUND");
        propose(hrCompany, body(an, hanoi, ptpm, frontend, positionOf(an), today)).created(); // HR toàn công ty
    }

    @Test
    void aUnitHeadLeavingTheirUnitIsWarnedAbout() throws Exception {
        // Chi là trưởng phòng PTPM; HR chuyển Chi vào team Frontend nên Chi không còn đứng ngoài đội để làm trưởng phòng
        Proposed proposed = propose(ha, body(chi, hanoi, ptpm, frontend, positionOf(chi), today)).created();
        assertThat(proposed.json()).contains("EMPLOYEE_IS_UNIT_HEAD");

        // An không phải trưởng đơn vị nào: không cảnh báo
        Proposed plain = propose(ha, body(an, hanoi, ptpm, frontend, positionOf(an), today)).created();
        assertThat(plain.json()).doesNotContain("EMPLOYEE_IS_UNIT_HEAD");
    }

    // ===== Hủy, xem =====

    @Test
    void hrCancelsAnApprovedTransferBeforeItsDate() throws Exception {
        Proposed proposed = propose(binh, body(an, hanoi, sales, null, positionOf(an), today.plusDays(10))).created();

        cancelTransfer(ha, proposed.transferId(), "Chưa chốt") // còn đang chờ duyệt: rút ở /api/approvals
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TRANSFER_NOT_CANCELLABLE"));
        approveAs(dung, proposed);
        approveAs(ha, proposed);

        cancelTransfer(binh, proposed.transferId(), "Đổi kế hoạch").andExpect(status().isForbidden());
        cancelTransfer(hrDanang, proposed.transferId(), "Đổi kế hoạch").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRANSFER_NOT_FOUND"));
        cancelTransfer(ha, proposed.transferId(), "Đổi kế hoạch").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.cancelReason").value("Đổi kế hoạch"));

        assertThat(transferService.applyDueTransfers(today.plusDays(10))).isZero();
        assertThat(departmentOf(an)).isEqualTo(ptpm);
        cancelTransfer(ha, proposed.transferId(), "Lần nữa").andExpect(status().isConflict());
        // Hủy xong thì đề xuất lại được
        propose(binh, body(an, hanoi, ptpm, frontend, positionOf(an), today.plusDays(12))).created();
    }

    @Test
    void workHistoryFollowsTheDataScope() throws Exception {
        Proposed proposed = propose(binh, body(an, hanoi, ptpm, frontend, positionOf(an), today.plusDays(3))).created();

        viewTransfers(binh, an).andExpect(status().isOk()).andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].id").value(proposed.transferId().toString()))
                .andExpect(jsonPath("$.data[0].approvalRequestId").value(proposed.approvalId().toString()))
                .andExpect(jsonPath("$.data[0].employeeCode").exists());
        viewTransfers(ha, an).andExpect(status().isOk());
        viewTransfers(hrDanang, an).andExpect(status().isNotFound());
        viewTransfers(an, an).andExpect(status().isForbidden());
        viewTransfers(ha, lan).andExpect(status().isOk()).andExpect(jsonPath("$.data", hasSize(0)));
        showTransfer(hrDanang, proposed.transferId()).andExpect(status().isNotFound());
    }

    // ===== Khóa sửa đơn vị trực tiếp =====

    @Test
    void aWorkingEmployeeCannotChangeUnitsThroughTheProfileForm() throws Exception {
        profileUpdate(ha, an, frontend).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMPLOYEE_UNIT_CHANGE_REQUIRES_TRANSFER"));

        // Hồ sơ chưa nhận việc vẫn sửa trực tiếp được (chữa nhập sai trước ngày vào làm)
        jdbcTemplate.update("update employees set status = 'ONBOARDING' where id = ?", an.getEmployeeId());
        entityManager.clear();
        profileUpdate(ha, an, frontend).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.teamId").value(frontend.toString()));
    }

    // ===== Tiện ích =====

    /** Kết quả gọi POST /api/transfers: kiểm tra mã lỗi hoặc lấy id khi tạo thành công. */
    private final class Call {
        private final ResultActions result;

        private Call(ResultActions result) {
            this.result = result;
        }

        Proposed created() throws Exception {
            String json = result.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
            return new Proposed(UUID.fromString(JsonPath.read(json, "$.data.transfer.id")),
                    UUID.fromString(JsonPath.read(json, "$.data.transfer.approvalRequestId")), json);
        }

        void expect(org.springframework.test.web.servlet.ResultMatcher httpStatus, String code) throws Exception {
            ResultActions actions = result.andExpect(httpStatus);
            if (code != null) {
                actions.andExpect(jsonPath("$.code").value(code));
            }
        }
    }

    private record Proposed(UUID transferId, UUID approvalId, String json) {
    }

    private Call propose(User actor, Map<String, Object> body) throws Exception {
        return new Call(mockMvc.perform(post("/api/transfers").header(HttpHeaders.AUTHORIZATION, tokens.bearer(actor))
                .contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(body))));
    }

    private Map<String, Object> body(User employee, UUID office, UUID department, UUID team, UUID positionId,
                                     LocalDate effective) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("employeeId", employee.getEmployeeId());
        body.put("officeId", office);
        body.put("departmentId", department);
        body.put("teamId", team);
        body.put("positionId", positionId);
        body.put("effectiveDate", effective.toString());
        body.put("reason", "Mở rộng đội dự án");
        return body;
    }

    private ResultActions showTransfer(User actor, UUID id) throws Exception {
        return mockMvc.perform(get("/api/transfers/" + id).header(HttpHeaders.AUTHORIZATION, tokens.bearer(actor)));
    }

    private ResultActions viewTransfers(User actor, User employee) throws Exception {
        return mockMvc.perform(get("/api/employees/" + employee.getEmployeeId() + "/transfers")
                .header(HttpHeaders.AUTHORIZATION, tokens.bearer(actor)));
    }

    private ResultActions cancelTransfer(User actor, UUID id, String reason) throws Exception {
        return mockMvc.perform(post("/api/transfers/" + id + "/cancel")
                .header(HttpHeaders.AUTHORIZATION, tokens.bearer(actor))
                .contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(Map.of("reason", reason))));
    }

    private ResultActions profileUpdate(User actor, User employee, UUID team) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("fullName", "Test " + employee.getEmail());
        body.put("workEmail", employee.getEmail());
        body.put("officeId", hanoi);
        body.put("departmentId", ptpm);
        body.put("teamId", team);
        body.put("positionId", positionOf(employee));
        body.put("level", "JUNIOR");
        body.put("employmentType", "FULL_TIME");
        body.put("hireDate", "2026-01-05");
        body.put("version", jdbcTemplate.queryForObject("select version from employees where id = ?", Long.class,
                employee.getEmployeeId()));
        return mockMvc.perform(put("/api/employees/" + employee.getEmployeeId())
                .header(HttpHeaders.AUTHORIZATION, tokens.bearer(actor))
                .contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(body)));
    }

    private void approveAs(User approver, Proposed proposed) {
        people.login(approver);
        approvalService.approve(proposed.approvalId(), null);
        people.logout();
    }

    private List<ApproverResponse> approversOf(Proposed proposed, int stepIndex) {
        return detailOf(proposed).steps().get(stepIndex).approvers();
    }

    private ApprovalSummary requestOf(Proposed proposed) {
        return detailOf(proposed).request();
    }

    private ApprovalDetail detailOf(Proposed proposed) {
        people.login(admin);
        try {
            return approvalQueryService.detail(proposed.approvalId());
        } finally {
            people.logout();
        }
    }

    private UUID positionOf(User user) {
        return jdbcTemplate.queryForObject("select position_id from employees where id = ?", UUID.class,
                user.getEmployeeId());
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
