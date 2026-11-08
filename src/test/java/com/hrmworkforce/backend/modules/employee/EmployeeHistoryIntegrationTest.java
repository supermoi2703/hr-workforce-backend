package com.hrmworkforce.backend.modules.employee;

import com.hrmworkforce.backend.common.time.BusinessTime;
import com.hrmworkforce.backend.modules.approval.dto.StepSpec;
import com.hrmworkforce.backend.modules.approval.dto.SubmitApproval;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalMode;
import com.hrmworkforce.backend.modules.approval.service.ApprovalService;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.RecordingApprovalHandler;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import com.hrmworkforce.backend.support.TestTokens;
import jakarta.persistence.EntityManager;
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
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Tab Lịch sử trong hồ sơ (1.8): đúng 1 dòng cho mỗi lần sửa, gộp theo nhân viên, phạm vi và quyền từng nhóm. */
@Transactional
class EmployeeHistoryIntegrationTest extends AbstractIntegrationTest {

    private static final String LIMITED_ROLE = "TEST_HISTORY";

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
    private AuditService auditService;
    @Autowired
    private ApprovalService approvalService;
    @Autowired
    private RecordingApprovalHandler handler;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private JsonMapper jsonMapper;
    @Autowired
    private EntityManager entityManager;

    private final LocalDate today = LocalDate.now(BusinessTime.ZONE);
    private final UUID hanoi = UUID.randomUUID();
    private final UUID danang = UUID.randomUUID();
    private final UUID ptpm = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();
    private final UUID backend = UUID.randomUUID();
    private final UUID position = UUID.randomUUID();
    private User ha;
    private User hrCompany;
    private User otherOfficeHr;
    private User binh;
    private User an;

    @BeforeEach
    void setUp() {
        handler.reset();
        rolePermissionService.evictAll();
        employees.ensureOrgUnits(hanoi, ptpm, backend, position);
        employees.ensureOrgUnits(danang, other, null, null);
        ha = people.member("hist.ha@test.com", RoleCodes.HR, ptpm, null, hanoi);
        binh = people.member("hist.binh@test.com", RoleCodes.MANAGER, ptpm, backend, hanoi);
        an = people.member("hist.an@test.com", RoleCodes.EMPLOYEE, ptpm, backend, hanoi);
        otherOfficeHr = people.member("hist.hr-dn@test.com", RoleCodes.HR, other, null, danang);
        hrCompany = people.member("hist.hr-company@test.com", RoleCodes.HR, other, null, danang);
        hrCompany.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        userRepository.saveAndFlush(hrCompany);
        people.team(backend, "Backend", ptpm, binh);
    }

    @AfterEach
    void tearDown() {
        people.logout();
        rolePermissionService.evictAll();
    }

    @Test
    void editingAProfileGivesExactlyOneRow() throws Exception {
        Map<String, Object> request = profile("hist.an.moi@test.com", "SENIOR");

        updateAn(request).andExpect(status().isOk());

        // Đổi email công việc cũng đổi email tài khoản: có USER_UPDATED, nhưng không nhân đôi dòng lịch sử
        entityManager.flush();
        assertThat(jdbcTemplate.queryForObject("select count(*) from audit_logs where action = 'USER_UPDATED'",
                Integer.class)).isEqualTo(1);
        history(ha, "").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].action").value("EMPLOYEE_UPDATED"))
                .andExpect(jsonPath("$.data.content[0].group").value("PROFILE"))
                .andExpect(jsonPath("$.data.content[0].actorEmail").value("hist.ha@test.com"))
                .andExpect(jsonPath("$.data.content[0].metadata.changes.level.before").value("JUNIOR"))
                .andExpect(jsonPath("$.data.content[0].metadata.changes.level.after").value("SENIOR"))
                .andExpect(jsonPath("$.data.content[0].metadata.changes.workEmail.after")
                        .value("hist.an.moi@test.com"))
                .andExpect(jsonPath("$.data.content[0].metadata.personalFields").doesNotExist());

