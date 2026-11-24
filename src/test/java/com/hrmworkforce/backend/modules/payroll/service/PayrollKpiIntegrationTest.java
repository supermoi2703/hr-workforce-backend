package com.hrmworkforce.backend.modules.payroll.service;

import com.hrmworkforce.backend.modules.employee.entity.Employee;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeLevel;
import com.hrmworkforce.backend.modules.kpi.service.KpiQueryService;
import com.hrmworkforce.backend.modules.payroll.repository.PerformanceRateRepository;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

@Transactional
class PayrollKpiIntegrationTest extends AbstractIntegrationTest {

    private static final YearMonth MONTH = YearMonth.of(2026, 11);

    @Autowired
    private PayrollCalculationService calculation;
    @Autowired
    private PerformancePaySource performancePay;
    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestEmployeeFactory employees;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private JsonMapper json;

    @MockitoSpyBean
    private KpiQueryService kpi;
    @MockitoSpyBean
    private PerformanceRateRepository rates;

    private UUID office;
    private UUID period;
    private String tag;

    @BeforeEach
    void setUp() {
        office = UUID.randomUUID();
        tag = office.toString().substring(0, 8);
        User hr = people.person("k4.hr." + tag + "@test.com", "HR_COMPANY", office);
        people.login(hr);
        jdbc.update("update offices set min_wage_region = 'I' where id = ?", office);
        period = jdbc.queryForObject("""
                insert into payroll_periods (period_month, start_date, end_date, status, locked_at, locked_by)
                values (?, ?, ?, 'LOCKED', now(), ?) returning id
                """, UUID.class, MONTH.atDay(1), MONTH.atDay(1), MONTH.atEndOfMonth(), hr.getId());
    }

    @AfterEach
    void clearPrincipal() {
        people.logout();
    }

    @Test
    @DisplayName("K4-1 (T17) IN_REVIEW uses machine coefficient and warns")
    void usesMachineCoefficient() {
        UUID an = staff(EmployeeLevel.SENIOR).getId();
        review(an, "IN_REVIEW", "1.100", null);

        calculate(an);

        assertThat(performanceLine(an)).isEqualByComparingTo("4950000");
        assertThat(kpiWarnings(an)).singleElement().satisfies(warning -> {
            assertThat(warning.get("code").asString()).isEqualTo("KPI_NOT_LOCKED");
            assertThat(warning.get("params").get("coefficient").decimalValue()).isEqualByComparingTo("1.100");
        });
    }

    @Test
    @DisplayName("K4-2 uses locked manager coefficient without a KPI warning")
    void usesLockedCoefficient() {
        UUID an = staff(EmployeeLevel.SENIOR).getId();
        review(an, "LOCKED", "1.100", "0.900");

        calculate(an);

        assertThat(performanceLine(an)).isEqualByComparingTo("4050000");
        assertThat(kpiWarnings(an)).isEmpty();
    }

    @Test
    @DisplayName("K4-3 (T18) manual coefficient wins and identifies the locked value")
    void usesManualCoefficient() {
        UUID an = staff(EmployeeLevel.SENIOR).getId();
        review(an, "LOCKED", "1.100", "0.900");
        manualCoefficient(an);

        calculate(an);

        assertThat(performanceLine(an)).isEqualByComparingTo("5400000");
        assertThat(kpiWarnings(an)).singleElement().satisfies(warning -> {
            assertThat(warning.get("code").asString()).isEqualTo("KPI_MANUAL_OVERRIDE");
            var params = warning.get("params");
            assertThat(params.get("systemCoefficient").decimalValue()).isEqualByComparingTo("0.900");
            assertThat(params.get("kpiStatus").asString()).isEqualTo("LOCKED");
        });
    }

    @Test
    @DisplayName("K4-3 manual override includes a null coefficient when KPI has no value")
    void warnsAboutManualCoefficientWithoutSystemValue() {
        UUID an = staff(EmployeeLevel.SENIOR).getId();
        manualCoefficient(an);

        calculate(an);

        assertThat(kpiWarnings(an)).singleElement().satisfies(warning -> {
            assertThat(warning.get("code").asString()).isEqualTo("KPI_MANUAL_OVERRIDE");
            var params = warning.get("params");
            assertThat(params.get("systemCoefficient").isNull()).isTrue();
            assertThat(params.get("kpiStatus").asString()).isEqualTo("NOT_STARTED");
        });
    }

    @Test
    @DisplayName("K4-4 no KPI keeps the zero performance line and missing warning")
    void warnsWhenKpiMissing() {
        UUID an = staff(EmployeeLevel.SENIOR).getId();

        calculate(an);

        assertThat(performanceLine(an)).isEqualByComparingTo("0");
        assertThat(kpiWarnings(an)).singleElement()
                .satisfies(warning -> assertThat(warning.get("code").asString()).isEqualTo("KPI_MISSING"));
    }

    @Test
    @DisplayName("K4-5 a zero INTERN rate suppresses the performance line and review warning")
    void omitsPerformanceForInternRate() {
        UUID an = staff(EmployeeLevel.INTERN).getId();
        review(an, "IN_REVIEW", "1.100", null);

        calculate(an);

        assertThat(performanceLine(an)).isNull();
        assertThat(kpiWarnings(an)).isEmpty();
    }

