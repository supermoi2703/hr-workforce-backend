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
import tools.jackson.databind.json.JsonMapper;

import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 Kịch bản rút từ đặc tả lương v1 (mục 2 khoản nhập, mục 4 kỳ sửa được, mục 6 quyền) và thiết kế giao diện M-L3. Ca:
  PI-01 EMPLOYEE, MANAGER, ADMIN: GET, POST, PUT, DELETE đều 403
  PI-02 HR (chỉ đọc): GET được và chỉ thấy người văn phòng mình; POST, PUT, DELETE 403
  PI-03 HR_COMPANY thêm BONUS ở kỳ OPEN, LOCKED, CALCULATED được (201)
  PI-04 BONUS âm, ADJUST = 0, lý do dưới 10 ký tự: lỗi 400
  PI-05 sửa tạo dòng mới; GET mặc định chỉ dòng hiện hành, includeHistory=true thấy cả dòng cũ
  PI-06 xóa cần lý do; sau xóa không còn trong danh sách hiện hành
  PI-07 kỳ chờ duyệt hoặc APPROVED: POST, PUT, DELETE 409 PAYROLL_PERIOD_LOCKED_FOR_INPUT
  PI-08 sửa, xóa id không tồn tại: 404
  PI-09 audit thêm khoản không có số tiền trong meta
 */
@Transactional
class PayrollInputControllerIntegrationTest extends AbstractIntegrationTest {

