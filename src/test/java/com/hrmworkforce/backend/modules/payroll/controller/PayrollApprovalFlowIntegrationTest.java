package com.hrmworkforce.backend.modules.payroll.controller;

import com.hrmworkforce.backend.modules.employee.entity.Employee;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import com.hrmworkforce.backend.support.TestTokens;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 Kịch bản rút từ đặc tả lương v1 (mục 4 vòng đời, mục 6 quyền) và thiết kế giao diện M-L2, M-L5. Ca:
  PA-01 luồng: HR_COMPANY A gửi duyệt, B duyệt qua /api/approvals, kỳ APPROVED với approved_by = B, A phát hành, có hạn
        thắc mắc
  PA-02 người gửi không tự duyệt đơn của mình: bị chặn, kỳ vẫn CALCULATED, đơn vẫn PENDING
  PA-03 trả lại kèm lý do: đơn REJECTED, kỳ vẫn CALCULATED; tính lại và gửi duyệt lại được
  PA-04 đang chờ duyệt: tính lại 409, thêm khoản nhập 409 PAYROLL_PERIOD_LOCKED_FOR_INPUT, gửi lần hai 409; nextActions rỗng
  PA-05 không nhảy cóc: gửi duyệt kỳ OPEN, LOCKED 409; phát hành kỳ CALCULATED 409 PAYROLL_INVALID_TRANSITION
  PA-06 thu hồi duyệt: thiếu hoặc dưới 10 ký tự 400 REASON_REQUIRED; đủ lý do về CALCULATED, nhật ký có lý do;
        kỳ PUBLISHED 409; HR (không có payroll:approve) 403
  PA-07 EMPLOYEE, MANAGER, ADMIN, HR gọi submit, publish, revoke-approval: 403
  PA-08 audit gửi duyệt không chứa số tiền
  PA-09 chỉ một HR_COMPANY (người gửi) thì không có người duyệt: 409 PAYROLL_NO_APPROVER
 Test chạy trong giao dịch (rollback), nên không để lại tài khoản HR_COMPANY.
 */
@Transactional
class PayrollApprovalFlowIntegrationTest extends AbstractIntegrationTest {

    private static final YearMonth MONTH = YearMonth.of(2026, 10);
    private static final String BASE = "/api/payroll/periods/2026-10";
    private static final String REASON = "Dieu chinh theo yeu cau ke toan";

    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestEmployeeFactory employees;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private JsonMapper json;
    @PersistenceContext
    private EntityManager entityManager;

