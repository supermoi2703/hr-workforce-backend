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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 Kịch bản rút từ thiết kế giao diện M-L2 (hộp kiểm tra) và phiếu việc F3. Danh sách ca:
  CK-01 EMPLOYEE, MANAGER, ADMIN gọi checks: 403; step sai: 400; kỳ không có: 404
  CK-02 calculate khi kỳ công chưa chốt: blocker TIMESHEET_NOT_LOCKED; chỉ đọc (kỳ, nhật ký, audit không đổi)
  CK-03 calculate: văn phòng chưa có vùng lương là blocker (đếm theo văn phòng), người có công không hợp đồng là warning
  CK-04 submit: đếm đúng số phiếu theo từng mã cảnh báo (OT vượt trần, W lớn hơn N, phiếu cũ LEGACY), HR văn phòng chỉ đếm
        phiếu văn phòng mình
  CK-05 submit: chỉ một HR_COMPANY thì NO_APPROVER và SINGLE_APPROVER; hai người thì chỉ SINGLE_APPROVER; ba người thì không
  CK-06 đang chờ duyệt: submit và calculate đều có blocker PENDING_APPROVAL
  CK-07 publish: kỳ APPROVED có RECIPIENTS đúng số phiếu (HR văn phòng chỉ đếm phiếu mình); kỳ chưa duyệt có INVALID_STATUS
  CK-08 (rà soát A1 #4) HR thêm thưởng cho An sau khi tính: submit có blocker INPUTS_CHANGED, gửi duyệt 409
        PAYROLL_RECALC_REQUIRED; tính lại thì gửi được
  CK-09 (rà soát A1 #5) văn phòng ĐN chưa khai vùng lương nên Chi không ra phiếu: blocker CALC_ERRORS {count 1}, gửi duyệt
        409 PAYROLL_CALC_HAS_ERRORS
 */
@Transactional
class PayrollChecksIntegrationTest extends AbstractIntegrationTest {

    private static final YearMonth MONTH = YearMonth.of(2026, 10);
    private static final String BASE = "/api/payroll/periods/2026-10/checks";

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
    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    private String tag;
    private UUID officeA;
    private UUID officeB;
    private User emp;
    private User mgr;
    private User admin;
    private User hrA;
    private User hrc;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        tag = UUID.randomUUID().toString().substring(0, 8);
        officeA = UUID.randomUUID();
        officeB = UUID.randomUUID();
        emp = people.person("pck.emp." + tag + "@test.com", RoleCodes.EMPLOYEE, officeA);
        mgr = people.person("pck.mgr." + tag + "@test.com", RoleCodes.MANAGER, officeA);
        admin = people.person("pck.admin." + tag + "@test.com", RoleCodes.ADMIN, null);
        hrA = people.person("pck.hr." + tag + "@test.com", RoleCodes.HR, officeA);
        hrc = hrCompany("hrc");
        jdbc.update("update offices set min_wage_region = 'I' where id in (?, ?)", officeA, officeB);
    }

    @AfterEach
    void tearDown() {
        people.logout();
        rolePermissionService.evictAll();
    }

    @Test
    void ck01_forbiddenBadStepAndMissingPeriod() throws Exception {
        for (User user : List.of(emp, mgr, admin)) {
            as(user, get(BASE).param("step", "calculate")).andExpect(status().isForbidden());
        }
        as(hrc, get(BASE).param("step", "calculate")).andExpect(status().isNotFound());
        as(hrc, post("/api/payroll/periods/2026-10/open")).andExpect(status().isCreated());
        as(hrc, get(BASE).param("step", "nope")).andExpect(status().isBadRequest());
        as(hrc, get(BASE)).andExpect(status().isBadRequest());
    }

    @Test
    void ck02_calculateBlockedByUnlockedTimesheetAndNothingChanges() throws Exception {
        as(hrc, post("/api/payroll/periods/2026-10/open")).andExpect(status().isCreated());
        entityManager.flush();
        int logs = count("select count(*) from payroll_status_log");
        int audits = count("select count(*) from audit_logs");

        JsonNode data = body(as(hrc, get(BASE).param("step", "calculate")).andExpect(status().isOk())).get("data");
        assertThat(data.get("step").asString()).isEqualTo("calculate");
        assertThat(codes(data.get("blockers"))).contains("TIMESHEET_NOT_LOCKED", "INVALID_STATUS");
        entityManager.flush();

        assertThat(jdbc.queryForObject("select status from payroll_periods where period_month = ?", String.class,
                MONTH.atDay(1))).isEqualTo("OPEN");
        assertThat(count("select count(*) from payroll_status_log")).isEqualTo(logs);
        assertThat(count("select count(*) from audit_logs")).isEqualTo(audits);
    }

    @Test
    void ck03_calculateRegionAndNoContractWork() throws Exception {
        UUID staff = staff("a", officeB);
        fullMonth(staff, officeB);
        period("LOCKED");

        jdbc.update("update offices set min_wage_region = null where id = ?", officeB);
        JsonNode before = body(as(hrc, get(BASE).param("step", "calculate")).andExpect(status().isOk())).get("data");
        long regionBefore = countOf(before.get("blockers"), "OFFICE_REGION_MISSING");
        long strayBefore = countOf(before.get("warnings"), "NO_CONTRACT_WITH_WORK");
        assertThat(regionBefore).isGreaterThanOrEqualTo(1);
        assertThat(codes(before.get("blockers"))).doesNotContain("TIMESHEET_NOT_LOCKED", "INVALID_STATUS");

        jdbc.update("update offices set min_wage_region = 'I' where id = ?", officeB);
        Employee stray = employees.create("pck.stray." + tag + "@test.com", null, officeA);
        fullMonth(stray.getId(), officeA);
        JsonNode after = body(as(hrc, get(BASE).param("step", "calculate")).andExpect(status().isOk())).get("data");
        assertThat(countOf(after.get("blockers"), "OFFICE_REGION_MISSING")).isEqualTo(regionBefore - 1);
        assertThat(countOf(after.get("warnings"), "NO_CONTRACT_WITH_WORK")).isEqualTo(strayBefore + 1);
        // HR văn phòng không thấy số người không hợp đồng
        JsonNode scoped = body(as(hrA, get(BASE).param("step", "calculate")).andExpect(status().isOk())).get("data");
        assertThat(codes(scoped.get("warnings"))).doesNotContain("NO_CONTRACT_WITH_WORK");
    }

    @Test
    void ck04_submitCountsPayslipsPerWarningCode() throws Exception {
        period("CALCULATED");
        UUID periodId = periodId();
        payslips(periodId, officeA, "[{\"code\":\"OT_MONTH_CAP\",\"params\":{\"hours\":44,\"cap\":40}}]", 3);
        payslips(periodId, officeA,
                "[{\"code\":\"OT_MONTH_CAP\",\"params\":null},{\"code\":\"W_GT_N\",\"params\":{\"w\":23,\"n\":22}}]", 1);
        payslips(periodId, officeB, "[{\"code\":\"W_GT_N\",\"params\":{\"w\":24,\"n\":22}}]", 2);
        payslips(periodId, officeB, "[\"Chuoi cu\"]", 1);
        payslips(periodId, officeB, "[]", 2);
        hrCompany("second");

        JsonNode data = body(as(hrc, get(BASE).param("step", "submit")).andExpect(status().isOk())).get("data");
        assertThat(countOf(data.get("warnings"), "OT_MONTH_CAP")).isEqualTo(4);
        assertThat(countOf(data.get("warnings"), "W_GT_N")).isEqualTo(3);
        assertThat(countOf(data.get("warnings"), "LEGACY")).isEqualTo(1);
        assertThat(countOf(data.get("warnings"), "KPI_MISSING")).isZero();
        assertThat(codes(data.get("blockers"))).doesNotContain("INVALID_STATUS", "PENDING_APPROVAL");

        JsonNode scoped = body(as(hrA, get(BASE).param("step", "submit")).andExpect(status().isOk())).get("data");
        assertThat(countOf(scoped.get("warnings"), "OT_MONTH_CAP")).isEqualTo(4);
        assertThat(countOf(scoped.get("warnings"), "W_GT_N")).isEqualTo(1);
        assertThat(countOf(scoped.get("warnings"), "LEGACY")).isZero();
    }

    @Test
    void ck05_singleApproverThresholds() throws Exception {
        period("CALCULATED");
        disableOtherCompanyHr(hrc);

        JsonNode alone = body(as(hrc, get(BASE).param("step", "submit")).andExpect(status().isOk())).get("data");
        assertThat(codes(alone.get("blockers"))).contains("NO_APPROVER");
        assertThat(codes(alone.get("warnings"))).contains("SINGLE_APPROVER");

        User second = hrCompany("second");
        JsonNode two = body(as(hrc, get(BASE).param("step", "submit")).andExpect(status().isOk())).get("data");
        assertThat(codes(two.get("blockers"))).doesNotContain("NO_APPROVER");
        assertThat(codes(two.get("warnings"))).contains("SINGLE_APPROVER");

        hrCompany("third");
        JsonNode three = body(as(second, get(BASE).param("step", "submit")).andExpect(status().isOk())).get("data");
        assertThat(codes(three.get("blockers"))).doesNotContain("NO_APPROVER");
        assertThat(codes(three.get("warnings"))).doesNotContain("SINGLE_APPROVER");
    }

    @Test
    void ck06_pendingApprovalBlocksCalculateAndSubmit() throws Exception {
        as(hrc, post("/api/payroll/periods/2026-10/open")).andExpect(status().isCreated());
        lockTimesheet();
        as(hrc, post("/api/payroll/periods/2026-10/lock")).andExpect(status().isOk());
        UUID staff = staff("a", officeA);
        fullMonth(staff, officeA);
        as(hrc, post("/api/payroll/periods/2026-10/calculate")).andExpect(status().isOk());
        hrCompany("second");
        as(hrc, post("/api/payroll/periods/2026-10/submit")).andExpect(status().isOk());
        entityManager.flush();

        for (String step : List.of("submit", "calculate")) {
            JsonNode data = body(as(hrc, get(BASE).param("step", step)).andExpect(status().isOk())).get("data");
            assertThat(codes(data.get("blockers"))).contains("PENDING_APPROVAL");
        }
    }

    @Test
    void ck08_inputChangedAfterCalculationNeedsRecalculation() throws Exception {
        calculatedPeriodWith(staff("an", officeA));
        UUID an = jdbc.queryForObject("select employee_id from payslips limit 1", UUID.class);
        as(hrc, post("/api/payroll/periods/2026-10/inputs").contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeId\":\"" + an + "\",\"code\":\"BONUS\",\"amount\":1000000,"
                        + "\"reason\":\"Thuong hoan thanh du an\"}")).andExpect(status().isCreated());
        entityManager.flush();

        JsonNode data = body(as(hrc, get(BASE).param("step", "submit")).andExpect(status().isOk())).get("data");
        assertThat(codes(data.get("blockers"))).contains("INPUTS_CHANGED");
        as(hrc, post("/api/payroll/periods/2026-10/submit")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYROLL_RECALC_REQUIRED"));

        as(hrc, post("/api/payroll/periods/2026-10/calculate")).andExpect(status().isOk());
        entityManager.flush();
        JsonNode after = body(as(hrc, get(BASE).param("step", "submit")).andExpect(status().isOk())).get("data");
        assertThat(codes(after.get("blockers"))).doesNotContain("INPUTS_CHANGED");
        as(hrc, post("/api/payroll/periods/2026-10/submit")).andExpect(status().isOk());
    }

    @Test
    void ck09_employeesLeftOutOfTheCalculationBlockSubmission() throws Exception {
        jdbc.update("update offices set min_wage_region = null where id = ?", officeB);
        calculatedPeriodWith(staff("an", officeA), staff("chi", officeB));

        JsonNode data = body(as(hrc, get(BASE).param("step", "submit")).andExpect(status().isOk())).get("data");
        assertThat(countOf(data.get("blockers"), "CALC_ERRORS")).isEqualTo(1);
        as(hrc, post("/api/payroll/periods/2026-10/submit")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYROLL_CALC_HAS_ERRORS"));
    }

    // Kỳ 10/2026 đã tính qua API (mở, chốt công, khóa, tính) cho các nhân viên đủ tháng; có người duyệt thứ hai.
    private void calculatedPeriodWith(UUID... staff) throws Exception {
        as(hrc, post("/api/payroll/periods/2026-10/open")).andExpect(status().isCreated());
        lockTimesheet();
        as(hrc, post("/api/payroll/periods/2026-10/lock")).andExpect(status().isOk());
        for (UUID id : staff) {
            UUID office = jdbc.queryForObject("select office_id from employees where id = ?", UUID.class, id);
            fullMonth(id, office);
        }
        as(hrc, post("/api/payroll/periods/2026-10/calculate")).andExpect(status().isOk());
        hrCompany("second");
        entityManager.flush();
    }

    @Test
    void ck07_publishRecipientsAndStatus() throws Exception {
        period("CALCULATED");
        as(hrc, get(BASE).param("step", "publish")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.blockers[0].code").value("INVALID_STATUS"))
                .andExpect(jsonPath("$.data.blockers[0].params.status").value("CALCULATED"))
                .andExpect(jsonPath("$.data.warnings.length()").value(0));

        UUID periodId = periodId();
        payslips(periodId, officeA, "[]", 4);
        payslips(periodId, officeB, "[]", 2);
        jdbc.update("""
                update payroll_periods set status = 'APPROVED', approved_at = now(), approved_by = ? where id = ?
                """, hrc.getId(), periodId);
        entityManager.clear();

        as(hrc, get(BASE).param("step", "publish")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.blockers.length()").value(0))
                .andExpect(jsonPath("$.data.warnings[0].code").value("RECIPIENTS"))
                .andExpect(jsonPath("$.data.warnings[0].count").value(6))
                .andExpect(jsonPath("$.data.warnings[0].params.count").value(6));
        as(hrA, get(BASE).param("step", "publish")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.warnings[0].count").value(4));
    }

    // ===== hỗ trợ =====

    private ResultActions as(User user, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, tokens.bearer(user)));
    }

    private JsonNode body(ResultActions actions) throws Exception {
        return json.readTree(actions.andReturn().getResponse().getContentAsString());
    }

    private List<String> codes(JsonNode items) {
        List<String> result = new ArrayList<>();
        items.forEach(i -> result.add(i.get("code").asString()));
        return result;
    }

    private long countOf(JsonNode items, String code) {
        for (JsonNode i : items) {
            if (code.equals(i.get("code").asString())) {
                return i.get("count").asLong();
            }
        }
        return 0;
    }

    private int count(String sql) {
        return jdbc.queryForObject(sql, Integer.class);
    }

    private User hrCompany(String name) {
        User user = people.person("pck." + name + "." + tag + "@test.com", RoleCodes.HR, officeA);
        user.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        return userRepository.saveAndFlush(user);
    }

    // Vô hiệu hóa mọi tài khoản HR_COMPANY khác (trong giao dịch của test, rollback sau).
    private void disableOtherCompanyHr(User keep) {
        jdbc.update("""
                update users set status = 'DISABLED' where id <> ? and id in (
                    select ur.user_id from user_roles ur join roles r on r.id = ur.role_id where r.code = 'HR_COMPANY')
                """, keep.getId());
        entityManager.clear();
    }

    private UUID periodId() {
        return jdbc.queryForObject("select id from payroll_periods where period_month = ?", UUID.class,
                MONTH.atDay(1));
    }

    // Chèn thẳng kỳ ở trạng thái cho trước (OPEN rồi đặt trạng thái; khóa kỳ công chưa cần).
    private void period(String state) {
        jdbc.update("""
                insert into payroll_periods (period_month, start_date, end_date, status, locked_at, locked_by,
                    calculated_at, calculated_by)
                values (?, ?, ?, ?, now(), ?, case when ? = 'LOCKED' then null else now() end,
                    case when ? = 'LOCKED' then null else cast(? as uuid) end)
                """, MONTH.atDay(1), MONTH.atDay(1), MONTH.atEndOfMonth(), state, hrc.getId(), state, state,
                hrc.getId().toString());
        lockTimesheetIfMissing();
        entityManager.clear();
    }

    private void payslips(UUID periodId, UUID office, String warnings, int count) {
        List<Object[]> rows = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Employee e = employees.create("pck.slip" + UUID.randomUUID().toString().substring(0, 8) + "." + tag
                    + "@test.com", null, office);
            rows.add(new Object[]{periodId, e.getId(), office, warnings});
        }
        jdbc.batchUpdate("""
                insert into payslips (period_id, employee_id, office_id, standard_days, paid_days, gross, net, warnings,
                    calculated_at) values (?, ?, ?, 22, 22, 1000000, 900000, cast(? as jsonb), now())
                """, rows);
    }

    private UUID staff(String name, UUID office) {
        Employee e = employees.create("pck." + name + "." + tag + "@test.com", null, office);
        UUID contract = jdbc.queryForObject("""
                insert into employment_contracts (employee_id, contract_number, type, start_date, end_date)
                values (?, ?, 'INDEFINITE', ?, null) returning id
                """, UUID.class, e.getId(), "PCK-" + tag + "-" + name, LocalDate.of(2026, 1, 1));
        jdbc.update("""
                insert into contract_salaries (contract_id, employee_id, effective_from, base_salary, lunch_allowance,
                    other_allowance, insurance_salary) values (?, ?, ?, 20000000, 1000000, 0, 20000000)
                """, contract, e.getId(), LocalDate.of(2026, 1, 1));
        return e.getId();
    }

    private void fullMonth(UUID employeeId, UUID office) {
        for (LocalDate d = MONTH.atDay(1); !d.isAfter(MONTH.atEndOfMonth()); d = d.plusDays(1)) {
            if (d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY) {
                jdbc.update("""
                        insert into timesheet_days (employee_id, work_date, office_id, day_type, status, paid_units,
                            computed_at) values (?, ?, ?, 'WORKING_DAY', 'WORK', 1.0, now())
                        """, employeeId, d, office);
            }
        }
    }

    private void lockTimesheet() {
        jdbc.update("""
                insert into timesheet_periods (period_month, start_date, end_date, status, locked_at, locked_by)
                values (?, ?, ?, 'LOCKED', now(), ?)
                """, MONTH.atDay(1), MONTH.atDay(1), MONTH.atEndOfMonth(), hrc.getId());
    }

    private void lockTimesheetIfMissing() {
        Integer n = jdbc.queryForObject("select count(*) from timesheet_periods where period_month = ?",
                Integer.class, MONTH.atDay(1));
        if (n == null || n == 0) {
            lockTimesheet();
        }
    }
}
