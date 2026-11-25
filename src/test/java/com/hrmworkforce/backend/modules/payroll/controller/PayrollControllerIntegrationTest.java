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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 Kịch bản rút từ đặc tả lương v1 (mục 4 vòng đời, mục 5 phiếu, mục 6 quyền PR-40..43) và phiếu việc D1. Danh sách ca:
  PC-01 EMPLOYEE gọi từng endpoint: 403; MANAGER xem bảng lương: 403; ADMIN không đọc được lương: 403
  PC-02 HR (payroll:read, văn phòng mình): danh sách kỳ được, grossTotal và netTotal null; open, lock, calculate: 403
  PC-03 HR_COMPANY: open 201, open lần hai 409; lock khi kỳ công chưa LOCKED: PERIOD_NOT_LOCKED; calculate kỳ OPEN:
        PAYROLL_INVALID_TRANSITION
  PC-04 luồng open, lock, calculate, bảng lương: nextActions đúng theo trạng thái, có dòng và totals, tổng quỹ có ở danh sách
  PC-05 HR chỉ thấy văn phòng mình; officeId văn phòng khác: 403; phiếu người văn phòng khác: 404; phiếu văn phòng mình: 200
  PC-06 phân trang: size=1000 kẹp về 100, totalElements đúng, trang sau khác trang trước
  PC-07 hasWarning=true chỉ trả phiếu có cảnh báo
  PC-08 tháng sai định dạng: 400 INVALID_PERIOD
  PC-09 audit xem bảng lương và phiếu người khác, meta không có số tiền
 */
@Transactional
class PayrollControllerIntegrationTest extends AbstractIntegrationTest {

