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

import java.math.BigDecimal;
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
 Kịch bản rút từ thiết kế giao diện M-L5 và phiếu việc F4. Danh sách ca:
  AS-01 EMPLOYEE, MANAGER, ADMIN, HR văn phòng: 403; kỳ không có: 404
  AS-02 người gửi: canDecide = false; HR_COMPANY khác người gửi khi đơn PENDING: canDecide = true; có người gửi, tên, ghi
        chú, id đơn
  AS-03 tổng khớp tổng bảng lương cùng kỳ; theo văn phòng cộng lại bằng tổng; cảnh báo đếm đúng; khoản nhập tóm tắt theo mã;
        kỳ trước không có phiếu thì prevTotals và prevNet là null
  AS-04 có phiếu kỳ tháng trước thì prevTotals và prevNet đúng (văn phòng không có ở kỳ trước: prevNet null)
  AS-05 đơn đã duyệt xong: canDecide = false cho cả hai
 */
@Transactional
class PayrollApprovalSummaryIntegrationTest extends AbstractIntegrationTest {

    private static final YearMonth MONTH = YearMonth.of(2026, 10);
    private static final String BASE = "/api/payroll/periods/2026-10/approval-summary";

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
    private User second;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        tag = UUID.randomUUID().toString().substring(0, 8);
        officeA = UUID.randomUUID();
        officeB = UUID.randomUUID();
        emp = people.person("pas.emp." + tag + "@test.com", RoleCodes.EMPLOYEE, officeA);
        mgr = people.person("pas.mgr." + tag + "@test.com", RoleCodes.MANAGER, officeA);
        admin = people.person("pas.admin." + tag + "@test.com", RoleCodes.ADMIN, null);
        hrA = people.person("pas.hr." + tag + "@test.com", RoleCodes.HR, officeA);
        hrc = hrCompany("hrc");
        second = hrCompany("second");
        jdbc.update("update offices set min_wage_region = 'I' where id in (?, ?)", officeA, officeB);
    }

    @AfterEach
    void tearDown() {
        people.logout();
        rolePermissionService.evictAll();
    }

    @Test
    void as01_forbiddenRolesAndMissingPeriod() throws Exception {
        for (User user : List.of(emp, mgr, admin, hrA)) {
            as(user, get(BASE)).andExpect(status().isForbidden());
        }
        as(hrc, get(BASE)).andExpect(status().isNotFound());
    }

    @Test
    void as02_canDecideDependsOnSubmitterAndPendingRequest() throws Exception {
        submitted();

        JsonNode mine = body(as(hrc, get(BASE)).andExpect(status().isOk())).get("data");
        assertThat(mine.get("canDecide").asBoolean()).isFalse();
        assertThat(mine.get("submittedBy").asString()).isEqualTo(hrc.getId().toString());
        assertThat(mine.get("submittedByName").asString()).isEqualTo(
                jdbc.queryForObject("select display_name from users where id = ?", String.class, hrc.getId()));
        assertThat(mine.get("note").asString()).isEqualTo("Da soat 3 canh bao OT");
        assertThat(mine.get("approvalRequestId").asString()).isNotBlank();
        assertThat(mine.get("submittedAt").isNull()).isFalse();
        assertThat(mine.get("status").asString()).isEqualTo("CALCULATED");

        as(second, get(BASE)).andExpect(status().isOk()).andExpect(jsonPath("$.data.canDecide").value(true));
    }

    @Test
    void as03_totalsMatchTheSheetAndGroupings() throws Exception {
        submitted();

        JsonNode sheet = body(as(hrc, get("/api/payroll/periods/2026-10/payslips")).andExpect(status().isOk()))
                .get("data").get("totals");
        JsonNode data = body(as(hrc, get(BASE)).andExpect(status().isOk())).get("data");
        JsonNode totals = data.get("totals");
        assertThat(totals.get("employees").asLong()).isEqualTo(sheet.get("lines").asLong()).isEqualTo(2);
        for (String f : List.of("gross", "si", "pit", "net")) {
            assertThat(totals.get(f).decimalValue()).isEqualByComparingTo(sheet.get(f).decimalValue());
        }
        assertThat(data.get("prevTotals").isNull()).isTrue();
        BigDecimal net = BigDecimal.ZERO;
        long people = 0;
        for (JsonNode o : data.get("byOffice")) {
            net = net.add(o.get("net").decimalValue());
            people += o.get("employees").asLong();
            assertThat(o.get("prevNet").isNull()).isTrue();
            assertThat(o.get("officeName").asString()).isNotBlank();
        }
        assertThat(data.get("byOffice").size()).isEqualTo(2);
        assertThat(people).isEqualTo(2);
        assertThat(net).isEqualByComparingTo(totals.get("net").decimalValue());

        assertThat(countOf(data.get("warnings"), "OT_MONTH_CAP")).isEqualTo(1);
        JsonNode bonus = null;
        JsonNode ot = null;
        for (JsonNode i : data.get("inputsSummary")) {
            if ("BONUS".equals(i.get("code").asString())) {
                bonus = i;
            } else if ("OT_HOURS_NORMAL".equals(i.get("code").asString())) {
                ot = i;
            }
        }
        assertThat(bonus).isNotNull();
        assertThat(bonus.get("lines").asLong()).isEqualTo(2);
        assertThat(bonus.get("amount").decimalValue()).isEqualByComparingTo("1500000");
        assertThat(ot).isNotNull();
        assertThat(ot.get("lines").asLong()).isEqualTo(1);
        assertThat(ot.get("amount").isNull()).isTrue();
    }

    @Test
    void as04_previousMonthTotalsWhenItHasPayslips() throws Exception {
        UUID prev = jdbc.queryForObject("""
                insert into payroll_periods (period_month, start_date, end_date, status, locked_at, locked_by,
                    calculated_at, calculated_by)
                values (?, ?, ?, 'CALCULATED', now(), ?, now(), ?) returning id
                """, UUID.class, LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30),
                hrc.getId(), hrc.getId());
        payslips(prev, officeA, 3);
        submitted();

        JsonNode data = body(as(hrc, get(BASE)).andExpect(status().isOk())).get("data");
        assertThat(data.get("prevTotals").get("employees").asLong()).isEqualTo(3);
        assertThat(data.get("prevTotals").get("net").decimalValue()).isEqualByComparingTo("2700000");
        assertThat(data.get("prevTotals").get("gross").decimalValue()).isEqualByComparingTo("3000000");
        for (JsonNode o : data.get("byOffice")) {
            if (o.get("officeId").asString().equals(officeA.toString())) {
                assertThat(o.get("prevNet").decimalValue()).isEqualByComparingTo("2700000");
            } else {
                assertThat(o.get("prevNet").isNull()).isTrue();
            }
        }
    }

    @Test
    void as05_nobodyCanDecideOnceTheRequestIsDone() throws Exception {
        UUID requestId = submitted();

        as(second, post("/api/approvals/" + requestId + "/approve").contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isOk());
        entityManager.flush();

        for (User user : List.of(hrc, second)) {
            as(user, get(BASE)).andExpect(status().isOk()).andExpect(jsonPath("$.data.canDecide").value(false))
                    .andExpect(jsonPath("$.data.status").value("APPROVED"));
        }
    }

    // ===== hỗ trợ =====

    // Kỳ 2026-10 tính xong với hai người (hai văn phòng), có thưởng và OT vượt trần, hrc gửi duyệt kèm ghi chú.
    private UUID submitted() throws Exception {
        as(hrc, post("/api/payroll/periods/2026-10/open")).andExpect(status().isCreated());
        lockTimesheet();
        as(hrc, post("/api/payroll/periods/2026-10/lock")).andExpect(status().isOk());
        UUID a = staff("a", officeA);
        UUID b = staff("b", officeB);
        jdbc.update("update offices set min_wage_region = 'I' where id in (?, ?)", officeA, officeB);
        fullMonth(a, officeA);
        fullMonth(b, officeB);
        for (Object[] in : new Object[][]{{a, "BONUS", "\"amount\":1000000"}, {b, "BONUS", "\"amount\":500000"},
                {a, "OT_HOURS_NORMAL", "\"quantity\":45"}}) {
            as(hrc, post("/api/payroll/periods/2026-10/inputs").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"employeeId\":\"" + in[0] + "\",\"code\":\"" + in[1] + "\"," + in[2]
                            + ",\"reason\":\"Hoan thanh giai doan 1 cua du an\"}")).andExpect(status().isCreated());
        }
        as(hrc, post("/api/payroll/periods/2026-10/calculate")).andExpect(status().isOk());
        as(hrc, post("/api/payroll/periods/2026-10/submit").contentType(MediaType.APPLICATION_JSON)
                .content("{\"note\":\"Da soat 3 canh bao OT\"}")).andExpect(status().isOk());
        entityManager.flush();
        return jdbc.queryForObject("select approval_request_id from payroll_periods where period_month = ?",
                UUID.class, MONTH.atDay(1));
    }

    private ResultActions as(User user, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, tokens.bearer(user)));
    }

    private JsonNode body(ResultActions actions) throws Exception {
        return json.readTree(actions.andReturn().getResponse().getContentAsString());
    }

    private long countOf(JsonNode items, String code) {
        for (JsonNode i : items) {
            if (code.equals(i.get("code").asString())) {
                return i.get("count").asLong();
            }
        }
        return 0;
    }

    private User hrCompany(String name) {
        User user = people.person("pas." + name + "." + tag + "@test.com", RoleCodes.HR, officeA);
        user.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        return userRepository.saveAndFlush(user);
    }

    // Phiếu kỳ trước: gross 1.000.000, net 900.000 mỗi người.
    private void payslips(UUID periodId, UUID office, int count) {
        List<Object[]> rows = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Employee e = employees.create("pas.slip" + i + "." + tag + "@test.com", null, office);
            rows.add(new Object[]{periodId, e.getId(), office});
        }
        jdbc.batchUpdate("""
                insert into payslips (period_id, employee_id, office_id, standard_days, paid_days, gross, net, warnings,
                    calculated_at) values (?, ?, ?, 22, 22, 1000000, 900000, '[]'::jsonb, now())
                """, rows);
    }

    private UUID staff(String name, UUID office) {
        Employee e = employees.create("pas." + name + "." + tag + "@test.com", null, office);
        UUID contract = jdbc.queryForObject("""
                insert into employment_contracts (employee_id, contract_number, type, start_date, end_date)
                values (?, ?, 'INDEFINITE', ?, null) returning id
                """, UUID.class, e.getId(), "PAS-" + tag + "-" + name, LocalDate.of(2026, 1, 1));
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
}
