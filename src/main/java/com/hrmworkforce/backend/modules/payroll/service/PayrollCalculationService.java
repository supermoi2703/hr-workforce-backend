package com.hrmworkforce.backend.modules.payroll.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;
import com.hrmworkforce.backend.modules.calendar.service.OfficeCalendarService;
import com.hrmworkforce.backend.modules.contract.dto.SalaryPeriod;
import com.hrmworkforce.backend.modules.contract.enums.ContractType;
import com.hrmworkforce.backend.modules.contract.service.ContractQueryService;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.kpi.dto.KpiCoefficient;
import com.hrmworkforce.backend.modules.kpi.enums.KpiStatus;
import com.hrmworkforce.backend.modules.kpi.service.KpiQueryService;
import com.hrmworkforce.backend.modules.overtime.dto.OvertimeMinutes;
import com.hrmworkforce.backend.modules.overtime.service.OvertimeQueryService;
import com.hrmworkforce.backend.modules.payroll.calc.PayrollCalculator;
import com.hrmworkforce.backend.modules.payroll.calc.PayrollInput;
import com.hrmworkforce.backend.modules.payroll.calc.PayrollParams;
import com.hrmworkforce.backend.modules.payroll.calc.PayrollResult;
import com.hrmworkforce.backend.modules.payroll.calc.PayrollWarning;
import com.hrmworkforce.backend.modules.payroll.entity.PayrollPeriod;
import com.hrmworkforce.backend.modules.payroll.enums.PayrollInputCode;
import com.hrmworkforce.backend.modules.payroll.enums.PayslipLineGroup;
import com.hrmworkforce.backend.modules.payroll.repository.PayrollInputRepository;
import com.hrmworkforce.backend.modules.payroll.repository.PayrollPeriodRepository;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDayView;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetQueryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/*
 Tính lương theo lô cho cả kỳ (đặc tả lương v1 mục 2, 3, 7, 10; PR-50..54). Luồng:
  1. cần payroll:manage và phạm vi dữ liệu toàn công ty (HR chỉ đọc hoặc phạm vi văn phòng: 403);
  2. assertCalculable (kỳ LOCKED / CALCULATED chưa gửi duyệt) rồi beginCalculation: nhận việc trong giao dịch ngắn đã
     commit; lần hai khi đang tính: 409 PAYROLL_CALC_IN_PROGRESS (không nhả claim của người khác);
  3. MỘT giao dịch: đọc theo lô, tính từng người bằng PayrollCalculator (hàm thuần), xóa phiếu cũ của kỳ, ghi phiếu và
     dòng phiếu bằng batch, completeCalculation (CALCULATED + summary + nhả claim). Lỗi giữa chừng thì giao dịch rollback
     (giữ nguyên phiếu cũ) rồi abortCalculation nhả claim.
 Đọc theo lô, mỗi loại một lần cho cả danh sách: công (TimesheetQueryService.daysOf, vừa lấy W vừa chia đoạn lương),
 đoạn lương (ContractQueryService.salaryPeriodsOf), hồ sơ nhân viên (văn phòng), lịch từng văn phòng (N), người phụ
 thuộc, vùng lương văn phòng, khoản nhập hiện hành, lương hiệu suất (PerformancePaySource), tham số một lần.
 Quy ước và giả định:
  - Danh sách người tính = người có hợp đồng hiệu lực ít nhất một ngày trong tháng (truy vấn đọc ở đây vì
    ContractQueryService chưa có hàm "ai có hợp đồng trong khoảng"). Người có công (paid_units > 0) hoặc khoản nhập mà
    không có hợp đồng: bỏ qua, ghi cảnh báo ở summary.
  - N tính THEO VĂN PHÒNG từng người: số ngày WORKING_DAY của lịch văn phòng trong tháng (T2-T6 trừ lễ, cộng ngày
    làm bù, PR-01). Công W theo đoạn lương = tổng paid_units (bỏ ngày chờ quyết null) rơi trong đoạn đó.
  - Văn phòng chưa khai vùng lương (hoặc nhân viên chưa có văn phòng): người đó KHÔNG có phiếu, ghi lỗi ở summary,
    cả lô vẫn chạy. Tham số hiện chỉ có một mức lương tối thiểu vùng (payroll.region_min_wage): vùng khác I vẫn dùng mức
    đó và có cảnh báo trên phiếu.
  - Lương đóng BH, loại hợp đồng và lương cơ bản/phụ cấp ghi trên phiếu lấy theo đoạn lương cuối (hiệu lực cuối kỳ).
    INTERNSHIP và SERVICE: không khấu trừ BH, thuế (Net = Gross).
  - Giờ OT: lấy từ phiếu làm thêm đã tính xong (OvertimeQueryService, sáu số: thường / đêm theo ba loại ngày). Người có
    bất kỳ khoản nhập OT_HOURS_* nào thì dùng sáu mã nhập tay thay cả sáu số đó, kèm cảnh báo OT_MANUAL_OVERRIDE.
  - Khoản nhập: thưởng = tổng BONUS + KPI_BONUS, ADJUST cộng có dấu, KPI_COEFFICIENT ưu tiên hơn hệ số từ module KPI.
  - Tiền không vào log ứng dụng và không vào audit (chỉ tháng, số phiếu, số cảnh báo, số lỗi). Summary của kỳ có tổng
    quỹ (gross, net) nhưng không có số liệu từng người.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PayrollCalculationService {

    static final String MANAGE_PERMISSION = "payroll:manage";
    private static final int CHUNK = 1000;
    private static final String DEFAULT_REGION = "I";

    private final PayrollPeriodService periodService;
    private final PayrollPeriodRepository periodRepository;
    private final PayrollInputRepository inputRepository;
    private final PayrollParamsProvider paramsProvider;
    private final PerformancePaySource performancePaySource;
    private final KpiQueryService kpiQueryService;
    private final OvertimeQueryService overtimeQueryService;
    private final TimesheetQueryService timesheetQueryService;
    private final ContractQueryService contractQueryService;
    private final EmployeeQueryService employeeQueryService;
    private final OfficeCalendarService officeCalendarService;
    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUserProvider;
    private final AuditService auditService;
    private final PlatformTransactionManager transactionManager;
    private final JdbcTemplate jdbc;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    // Kết quả một lần tính. Tổng tiền là tổng hợp cả công ty, không phải số liệu từng người.
    public record Result(int payslips, int warnings, int errors, int skippedWithoutContract,
                         BigDecimal totalGross, BigDecimal totalNet) {
    }

    // Phiếu đã tính của một người, chờ ghi.
    private record Row(UUID employeeId, UUID officeId, ContractType contractType, PayrollInput input,
                       PayrollResult result, BigDecimal potential, List<SalaryPeriod> periods,
                       List<BigDecimal> periodPaid, List<PayrollWarning> warnings,
                       List<com.hrmworkforce.backend.modules.payroll.entity.PayrollInput> inputs) {
    }

    private record Problem(UUID employeeId, String reason) {
    }

    public Result calculate(YearMonth month) {
        requireCompanyWideManage();
        if (month == null) {
            throw new BusinessException(ErrorCode.INVALID_PERIOD);
        }
        PayrollPeriod found = periodRepository.findByPeriodMonth(month.atDay(1))
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYROLL_PERIOD_NOT_FOUND));
        periodService.assertCalculable(found);
        PayrollPeriod period = periodService.beginCalculation(month);
        try {
            Result result = new TransactionTemplate(transactionManager).execute(status -> run(period, month));
            log.info("Payroll {} calculated: {} payslips, {} warnings, {} errors", month, result.payslips(),
                    result.warnings(), result.errors());
            return result;
        } catch (RuntimeException e) {
            periodService.abortCalculation(month);
            throw e;
        }
    }

    // ===== một lần tính, chạy trong một giao dịch =====

    private Result run(PayrollPeriod period, YearMonth month) {
        LocalDate start = period.getStartDate();
        LocalDate end = period.getEndDate();
        PayrollParams params = paramsProvider.resolve(end);

        Set<UUID> contracted = employeesWithContract(start, end);
        Set<UUID> paidOrInput = new LinkedHashSet<>(employeesWithPaidDays(start, end));
        var allInputs = inputRepository.findByPeriodIdAndCurrentTrueOrderByEmployeeIdAscCreatedAtAscIdAsc(
                period.getId());
        Map<UUID, List<com.hrmworkforce.backend.modules.payroll.entity.PayrollInput>> inputsOf = new HashMap<>();
        allInputs.forEach(i -> inputsOf.computeIfAbsent(i.getEmployeeId(), k -> new ArrayList<>()).add(i));
        paidOrInput.addAll(inputsOf.keySet());

        List<UUID> ids = new ArrayList<>(new java.util.TreeSet<>(contracted));
        Set<UUID> skipped = new LinkedHashSet<>(paidOrInput);
        skipped.removeAll(contracted);

        Map<UUID, Map<LocalDate, TimesheetDayView>> days = timesheetQueryService.daysOf(ids, start, end);
        Map<UUID, List<SalaryPeriod>> salaryPeriods = contractQueryService.salaryPeriodsOf(ids, start, end);
        Map<UUID, EmployeeSummary> employees = new HashMap<>();
        employeeQueryService.findByIds(ids).forEach(e -> employees.put(e.id(), e));
        Map<UUID, Integer> dependents = dependentsOf(ids);
        Map<UUID, String> regions = officeRegions(employees.values().stream().map(EmployeeSummary::officeId)
                .filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet()));
        Map<UUID, BigDecimal> potentials = performancePaySource.potentialOf(ids, month);
        Map<UUID, KpiCoefficient> coefficients = kpiQueryService.coefficientsOf(ids, month);
        Map<UUID, OvertimeMinutes> overtime = overtimeQueryService.minutesOf(ids, month);
        Map<UUID, Integer> standardDays = new HashMap<>();

        List<Row> rows = new ArrayList<>();
        List<Problem> problems = new ArrayList<>();
        for (UUID id : ids) {
            EmployeeSummary employee = employees.get(id);
            List<SalaryPeriod> periods = salaryPeriods.getOrDefault(id, List.of());
            if (employee == null) {
                problems.add(new Problem(id, "Employee record not found"));
                continue;
            }
            if (periods.isEmpty()) {
                problems.add(new Problem(id, "The contract has no salary level in this month"));
                continue;
            }
            UUID office = employee.officeId();
            String region = office == null ? null : regions.get(office);
            if (region == null) {
                problems.add(new Problem(id, "The office has no minimum wage region"));
                continue;
            }
            int n = standardDays.computeIfAbsent(office, o -> workingDays(o, start, end));
            if (n <= 0) {
                problems.add(new Problem(id, "The office calendar has no working day in this month"));
                continue;
            }
            try {
                boolean firstMonth = PayrollInput.isFirstMonth(employee.hireDate(), start, end);
                rows.add(build(id, office, region, n, month, periods, days.getOrDefault(id, Map.of()),
                        dependents.getOrDefault(id, 0), potentials.get(id), inputsOf.getOrDefault(id, List.of()),
                        coefficients.get(id), overtime.getOrDefault(id, OvertimeMinutes.ZERO), params, firstMonth));
            } catch (IllegalArgumentException e) {
                problems.add(new Problem(id, "Invalid payroll input: " + e.getMessage()));
            }
        }

        List<String> batchWarnings = new ArrayList<>();
        if (!skipped.isEmpty()) {
            batchWarnings.add(skipped.size() + " employee(s) have timesheet days or payroll inputs but no contract in "
                    + month + "; they were skipped");
        }
        String fingerprint = PayrollResultGuard.fingerprint(allInputs.stream()
                .map(com.hrmworkforce.backend.modules.payroll.entity.PayrollInput::getId).toList());
        Result result = write(period, params, rows, problems, skipped, batchWarnings, fingerprint);
        auditService.record(AuditEvent.of(AuditAction.PAYROLL_CALCULATED)
                .target(AuditTargetType.PAYROLL_PERIOD, month.toString(), month.toString())
                .meta("month", month.toString()).meta("payslips", result.payslips())
                .meta("warnings", result.warnings()).meta("errors", result.errors()));
        return result;
    }

    // ===== dựng đầu vào và tính một người (không đọc DB) =====

    private Row build(UUID id, UUID office, String region, int n, YearMonth month, List<SalaryPeriod> periods,
                      Map<LocalDate, TimesheetDayView> days, int dependents, BigDecimal potential,
                      List<com.hrmworkforce.backend.modules.payroll.entity.PayrollInput> inputs,
                      KpiCoefficient systemKpi, OvertimeMinutes overtime, PayrollParams params,
                      boolean firstMonth) {
        List<BigDecimal> paid = new ArrayList<>();
        periods.forEach(p -> paid.add(BigDecimal.ZERO));
        BigDecimal outside = BigDecimal.ZERO;
        int pending = 0;
        for (Map.Entry<LocalDate, TimesheetDayView> e : days.entrySet()) {
            BigDecimal units = e.getValue().paidUnits();
            if (units == null) {
                pending++;
                continue;
            }
            int idx = indexOf(periods, e.getKey());
            if (idx < 0) {
                outside = outside.add(units);
            } else {
                paid.set(idx, paid.get(idx).add(units));
            }
        }
        List<PayrollInput.Segment> segments = new ArrayList<>();
        for (int i = 0; i < periods.size(); i++) {
            var t = periods.get(i).terms();
            segments.add(new PayrollInput.Segment(t.baseSalary(), t.lunchAllowance(), t.otherAllowance(), paid.get(i)));
        }
        var last = periods.get(periods.size() - 1).terms();

        BigDecimal bonus = BigDecimal.ZERO;
        BigDecimal adjust = BigDecimal.ZERO;
        BigDecimal otNormal = BigDecimal.ZERO;
        BigDecimal otWeekly = BigDecimal.ZERO;
        BigDecimal otHoliday = BigDecimal.ZERO;
        BigDecimal otNightNormal = BigDecimal.ZERO;
        BigDecimal otNightWeekly = BigDecimal.ZERO;
        BigDecimal otNightHoliday = BigDecimal.ZERO;
        boolean manualOt = false;
        BigDecimal kpi = null;
        for (var in : inputs) {
            PayrollInputCode code = in.getCode();
            switch (code) {
                case BONUS, KPI_BONUS -> bonus = bonus.add(in.getAmount());
                case ADJUST -> adjust = adjust.add(in.getAmount());
                case OT_HOURS_NORMAL -> otNormal = otNormal.add(in.getQuantity());
                case OT_HOURS_WEEKLY_OFF -> otWeekly = otWeekly.add(in.getQuantity());
                case OT_HOURS_HOLIDAY -> otHoliday = otHoliday.add(in.getQuantity());
                case OT_HOURS_NIGHT_NORMAL -> otNightNormal = otNightNormal.add(in.getQuantity());
                case OT_HOURS_NIGHT_WEEKLY_OFF -> otNightWeekly = otNightWeekly.add(in.getQuantity());
                case OT_HOURS_NIGHT_HOLIDAY -> otNightHoliday = otNightHoliday.add(in.getQuantity());
                case KPI_COEFFICIENT -> kpi = in.getQuantity();
            }
            manualOt |= code.isOvertime();
        }
        if (!manualOt) {
            otNormal = hours(overtime.normal());
            otWeekly = hours(overtime.weeklyOff());
            otHoliday = hours(overtime.holiday());
            otNightNormal = hours(overtime.normalNight());
            otNightWeekly = hours(overtime.weeklyOffNight());
            otNightHoliday = hours(overtime.holidayNight());
        }
        boolean exempt = last.contractType() == ContractType.INTERNSHIP || last.contractType() == ContractType.SERVICE;
        BigDecimal v = potential == null ? BigDecimal.ZERO : potential;
        BigDecimal systemCoefficient = systemKpi == null ? null : systemKpi.coefficient();
        KpiStatus kpiStatus = systemKpi == null ? KpiStatus.NOT_STARTED : systemKpi.status();
        List<PayrollWarning> warnings = new ArrayList<>();
        if (kpi != null) {
            warnings.add(PayrollWarning.of(PayrollWarning.KPI_MANUAL_OVERRIDE, "systemCoefficient",
                    systemCoefficient, "kpiStatus", kpiStatus.name()));
        } else if (kpiStatus == KpiStatus.LOCKED || kpiStatus == KpiStatus.IN_REVIEW) {
            kpi = systemCoefficient;
            if (kpi != null && kpiStatus == KpiStatus.IN_REVIEW && v.signum() > 0) {
                warnings.add(PayrollWarning.of(PayrollWarning.KPI_NOT_LOCKED, "coefficient", kpi));
            }
        }
        PayrollInput input = new PayrollInput(month, BigDecimal.valueOf(n), segments, last.insuranceSalary(),
                dependents, kpi, v, otNormal, otWeekly, otHoliday, otNightNormal, otNightWeekly, otNightHoliday,
                bonus, adjust, exempt, firstMonth);
        PayrollResult result = PayrollCalculator.calculate(input, params);

        warnings.addAll(result.warnings());
        if (!DEFAULT_REGION.equals(region)) {
            warnings.add(PayrollWarning.of(PayrollWarning.REGION_FALLBACK, "region", region));
        }
        if (pending > 0) {
            warnings.add(PayrollWarning.of(PayrollWarning.TIMESHEET_PENDING, "days", pending));
        }
        if (outside.signum() > 0) {
            warnings.add(PayrollWarning.of(PayrollWarning.PAID_OUTSIDE_CONTRACT));
        }
        if (manualOt) {
            warnings.add(PayrollWarning.of(PayrollWarning.OT_MANUAL_OVERRIDE, "systemHours",
                    hours(overtime.total()).stripTrailingZeros()));
        }
        return new Row(id, office, last.contractType(), input, result, v, periods, paid, warnings, inputs);
    }

    private static BigDecimal hours(int minutes) {
        return BigDecimal.valueOf(minutes).divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP);
    }

    private static int indexOf(List<SalaryPeriod> periods, LocalDate day) {
        for (int i = 0; i < periods.size(); i++) {
            if (!day.isBefore(periods.get(i).from()) && !day.isAfter(periods.get(i).to())) {
                return i;
            }
        }
        return -1;
    }

    // N theo lịch văn phòng: số ngày làm việc (T2-T6 trừ lễ, cộng ngày làm bù).
    private int workingDays(UUID office, LocalDate start, LocalDate end) {
        int count = 0;
        for (WorkSchedule schedule : officeCalendarService.schedulesOf(office, start, end).values()) {
            if (schedule.isWorkingDay()) {
                count++;
            }
        }
        return count;
    }

    // ===== ghi: xóa phiếu cũ, batch insert, hoàn tất kỳ =====

    private Result write(PayrollPeriod period, PayrollParams params, List<Row> rows, List<Problem> problems,
                         Set<UUID> skipped, List<String> batchWarnings, String fingerprint) {
        Instant now = clock.instant();
        UUID actor = currentUserProvider.userId();
        String paramsJson = json(params);

        jdbc.update("delete from payslips where period_id = ?", period.getId());

        List<UUID> payslipIds = new ArrayList<>();
        rows.forEach(r -> payslipIds.add(UUID.randomUUID()));
        String payslipSql = """
                insert into payslips (id, period_id, employee_id, office_id, contract_type, standard_days, paid_days,
                    base_salary, lunch_allowance, other_allowance, performance_salary, insurance_salary, dependents,
                    kpi_coefficient, ot_hours_normal, ot_hours_weekly_off, ot_hours_holiday, ot_hours_night_normal,
                    ot_hours_night_weekly_off, ot_hours_night_holiday, salary_segments, params,
                    inputs_snapshot, block_a, block_b, adjust_total, gross, si_employee, taxable_income,
                    assessable_income, pit, net, non_deductible, warnings, calculated_at, created_by, updated_by)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?::jsonb, ?, ?,
                    ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?)
                """;
        jdbc.batchUpdate(payslipSql, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                Row r = rows.get(i);
                PayrollInput in = r.input();
                PayrollResult res = r.result();
                var last = r.periods().get(r.periods().size() - 1).terms();
                int c = 1;
                ps.setObject(c++, payslipIds.get(i));
                ps.setObject(c++, period.getId());
                ps.setObject(c++, r.employeeId());
                ps.setObject(c++, r.officeId());
                ps.setString(c++, r.contractType() == null ? null : r.contractType().name());
                ps.setBigDecimal(c++, in.standardDays());
                ps.setBigDecimal(c++, in.paidDays());
                ps.setBigDecimal(c++, last.baseSalary());
                ps.setBigDecimal(c++, last.lunchAllowance());
                ps.setBigDecimal(c++, last.otherAllowance());
                ps.setBigDecimal(c++, r.potential());
                ps.setBigDecimal(c++, in.insuranceSalary());
                ps.setInt(c++, in.dependents());
                ps.setBigDecimal(c++, in.kpiFactor());
                ps.setBigDecimal(c++, in.otNormalHours());
                ps.setBigDecimal(c++, in.otWeeklyOffHours());
                ps.setBigDecimal(c++, in.otHolidayHours());
                ps.setBigDecimal(c++, in.otNightNormalHours());
                ps.setBigDecimal(c++, in.otNightWeeklyOffHours());
                ps.setBigDecimal(c++, in.otNightHolidayHours());
                ps.setString(c++, json(segmentSnapshot(r)));
                ps.setString(c++, paramsJson);
                ps.setString(c++, json(inputSnapshot(r)));
                ps.setBigDecimal(c++, res.blockA());
                ps.setBigDecimal(c++, res.blockB());
                ps.setBigDecimal(c++, in.adjust());
                ps.setBigDecimal(c++, res.gross());
                ps.setBigDecimal(c++, res.insurance());
                ps.setBigDecimal(c++, res.taxableIncome());
                ps.setBigDecimal(c++, res.taxBase());
                ps.setBigDecimal(c++, res.pit());
                ps.setBigDecimal(c++, res.net());
                ps.setBoolean(c++, in.exemptFromInsuranceAndTax());
                ps.setString(c++, json(r.warnings()));
                ps.setTimestamp(c++, Timestamp.from(now));
                ps.setObject(c++, actor);
                ps.setObject(c, actor);
            }

            @Override
            public int getBatchSize() {
                return rows.size();
            }
        });

        // Dòng phiếu: gộp mọi người vào một batch.
        List<Object[]> lines = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            int order = 0;
            for (PayrollResult.Line line : rows.get(i).result().lines()) {
                lines.add(new Object[]{payslipIds.get(i), line.code(), groupOf(line.code()).name(), nameOf(line.code()),
                        line.basis(), line.rate(), line.amount(), truncate(line.explanation()), order++});
            }
        }
        jdbc.batchUpdate("""
                insert into payslip_lines (payslip_id, line_code, line_group, name, base_amount, rate, amount,
                    explanation, sort_order) values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                Object[] l = lines.get(i);
                ps.setObject(1, l[0]);
                ps.setString(2, (String) l[1]);
                ps.setString(3, (String) l[2]);
                ps.setString(4, (String) l[3]);
                ps.setBigDecimal(5, (BigDecimal) l[4]);
                ps.setBigDecimal(6, (BigDecimal) l[5]);
                ps.setBigDecimal(7, (BigDecimal) l[6]);
                if (l[7] == null) {
                    ps.setNull(8, Types.VARCHAR);
                } else {
                    ps.setString(8, (String) l[7]);
                }
                ps.setInt(9, (Integer) l[8]);
            }

            @Override
            public int getBatchSize() {
                return lines.size();
            }
        });

        BigDecimal totalGross = BigDecimal.ZERO;
        BigDecimal totalNet = BigDecimal.ZERO;
        int warningCount = batchWarnings.size();
        for (Row r : rows) {
            totalGross = totalGross.add(r.result().gross());
            totalNet = totalNet.add(r.result().net());
            warningCount += r.warnings().size();
        }
        warningCount += problems.size();

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("payslips", rows.size());
        summary.put("warnings", warningCount);
        summary.put("errors", problems.size());
        summary.put("skippedWithoutContract", skipped.size());
        summary.put("totalGross", totalGross);
        summary.put("totalNet", totalNet);
        summary.put("batchWarnings", batchWarnings);
        summary.put("skippedEmployeeIds", skipped);
        List<Map<String, String>> errorList = new ArrayList<>();
        problems.forEach(p -> errorList.add(Map.of("employeeId", p.employeeId().toString(), "reason", p.reason())));
        summary.put("errorList", errorList);
        summary.put(PayrollResultGuard.FINGERPRINT_KEY, fingerprint);
        periodService.completeCalculation(YearMonth.from(period.getPeriodMonth()), json(summary));
        return new Result(rows.size(), warningCount, problems.size(), skipped.size(), totalGross, totalNet);
    }

    private static List<Map<String, Object>> segmentSnapshot(Row r) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (int i = 0; i < r.periods().size(); i++) {
            SalaryPeriod p = r.periods().get(i);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("from", p.from().toString());
            m.put("to", p.to().toString());
            m.put("baseSalary", p.terms().baseSalary());
            m.put("lunchAllowance", p.terms().lunchAllowance());
            m.put("otherAllowance", p.terms().otherAllowance());
            m.put("insuranceSalary", p.terms().insuranceSalary());
            m.put("contractType", p.terms().contractType() == null ? null : p.terms().contractType().name());
            m.put("paidDays", r.periodPaid().get(i));
            out.add(m);
        }
        return out;
    }

    private static List<Map<String, Object>> inputSnapshot(Row r) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (var in : r.inputs()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", in.getId().toString());
            m.put("code", in.getCode().name());
            m.put("amount", in.getAmount());
            m.put("quantity", in.getQuantity());
            m.put("reason", in.getReason());
            out.add(m);
        }
        return out;
    }

    private static PayslipLineGroup groupOf(String code) {
        return switch (code) {
            case "BASIC", "ALLOWANCE_LUNCH", "ALLOWANCE_OTHER", "PERFORMANCE" -> PayslipLineGroup.INCOME_A;
            case "OT_NORMAL", "OT_WEEKLY_OFF", "OT_HOLIDAY", "OT_NIGHT_NORMAL", "OT_NIGHT_WEEKLY_OFF",
                 "OT_NIGHT_HOLIDAY", "BONUS" -> PayslipLineGroup.INCOME_B;
            case "ADJUST" -> PayslipLineGroup.ADJUST;
            case "SI_EMP", "UI_EMP", "PIT" -> PayslipLineGroup.DEDUCTION;
            default -> PayslipLineGroup.INFO;
        };
    }

    private static String nameOf(String code) {
        return switch (code) {
            case "BASIC" -> "Lương cơ bản";
            case "ALLOWANCE_LUNCH" -> "Phụ cấp ăn trưa";
            case "ALLOWANCE_OTHER" -> "Phụ cấp khác";
            case "PERFORMANCE" -> "Lương hiệu suất";
            case "OT_NORMAL" -> "Làm thêm ngày thường";
            case "OT_WEEKLY_OFF" -> "Làm thêm ngày nghỉ tuần";
            case "OT_HOLIDAY" -> "Làm thêm ngày lễ";
            case "OT_NIGHT_NORMAL" -> "Làm thêm ban đêm ngày thường";
            case "OT_NIGHT_WEEKLY_OFF" -> "Làm thêm ban đêm ngày nghỉ tuần";
            case "OT_NIGHT_HOLIDAY" -> "Làm thêm ban đêm ngày lễ";
            case "BONUS" -> "Thưởng";
            case "ADJUST" -> "Điều chỉnh kỳ trước";
            case "SI_EMP" -> "BHXH, BHYT người lao động";
            case "UI_EMP" -> "BHTN người lao động";
            case "PIT" -> "Thuế TNCN";
            case "EXEMPT_NOTE" -> "Không khấu trừ";
            default -> code;
        };
    }

    private static String truncate(String text) {
        return text == null || text.length() <= 500 ? text : text.substring(0, 500);
    }

    private String json(Object value) {
        return jsonMapper.writeValueAsString(value);
    }

    // ===== đọc theo lô (truy vấn đọc, không sửa module khác) =====

    // Người có hợp đồng hiệu lực ít nhất một ngày trong khoảng.
    private Set<UUID> employeesWithContract(LocalDate from, LocalDate to) {
        return new HashSet<>(jdbc.queryForList("""
                select distinct employee_id from employment_contracts
                where start_date <= ? and (end_date is null or end_date >= ?)
                """, UUID.class, to, from));
    }

    private List<UUID> employeesWithPaidDays(LocalDate from, LocalDate to) {
        return jdbc.queryForList("""
                select distinct employee_id from timesheet_days
                where work_date between ? and ? and paid_units > 0
                """, UUID.class, from, to);
    }

    private Map<UUID, Integer> dependentsOf(List<UUID> ids) {
        Map<UUID, Integer> result = new HashMap<>();
        NamedParameterJdbcTemplate named = new NamedParameterJdbcTemplate(jdbc);
        for (List<UUID> chunk : chunks(ids)) {
            named.query("select employee_id, tax_dependents from employee_sensitive_info where employee_id in (:ids)",
                    new MapSqlParameterSource("ids", chunk),
                    rs -> {
                        result.put(rs.getObject("employee_id", UUID.class), rs.getInt("tax_dependents"));
                    });
        }
        return result;
    }

    private Map<UUID, String> officeRegions(Set<UUID> officeIds) {
        Map<UUID, String> result = new HashMap<>();
        if (officeIds.isEmpty()) {
            return result;
        }
        new NamedParameterJdbcTemplate(jdbc).query(
                "select id, min_wage_region from offices where id in (:ids) and min_wage_region is not null",
                new MapSqlParameterSource("ids", officeIds),
                rs -> {
                    result.put(rs.getObject("id", UUID.class), rs.getString("min_wage_region"));
                });
        return result;
    }

    private static <T> List<List<T>> chunks(List<T> list) {
        List<List<T>> out = new ArrayList<>();
        for (int i = 0; i < list.size(); i += CHUNK) {
            out.add(list.subList(i, Math.min(list.size(), i + CHUNK)));
        }
        return out;
    }

    // ===== quyền =====

    private void requireCompanyWideManage() {
        if (!currentUserProvider.hasPermission(MANAGE_PERMISSION)) {
            currentUserProvider.require();
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        if (dataScopeService.visibleEmployeeIds(MANAGE_PERMISSION).isPresent()) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }
}