    private static final YearMonth MONTH = YearMonth.of(2026, 10);
    private static final YearMonth BULK = YearMonth.of(2026, 9);
    private static final String BASE = "/api/payroll/periods";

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
    private UUID staffA;
    private UUID staffB;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        tag = UUID.randomUUID().toString().substring(0, 8);
        officeA = UUID.randomUUID();
        officeB = UUID.randomUUID();
        emp = people.person("pcc.emp." + tag + "@test.com", RoleCodes.EMPLOYEE, officeA);
        mgr = people.person("pcc.mgr." + tag + "@test.com", RoleCodes.MANAGER, officeA);
        admin = people.person("pcc.admin." + tag + "@test.com", RoleCodes.ADMIN, null);
        hrA = people.person("pcc.hr." + tag + "@test.com", RoleCodes.HR, officeA);
        hrc = people.person("pcc.hrc." + tag + "@test.com", RoleCodes.HR, officeA);
        hrc.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        hrc = userRepository.saveAndFlush(hrc);
        staffA = staff("a", officeA);
        staffB = staff("b", officeB);
        jdbc.update("update offices set min_wage_region = 'I' where id in (?, ?)", officeA, officeB);
    }

    @AfterEach
    void tearDown() {
        people.logout();
        rolePermissionService.evictAll();
    }

    @Test
    @DisplayName("W10-02, W10-03 default roles cannot access other people's payroll")
    void pc01_employeeManagerAndAdminAreForbidden() throws Exception {
        UUID someone = UUID.randomUUID();
        for (User user : List.of(emp, mgr, admin)) {
            for (MockHttpServletRequestBuilder request : List.of(get(BASE).param("year", "2026"),
                    get(BASE + "/2026-10"), post(BASE + "/2026-10/open"), post(BASE + "/2026-10/lock"),
                    post(BASE + "/2026-10/calculate"), get(BASE + "/2026-10/payslips"),
                    get(BASE + "/2026-10/payslips/" + someone))) {
                mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, tokens.bearer(user)))
                        .andExpect(status().isForbidden());
            }
        }
    }

    @Test
    void pc02_hrReadsWithoutTotalsAndCannotManage() throws Exception {
        as(hrc, post(BASE + "/2026-10/open")).andExpect(status().isCreated());

        as(hrA, get(BASE).param("year", "2026")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].month").value("2026-10"))
                .andExpect(jsonPath("$.data[0].grossTotal").doesNotExist())
                .andExpect(jsonPath("$.data[0].netTotal").doesNotExist());
        for (String action : List.of("open", "lock", "calculate")) {
            as(hrA, post(BASE + "/2026-10/" + action)).andExpect(status().isForbidden());
        }
    }

    @Test
    void pc03_openTwiceLockWithoutTimesheetAndCalculateOnOpen() throws Exception {
        as(hrc, post(BASE + "/2026-10/open")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("OPEN"));
        as(hrc, post(BASE + "/2026-10/open")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYROLL_PERIOD_EXISTS"));
        as(hrc, post(BASE + "/2026-10/lock")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PERIOD_NOT_LOCKED"));
        as(hrc, post(BASE + "/2026-10/calculate")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYROLL_INVALID_TRANSITION"));
    }

    @Test
    void pc04_flowOpenLockCalculateAndSheet() throws Exception {
        as(hrc, post(BASE + "/2026-10/open")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.nextActions[0]").value("LOCK"));
        lockTimesheet(MONTH);
        as(hrc, post(BASE + "/2026-10/lock")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("LOCKED"))
                .andExpect(jsonPath("$.data.nextActions[0]").value("CALCULATE"))
                .andExpect(jsonPath("$.data.nextActions.length()").value(1));
        fullMonth(staffA, officeA);
        fullMonth(staffB, officeB);

        as(hrc, post(BASE + "/2026-10/calculate")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CALCULATED"))
                .andExpect(jsonPath("$.data.payslips").value(2))
                .andExpect(jsonPath("$.data.totalNet").isNumber());

        as(hrc, get(BASE + "/2026-10")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nextActions[0]").value("CALCULATE"))
                .andExpect(jsonPath("$.data.nextActions[1]").value("SUBMIT"))
                .andExpect(jsonPath("$.data.pendingApproval").value(false))
                .andExpect(jsonPath("$.data.statusLog.length()").value(3));
        JsonNode sheet = body(as(hrc, get(BASE + "/2026-10/payslips")).andExpect(status().isOk())).get("data");
        assertThat(sheet.get("totals").get("lines").asInt()).isEqualTo(2);
        assertThat(sheet.get("totals").get("net").decimalValue()).isGreaterThan(BigDecimal.ZERO);
        Set<String> ids = new HashSet<>();
        sheet.get("payslips").get("content").forEach(r -> ids.add(r.get("employeeId").asString()));
        assertThat(ids).containsExactlyInAnyOrder(staffA.toString(), staffB.toString());
        assertThat(sheet.get("payslips").get("content").get(0).get("employeeCode").asString()).isNotBlank();
        // tên hiển thị (chỉ thêm trường): văn phòng đúng theo employeeId, statusLog có tên người thao tác
        sheet.get("payslips").get("content").forEach(r -> {
            UUID office = r.get("employeeId").asString().equals(staffA.toString()) ? officeA : officeB;
            assertThat(r.get("officeName").asString())
                    .isEqualTo(jdbc.queryForObject("select name from offices where id = ?", String.class, office));
        });
        String hrcName = jdbc.queryForObject("select display_name from users where id = ?", String.class, hrc.getId());
        JsonNode detail = body(as(hrc, get(BASE + "/2026-10")).andExpect(status().isOk())).get("data");
        detail.get("statusLog").forEach(l -> assertThat(l.get("actorName").asString()).isEqualTo(hrcName));
        assertThat(detail.get("lockedByName").asString()).isEqualTo(hrcName);
        assertThat(detail.get("calculatedByName").asString()).isEqualTo(hrcName);
        assertThat(detail.get("submittedByName").isNull()).isTrue();
        JsonNode slip = body(as(hrc, get(BASE + "/2026-10/payslips/" + staffA)).andExpect(status().isOk()))
                .get("data");
        assertThat(slip.get("officeName").asString())
                .isEqualTo(jdbc.queryForObject("select name from offices where id = ?", String.class, officeA));

        as(hrc, get(BASE).param("year", "2026")).andExpect(jsonPath("$.data[0].employees").value(2))
                .andExpect(jsonPath("$.data[0].netTotal").isNumber())
                .andExpect(jsonPath("$.data[0].grossTotal").isNumber());
        as(hrc, get(BASE + "/2026-10/payslips/" + staffA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lines.length()").value(org.hamcrest.Matchers.greaterThan(0)))
                .andExpect(jsonPath("$.data.lines[0].code").isString());
    }

    @Test
    @DisplayName("W10-02 office HR sees only its rows and counts; company HR sees both offices")
    void pc05_hrSeesOnlyOwnOffice() throws Exception {
        calculated();

        JsonNode sheet = body(as(hrA, get(BASE + "/2026-10/payslips")).andExpect(status().isOk())).get("data");
        assertThat(sheet.get("totals").get("lines").asInt()).isEqualTo(1);
        assertThat(sheet.get("totals").get("net").asDouble())
                .isEqualTo(sheet.get("payslips").get("content").get(0).get("net").asDouble());
        assertThat(sheet.get("payslips").get("content").get(0).get("employeeId").asString())
                .isEqualTo(staffA.toString());
        as(hrA, get(BASE + "/2026-10/payslips").param("officeId", officeB.toString()))
                .andExpect(status().isForbidden());
        as(hrA, get(BASE + "/2026-10/payslips").param("officeId", officeA.toString())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.payslips.totalElements").value(1));
        as(hrA, get(BASE + "/2026-10/payslips/" + staffB)).andExpect(status().isNotFound());
        as(hrA, get(BASE + "/2026-10/payslips/" + staffA)).andExpect(status().isOk());
        as(hrA, get(BASE + "/2026-10")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.employees").value(1));
        as(hrA, get(BASE).param("year", "2026")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].employees").value(1))
                .andExpect(jsonPath("$.data[0].netTotal").doesNotExist());
        as(hrc, get(BASE + "/2026-10/payslips")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totals.lines").value(2));
        as(hrc, get(BASE + "/2026-10")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.employees").value(2));
        as(hrc, get(BASE + "/2026-10/payslips/" + staffB)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("W10-02 transferring an employee does not expose a prior office's payroll")
    void w10_02_transferredEmployeePayslipStaysScoped() throws Exception {
        calculated();
        jdbc.update("update employees set office_id = ? where id = ?", officeA, staffB);
        entityManager.clear();

        as(hrA, get(BASE + "/2026-10/payslips")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totals.lines").value(1));
        as(hrA, get(BASE + "/2026-10/payslips/" + staffB)).andExpect(status().isNotFound());
        as(hrA, get(BASE + "/2026-10")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.employees").value(1));
        as(hrc, get(BASE + "/2026-10/payslips/" + staffB)).andExpect(status().isOk());
    }

    @Test
    void pc06_pagingIsServerSideAndSizeIsCapped() throws Exception {
        bulk(150, false);

        JsonNode first = body(as(hrc, get(BASE + "/2026-09/payslips").param("size", "1000"))
                .andExpect(status().isOk())).get("data").get("payslips");
        assertThat(first.get("size").asInt()).isEqualTo(100);
        assertThat(first.get("content").size()).isEqualTo(100);
        assertThat(first.get("totalElements").asInt()).isEqualTo(150);
        JsonNode second = body(as(hrc, get(BASE + "/2026-09/payslips").param("size", "100").param("page", "1"))
                .andExpect(status().isOk())).get("data").get("payslips");
        assertThat(second.get("content").size()).isEqualTo(50);
        Set<String> firstIds = new HashSet<>();
        first.get("content").forEach(r -> firstIds.add(r.get("employeeId").asString()));
        second.get("content").forEach(r -> assertThat(firstIds).doesNotContain(r.get("employeeId").asString()));
    }

    @Test
    void pc07_hasWarningKeepsOnlyPayslipsWithWarnings() throws Exception {
        bulk(10, true);

        as(hrc, get(BASE + "/2026-09/payslips").param("hasWarning", "true")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.payslips.totalElements").value(5))
                .andExpect(jsonPath("$.data.payslips.content[0].warnings[0].code").value("LEGACY"))
                .andExpect(jsonPath("$.data.payslips.content[0].warnings[0].text").value("Check this"))
                .andExpect(jsonPath("$.data.payslips.content[0].warnings[0].params").doesNotExist());
        as(hrc, get(BASE + "/2026-09/payslips").param("hasWarning", "false"))
                .andExpect(jsonPath("$.data.payslips.totalElements").value(5))
                .andExpect(jsonPath("$.data.payslips.content[0].warnings.length()").value(0));
    }

    @Test
    void pc12_warningTypeFiltersByCodeAndLegacy() throws Exception {
        bulkWarnings(8, i -> switch (i % 4) {
            case 0 -> "[{\"code\":\"W_GT_N\",\"params\":{\"w\":23,\"n\":22}}]";
            case 1 -> "[{\"code\":\"KPI_MISSING\",\"params\":null},{\"code\":\"W_GT_N\",\"params\":{\"w\":24,\"n\":22}}]";
            case 2 -> "[\"Chuoi cu\"]";
            default -> "[]";
        });

        as(hrc, get(BASE + "/2026-09/payslips").param("warningType", "W_GT_N")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.payslips.totalElements").value(4))
                .andExpect(jsonPath("$.data.totals.lines").value(4))
                .andExpect(jsonPath("$.data.payslips.content[0].warnings[0].text").doesNotExist());
        as(hrc, get(BASE + "/2026-09/payslips").param("warningType", "KPI_MISSING"))
                .andExpect(jsonPath("$.data.payslips.totalElements").value(2));
        as(hrc, get(BASE + "/2026-09/payslips").param("warningType", "LEGACY"))
                .andExpect(jsonPath("$.data.payslips.totalElements").value(2))
                .andExpect(jsonPath("$.data.payslips.content[0].warnings[0].text").value("Chuoi cu"));
        as(hrc, get(BASE + "/2026-09/payslips").param("warningType", "NET_NEGATIVE"))
                .andExpect(jsonPath("$.data.payslips.totalElements").value(0));
        JsonNode w = body(as(hrc, get(BASE + "/2026-09/payslips").param("warningType", "W_GT_N"))).get("data")
                .get("payslips").get("content").get(0).get("warnings").get(0);
        assertThat(w.get("params").get("n").asInt()).isEqualTo(22);
    }

    @Test
    void pc08_badMonthIs400() throws Exception {
        for (String bad : List.of("2026-13", "abc")) {
            as(hrc, get(BASE + "/" + bad)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_PERIOD"));
            as(hrc, get(BASE + "/" + bad + "/payslips")).andExpect(status().isBadRequest());
            as(hrc, post(BASE + "/" + bad + "/open")).andExpect(status().isBadRequest());
        }
    }

    @Test
    @DisplayName("W10-04 payroll and payslip views are audited without amounts")
    void pc09_viewsAreAuditedWithoutAmounts() throws Exception {
        calculated();
        String net = jdbc.queryForObject("select net::text from payslips where employee_id = ?", String.class,
                staffA);

        as(hrA, get(BASE + "/2026-10/payslips")).andExpect(status().isOk());
        as(hrA, get(BASE + "/2026-10/payslips/" + staffA)).andExpect(status().isOk());
        as(hrA, get(BASE + "/2026-10/payslips/" + staffB)).andExpect(status().isNotFound());
        as(hrc, get(BASE).param("year", "2026")).andExpect(status().isOk());
        as(hrc, get(BASE + "/2026-10/approval-summary")).andExpect(status().isOk());
        entityManager.flush();

        assertThat(jdbc.queryForList("select metadata ->> 'view' from audit_logs where action = 'PAYROLL_SHEET_VIEWED'",
                String.class)).containsExactlyInAnyOrder("sheet", "period-list", "approval-summary");
        assertThat(jdbc.queryForList("select actor_id from audit_logs where action = 'PAYSLIP_VIEWED'",
                UUID.class)).containsExactly(hrA.getId());
        List<String> meta = jdbc.queryForList("""
                select metadata::text from audit_logs
                where action in ('PAYROLL_SHEET_VIEWED', 'PAYSLIP_VIEWED', 'PAYROLL_CALCULATED')
                """, String.class);
        assertThat(meta).isNotEmpty().allSatisfy(m -> assertThat(m).doesNotContain(net));
    }

    @Test
    void pc10_filtersByKeywordAndDepartment() throws Exception {
        calculated();
        UUID departmentA = jdbc.queryForObject("select department_id from employees where id = ?", UUID.class,
                staffA);

        as(hrc, get(BASE + "/2026-10/payslips").param("q", "pcc.a." + tag)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.payslips.totalElements").value(1))
                .andExpect(jsonPath("$.data.payslips.content[0].employeeId").value(staffA.toString()))
                .andExpect(jsonPath("$.data.totals.lines").value(1));
        String code = jdbc.queryForObject("select employee_code from employees where id = ?", String.class, staffB);
        as(hrc, get(BASE + "/2026-10/payslips").param("q", code)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.payslips.totalElements").value(1))
                .andExpect(jsonPath("$.data.payslips.content[0].employeeId").value(staffB.toString()));
        as(hrc, get(BASE + "/2026-10/payslips").param("departmentId", departmentA.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.payslips.totalElements").value(1))
                .andExpect(jsonPath("$.data.payslips.content[0].employeeId").value(staffA.toString()));
        as(hrc, get(BASE + "/2026-10/payslips").param("q", "no-such-person-" + tag)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.payslips.totalElements").value(0))
                .andExpect(jsonPath("$.data.payslips.content.length()").value(0));
    }

    @Test
    void pc11_hrKeywordOfAnotherOfficeGivesAnEmptyPage() throws Exception {
        calculated();

        as(hrA, get(BASE + "/2026-10/payslips").param("q", "pcc.b." + tag)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.payslips.totalElements").value(0))
                .andExpect(jsonPath("$.data.payslips.content.length()").value(0))
                .andExpect(jsonPath("$.data.totals.lines").value(0));
        as(hrA, get(BASE + "/2026-10/payslips").param("q", "pcc.a." + tag)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.payslips.totalElements").value(1));
    }

    // ===== hỗ trợ =====

    private org.springframework.test.web.servlet.ResultActions as(User user, MockHttpServletRequestBuilder request)
            throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, tokens.bearer(user)));
    }

    private JsonNode body(org.springframework.test.web.servlet.ResultActions actions) throws Exception {
        MvcResult result = actions.andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }

    // Kỳ đã tính xong với hai nhân viên (văn phòng A và B).
    private void calculated() throws Exception {
        as(hrc, post(BASE + "/2026-10/open")).andExpect(status().isCreated());
        lockTimesheet(MONTH);
        as(hrc, post(BASE + "/2026-10/lock")).andExpect(status().isOk());
        fullMonth(staffA, officeA);
        fullMonth(staffB, officeB);
        as(hrc, post(BASE + "/2026-10/calculate")).andExpect(status().isOk());
    }

    private UUID staff(String name, UUID office) {
        Employee e = employees.create("pcc." + name + "." + tag + "@test.com", null, office);
        UUID contract = jdbc.queryForObject("""
                insert into employment_contracts (employee_id, contract_number, type, start_date, end_date)
                values (?, ?, 'INDEFINITE', ?, null) returning id
                """, UUID.class, e.getId(), "PCC-" + tag + "-" + name, LocalDate.of(2026, 1, 1));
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

    private void lockTimesheet(YearMonth month) {
        jdbc.update("""
                insert into timesheet_periods (period_month, start_date, end_date, status, locked_at, locked_by)
                values (?, ?, ?, 'LOCKED', now(), ?)
                """, month.atDay(1), month.atDay(1), month.atEndOfMonth(), hrc.getId());
    }

    // Mở kỳ 2026-09 rồi chèn thẳng count phiếu (văn phòng A); withWarnings: một nửa số phiếu có cảnh báo.
    private void bulk(int count, boolean withWarnings) throws Exception {
        bulkWarnings(count, i -> withWarnings && i % 2 == 0 ? "[\"Check this\"]" : "[]");
    }

    private void bulkWarnings(int count, java.util.function.IntFunction<String> warningsOf) throws Exception {
        as(hrc, post(BASE + "/2026-09/open")).andExpect(status().isCreated());
        UUID periodId = jdbc.queryForObject("select id from payroll_periods where period_month = ?", UUID.class,
                BULK.atDay(1));
        List<Object[]> rows = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Employee e = employees.create("pcc.bulk" + i + "." + tag + "@test.com", null, officeA);
            rows.add(new Object[]{periodId, e.getId(), officeA, warningsOf.apply(i)});
        }
        jdbc.batchUpdate("""
                insert into payslips (period_id, employee_id, office_id, standard_days, paid_days, gross, net, warnings,
                    calculated_at) values (?, ?, ?, 22, 22, 1000000, 900000, cast(? as jsonb), now())
                """, rows.stream().map(r -> new Object[]{r[0], r[1], r[2], r[3]}).toList());
    }
}