    private static final YearMonth MONTH = YearMonth.of(2026, 10);
    private static final String BASE = "/api/payroll";
    private static final String INPUTS = BASE + "/periods/2026-10/inputs";
    private static final String REASON = "Hoan thanh giai doan 1 cua du an";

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
    private UUID officeA;
    private UUID officeB;
    private User emp;
    private User mgr;
    private User admin;
    private User hrA;
    private User hrc;
    private UUID staffA;
    private UUID staffB;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        tag = UUID.randomUUID().toString().substring(0, 8);
        officeA = UUID.randomUUID();
        officeB = UUID.randomUUID();
        emp = people.person("pic.emp." + tag + "@test.com", RoleCodes.EMPLOYEE, officeA);
        mgr = people.person("pic.mgr." + tag + "@test.com", RoleCodes.MANAGER, officeA);
        admin = people.person("pic.admin." + tag + "@test.com", RoleCodes.ADMIN, null);
        hrA = people.person("pic.hr." + tag + "@test.com", RoleCodes.HR, officeA);
        hrc = people.person("pic.hrc." + tag + "@test.com", RoleCodes.HR, officeA);
        hrc.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        hrc = userRepository.saveAndFlush(hrc);
        staffA = employee("a", officeA);
        staffB = employee("b", officeB);
        period(MONTH, "OPEN");
        period(YearMonth.of(2026, 9), "OPEN");
    }

    @AfterEach
    void tearDown() {
        people.logout();
        rolePermissionService.evictAll();
    }

    @Test
    void pi01_employeeManagerAndAdminAreForbidden() throws Exception {
        UUID id = UUID.randomUUID();
        for (User user : List.of(emp, mgr, admin)) {
            as(user, get(INPUTS)).andExpect(status().isForbidden());
            as(user, post(INPUTS).contentType(MediaType.APPLICATION_JSON).content(bonus(staffA, "1000000", REASON)))
                    .andExpect(status().isForbidden());
            as(user, put(BASE + "/inputs/" + id).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"amount\":1,\"reason\":\"" + REASON + "\"}")).andExpect(status().isForbidden());
            as(user, delete(BASE + "/inputs/" + id).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"reason\":\"" + REASON + "\"}")).andExpect(status().isForbidden());
        }
    }

    @Test
    @DisplayName("W10-06 office HR reads within data scope and cannot write without payroll:manage")
    void pi02_hrReadsOwnOfficeOnlyAndCannotWrite() throws Exception {
        UUID inA = addBonus(staffA, "1000000");
        addBonus(staffB, "2000000");

        as(hrA, get(INPUTS)).andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].employeeId").value(staffA.toString()));
        as(hrA, get(INPUTS).param("employeeId", staffB.toString())).andExpect(status().isForbidden());
        as(hrA, post(INPUTS).contentType(MediaType.APPLICATION_JSON).content(bonus(staffA, "5", REASON)))
                .andExpect(status().isForbidden());
        as(hrA, put(BASE + "/inputs/" + inA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":5,\"reason\":\"" + REASON + "\"}")).andExpect(status().isForbidden());
        as(hrA, delete(BASE + "/inputs/" + inA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"" + REASON + "\"}")).andExpect(status().isForbidden());
        as(hrc, get(INPUTS)).andExpect(jsonPath("$.data.length()").value(2));
    }

    @Test
    @DisplayName("W10-06 a granted office writer may add and edit only within its data scope")
    void w10_06_officeWriteGrantStillEnforcesScope() throws Exception {
        UUID outside = addBonus(staffB, "7000000");
        jdbc.update("""
                insert into role_permissions (role_id, permission_id)
                select r.id, p.id from roles r cross join permissions p
                where r.code = 'HR' and p.code = 'payroll:manage'
                """);
        entityManager.clear();
        rolePermissionService.evictAll();
        String inside = body(as(hrA, post(INPUTS).contentType(MediaType.APPLICATION_JSON)
                .content(bonus(staffA, "7654321", REASON))).andExpect(status().isCreated()))
                .get("data").get("id").asString();
        as(hrA, post(INPUTS).contentType(MediaType.APPLICATION_JSON).content(bonus(staffB, "5", REASON)))
                .andExpect(status().isForbidden());
        String updateBody = "{\"amount\":8765432,\"reason\":\"" + REASON + "\"}";
        as(hrA, put(BASE + "/inputs/" + outside).contentType(MediaType.APPLICATION_JSON).content(updateBody))
                .andExpect(status().isForbidden());
        as(hrA, put(BASE + "/inputs/" + inside).contentType(MediaType.APPLICATION_JSON).content(updateBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.amount").value(8765432));
        as(hrA, get(INPUTS).param("employeeId", staffA.toString()).param("includeHistory", "true"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(2));
        entityManager.flush();
        assertThat(jdbc.queryForList("""
                select metadata::text from audit_logs where actor_id = ? and action like 'PAYROLL_INPUT_%'
                """, String.class, hrA.getId())).hasSize(3)
                .allSatisfy(meta -> assertThat(meta).doesNotContain("7654321", "8765432", REASON));
    }

    @Test
    @DisplayName("W10-06 malformed payroll JSON keeps the validation response free of rejected values")
    void w10_06_malformedInputOmitsRejectedValue() throws Exception {
        String rejectedAmount = "7654321 VND";
        String response = as(hrc, post(INPUTS).contentType(MediaType.APPLICATION_JSON)
                .content(bonus(staffA, "\"" + rejectedAmount + "\"", REASON)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
                .andReturn().getResponse().getContentAsString();
        assertThat(response).doesNotContain(rejectedAmount);
    }

    @Test
    void pi02b_viewCarriesEmployeeAndCreatorNames() throws Exception {
        addBonus(staffA, "1000000");
        String fullName = jdbc.queryForObject("select full_name from employees where id = ?", String.class, staffA);
        String code = jdbc.queryForObject("select employee_code from employees where id = ?", String.class, staffA);
        String hrcName = jdbc.queryForObject("select display_name from users where id = ?", String.class, hrc.getId());
        as(hrc, get(INPUTS)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].fullName").value(fullName))
                .andExpect(jsonPath("$.data[0].employeeCode").value(code))
                .andExpect(jsonPath("$.data[0].createdByName").value(hrcName));
    }

    @Test
    void pi03_bonusCanBeAddedInOpenLockedAndCalculated() throws Exception {
        for (String state : List.of("OPEN", "LOCKED", "CALCULATED")) {
            setStatus(state);
            as(hrc, post(INPUTS).contentType(MediaType.APPLICATION_JSON).content(bonus(staffA, "1000000", REASON)))
                    .andExpect(status().isCreated()).andExpect(jsonPath("$.data.code").value("BONUS"))
                    .andExpect(jsonPath("$.data.month").value("2026-10"))
                    .andExpect(jsonPath("$.data.current").value(true));
        }
    }

    @Test
    void pi04_invalidValuesAndShortReasonAreRejected() throws Exception {
        as(hrc, post(INPUTS).contentType(MediaType.APPLICATION_JSON).content(bonus(staffA, "-1000", REASON)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        as(hrc, post(INPUTS).contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeId\":\"" + staffA + "\",\"code\":\"ADJUST\",\"amount\":0,"
                        + "\"adjustSourceMonth\":\"2026-09\",\"reason\":\"" + REASON + "\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        as(hrc, post(INPUTS).contentType(MediaType.APPLICATION_JSON).content(bonus(staffA, "1000", "too short")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REASON_REQUIRED"));
    }

    @Test
    void pi05_editCreatesNewRowAndHistoryKeepsTheOldOne() throws Exception {
        UUID first = addBonus(staffA, "1000000");

        UUID second = UUID.fromString(body(as(hrc, put(BASE + "/inputs/" + first)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":1500000,\"reason\":\"" + REASON + "\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.amount").value(1500000))).get("data").get("id").asString());

        assertThat(second).isNotEqualTo(first);
        as(hrc, get(INPUTS).param("employeeId", staffA.toString())).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(second.toString()));
        as(hrc, get(INPUTS).param("employeeId", staffA.toString()).param("includeHistory", "true"))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].id").value(first.toString()))
                .andExpect(jsonPath("$.data[0].current").value(false))
                .andExpect(jsonPath("$.data[0].supersededBy").value(second.toString()));
        // Dòng cũ không còn hiện hành nên không sửa tiếp được.
        as(hrc, put(BASE + "/inputs/" + first).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":1,\"reason\":\"" + REASON + "\"}")).andExpect(status().isNotFound());
    }

    @Test
    void pi06_deleteNeedsReasonAndLeavesTheCurrentList() throws Exception {
        UUID id = addBonus(staffA, "1000000");

        as(hrc, delete(BASE + "/inputs/" + id).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"x\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REASON_REQUIRED"));
        as(hrc, delete(BASE + "/inputs/" + id)).andExpect(status().isBadRequest());
        as(hrc, delete(BASE + "/inputs/" + id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"" + REASON + "\"}")).andExpect(status().isOk());

        as(hrc, get(INPUTS).param("employeeId", staffA.toString())).andExpect(jsonPath("$.data.length()").value(0));
        as(hrc, get(INPUTS).param("employeeId", staffA.toString()).param("includeHistory", "true"))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].current").value(false))
                .andExpect(jsonPath("$.data[0].deleteReason").value(REASON));
    }

    @Test
    void pi07_approvedOrWaitingPeriodRejectsWrites() throws Exception {
        UUID id = addBonus(staffA, "1000000");

        // Đang chờ duyệt: kỳ vẫn CALCULATED.
        setStatus("CALCULATED");
        pending(MONTH);
        assertLockedForInput(id);

        // Kỳ APPROVED.
        setStatus("APPROVED");
        assertLockedForInput(id);
    }

    @Test
    void pi08_unknownIdIs404() throws Exception {
        UUID id = UUID.randomUUID();
        as(hrc, put(BASE + "/inputs/" + id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":1,\"reason\":\"" + REASON + "\"}")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PAYROLL_INPUT_NOT_FOUND"));
        as(hrc, delete(BASE + "/inputs/" + id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"" + REASON + "\"}")).andExpect(status().isNotFound());
    }

    @Test
    void pi09_addAuditHasNoAmount() throws Exception {
        addBonus(staffA, "7654321");
        entityManager.flush();

        List<String> meta = jdbc.queryForList(
                "select metadata::text from audit_logs where action = 'PAYROLL_INPUT_CREATED'", String.class);
        assertThat(meta).hasSize(1).allSatisfy(m -> assertThat(m).doesNotContain("7654321"));
    }

    // ===== hỗ trợ =====

    private void assertLockedForInput(UUID id) throws Exception {
        as(hrc, post(INPUTS).contentType(MediaType.APPLICATION_JSON).content(bonus(staffA, "1000", REASON)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYROLL_PERIOD_LOCKED_FOR_INPUT"));
        as(hrc, put(BASE + "/inputs/" + id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":1,\"reason\":\"" + REASON + "\"}")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYROLL_PERIOD_LOCKED_FOR_INPUT"));
        as(hrc, delete(BASE + "/inputs/" + id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"" + REASON + "\"}")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYROLL_PERIOD_LOCKED_FOR_INPUT"));
    }

    private ResultActions as(User user, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, tokens.bearer(user)));
    }

    private tools.jackson.databind.JsonNode body(ResultActions actions) throws Exception {
        return json.readTree(actions.andReturn().getResponse().getContentAsString());
    }

    private static String bonus(UUID employee, String amount, String reason) {
        return "{\"employeeId\":\"" + employee + "\",\"code\":\"BONUS\",\"amount\":" + amount + ",\"reason\":\""
                + reason + "\"}";
    }

    private UUID addBonus(UUID employee, String amount) throws Exception {
        String id = body(as(hrc, post(INPUTS).contentType(MediaType.APPLICATION_JSON)
                .content(bonus(employee, amount, REASON))).andExpect(status().isCreated())).get("data").get("id")
                .asString();
        return UUID.fromString(id);
    }

    private UUID employee(String name, UUID office) {
        Employee e = employees.create("pic." + name + "." + tag + "@test.com", null, office);
        return e.getId();
    }

    private void period(YearMonth month, String status) {
        jdbc.update("""
                insert into payroll_periods (period_month, start_date, end_date, status, locked_at, locked_by)
                values (?, ?, ?, ?, now(), ?)
                """, month.atDay(1), month.atDay(1), month.atEndOfMonth(), status, hrc.getId());
    }

    // Đặt trạng thái kỳ kèm các cột mà ràng buộc của bảng đòi theo trạng thái.
    private void setStatus(String state) {
        jdbc.update("""
                update payroll_periods set status = ?, locked_at = now(), locked_by = ?,
                    calculated_at = case when ? in ('LOCKED') then null else now() end,
                    calculated_by = case when ? in ('LOCKED') then null else ? end,
                    approved_at = case when ? = 'APPROVED' then now() else null end,
                    approved_by = case when ? = 'APPROVED' then cast(? as uuid) else null end
                where period_month = ?
                """, state, hrc.getId(), state, state, hrc.getId(), state, state, hrc.getId().toString(),
                MONTH.atDay(1));
        entityManager.clear();
    }

    private void pending(YearMonth month) {
        UUID periodId = jdbc.queryForObject("select id from payroll_periods where period_month = ?", UUID.class,
                month.atDay(1));
        UUID requestId = jdbc.queryForObject("""
                insert into approval_requests (type, ref_id, requester_user_id, title, status, submitted_at)
                values ('PAYROLL_APPROVAL', ?, ?, 'Payroll', 'PENDING', now()) returning id
                """, UUID.class, periodId, hrc.getId());
        jdbc.update("update payroll_periods set approval_request_id = ?, submitted_by = ?, submitted_at = now() "
                + "where id = ?", requestId, hrc.getId(), periodId);
        entityManager.clear();
    }
}