        // Gửi lại y nguyên: không có thay đổi, không thêm dòng
        request.put("version", version());
        updateAn(request).andExpect(status().isOk());
        history(ha, "").andExpect(jsonPath("$.data.totalElements").value(1));
    }

    @Test
    void gathersProfileContractAccountAndApprovalsOfTheEmployee() throws Exception {
        contract("HD-LS-1");
        people.login(an);
        approvalService.submit(new SubmitApproval(RecordingApprovalHandler.TYPE, UUID.randomUUID(), "Nghỉ phép 2 ngày",
                "Việc gia đình", List.of(StepSpec.specific("Lead", ApprovalMode.ANY, List.of(binh.getEmployeeId()))),
                List.of()));
        people.logout();
        terminate();

        history(ha, "?size=20").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[*].action", hasItems("EMPLOYEE_STATUS_CHANGED", "CONTRACT_CREATED",
                        "CONTRACT_ENDED", "USER_LOCKED", "APPROVAL_SUBMITTED")));
        history(ha, "?group=CONTRACT")
                .andExpect(jsonPath("$.data.content", hasSize(2)))
                .andExpect(jsonPath("$.data.content[0].action").value("CONTRACT_ENDED"))
                .andExpect(jsonPath("$.data.content[0].actorEmail").value("hist.ha@test.com"));
    }

    @Test
    void anEventOfTheSystemHasNoActor() throws Exception {
        record(AuditEvent.of(AuditAction.EMPLOYEE_UPDATED).target(AuditTargetType.EMPLOYEE,
                an.getEmployeeId().toString(), "NV1"));

        history(ha, "").andExpect(jsonPath("$.data.content[0].actorEmail").value(nullValue()));
    }

    @Test
    void historyFollowsTheDataScope() throws Exception {
        history(ha, "").andExpect(status().isOk());
        history(hrCompany, "").andExpect(status().isOk());
        history(otherOfficeHr, "").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("EMPLOYEE_NOT_FOUND"));
        history(binh, "").andExpect(status().isForbidden());
        history(an, "").andExpect(status().isForbidden());
    }

    @Test
    void groupsNeedTheirOwnPermissionAndPagingStaysRight() throws Exception {
        recordOneOfEachGroup();
        jdbcTemplate.update("""
                insert into roles (code, name, is_system, data_scope) values (?, 'Chỉ sửa hồ sơ', false, 'OFFICE')
                """, LIMITED_ROLE);
        jdbcTemplate.update("""
                insert into role_permissions (role_id, permission_id)
                select r.id, p.id from roles r, permissions p where r.code = ? and p.code = 'employee:manage'
                """, LIMITED_ROLE);
        rolePermissionService.evictAll();
        User limited = people.member("hist.limited@test.com", LIMITED_ROLE, ptpm, null, hanoi);

        history(ha, "").andExpect(jsonPath("$.data.totalElements").value(4));
        history(limited, "?size=1").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.totalPages").value(1))
                .andExpect(jsonPath("$.data.content[0].group").value("PROFILE"));
        history(limited, "?group=CONTRACT").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));
    }

    @Test
    void responseKeepsOutDeviceApprovalNotesAndValues() throws Exception {
        record(AuditEvent.of(AuditAction.APPROVAL_APPROVED)
                .target(AuditTargetType.APPROVAL_REQUEST, UUID.randomUUID().toString(), "Nghỉ phép")
                .subjectEmployee(an.getEmployeeId()).meta("type", "LEAVE").meta("comment", "ghi-chu-rieng-tu"));
        record(AuditEvent.of(AuditAction.EMPLOYEE_SKILL_CONFIRMED)
                .target(AuditTargetType.EMPLOYEE, an.getEmployeeId().toString(), null)
                .meta("skill", "JAVA").meta("after", 3).meta("note", "nhan-xet-rieng-tu"));
        contract("HD-LS-2");

        String body = history(ha, "?size=50").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("JAVA", "LEAVE")
                .doesNotContain("ipAddress", "userAgent", "ghi-chu-rieng-tu", "nhan-xet-rieng-tu", "20000000");
    }

    // ===== Tiện ích =====

    private void record(AuditEvent event) {
        auditService.record(event);
        entityManager.flush();
    }

    private void recordOneOfEachGroup() {
        String employeeId = an.getEmployeeId().toString();
        record(AuditEvent.of(AuditAction.EMPLOYEE_UPDATED).target(AuditTargetType.EMPLOYEE, employeeId, "NV1"));
        record(AuditEvent.of(AuditAction.EMPLOYEE_SENSITIVE_UPDATED).target(AuditTargetType.EMPLOYEE, employeeId, "NV1")
                .meta("fields", List.of("taxCode")));
        record(AuditEvent.of(AuditAction.CONTRACT_ENDED).target(AuditTargetType.CONTRACT, UUID.randomUUID().toString(),
                "HD-1").subjectEmployee(an.getEmployeeId()));
        record(AuditEvent.of(AuditAction.USER_LOCKED).targetUser(an.getId(), an.getEmail())
                .subjectEmployee(an.getEmployeeId()));
    }

    private Map<String, Object> profile(String workEmail, String level) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("fullName", "Test hist.an@test.com");
        body.put("workEmail", workEmail);
        body.put("officeId", hanoi);
        body.put("departmentId", ptpm);
        body.put("teamId", backend);
        body.put("positionId", jdbcTemplate.queryForObject("select position_id from employees where id = ?",
                UUID.class, an.getEmployeeId()));
        body.put("level", level);
        body.put("employmentType", "FULL_TIME");
        body.put("hireDate", "2026-01-05");
        body.put("version", version());
        return body;
    }

    private ResultActions updateAn(Map<String, Object> body) throws Exception {
        return mockMvc.perform(put("/api/employees/" + an.getEmployeeId())
                .header(HttpHeaders.AUTHORIZATION, tokens.bearer(ha))
                .contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(body)));
    }

    private void contract(String number) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("employeeId", an.getEmployeeId());
        body.put("contractNumber", number);
        body.put("type", "INDEFINITE");
        body.put("startDate", today.minusDays(5).toString());
        body.put("salary", Map.of("baseSalary", 20000000));
        mockMvc.perform(post("/api/contracts").header(HttpHeaders.AUTHORIZATION, tokens.bearer(ha))
                        .contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(body)))
                .andExpect(status().isCreated());
    }

    private void terminate() throws Exception {
        Map<String, Object> body = Map.of("status", "TERMINATED", "terminationDate", today.toString(),
                "version", version());
        mockMvc.perform(post("/api/employees/" + an.getEmployeeId() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(ha))
                        .contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(body)))
                .andExpect(status().isOk());
    }

    private ResultActions history(User actor, String query) throws Exception {
        return mockMvc.perform(get("/api/employees/" + an.getEmployeeId() + "/history" + query)
                .header(HttpHeaders.AUTHORIZATION, tokens.bearer(actor)));
    }

    private long version() {
        return jdbcTemplate.queryForObject("select version from employees where id = ?", Long.class,
                an.getEmployeeId());
    }
}
