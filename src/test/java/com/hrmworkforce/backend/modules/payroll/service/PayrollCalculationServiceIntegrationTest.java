package com.hrmworkforce.backend.modules.payroll.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.employee.entity.Employee;
import com.hrmworkforce.backend.modules.payroll.calc.PayrollCalculator;
import com.hrmworkforce.backend.modules.payroll.calc.PayrollInput;
import com.hrmworkforce.backend.modules.payroll.calc.PayrollParams;
import com.hrmworkforce.backend.modules.payroll.calc.PayrollResult;
import com.hrmworkforce.backend.modules.payroll.enums.PayrollInputCode;
import com.hrmworkforce.backend.modules.payroll.service.PayrollCalculationService.Result;
import com.hrmworkforce.backend.modules.payroll.service.PayrollInputService.InputRequest;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/*
 Kịch bản rút từ đặc tả lương v1 (mục 2 đầu vào và snapshot, mục 3 công thức và ba ca tính tay, mục 4 vòng đời, mục 6
 quyền, mục 7 lô / idempotent PR-50..54, mục 10 đối chiếu). Danh sách ca viết trước khi có code. Tháng 10/2026, N = 22.
  PC-01 ca 1 đủ công, lương 20 tr, ăn trưa 1 tr, 0 phụ thuộc: Net 18.780.000, BASIC 20.000.000, PIT 120.000
  PC-02 ca 2 công lẻ W = 20,8 (nghỉ không lương, muộn, về sớm): Net 14.497.727, thuế 0
  PC-03 ca 3 có OT (10 giờ thường, 8 giờ nghỉ tuần), 2 người phụ thuộc: Net 43.346.364; snapshot OT và phụ thuộc
  PC-04 nhiều đoạn lương trong tháng (20 tr đến 15/10, 24 tr từ 16/10, mỗi đoạn 11 công): BASIC 22.000.000,
        snapshot hai đoạn, lương đóng BH và phụ cấp ghi theo đoạn cuối
  PC-05 thực tập không khấu trừ: Net = Gross, cờ non_deductible, không có dòng SI_EMP / PIT
  PC-06 lương hiệu suất tiềm năng 10 tr (nguồn thử nghiệm) với hệ số KPI nhập tay 0,9: PERFORMANCE 9.000.000, Net
        26.260.000; không có hệ số KPI: PERFORMANCE 0 kèm cảnh báo; không có tiềm năng thì không có dòng
  PC-07 khoản nhập: BONUS + KPI_BONUS gộp một dòng thưởng, ADJUST âm trừ vào Gross: Net 19.870.000; snapshot có khoản nhập
  PC-08 N tính theo văn phòng: văn phòng có thêm một ngày lễ thì N = 21 (lương đủ công ngày đó không thiếu)
  PC-09 nhân viên có công nhưng không có hợp đồng bị bỏ qua: không có phiếu, có trong summary và cảnh báo
  PC-10 văn phòng chưa khai vùng lương: người đó không có phiếu, summary có lỗi, người khác vẫn có phiếu (cả lô không hỏng)
  PC-11 idempotent: chạy lại cùng đầu vào cho cùng số liệu từng người, thay toàn bộ phiếu (id đổi), không thêm phiếu
        thừa, không thêm dòng log chuyển trạng thái; kỳ đã CALCULATED tính lại được
  PC-12 kỳ APPROVED không tính được (409 PAYROLL_INVALID_TRANSITION), không đụng phiếu; kỳ OPEN cũng không
  PC-13 hai lần tính đồng thời: lần hai 409 PAYROLL_CALC_IN_PROGRESS và không nhả claim của lần một
  PC-14 quyền: HR chỉ đọc 403, nhân viên 403, HR_COMPANY tính được; kỳ không tồn tại 404
  PC-15 phiếu ghi đúng snapshot và tổng khớp PayrollResult tính trực tiếp từ cùng đầu vào; summary kỳ khớp tổng các phiếu;
        kỳ sang CALCULATED, một dòng log LOCKED -> CALCULATED
  PC-16 audit chỉ ghi hành động, tháng, số phiếu; không có số tiền
  PC-17 hiệu năng: 300 nhân viên (có công, hợp đồng, khoản nhập), đo thời gian cả lần tính, assert ngưỡng rộng, in ra và
        ngoại suy tuyến tính cho 1.000 người
 Ca không làm ở đây (xem PayrollCalculationAtomicityIntegrationTest): lỗi giữa chừng giữ kết quả cũ (cần giao dịch thật).
 Không làm: chạy 1.000 người thật (chỉ ngoại suy từ 300), hai luồng tính song song thật sự, phạm vi dữ liệu theo văn phòng
 cho payroll:manage (không có vai trò nào như vậy trong seed).
 */
@Transactional
class PayrollCalculationServiceIntegrationTest extends AbstractIntegrationTest {

    private static final YearMonth MONTH = YearMonth.of(2026, 10);
    private static final YearMonth SOURCE = YearMonth.of(2026, 9);
    private static final String REASON = "Hoan thanh giai doan 1 cua du an";