    @Test
    @DisplayName("R-1 a matching position rate takes precedence over a newer general rate")
    void prefersPositionRate() {
        Employee an = staff(EmployeeLevel.SENIOR);
        jdbc.update("""
                insert into payroll_performance_rates (level, position_id, amount, effective_from)
                values ('SENIOR', ?, 5000000, date '2026-01-01')
                """, an.getPositionId());
        jdbc.update("""
                insert into payroll_performance_rates (level, amount, effective_from)
                values ('SENIOR', 4500000, date '2026-11-01')
                """);

        assertThat(performancePay.potentialOf(List.of(an.getId()), MONTH).get(an.getId()))
                .isEqualByComparingTo("5000000");
    }

    @Test
    @DisplayName("R-2 November uses 4.5 million and December uses the new 5 million rate")
    void usesMonthEnd() {
        UUID an = staff(EmployeeLevel.SENIOR).getId();
        jdbc.update("""
                insert into payroll_performance_rates (level, amount, effective_from)
                values ('SENIOR', 5000000, date '2026-12-01')
                """);

        assertThat(performancePay.potentialOf(List.of(an), MONTH).get(an)).isEqualByComparingTo("4500000");
        assertThat(performancePay.potentialOf(List.of(an), MONTH.plusMonths(1)).get(an))
                .isEqualByComparingTo("5000000");
    }

    @Test
    @DisplayName("K4-8 processes 300 employees with one coefficient call and one rate query")
    void readsKpiAndRatesOnce() {
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            ids.add(staff(EmployeeLevel.SENIOR).getId());
        }

        assertThat(calculation.calculate(MONTH).payslips()).isEqualTo(300);
        verify(kpi).coefficientsOf(argThat(batch -> batch.size() == 300 && batch.containsAll(ids)), eq(MONTH));
        verify(rates).findByEffectiveFromLessThanEqualOrderByEffectiveFromDesc(MONTH.atEndOfMonth());
        verifyNoMoreInteractions(kpi, rates);
    }

    private Employee staff(EmployeeLevel level) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Employee employee = employees.create("k4.an." + tag + "." + suffix + "@test.com", null, office);
        employee.setLevel(level);
        UUID contract = jdbc.queryForObject("""
                insert into employment_contracts (employee_id, contract_number, type, start_date)
                values (?, ?, 'INDEFINITE', date '2026-01-01') returning id
                """, UUID.class, employee.getId(), "K4-" + tag + "-" + suffix);
        jdbc.update("""
                insert into contract_salaries (contract_id, employee_id, effective_from, base_salary, insurance_salary)
                values (?, ?, date '2026-01-01', 20000000, 20000000)
                """, contract, employee.getId());
        return employee;
    }

    private void review(UUID employeeId, String status, String machine, String adjusted) {
        UUID kpiPeriod = jdbc.queryForObject("""
                insert into kpi_periods (period_month, status) values (?, 'REVIEW') returning id
                """, UUID.class, MONTH.atDay(1));
        jdbc.update("""
                insert into kpi_reviews (period_id, employee_id, status, machine_coefficient,
                    adjusted_coefficient, adjust_reason, locked_at)
                values (?, ?, ?, ?, ?, 'Manager review', case when ? = 'LOCKED' then now() end)
                """, kpiPeriod, employeeId, status, new BigDecimal(machine),
                adjusted == null ? null : new BigDecimal(adjusted), status);
    }

    private void manualCoefficient(UUID employeeId) {
        jdbc.update("""
                insert into payroll_inputs (period_id, employee_id, code, quantity, reason)
                values (?, ?, 'KPI_COEFFICIENT', 1.200, 'Manual payroll override')
                """, period, employeeId);
    }

    private void calculate(UUID an) {
        jdbc.update("""
                insert into timesheet_days (employee_id, work_date, office_id, day_type, status, paid_units, computed_at)
                select ?, d::date, ?, 'WORKING_DAY', 'WORK', 1.0, now()
                from generate_series(?::date, ?::date, interval '1 day') d where extract(isodow from d) < 6
                """, an, office, MONTH.atDay(1), MONTH.atEndOfMonth());
        assertThat(calculation.calculate(MONTH).payslips()).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                select paid_days = standard_days from payslips where employee_id = ? and period_id = ?
                """, Boolean.class, an, period)).isTrue();
    }

    private BigDecimal performanceLine(UUID employeeId) {
        var lines = jdbc.queryForList("""
                select l.amount from payslip_lines l join payslips p on p.id = l.payslip_id
                where p.period_id = ? and p.employee_id = ? and l.line_code = 'PERFORMANCE'
                """, BigDecimal.class, period, employeeId);
        return lines.isEmpty() ? null : lines.getFirst();
    }

    private List<JsonNode> kpiWarnings(UUID employeeId) {
        String warnings = jdbc.queryForObject("""
                select warnings::text from payslips where period_id = ? and employee_id = ?
                """, String.class, period, employeeId);
        return json.readTree(warnings).valueStream()
                .filter(warning -> warning.get("code").asString().startsWith("KPI_"))
                .toList();
    }
}
