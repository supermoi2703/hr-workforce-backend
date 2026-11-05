package com.hrmworkforce.backend.modules.employee;

import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApprovalSummary;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApproverResponse;
import com.hrmworkforce.backend.modules.approval.dto.StepSpec;
import com.hrmworkforce.backend.modules.approval.dto.SubmitApproval;
import com.hrmworkforce.backend.modules.approval.enums.ApproverDecision;
import com.hrmworkforce.backend.modules.approval.enums.ApproverRule;
import com.hrmworkforce.backend.modules.approval.service.ApprovalQueryService;
import com.hrmworkforce.backend.modules.approval.service.ApprovalService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.RecordingApprovalHandler;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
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

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Trạng thái hồ sơ và tài khoản đi theo hồ sơ (1.4): nghỉ việc khóa tài khoản, vắng dài giao lại đơn đang chờ, cấp
 * tài khoản từ hồ sơ, đổi email công việc đổi email tài khoản. Hà Nội: Phòng PTPM (trưởng phòng Chi) → Team Backend
 * (trưởng team Bình): An. HR Hà.
 */
@Transactional
class EmployeeStatusAndAccountIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestEmployeeFactory employees;
    @Autowired
    private TestUserFactory users;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private ApprovalService approvalService;
    @Autowired
    private ApprovalQueryService approvalQueryService;
    @Autowired
    private RecordingApprovalHandler handler;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private JsonMapper jsonMapper;
    @Autowired
    private EntityManager entityManager;

    private final UUID hanoi = UUID.randomUUID();
    private final UUID ptpm = UUID.randomUUID();
    private final UUID backend = UUID.randomUUID();
    private User ha;
    private User chi;
    private User binh;
    private User an;
    private User admin;

    @BeforeEach
    void setUp() {
        handler.reset();
        rolePermissionService.evictAll();
        ha = people.member("st.ha@test.com", RoleCodes.HR, ptpm, null, hanoi);
        chi = people.member("st.chi@test.com", RoleCodes.MANAGER, ptpm, null, hanoi);
        binh = people.member("st.binh@test.com", RoleCodes.MANAGER, ptpm, backend, hanoi);
        an = people.member("st.an@test.com", RoleCodes.EMPLOYEE, ptpm, backend, hanoi);
        admin = people.person("st.admin@test.com", RoleCodes.ADMIN, null);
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
    void terminationRequiresADateAndLocksTheAccount() throws Exception {
        changeStatus(an, Map.of("status", "TERMINATED")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("TERMINATION_DATE_REQUIRED"));

        changeStatus(an, Map.of("status", "TERMINATED", "terminationDate", "2026-11-30", "reason", "Nghỉ việc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.employee.status").value("TERMINATED"))
                .andExpect(jsonPath("$.data.employee.terminationDate").value("2026-11-30"))
                .andExpect(jsonPath("$.data.employee.account.status").value("LOCKED"))
                .andExpect(jsonPath("$.data.warnings").isEmpty());
        assertThat(userRepository.findById(an.getId()).orElseThrow().getStatus()).isEqualTo(UserStatus.LOCKED);
        assertThat(jdbcTemplate.queryForObject("""
                select metadata ->> 'reason' from audit_logs where action = 'USER_LOCKED' and target_id = ?
                """, String.class, an.getId().toString())).isEqualTo("EMPLOYEE_TERMINATED");
    }

    @Test
    void rehiredEmployeeKeepsALockedAccount() throws Exception {
        changeStatus(an, Map.of("status", "TERMINATED", "terminationDate", "2026-11-30")).andExpect(status().isOk());

        changeStatus(an, Map.of("status", "ACTIVE")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.employee.terminationDate").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data.employee.account.status").value("LOCKED")); // HR mở khóa bằng tay
    }

    @Test
    void invalidTransitionIsRejected() throws Exception {
        changeStatus(an, Map.of("status", "ACTIVE")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_EMPLOYEE_STATUS_TRANSITION"));
    }

    @Test
    void approverGoingOnLeaveHandsOverPendingStepsAndHrIsWarned() throws Exception {
        people.login(an);
        ApprovalSummary submitted = approvalService.submit(new SubmitApproval(RecordingApprovalHandler.TYPE,
                UUID.randomUUID(), "Leave", null, List.of(StepSpec.of("Manager", ApproverRule.DIRECT_MANAGER)),
                List.of()));
        people.logout();

        changeStatus(binh, Map.of("status", "ON_LEAVE")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.warnings[0]").value("EMPLOYEE_IS_UNIT_HEAD"));

        people.login(admin);
        List<ApproverResponse> approvers = approvalQueryService.detail(submitted.id()).steps().getFirst().approvers();
        assertThat(approvers).extracting(ApproverResponse::userId, ApproverResponse::decision).contains(
                Tuple.tuple(binh.getId(), ApproverDecision.NOT_REQUIRED),
                Tuple.tuple(chi.getId(), ApproverDecision.PENDING)); // bỏ qua trưởng team vắng dài → trưởng phòng
    }

    @Test
    void accountIsProvisionedFromTheProfile() throws Exception {
        UUID profile = employees.create("st.new@test.com", ptpm, null, hanoi).getId();

        provision(profile).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.email").value("st.new@test.com"))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.employeeId").value(profile.toString()))
                .andExpect(jsonPath("$.data.roles[0]").value("EMPLOYEE"));
        provision(profile).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMPLOYEE_ALREADY_HAS_ACCOUNT"));
    }

    @Test
    void existingUnlinkedAccountWithTheSameEmailIsLinked() throws Exception {
        User existing = users.create("st.linked@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        UUID profile = employees.create("st.linked@test.com", ptpm, null, hanoi).getId();

        provision(profile).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").value(existing.getId().toString()))
                .andExpect(jsonPath("$.data.employeeId").value(profile.toString()));
    }

    @Test
    void terminatedEmployeeGetsNoAccount() throws Exception {
        UUID profile = employees.create("st.gone@test.com", ptpm, null, hanoi).getId();
        jdbcTemplate.update("update employees set status = 'TERMINATED', termination_date = hire_date where id = ?",
                profile);
        entityManager.clear(); // hồ sơ trong persistence context vẫn là bản cũ

        provision(profile).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EMPLOYEE_TERMINATED"));
    }

    @Test
    void workEmailChangeFollowsToTheAccount() throws Exception {
        update(an, "st.an.new@test.com").andExpect(status().isOk());

        assertThat(userRepository.findById(an.getId()).orElseThrow().getEmail()).isEqualTo("st.an.new@test.com");
    }

    @Test
    void workEmailTakenByAnotherAccountRollsBackTheProfileChange() throws Exception {
        users.create("st.taken@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);

        update(an, "st.taken@test.com").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_EXISTS"));
    }

    private ResultActions changeStatus(User target, Map<String, Object> request) throws Exception {
        Map<String, Object> body = new HashMap<>(request);
        body.put("version", version(target));
        return mockMvc.perform(post("/api/employees/" + target.getEmployeeId() + "/status")
                .header(HttpHeaders.AUTHORIZATION, tokens.bearer(ha))
                .contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(body)));
    }

    private ResultActions provision(UUID employeeId) throws Exception {
        return mockMvc.perform(post("/api/employees/" + employeeId + "/account")
                .header(HttpHeaders.AUTHORIZATION, tokens.bearer(ha)));
    }

    private ResultActions update(User target, String workEmail) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("fullName", "An");
        body.put("workEmail", workEmail);
        body.put("officeId", hanoi);
        body.put("departmentId", ptpm);
        body.put("teamId", backend);
        body.put("positionId", jdbcTemplate.queryForObject("select position_id from employees where id = ?",
                UUID.class, target.getEmployeeId()));
        body.put("level", "JUNIOR");
        body.put("employmentType", "FULL_TIME");
        body.put("hireDate", "2026-01-05");
        body.put("version", version(target));
        return mockMvc.perform(put("/api/employees/" + target.getEmployeeId())
                .header(HttpHeaders.AUTHORIZATION, tokens.bearer(ha))
                .contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(body)));
    }

    private long version(User user) {
        return jdbcTemplate.queryForObject("select version from employees where id = ?", Long.class,
                user.getEmployeeId());
    }
}