    private String tag;
    private UUID office;
    private User emp;
    private User mgr;
    private User admin;
    private User hr;
    private User hrcA;
    private User hrcB;
    private UUID staff;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        tag = UUID.randomUUID().toString().substring(0, 8);
        office = UUID.randomUUID();
        emp = people.person("paf.emp." + tag + "@test.com", RoleCodes.EMPLOYEE, office);
        mgr = people.person("paf.mgr." + tag + "@test.com", RoleCodes.MANAGER, office);
        admin = people.person("paf.admin." + tag + "@test.com", RoleCodes.ADMIN, null);
        hr = people.person("paf.hr." + tag + "@test.com", RoleCodes.HR, office);
        hrcA = hrCompany(people.person("paf.a." + tag + "@test.com", RoleCodes.HR, office));
        hrcB = hrCompany(people.person("paf.b." + tag + "@test.com", RoleCodes.HR, office));
        Employee e = employees.create("paf.staff." + tag + "@test.com", null, office);
        staff = e.getId();
    }

    @AfterEach
    void tearDown() {
        people.logout();
        rolePermissionService.evictAll();
    }

    @Test
    void pa01_fullFlowSubmitApprovePublish() throws Exception {
        period("CALCULATED");
        UUID requestId = submit(hrcA);

        as(hrcA, get(BASE)).andExpect(jsonPath("$.data.status").value("CALCULATED"))
                .andExpect(jsonPath("$.data.pendingApproval").value(true))
                .andExpect(jsonPath("$.data.approvalRequestId").value(requestId.toString()));
        approve(hrcB, requestId).andExpect(status().isOk());

        as(hrcA, get(BASE)).andExpect(jsonPath("$.data.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.approvedBy").value(hrcB.getId().toString()))
                .andExpect(jsonPath("$.data.nextActions[0]").value("PUBLISH"))
                .andExpect(jsonPath("$.data.nextActions[1]").value("REVOKE_APPROVAL"));
        as(hrcA, post(BASE + "/publish")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.data.complaintDeadline").isString())
                .andExpect(jsonPath("$.data.nextActions[0]").value("CLOSE"));
    }

    @Test
    void pa02_submitterCannotApproveOwnRequest() throws Exception {
        period("CALCULATED");
        UUID requestId = submit(hrcA);

        approve(hrcA, requestId).andExpect(status().isForbidden());

        as(hrcB, get(BASE)).andExpect(jsonPath("$.data.status").value("CALCULATED"));
        entityManager.flush();
        assertThat(jdbc.queryForObject("select status from approval_requests where id = ?", String.class, requestId))
                .isEqualTo("PENDING");
    }

    @Test
    @DisplayName("W10-04 payroll approval keeps the reason in workflow history and omits it from audit")
    void pa03_rejectedKeepsCalculatedAndCanBeSubmittedAgain() throws Exception {
        period("CALCULATED");
        UUID requestId = submit(hrcA);

        String comment = "Check the difference of 87654321 VND";
        as(hrcB, post("/api/approvals/" + requestId + "/reject").contentType(MediaType.APPLICATION_JSON)
                .content("{\"comment\":\"" + comment + "\"}")).andExpect(status().isOk());

        entityManager.flush();
        assertThat(jdbc.queryForObject("select status from approval_requests where id = ?", String.class, requestId))
                .isEqualTo("REJECTED");
        assertThat(jdbc.queryForList("select comment from approval_history where request_id = ? and comment is not null",
                String.class, requestId)).contains(comment);
        assertThat(jdbc.queryForObject("""
                select metadata::text from audit_logs where action = 'APPROVAL_REJECTED' and target_id = ?
                """, String.class, requestId.toString())).contains("PAYROLL_APPROVAL").doesNotContain("87654321");
        as(hrcA, get(BASE)).andExpect(jsonPath("$.data.status").value("CALCULATED"))
                .andExpect(jsonPath("$.data.pendingApproval").value(false))
                .andExpect(jsonPath("$.data.nextActions[1]").value("SUBMIT"));
        as(hrcA, post(BASE + "/calculate")).andExpect(status().isOk());
        UUID again = submit(hrcA);
        assertThat(again).isNotEqualTo(requestId);
    }

    @Test
    void pa04_waitingPeriodRejectsRecalculationInputsAndSecondSubmit() throws Exception {
        period("CALCULATED");
        submit(hrcA);

        as(hrcA, post(BASE + "/calculate")).andExpect(status().isConflict());
        as(hrcA, post("/api/payroll/periods/2026-10/inputs").contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeId\":\"" + staff + "\",\"code\":\"BONUS\",\"amount\":1000,\"reason\":\""
                        + REASON + "\"}")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYROLL_PERIOD_LOCKED_FOR_INPUT"));
        as(hrcA, post(BASE + "/submit")).andExpect(status().isConflict());
        as(hrcA, get(BASE)).andExpect(jsonPath("$.data.nextActions.length()").value(0));
    }

    @Test
    void pa05_noSkipping() throws Exception {
        period("OPEN");
        as(hrcA, post(BASE + "/submit")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYROLL_INVALID_TRANSITION"));
        setStatus("LOCKED");
        as(hrcA, post(BASE + "/submit")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYROLL_INVALID_TRANSITION"));
        setStatus("CALCULATED");
        as(hrcA, post(BASE + "/publish")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYROLL_INVALID_TRANSITION"));
    }

    @Test
    void pa06_revokeNeedsAReasonAndAnApprovedPeriod() throws Exception {
        period("CALCULATED");
        approve(hrcB, submit(hrcA)).andExpect(status().isOk());

        as(hrcB, post(BASE + "/revoke-approval")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REASON_REQUIRED"));
        as(hrcB, post(BASE + "/revoke-approval").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"short\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REASON_REQUIRED"));
        as(hr, post(BASE + "/revoke-approval").contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"" + REASON + "\"}")).andExpect(status().isForbidden());
        as(hrcB, post(BASE + "/revoke-approval").contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"" + REASON + "\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CALCULATED"))
                .andExpect(jsonPath("$.data.statusLog[?(@.reason == '" + REASON + "')]").isNotEmpty());

        // Duyệt lại rồi phát hành: kỳ PUBLISHED không thu hồi được.
        approve(hrcA, submit(hrcB)).andExpect(status().isOk());
        as(hrcB, post(BASE + "/publish")).andExpect(status().isOk());
        as(hrcB, post(BASE + "/revoke-approval").contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"" + REASON + "\"}")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYROLL_INVALID_TRANSITION"));
    }

    @Test
    @DisplayName("W10-03 sensitive period actions require manage or approve")
    void pa07_usersWithoutPermissionAreForbidden() throws Exception {
        period("CALCULATED");
        for (User user : List.of(emp, mgr, admin, hr)) {
            as(user, post(BASE + "/calculate")).andExpect(status().isForbidden());
            as(user, post(BASE + "/submit")).andExpect(status().isForbidden());
            as(user, post(BASE + "/publish")).andExpect(status().isForbidden());
            as(user, post(BASE + "/revoke-approval").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"reason\":\"" + REASON + "\"}")).andExpect(status().isForbidden());
        }
    }

    @Test
    @DisplayName("W10-03 assigned approver loses approve and reject access when the grant is revoked")
    void w10_03_assigneeWithoutPayrollApproveCannotDecide() throws Exception {
        period("CALCULATED");
        UUID requestId = submit(hrcA);
        jdbc.update("""
                delete from role_permissions rp
                using roles r, permissions p
                where rp.role_id = r.id and rp.permission_id = p.id
                  and r.code = 'HR_COMPANY' and p.code = 'payroll:approve'
                """);
        entityManager.clear();
        rolePermissionService.evictAll();

        approve(hrcB, requestId).andExpect(status().isForbidden());
        entityManager.clear();
        as(hrcB, post("/api/approvals/" + requestId + "/reject").contentType(MediaType.APPLICATION_JSON)
                .content("{\"comment\":\"" + REASON + "\"}")).andExpect(status().isForbidden());
        entityManager.clear();
        assertThat(jdbc.queryForObject("select status from approval_requests where id = ?", String.class, requestId))
                .isEqualTo("PENDING");
    }

    @Test
    void pa08_submitAuditHasNoAmounts() throws Exception {
        period("CALCULATED");
        jdbc.update("update payroll_periods set summary = cast(? as jsonb) where period_month = ?",
                "{\"totalGross\":98765432,\"totalNet\":87654321}", MONTH.atDay(1));
        entityManager.clear();
        submit(hrcA);
        entityManager.flush();

        List<String> meta = jdbc.queryForList(
                "select metadata::text from audit_logs where action = 'PAYROLL_SUBMITTED'", String.class);
        assertThat(meta).hasSize(1).allSatisfy(m -> assertThat(m).doesNotContain("98765432", "87654321"));
    }

    @Test
    void pa09_noOtherApproverIsAConflict() throws Exception {
        period("CALCULATED");
        // Vô hiệu hóa mọi tài khoản HR_COMPANY khác người gửi (trong giao dịch của test, rollback sau).
        jdbc.update("""
                update users set status = 'DISABLED' where id <> ? and id in (
                    select ur.user_id from user_roles ur join roles r on r.id = ur.role_id where r.code = 'HR_COMPANY')
                """, hrcA.getId());
        entityManager.clear();

        as(hrcA, post(BASE + "/submit")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYROLL_NO_APPROVER"));
    }

    // ===== hỗ trợ =====

    private UUID submit(User user) throws Exception {
        as(user, post(BASE + "/submit").contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"Ky 10\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.pendingApproval").value(true));
        entityManager.flush();
        return jdbc.queryForObject("""
                select approval_request_id from payroll_periods where period_month = ?
                """, UUID.class, MONTH.atDay(1));
    }

    private ResultActions approve(User user, UUID requestId) throws Exception {
        return as(user, post("/api/approvals/" + requestId + "/approve").contentType(MediaType.APPLICATION_JSON)
                .content("{}"));
    }

    private ResultActions as(User user, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, tokens.bearer(user)));
    }

    private User hrCompany(User user) {
        user.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        return userRepository.saveAndFlush(user);
    }

    // Kỳ có sẵn ở trạng thái cho trước, kèm các cột mà ràng buộc đòi.
    private void period(String state) {
        jdbc.update("""
                insert into payroll_periods (period_month, start_date, end_date, status, locked_at, locked_by)
                values (?, ?, ?, 'OPEN', now(), ?)
                """, MONTH.atDay(1), MONTH.atDay(1), MONTH.atEndOfMonth(), hrcA.getId());
        setStatus(state);
    }

    private void setStatus(String state) {
        jdbc.update("""
                update payroll_periods set status = ?,
                    calculated_at = case when ? in ('CALCULATED') then now() else null end,
                    calculated_by = case when ? in ('CALCULATED') then cast(? as uuid) else null end
                where period_month = ?
                """, state, state, state, hrcA.getId().toString(), MONTH.atDay(1));
        entityManager.clear();
    }

    @SuppressWarnings("unused")
    private JsonNode body(ResultActions actions) throws Exception {
        return json.readTree(actions.andReturn().getResponse().getContentAsString());
    }
}
