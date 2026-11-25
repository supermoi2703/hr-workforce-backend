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
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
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
 Kịch bản rút từ đặc tả lương v1 (PR-34 xuất Excel, PR-42 audit) và phiếu việc F2. Danh sách ca:
  EX-01 EMPLOYEE, MANAGER, ADMIN xuất: 403
  EX-02 kỳ OPEN hoặc LOCKED (chưa tính): 409 PAYROLL_SHEET_EMPTY; kỳ không có: 404
  EX-03 HR_COMPANY: 200, tên file payroll-2026-10.xlsx, file mở được, số dòng bằng totalElements của cùng bộ lọc;
        bộ lọc không khớp ai: 409 PAYROLL_SHEET_EMPTY
  EX-04 HR văn phòng chỉ xuất người văn phòng mình; officeId văn phòng khác: 403
  EX-05 audit PAYROLL_SHEET_EXPORTED có kỳ, bộ lọc, số dòng, không có số tiền
  EX-06 warningType lọc theo mã cho cả bảng lương lẫn file (phiếu cũ là LEGACY), số dòng bằng nhau
 */
@Transactional
class PayrollExportIntegrationTest extends AbstractIntegrationTest {

    private static final YearMonth MONTH = YearMonth.of(2026, 10);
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
        emp = people.person("pex.emp." + tag + "@test.com", RoleCodes.EMPLOYEE, officeA);
        mgr = people.person("pex.mgr." + tag + "@test.com", RoleCodes.MANAGER, officeA);
        admin = people.person("pex.admin." + tag + "@test.com", RoleCodes.ADMIN, null);
        hrA = people.person("pex.hr." + tag + "@test.com", RoleCodes.HR, officeA);
        hrc = people.person("pex.hrc." + tag + "@test.com", RoleCodes.HR, officeA);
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
    void ex01_employeeManagerAndAdminAreForbidden() throws Exception {
        for (User user : List.of(emp, mgr, admin)) {
            as(user, get(BASE + "/2026-10/export.xlsx")).andExpect(status().isForbidden());
        }
    }