    @Autowired
    private PayrollCalculationService calculation;
    @Autowired
    private PayrollPeriodService periodService;
    @Autowired
    private PayrollInputService inputService;
    @Autowired
    private PayrollParamsProvider paramsProvider;
    @Autowired
    private PolicySettings policySettings;
    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestEmployeeFactory employees;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private JdbcTemplate jdbc;
    @PersistenceContext
    private EntityManager entityManager;

    private User lan;
    private User chi;
    private User an;
    private UUID office;
    private UUID periodId;
    private String tag;
    private Object originalSource;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        policySettings.evict();
        tag = UUID.randomUUID().toString().substring(0, 8);
        office = UUID.randomUUID();
        lan = hrCompany(people.person("pc.lan." + tag + "@test.com", RoleCodes.HR, office));
        chi = people.person("pc.chi." + tag + "@test.com", RoleCodes.HR, office);
        an = people.person("pc.an." + tag + "@test.com", RoleCodes.EMPLOYEE, office);
        jdbc.update("update offices set min_wage_region = 'I' where id = ?", office);
        originalSource = ReflectionTestUtils.getField(calculation, "performancePaySource");
        periodId = insertPeriod(MONTH, "LOCKED");
        people.login(lan);
        periodService.open(SOURCE);
    }

    @AfterEach
    void cleanUp() {
        ReflectionTestUtils.setField(calculation, "performancePaySource", originalSource);
        people.logout();
        policySettings.evict();
    }

    // ===== ba ca tính tay của đặc tả =====

    @Test
    void pc01_case1FullMonthNet18780000() {
        UUID e = staff("c1", "INDEFINITE", "20000000", "1000000", "0", "20000000");
        fullMonth(e);

        calculation.calculate(MONTH);

        assertThat(line(e, "BASIC")).isEqualByComparingTo("20000000");
        assertThat(line(e, "ALLOWANCE_LUNCH")).isEqualByComparingTo("1000000");
        assertThat(line(e, "PIT")).isEqualByComparingTo("120000");
        assertThat(num(e, "net")).isEqualByComparingTo("18780000");
        assertThat(num(e, "si_employee")).isEqualByComparingTo("2100000");
    }

    @Test
    void pc02_case2FractionalDaysNet14497727() {
        UUID e = staff("c2", "INDEFINITE", "15000000", "1200000", "800000", "15000000");
        // 19 ngày đủ công, 1 ngày nghỉ không lương (0), 1 ngày muộn (0,9), 1 ngày về sớm (0,9): W = 20,8.
        List<LocalDate> days = weekdays();
        for (int i = 0; i < days.size(); i++) {
            String paid = i < 19 ? "1.0" : i == 19 ? "0.0" : "0.9";
            day(e, days.get(i), paid);
        }

        calculation.calculate(MONTH);

        assertThat(num(e, "paid_days")).isEqualByComparingTo("20.8");
        assertThat(line(e, "BASIC")).isEqualByComparingTo("14181818");
        assertThat(line(e, "ALLOWANCE_LUNCH")).isEqualByComparingTo("1134545");
        assertThat(line(e, "ALLOWANCE_OTHER")).isEqualByComparingTo("756364");
        assertThat(num(e, "gross")).isEqualByComparingTo("16072727");
        assertThat(num(e, "pit")).isEqualByComparingTo("0");
        assertThat(num(e, "net")).isEqualByComparingTo("14497727");
    }

    @Test
    void pc03_case3OvertimeAndTwoDependentsNet43346364() {
        UUID e = staff("c3", "INDEFINITE", "40000000", "1200000", "0", "40000000");
        fullMonth(e);
        jdbc.update("insert into employee_sensitive_info (employee_id, tax_dependents) values (?, 2)", e);
        inputService.add(MONTH, hours(e, PayrollInputCode.OT_HOURS_NORMAL, "10"));
        inputService.add(MONTH, hours(e, PayrollInputCode.OT_HOURS_WEEKLY_OFF, "8"));

        calculation.calculate(MONTH);

        assertThat(line(e, "OT_NORMAL")).isEqualByComparingTo("3409091");
        assertThat(line(e, "OT_WEEKLY_OFF")).isEqualByComparingTo("3636364");
        assertThat(num(e, "gross")).isEqualByComparingTo("48245455");
        assertThat(num(e, "si_employee")).isEqualByComparingTo("4200000");
        assertThat(num(e, "pit")).isEqualByComparingTo("699091");
        assertThat(num(e, "net")).isEqualByComparingTo("43346364");
        assertThat(num(e, "dependents")).isEqualByComparingTo("2");
        assertThat(num(e, "ot_hours_normal")).isEqualByComparingTo("10");
        assertThat(num(e, "ot_hours_weekly_off")).isEqualByComparingTo("8");
        assertThat(num(e, "ot_hours_holiday")).isEqualByComparingTo("0");
    }

    // ===== giờ làm thêm từ module overtime (ot-kpi.md mục 1.4) =====

    // PC-18 lương đọc giờ OT đã tính xong (SETTLED), tách đêm theo loại ngày; phiếu chưa xong / đã hủy không tính.
    @Test
    void pc18_settledOvertimeFeedsDayAndNightLines() {
        UUID e = staff("ot", "INDEFINITE", "40000000", "1200000", "0", "40000000");
        fullMonth(e);
        overtime(e, LocalDate.of(2026, 10, 7), "WORKING_DAY", "SETTLED", 600, 120);
        overtime(e, LocalDate.of(2026, 10, 10), "WEEKLY_OFF", "SETTLED", 60, 210);
        overtime(e, LocalDate.of(2026, 10, 14), "WORKING_DAY", "ACTIVE", 180, 0);
        overtime(e, LocalDate.of(2026, 10, 15), "WORKING_DAY", "CANCELLED", 300, 0);

        calculation.calculate(MONTH);

        assertThat(num(e, "ot_hours_normal")).isEqualByComparingTo("10");
        assertThat(num(e, "ot_hours_night_normal")).isEqualByComparingTo("2");
        assertThat(num(e, "ot_hours_weekly_off")).isEqualByComparingTo("1");
        assertThat(num(e, "ot_hours_night_weekly_off")).isEqualByComparingTo("3.5");
        assertThat(num(e, "ot_hours_holiday")).isEqualByComparingTo("0");
        assertThat(num(e, "ot_hours_night_holiday")).isEqualByComparingTo("0");
        // đơn giá giờ = 40.000.000 / (22 x 8)
        assertThat(line(e, "OT_NORMAL")).isEqualByComparingTo("3409091");
        assertThat(line(e, "OT_NIGHT_NORMAL")).isEqualByComparingTo("909091");
        assertThat(line(e, "OT_WEEKLY_OFF")).isEqualByComparingTo("454545");
        assertThat(line(e, "OT_NIGHT_WEEKLY_OFF")).isEqualByComparingTo("2147727");
        assertThat(lineOrNull(e, "OT_HOLIDAY")).isNull();
        assertThat(jdbc.queryForList("""
                select l.line_group || ':' || l.name from payslip_lines l join payslips p on p.id = l.payslip_id
                where p.period_id = ? and p.employee_id = ? and l.line_code = 'OT_NIGHT_NORMAL'
                """, String.class, periodId, e)).containsExactly("INCOME_B:Làm thêm ban đêm ngày thường");
        assertThat(warnings(e)).doesNotContain("OT_MANUAL_OVERRIDE");
    }

    // PC-19 HR nhập tay giờ OT cho một người: cả sáu số lấy từ nhập tay, cảnh báo OT_MANUAL_OVERRIDE.
    @Test
    void pc19_manualOvertimeHoursOverrideTheSystemValues() {
        UUID e = staff("otm", "INDEFINITE", "40000000", "1200000", "0", "40000000");
        fullMonth(e);
        overtime(e, LocalDate.of(2026, 10, 7), "WORKING_DAY", "SETTLED", 600, 120);
        inputService.add(MONTH, hours(e, PayrollInputCode.OT_HOURS_NORMAL, "5"));
        inputService.add(MONTH, hours(e, PayrollInputCode.OT_HOURS_NIGHT_HOLIDAY, "1.5"));

        calculation.calculate(MONTH);

        assertThat(num(e, "ot_hours_normal")).isEqualByComparingTo("5");
        assertThat(num(e, "ot_hours_night_normal")).isEqualByComparingTo("0");
        assertThat(num(e, "ot_hours_night_holiday")).isEqualByComparingTo("1.5");
        assertThat(lineOrNull(e, "OT_NIGHT_NORMAL")).isNull();
        assertThat(line(e, "OT_NIGHT_HOLIDAY")).isNotNull();
        assertThat(warnings(e)).contains("OT_MANUAL_OVERRIDE");
    }

    // ===== các dạng dữ liệu =====

    @Test
    void pc04_twoSalarySegmentsInTheMonth() {
        Employee emp = employee("seg");
        UUID contract = contract(emp.getId(), "INDEFINITE", LocalDate.of(2026, 1, 1), null);
        salary(contract, emp.getId(), LocalDate.of(2026, 1, 1), "20000000", "0", "500000", "20000000");
        salary(contract, emp.getId(), LocalDate.of(2026, 10, 16), "24000000", "0", "700000", "24000000");
        fullMonth(emp.getId());

        calculation.calculate(MONTH);

        assertThat(line(emp.getId(), "BASIC")).isEqualByComparingTo("22000000");
        assertThat(num(emp.getId(), "paid_days")).isEqualByComparingTo("22");
        assertThat(num(emp.getId(), "insurance_salary")).isEqualByComparingTo("24000000");
        assertThat(num(emp.getId(), "base_salary")).isEqualByComparingTo("24000000");
        List<Map<String, Object>> segments = jdbc.queryForList("""
                select s.value->>'from' as seg_from, s.value->>'paidDays' as paid
                from payslips p, jsonb_array_elements(p.salary_segments) s
                where p.period_id = ? and p.employee_id = ? order by 1
                """, periodId, emp.getId());
        assertThat(segments).hasSize(2);
        assertThat(segments.get(0).get("seg_from")).isEqualTo("2026-10-01");
        assertThat(new BigDecimal((String) segments.get(0).get("paid"))).isEqualByComparingTo("11");
        assertThat(new BigDecimal((String) segments.get(1).get("paid"))).isEqualByComparingTo("11");
    }

    @Test
    void pc05_internshipIsNotDeducted() {
        UUID e = staff("int", "INTERNSHIP", "5000000", "0", "0", "5000000");
        fullMonth(e);

        calculation.calculate(MONTH);

        assertThat(num(e, "net")).isEqualByComparingTo(num(e, "gross"));
        assertThat(num(e, "gross")).isEqualByComparingTo("5000000");
        assertThat(jdbc.queryForObject("select non_deductible from payslips where period_id = ? and employee_id = ?", Boolean.class, periodId, e)).isTrue();
        assertThat(num(e, "si_employee")).isEqualByComparingTo("0");
        assertThat(num(e, "pit")).isEqualByComparingTo("0");
        assertThat(lineOrNull(e, "SI_EMP")).isNull();
        assertThat(lineOrNull(e, "PIT")).isNull();
        assertThat(lineOrNull(e, "EXEMPT_NOTE")).isEqualByComparingTo("0");
    }

    @Test
    void pc06_performancePayUsesTheManualKpiCoefficient() {
        UUID withKpi = staff("k1", "INDEFINITE", "20000000", "0", "0", "20000000");
        UUID noKpi = staff("k2", "INDEFINITE", "20000000", "0", "0", "20000000");
        UUID noPotential = staff("k3", "INDEFINITE", "20000000", "0", "0", "20000000");
        fullMonth(withKpi);
        fullMonth(noKpi);
        fullMonth(noPotential);
        ReflectionTestUtils.setField(calculation, "performancePaySource", (PerformancePaySource) (ids, month) -> Map.of(
                withKpi, new BigDecimal("10000000"), noKpi, new BigDecimal("10000000")));
        inputService.add(MONTH, new InputRequest(withKpi, PayrollInputCode.KPI_COEFFICIENT, null, new BigDecimal("0.9"),
                null, REASON));

        calculation.calculate(MONTH);

        assertThat(line(withKpi, "PERFORMANCE")).isEqualByComparingTo("9000000");
        assertThat(num(withKpi, "performance_salary")).isEqualByComparingTo("10000000");
        assertThat(num(withKpi, "kpi_coefficient")).isEqualByComparingTo("0.9");
        assertThat(num(withKpi, "gross")).isEqualByComparingTo("29000000");
        assertThat(num(withKpi, "net")).isEqualByComparingTo("26260000");
        assertThat(line(noKpi, "PERFORMANCE")).isEqualByComparingTo("0");
        assertThat(num(noKpi, "kpi_coefficient")).isNull();
        assertThat(warnings(noKpi)).contains("KPI_MISSING");
        assertThat(lineOrNull(noPotential, "PERFORMANCE")).isNull();
        assertThat(warnings(noPotential)).isEmpty();
    }

    @Test
    void pc07_bonusAndSignedAdjustFlowIntoGross() {
        UUID e = staff("bn", "INDEFINITE", "20000000", "0", "0", "20000000");
        fullMonth(e);
        inputService.add(MONTH, new InputRequest(e, PayrollInputCode.BONUS, new BigDecimal("2000000"), null, null, REASON));
        inputService.add(MONTH, new InputRequest(e, PayrollInputCode.KPI_BONUS, new BigDecimal("500000"), null, null,
                REASON));
        inputService.add(MONTH, new InputRequest(e, PayrollInputCode.ADJUST, new BigDecimal("-300000"), null, SOURCE,
                REASON));

        calculation.calculate(MONTH);

        assertThat(line(e, "BONUS")).isEqualByComparingTo("2500000");
        assertThat(line(e, "ADJUST")).isEqualByComparingTo("-300000");
        assertThat(num(e, "adjust_total")).isEqualByComparingTo("-300000");
        assertThat(num(e, "gross")).isEqualByComparingTo("22200000");
        assertThat(num(e, "pit")).isEqualByComparingTo("230000");
        assertThat(num(e, "net")).isEqualByComparingTo("19870000");
        Integer snapshotRows = jdbc.queryForObject("""
                select count(*) from payslips p, jsonb_array_elements(p.inputs_snapshot) s
                where p.period_id = ? and p.employee_id = ?
                """, Integer.class, periodId, e);
        assertThat(snapshotRows).isEqualTo(3);
    }

    @Test
    void pc08_standardDaysFollowTheEmployeesOffice() {
        UUID holidayOffice = UUID.randomUUID();
        Employee emp = employees.create("pc.hol." + tag + "@test.com", null, holidayOffice);
        jdbc.update("update offices set min_wage_region = 'I' where id = ?", holidayOffice);
        jdbc.update("insert into calendar_special_days (office_id, day, kind, name) values (?, ?, 'HOLIDAY', 'Test holiday')",
                holidayOffice, LocalDate.of(2026, 10, 13));
        UUID contract = contract(emp.getId(), "INDEFINITE", LocalDate.of(2026, 1, 1), null);
        salary(contract, emp.getId(), LocalDate.of(2026, 1, 1), "20000000", "0", "0", "20000000");
        for (LocalDate d : weekdays()) {
            if (!d.equals(LocalDate.of(2026, 10, 13))) {
                day(emp.getId(), d, "1.0");
            }
        }
        UUID normal = staff("nrm", "INDEFINITE", "20000000", "0", "0", "20000000");
        fullMonth(normal);

        calculation.calculate(MONTH);

        assertThat(num(emp.getId(), "standard_days")).isEqualByComparingTo("21");
        assertThat(num(emp.getId(), "paid_days")).isEqualByComparingTo("21");
        assertThat(line(emp.getId(), "BASIC")).isEqualByComparingTo("20000000");
        assertThat(num(normal, "standard_days")).isEqualByComparingTo("22");
    }

    // ===== người không tính được =====

    @Test
    void pc09_employeeWithTimesheetButNoContractIsSkippedWithAWarning() {
        UUID good = staff("ok", "INDEFINITE", "20000000", "0", "0", "20000000");
        fullMonth(good);
        Employee stray = employees.create("pc.stray." + tag + "@test.com", null, office);
        fullMonth(stray.getId());

        Result result = calculation.calculate(MONTH);

        assertThat(result.payslips()).isEqualTo(1);
        assertThat(result.skippedWithoutContract()).isEqualTo(1);
        assertThat(result.warnings()).isGreaterThanOrEqualTo(1);
        assertThat(slipCount(stray.getId())).isZero();
        String summary = jdbc.queryForObject("select summary::text from payroll_periods where id = ?", String.class,
                periodId);
        assertThat(summary).contains(stray.getId().toString());
    }

    @Test
    void pc10_officeWithoutRegionFailsOnlyThatEmployee() {
        UUID good = staff("ok", "INDEFINITE", "20000000", "0", "0", "20000000");
        fullMonth(good);
        UUID noRegionOffice = UUID.randomUUID();
        Employee bad = employees.create("pc.bad." + tag + "@test.com", null, noRegionOffice);
        UUID contract = contract(bad.getId(), "INDEFINITE", LocalDate.of(2026, 1, 1), null);
        salary(contract, bad.getId(), LocalDate.of(2026, 1, 1), "20000000", "0", "0", "20000000");
        fullMonth(bad.getId());

        Result result = calculation.calculate(MONTH);

        assertThat(result.payslips()).isEqualTo(1);
        assertThat(result.errors()).isEqualTo(1);
        assertThat(slipCount(bad.getId())).isZero();
        assertThat(slipCount(good)).isEqualTo(1);
        String summary = jdbc.queryForObject("select summary::text from payroll_periods where id = ?", String.class,
                periodId);
        assertThat(summary).contains(bad.getId().toString()).contains("minimum wage region");
        assertThat(jdbc.queryForObject("select status from payroll_periods where id = ?", String.class, periodId))
                .isEqualTo("CALCULATED");
    }

    // ===== lô, idempotent, trạng thái, quyền =====

    @Test
    void pc11_recalculationReplacesEverySlipWithTheSameNumbers() {
        UUID e1 = staff("r1", "INDEFINITE", "20000000", "1000000", "0", "20000000");
        UUID e2 = staff("r2", "INDEFINITE", "40000000", "1200000", "0", "40000000");
        fullMonth(e1);
        fullMonth(e2);
        inputService.add(MONTH, hours(e2, PayrollInputCode.OT_HOURS_NORMAL, "10"));

        calculation.calculate(MONTH);
        List<Map<String, Object>> first = snapshotOfNumbers();
        List<Object> firstIds = jdbc.queryForList("select id from payslips where period_id = ?", Object.class, periodId);
        calculation.calculate(MONTH);
        List<Map<String, Object>> second = snapshotOfNumbers();
        List<Object> secondIds = jdbc.queryForList("select id from payslips where period_id = ?", Object.class,
                periodId);

        assertThat(second).isEqualTo(first).hasSize(2);
        assertThat(secondIds).hasSize(2).doesNotContainAnyElementsOf(firstIds);
        assertThat(jdbc.queryForObject("""
                select count(*) from payslip_lines l join payslips p on p.id = l.payslip_id where p.period_id = ?
                """, Integer.class, periodId)).isEqualTo(firstLineCount());
        assertThat(periodService.statusLog(MONTH)).hasSize(1);
        assertThat(periodService.get(MONTH).getCalcRunStartedAt()).isNull();
    }

    @Test
    void pc12_approvedAndOpenPeriodsCannotBeCalculated() {
        UUID e = staff("ap", "INDEFINITE", "20000000", "0", "0", "20000000");
        fullMonth(e);
        calculation.calculate(MONTH);
        int before = slipCount(e);
        jdbc.update("""
                update payroll_periods set status = 'APPROVED', approved_at = now(), approved_by = ? where id = ?
                """, lan.getId(), periodId);
        entityManager.clear();

        assertInvalidTransition(() -> calculation.calculate(MONTH));
        assertThat(slipCount(e)).isEqualTo(before);

        YearMonth november = YearMonth.of(2026, 11);
        periodService.open(november);
        assertInvalidTransition(() -> calculation.calculate(november));
    }

    @Test
    void pc13_secondRunWhileOneIsInProgressIsRejectedAndKeepsTheClaim() {
        periodService.beginCalculation(MONTH);

        assertThatThrownBy(() -> calculation.calculate(MONTH)).isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(ErrorCode.PAYROLL_CALC_IN_PROGRESS));

        assertThat(periodService.get(MONTH).getCalcRunStartedAt()).isNotNull();
    }

    @Test
    void pc14_onlyManagersCanCalculate() {
        UUID e = staff("pm", "INDEFINITE", "20000000", "0", "0", "20000000");
        fullMonth(e);

        people.login(chi);
        assertForbidden(() -> calculation.calculate(MONTH));
        people.login(an);
        assertForbidden(() -> calculation.calculate(MONTH));
        assertThat(slipCount(e)).isZero();
        people.login(lan);
        assertThat(calculation.calculate(MONTH).payslips()).isEqualTo(1);

        assertThatThrownBy(() -> calculation.calculate(YearMonth.of(2027, 5))).isInstanceOf(BusinessException.class)
                .satisfies(x -> assertThat(((BusinessException) x).getErrorCode())
                        .isEqualTo(ErrorCode.PAYROLL_PERIOD_NOT_FOUND));
    }

    @Test
    void pc15_slipsMatchTheSnapshotAndThePureCalculation() {
        UUID e = staff("sn", "INDEFINITE", "40000000", "1200000", "0", "40000000");
        fullMonth(e);
        jdbc.update("insert into employee_sensitive_info (employee_id, tax_dependents) values (?, 2)", e);
        inputService.add(MONTH, hours(e, PayrollInputCode.OT_HOURS_NORMAL, "10"));
        inputService.add(MONTH, hours(e, PayrollInputCode.OT_HOURS_WEEKLY_OFF, "8"));
        UUID other = staff("sn2", "INDEFINITE", "20000000", "1000000", "0", "20000000");
        fullMonth(other);

        Result result = calculation.calculate(MONTH);

        PayrollParams params = paramsProvider.resolve(MONTH.atEndOfMonth());
        PayrollInput input = new PayrollInput(MONTH, new BigDecimal("22"),
                List.of(new PayrollInput.Segment(new BigDecimal("40000000"), new BigDecimal("1200000"), BigDecimal.ZERO,
                        new BigDecimal("22"))), new BigDecimal("40000000"), 2, null, BigDecimal.ZERO,
                new BigDecimal("10"), new BigDecimal("8"), BigDecimal.ZERO, null, null, null, BigDecimal.ZERO,
                BigDecimal.ZERO, false);
        PayrollResult expected = PayrollCalculator.calculate(input, params);
        assertThat(num(e, "gross")).isEqualByComparingTo(expected.gross());
        assertThat(num(e, "block_a")).isEqualByComparingTo(expected.blockA());
        assertThat(num(e, "block_b")).isEqualByComparingTo(expected.blockB());
        assertThat(num(e, "si_employee")).isEqualByComparingTo(expected.insurance());
        assertThat(num(e, "taxable_income")).isEqualByComparingTo(expected.taxableIncome());
        assertThat(num(e, "assessable_income")).isEqualByComparingTo(expected.taxBase());
        assertThat(num(e, "pit")).isEqualByComparingTo(expected.pit());
        assertThat(num(e, "net")).isEqualByComparingTo(expected.net());
        for (PayrollResult.Line line : expected.lines()) {
            assertThat(line(e, line.code())).as(line.code()).isEqualByComparingTo(line.amount());
        }
        // Snapshot tham số: giá trị đã resolve nằm trong phiếu.
        assertThat(jdbc.queryForObject("select params->>'personalDeduction' from payslips where period_id = ? and employee_id = ?",
                String.class, periodId, e)).isEqualTo("15500000");
        assertThat(num(e, "standard_days")).isEqualByComparingTo("22");
        assertThat(num(e, "paid_days")).isEqualByComparingTo("22");
        assertThat(num(e, "base_salary")).isEqualByComparingTo("40000000");
        assertThat(num(e, "lunch_allowance")).isEqualByComparingTo("1200000");
        assertThat(num(e, "insurance_salary")).isEqualByComparingTo("40000000");

        // Tổng hợp của kỳ khớp tổng các phiếu.
        BigDecimal sumNet = jdbc.queryForObject("select sum(net) from payslips where period_id = ?", BigDecimal.class,
                periodId);
        BigDecimal sumGross = jdbc.queryForObject("select sum(gross) from payslips where period_id = ?",
                BigDecimal.class, periodId);
        assertThat(result.totalNet()).isEqualByComparingTo(sumNet);
        assertThat(result.totalGross()).isEqualByComparingTo(sumGross);
        assertThat(jdbc.queryForObject("select (summary->>'payslips')::int from payroll_periods where id = ?",
                Integer.class, periodId)).isEqualTo(2);
        assertThat(new BigDecimal(jdbc.queryForObject("select summary->>'totalNet' from payroll_periods where id = ?",
                String.class, periodId))).isEqualByComparingTo(sumNet);
        assertThat(jdbc.queryForObject("select status from payroll_periods where id = ?", String.class, periodId))
                .isEqualTo("CALCULATED");
        assertThat(periodService.statusLog(MONTH)).hasSize(1);
        assertThat(periodService.statusLog(MONTH).getFirst().getFromStatus().name()).isEqualTo("LOCKED");
        assertThat(periodService.statusLog(MONTH).getFirst().getToStatus().name()).isEqualTo("CALCULATED");
    }

    @Test
    void pc16_auditHasNoAmounts() {
        UUID e = staff("au", "INDEFINITE", "20000000", "1000000", "0", "20000000");
        fullMonth(e);

        calculation.calculate(MONTH);
        entityManager.flush();

        List<String> metas = jdbc.queryForList(
                "select metadata::text from audit_logs where action = 'PAYROLL_CALCULATED'", String.class);
        assertThat(metas).hasSize(1);
        assertThat(metas.getFirst()).contains("2026-10", "payslips").doesNotContain("18780000").doesNotContain("20000000");
    }

    @Test
    void pc17_performanceOf300Employees() {
        int count = 300;
        for (int i = 0; i < count; i++) {
            Employee emp = employees.create("pc.perf" + i + "." + tag + "@test.com", null, office);
            UUID contract = contract(emp.getId(), "INDEFINITE", LocalDate.of(2026, 1, 1), null);
            salary(contract, emp.getId(), LocalDate.of(2026, 1, 1), "20000000", "1000000", "500000", "20000000");
        }
        jdbc.update("""
                insert into timesheet_days (employee_id, work_date, office_id, day_type, status, paid_units, computed_at)
                select c.employee_id, d::date, ?, 'WORKING_DAY', 'WORK', 1.0, now()
                from employment_contracts c, generate_series(date '2026-10-01', date '2026-10-31', interval '1 day') d
                where c.contract_number like ? and extract(isodow from d) < 6
                """, office, "PC-" + tag + "-%");
        jdbc.update("""
                insert into payroll_inputs (period_id, employee_id, code, amount, reason)
                select ?, c.employee_id, 'BONUS', 1000000, 'Performance test bonus'
                from employment_contracts c where c.contract_number like ?
                """, periodId, "PC-" + tag + "-%");
        jdbc.update("""
                insert into payroll_inputs (period_id, employee_id, code, quantity, reason)
                select ?, c.employee_id, 'OT_HOURS_NORMAL', 5, 'Performance test overtime'
                from employment_contracts c where c.contract_number like ?
                """, periodId, "PC-" + tag + "-%");

        long start = System.nanoTime();
        Result result = calculation.calculate(MONTH);
        long millis = (System.nanoTime() - start) / 1_000_000;

        double per1000 = millis * 1000.0 / count;
        System.out.println("PAYROLL-PERF employees=" + count + " calculateMillis=" + millis
                + " extrapolated1000Millis=" + Math.round(per1000) + " (linear estimate, not measured)");
        assertThat(result.payslips()).isEqualTo(count);
        assertThat(slipCountAll()).isEqualTo(count);
        assertThat(millis).as("300 employees must finish well under 60 s").isLessThan(60_000);
    }

    // ===== hỗ trợ dữ liệu =====

    private UUID insertPeriod(YearMonth month, String status) {
        return jdbc.queryForObject("""
                insert into payroll_periods (period_month, start_date, end_date, status, locked_at, locked_by)
                values (?, ?, ?, ?, now(), ?) returning id
                """, UUID.class, month.atDay(1), month.atDay(1), month.atEndOfMonth(), status, lan.getId());
    }

    private Employee employee(String name) {
        return employees.create("pc." + name + "." + tag + "@test.com", null, office);
    }

    private UUID staff(String name, String type, String base, String lunch, String other, String insurance) {
        Employee emp = employee(name);
        UUID contract = contract(emp.getId(), type, LocalDate.of(2026, 1, 1), null);
        salary(contract, emp.getId(), LocalDate.of(2026, 1, 1), base, lunch, other, insurance);
        return emp.getId();
    }

    private UUID contract(UUID employeeId, String type, LocalDate start, LocalDate end) {
        return jdbc.queryForObject("""
                insert into employment_contracts (employee_id, contract_number, type, start_date, end_date)
                values (?, ?, ?, ?, ?) returning id
                """, UUID.class, employeeId, "PC-" + tag + "-" + UUID.randomUUID().toString().substring(0, 8), type,
                start, end);
    }

    private void salary(UUID contractId, UUID employeeId, LocalDate from, String base, String lunch, String other,
                        String insurance) {
        jdbc.update("""
                insert into contract_salaries (contract_id, employee_id, effective_from, base_salary, lunch_allowance,
                    other_allowance, insurance_salary) values (?, ?, ?, ?, ?, ?, ?)
                """, contractId, employeeId, from, new BigDecimal(base), new BigDecimal(lunch), new BigDecimal(other),
                new BigDecimal(insurance));
    }

    private static List<LocalDate> weekdays() {
        List<LocalDate> days = new java.util.ArrayList<>();
        for (LocalDate d = MONTH.atDay(1); !d.isAfter(MONTH.atEndOfMonth()); d = d.plusDays(1)) {
            if (d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY) {
                days.add(d);
            }
        }
        return days;
    }

    private void fullMonth(UUID employeeId) {
        weekdays().forEach(d -> day(employeeId, d, "1.0"));
    }

    private void day(UUID employeeId, LocalDate date, String paid) {
        jdbc.update("""
                insert into timesheet_days (employee_id, work_date, office_id, day_type, status, paid_units, computed_at)
                values (?, ?, ?, 'WORKING_DAY', 'WORK', ?, now())
                """, employeeId, date, office, new BigDecimal(paid));
    }

    // Phiếu làm thêm đã có kết quả (không gắn dự án), chỉ để lương đọc.
    private void overtime(UUID employeeId, LocalDate day, String dayType, String status, int normal, int night) {
        java.time.Instant start = day.atTime(18, 0).atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
        jdbc.update("""
                insert into overtime_requests (employee_id, work_date, start_at, end_at, kind, status,
                    requested_by_employee_id, paid_minutes_normal, paid_minutes_night, day_type, settled_at)
                values (?, ?, ?, ?, 'CLAIMED', ?, ?, ?, ?, ?, now())
                """, employeeId, day, java.sql.Timestamp.from(start),
                java.sql.Timestamp.from(start.plusSeconds(3600L * 6)), status, employeeId, normal, night, dayType);
    }

    private BigDecimal num(UUID employeeId, String column) {
        Object value = jdbc.queryForMap("select * from payslips where period_id = ? and employee_id = ?", periodId,
                employeeId).get(column);
        return value == null ? null : new BigDecimal(String.valueOf(value));
    }

    private BigDecimal line(UUID employeeId, String code) {
        BigDecimal amount = lineOrNull(employeeId, code);
        assertThat(amount).as("line " + code).isNotNull();
        return amount;
    }

    private BigDecimal lineOrNull(UUID employeeId, String code) {
        List<BigDecimal> found = jdbc.queryForList("""
                select l.amount from payslip_lines l join payslips p on p.id = l.payslip_id
                where p.period_id = ? and p.employee_id = ? and l.line_code = ?
                """, BigDecimal.class, periodId, employeeId, code);
        return found.isEmpty() ? null : found.getFirst();
    }

    private List<String> warnings(UUID employeeId) {
        return jdbc.queryForList("""
                select w.value ->> 'code' from payslips p, jsonb_array_elements(p.warnings) w
                where p.period_id = ? and p.employee_id = ?
                """, String.class, periodId, employeeId);
    }

    private int slipCount(UUID employeeId) {
        return jdbc.queryForObject("select count(*) from payslips where period_id = ? and employee_id = ?",
                Integer.class, periodId, employeeId);
    }

    private int slipCountAll() {
        return jdbc.queryForObject("select count(*) from payslips where period_id = ?", Integer.class, periodId);
    }

    private int firstLineCount() {
        return jdbc.queryForObject("""
                select count(*) from payslip_lines l join payslips p on p.id = l.payslip_id where p.period_id = ?
                """, Integer.class, periodId);
    }

    // Số liệu từng người (không gồm id, thời điểm) để so hai lần chạy.
    private List<Map<String, Object>> snapshotOfNumbers() {
        return jdbc.queryForList("""
                select employee_id, standard_days, paid_days, base_salary, block_a, block_b, adjust_total, gross,
                    si_employee, taxable_income, assessable_income, pit, net, salary_segments::text as segments,
                    params::text as params, inputs_snapshot::text as inputs, warnings::text as warnings,
                    (select string_agg(l.line_code || ':' || l.amount, ',' order by l.line_code)
                     from payslip_lines l where l.payslip_id = p.id) as lines
                from payslips p where period_id = ? order by employee_id
                """, periodId);
    }

    private User hrCompany(User user) {
        user.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        return userRepository.saveAndFlush(user);
    }

    private static InputRequest hours(UUID employeeId, PayrollInputCode code, String quantity) {
        return new InputRequest(employeeId, code, null, new BigDecimal(quantity), null, REASON);
    }

    private static void assertForbidden(Runnable call) {
        assertThatThrownBy(call::run).isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
    }

    private static void assertInvalidTransition(Runnable call) {
        assertThatThrownBy(call::run).isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(ErrorCode.PAYROLL_INVALID_TRANSITION));
    }
}