    @Test
    void ex02_notCalculatedPeriodIsSheetEmpty() throws Exception {
        as(hrc, get(BASE + "/2026-10/export.xlsx")).andExpect(status().isNotFound());
        as(hrc, post(BASE + "/2026-10/open")).andExpect(status().isCreated());
        as(hrc, get(BASE + "/2026-10/export.xlsx")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYROLL_SHEET_EMPTY"));
        lockTimesheet();
        as(hrc, post(BASE + "/2026-10/lock")).andExpect(status().isOk());
        as(hrc, get(BASE + "/2026-10/export.xlsx")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYROLL_SHEET_EMPTY"));
    }

    @Test
    void ex03_companyExportMatchesTheSheetAndEmptyFilterIs409() throws Exception {
        calculated();

        MockHttpServletResponse response = as(hrc, get(BASE + "/2026-10/export.xlsx")).andExpect(status().isOk())
                .andReturn().getResponse();
        assertThat(response.getContentType())
                .isEqualTo("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        assertThat(response.getHeader(HttpHeaders.CONTENT_DISPOSITION)).startsWith("attachment")
                .contains("payroll-2026-10.xlsx");
        Sheet sheet = open(response);
        int total = sheetTotal(hrc, "");
        assertThat(total).isEqualTo(2);
        assertThat(sheet.getLastRowNum()).isEqualTo(total);
        Set<String> codes = new HashSet<>();
        for (int i = 1; i <= sheet.getLastRowNum(); i++) {
            codes.add(sheet.getRow(i).getCell(0).getStringCellValue());
        }
        assertThat(codes).containsExactlyInAnyOrder(code(staffA), code(staffB));
        Row first = sheet.getRow(1);
        assertThat(first.getCell(9).getNumericCellValue()).isGreaterThan(0);

        MockHttpServletResponse byOffice = as(hrc, get(BASE + "/2026-10/export.xlsx")
                .param("officeId", officeA.toString())).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(open(byOffice).getLastRowNum()).isEqualTo(sheetTotal(hrc, "?officeId=" + officeA)).isEqualTo(1);

        // Hai nhân viên bậc JUNIOR có mức hiệu suất nhưng chưa có KPI.
        MockHttpServletResponse withWarnings = as(hrc, get(BASE + "/2026-10/export.xlsx")
                .param("hasWarning", "true")).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(open(withWarnings).getLastRowNum())
                .isEqualTo(sheetTotal(hrc, "?hasWarning=true")).isEqualTo(2);
        as(hrc, get(BASE + "/2026-10/export.xlsx").param("hasWarning", "false")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYROLL_SHEET_EMPTY"));
        as(hrc, get(BASE + "/2026-10/export.xlsx").param("q", "no-such-person-" + tag))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYROLL_SHEET_EMPTY"));
    }

    @Test
    @DisplayName("W10-05 office export includes scoped rows and only the payroll sheet columns")
    void ex04_hrExportsOnlyOwnOffice() throws Exception {
        calculated();

        Sheet sheet = open(as(hrA, get(BASE + "/2026-10/export.xlsx")).andExpect(status().isOk()).andReturn()
                .getResponse());
        assertThat(sheet.getLastRowNum()).isEqualTo(1);
        assertThat(sheet.getRow(1).getCell(0).getStringCellValue()).isEqualTo(code(staffA));
        assertThat(sheet.getRow(0)).extracting(cell -> cell.getStringCellValue()).containsExactly(
                "Mã NV", "Họ tên", "Văn phòng", "Loại hợp đồng", "Công (W)", "Công chuẩn (N)",
                "Khối A", "Khối B", "ADJUST", "Gross", "BH NLĐ", "Thuế TNCN", "Net", "Không khấu trừ", "Cảnh báo");
        as(hrA, get(BASE + "/2026-10/export.xlsx").param("officeId", officeB.toString()))
                .andExpect(status().isForbidden());
        as(hrA, get(BASE + "/2026-10/export.xlsx").param("q", "pex.b." + tag)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYROLL_SHEET_EMPTY"));
    }

    @Test
    @DisplayName("W10-04 export audit includes filters and counts without amounts or search text")
    void ex05_exportIsAuditedWithoutAmounts() throws Exception {
        calculated();
        String net = jdbc.queryForObject("select net::text from payslips where employee_id = ?", String.class,
                staffA);
        String gross = jdbc.queryForObject("select gross::text from payslips where employee_id = ?", String.class,
                staffA);

        as(hrA, get(BASE + "/2026-10/export.xlsx").param("officeId", officeA.toString()).param("q", code(staffA)))
                .andExpect(status().isOk());
        as(hrc, get(BASE + "/2026-10/export.xlsx").param("warningType", "W_GT_N")).andExpect(status().isConflict());
        entityManager.flush();

        List<String> meta = jdbc.queryForList(
                "select metadata::text from audit_logs where action = 'PAYROLL_SHEET_EXPORTED'", String.class);
        assertThat(meta).hasSize(1);
        assertThat(meta.get(0)).contains("2026-10").contains(officeA.toString()).contains("\"rows\"")
                .contains("\"searchApplied\": true").doesNotContain(net, gross, code(staffA));
        assertThat(jdbc.queryForObject("""
                select count(*) from audit_logs where action = 'PAYROLL_SHEET_EXPORTED' and actor_id = ?
                """, Integer.class, hrA.getId())).isEqualTo(1);
    }

    @Test
    void ex06_warningTypeFiltersSheetAndFileAlike() throws Exception {
        as(hrc, post(BASE + "/2026-09/open")).andExpect(status().isCreated());
        UUID periodId = jdbc.queryForObject("select id from payroll_periods where period_month = ?", UUID.class,
                LocalDate.of(2026, 9, 1));
        jdbc.update("""
                update payroll_periods set status = 'CALCULATED', locked_at = now(), locked_by = ?, calculated_at = now(),
                    calculated_by = ? where id = ?
                """, hrc.getId(), hrc.getId(), periodId);
        entityManager.clear();
        List<Object[]> rows = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            Employee e = employees.create("pex.bulk" + i + "." + tag + "@test.com", null, officeA);
            String warnings = switch (i % 3) {
                case 0 -> "[{\"code\":\"OT_MONTH_CAP\",\"params\":{\"hours\":44,\"cap\":40}}]";
                case 1 -> "[\"Chuoi cu\"]";
                default -> "[]";
            };
            rows.add(new Object[]{periodId, e.getId(), officeA, warnings});
        }
        jdbc.batchUpdate("""
                insert into payslips (period_id, employee_id, office_id, standard_days, paid_days, gross, net, warnings,
                    calculated_at) values (?, ?, ?, 22, 22, 1000000, 900000, cast(? as jsonb), now())
                """, rows);

        for (String type : List.of("OT_MONTH_CAP", "LEGACY")) {
            JsonNode sheet = body(as(hrc, get(BASE + "/2026-09/payslips").param("warningType", type))).get("data");
            Sheet file = open(as(hrc, get(BASE + "/2026-09/export.xlsx").param("warningType", type))
                    .andExpect(status().isOk()).andReturn().getResponse());
            assertThat(sheet.get("payslips").get("totalElements").asInt()).isEqualTo(2);
            assertThat(file.getLastRowNum()).isEqualTo(2);
            String text = file.getRow(1).getCell(14).getStringCellValue();
            if (type.equals("LEGACY")) {
                assertThat(text).isEqualTo("Chuoi cu");
            } else {
                // jsonb không giữ thứ tự khóa nên chỉ kiểm mã và từng tham số
                assertThat(text).startsWith("OT_MONTH_CAP(").contains("hours=44").contains("cap=40");
            }
        }
    }

    // ===== hỗ trợ =====

    private ResultActions as(User user, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, tokens.bearer(user)));
    }

    private JsonNode body(ResultActions actions) throws Exception {
        MvcResult result = actions.andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }

    private int sheetTotal(User user, String query) throws Exception {
        String url = BASE + "/2026-10/payslips" + query;
        return body(as(user, get(url))).get("data").get("payslips").get("totalElements").asInt();
    }

    private Sheet open(MockHttpServletResponse response) throws Exception {
        return new XSSFWorkbook(new ByteArrayInputStream(response.getContentAsByteArray())).getSheetAt(0);
    }

    private String code(UUID employeeId) {
        return jdbc.queryForObject("select employee_code from employees where id = ?", String.class, employeeId);
    }

    private void calculated() throws Exception {
        as(hrc, post(BASE + "/2026-10/open")).andExpect(status().isCreated());
        lockTimesheet();
        as(hrc, post(BASE + "/2026-10/lock")).andExpect(status().isOk());
        fullMonth(staffA, officeA);
        fullMonth(staffB, officeB);
        as(hrc, post(BASE + "/2026-10/calculate")).andExpect(status().isOk());
    }

    private UUID staff(String name, UUID office) {
        Employee e = employees.create("pex." + name + "." + tag + "@test.com", null, office);
        UUID contract = jdbc.queryForObject("""
                insert into employment_contracts (employee_id, contract_number, type, start_date, end_date)
                values (?, ?, 'INDEFINITE', ?, null) returning id
                """, UUID.class, e.getId(), "PEX-" + tag + "-" + name, LocalDate.of(2026, 1, 1));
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
