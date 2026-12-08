package com.hrmworkforce.backend.modules.dashboard.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.common.security.DataScope;
import com.hrmworkforce.backend.modules.contract.dto.ContractSummary;
import com.hrmworkforce.backend.modules.contract.service.ContractQueryService;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.ContractsExpiring;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.DepartmentCount;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.ExpiringContract;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.HrDashboard;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.MissingOutPending;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.MonthAmount;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.MonthPoint;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.WeekCount;
import com.hrmworkforce.backend.modules.dashboard.spi.PayrollSource;
import com.hrmworkforce.backend.modules.dashboard.spi.TimesheetSource;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.project.service.CapacityCalculator;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Khối HR (3.6): cho người có {@code employee:read} phạm vi văn phòng hoặc cả công ty (HR văn phòng, HR toàn công ty,
 * Admin). Số người tính theo ngày vào / ngày nghỉ trên hồ sơ, nên đếm lại được cho mọi tháng đã qua.
 */
@Service
@RequiredArgsConstructor
public class HrDashboardService {

    static final int MONTHS = 12;
    static final int CONTRACT_DAYS = 60;
    /** Quyền quyết ngày thiếu giờ ra (module timesheet; {@code PermissionCodes} chưa có hằng này). */
    static final String ATTENDANCE_MANAGE = "attendance:manage";
    private static final int CONTRACT_ITEMS = 10;

    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUserProvider;
    private final DashboardPeople dashboardPeople;
    private final ContractQueryService contractQueryService;
    private final TimesheetSource timesheetSource;
    private final PayrollSource payrollSource;
    private final Clock clock;

    public boolean available() {
        return dataScopeService.scopeOf(PermissionCodes.EMPLOYEE_READ)
                .filter(scope -> scope == DataScope.OFFICE || scope == DataScope.ALL)
                .isPresent();
    }

    public HrDashboard dashboard(UUID officeId, UUID departmentId) {
        if (!available()) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        LocalDate today = LocalDate.now(clock.withZone(OrgConstants.BUSINESS_ZONE));
        // Gồm cả người đã nghỉ việc: cần để đếm người nghỉ và số người của các tháng trước.
        List<EmployeeSummary> everyone = dashboardPeople.resolve(
                dataScopeService.visibleEmployeeIds(PermissionCodes.EMPLOYEE_READ), officeId, departmentId, e -> true);
        List<EmployeeSummary> current = everyone.stream().filter(e -> employedOn(e, today)).toList();
        DashboardPeople.Refs refs = dashboardPeople.refs(everyone);

        YearMonth thisMonth = YearMonth.from(today);
        YearMonth firstMonth = thisMonth.minusMonths(MONTHS - 1);
        List<MonthPoint> months = new ArrayList<>();
        for (YearMonth month = firstMonth; !month.isAfter(thisMonth); month = month.plusMonths(1)) {
            YearMonth m = month;
            LocalDate end = m.equals(thisMonth) ? today : m.atEndOfMonth();
            months.add(new MonthPoint(m.toString(),
                    (int) everyone.stream().filter(e -> happened(e.hireDate(), m, end)).count(),
                    (int) everyone.stream().filter(e -> happened(e.terminationDate(), m, end)).count(),
                    (int) everyone.stream().filter(e -> employedOn(e, end)).count()));
        }
        int hires = months.stream().mapToInt(MonthPoint::hires).sum();
        int terminations = months.stream().mapToInt(MonthPoint::terminations).sum();
        long startCount = everyone.stream().filter(e -> employedOn(e, firstMonth.atDay(1).minusDays(1))).count();
        BigDecimal average = BigDecimal.valueOf(startCount + current.size()).divide(BigDecimal.TWO, 2,
                RoundingMode.HALF_UP);
        BigDecimal turnover = average.signum() == 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(terminations * 100L).divide(average, 1, RoundingMode.HALF_UP);

        List<DepartmentCount> departments = current.stream()
                .collect(Collectors.groupingBy(e -> Optional.ofNullable(e.departmentId()), Collectors.counting()))
                .entrySet().stream()
                .map(entry -> new DepartmentCount(entry.getKey().map(refs::department).orElse(null),
                        entry.getValue().intValue()))
                .sorted(Comparator.comparingInt(DepartmentCount::headcount).reversed()
                        .thenComparing(count -> count.department() == null ? "" : count.department().name()))
                .toList();
        int onboarding = (int) everyone.stream().filter(e -> e.status() == EmployeeStatus.ONBOARDING).count();
        // Quỹ các tháng trước gồm cả người đã nghỉ sau đó: họ vẫn có phiếu của những tháng đó.
        List<UUID> payrollIds = everyone.stream().map(EmployeeSummary::id).toList();
        List<MonthAmount> payroll = payrollSource.monthlyFund(payrollIds, firstMonth, thisMonth).orElse(null);
        return new HrDashboard(current.size(), onboarding, hires, terminations, turnover, months, departments,
                contracts(everyone, refs, today),
                timesheetSource.attendanceToday(current, today).orElse(null), missingOut(everyone, today), payroll,
                HeadcountMix.byEmploymentType(current), HeadcountMix.byTenure(current, today),
                HeadcountMix.byLevel(current), HeadcountMix.byOffice(current, refs.offices()));
    }

    /**
     * Null khi không có quyền {@value #ATTENDANCE_MANAGE} (quyết ngày thiếu giờ ra). Tính cả người đã nghỉ trong khối:
     * ngày thiếu giờ ra của họ vẫn phải quyết trước khi chốt công.
     */
    private MissingOutPending missingOut(List<EmployeeSummary> people, LocalDate today) {
        if (!currentUserProvider.hasPermission(ATTENDANCE_MANAGE)) {
            return null;
        }
        Optional<Set<UUID>> visible = dataScopeService.visibleEmployeeIds(ATTENDANCE_MANAGE);
        List<UUID> ids = people.stream().map(EmployeeSummary::id)
                .filter(id -> visible.map(scope -> scope.contains(id)).orElse(true))
                .toList();
        return timesheetSource.missingOutPending(ids, today.minusMonths(1).withDayOfMonth(1), today);
    }

    /** Null khi không có quyền xem hợp đồng; lọc theo phạm vi {@code contract:read} và bộ lọc của khối. */
    private ContractsExpiring contracts(List<EmployeeSummary> people, DashboardPeople.Refs refs, LocalDate today) {
        if (!currentUserProvider.hasPermission(PermissionCodes.CONTRACT_READ)) {
            return null;
        }
        Optional<Set<UUID>> visible = dataScopeService.visibleEmployeeIds(PermissionCodes.CONTRACT_READ);
        Map<UUID, EmployeeSummary> byId = people.stream()
                .collect(Collectors.toMap(EmployeeSummary::id, Function.identity()));
        List<ContractSummary> expiring = contractQueryService.expiringBetween(today, today.plusDays(CONTRACT_DAYS))
                .stream()
                .filter(contract -> byId.containsKey(contract.employeeId()))
                .filter(contract -> visible.map(ids -> ids.contains(contract.employeeId())).orElse(true))
                .sorted(Comparator.comparing(ContractSummary::endDate))
                .toList();
        List<WeekCount> weeks = new ArrayList<>();
        LocalDate last = today.plusDays(CONTRACT_DAYS);
        for (LocalDate week = CapacityCalculator.mondayOf(today); !week.isAfter(last); week = week.plusWeeks(1)) {
            LocalDate monday = week;
            weeks.add(new WeekCount(monday, (int) expiring.stream()
                    .filter(c -> !c.endDate().isBefore(monday) && !c.endDate().isAfter(monday.plusDays(6))).count()));
        }
        int within30 = (int) expiring.stream().filter(c -> !c.endDate().isAfter(today.plusDays(30))).count();
        List<ContractSummary> listed = expiring.stream().limit(CONTRACT_ITEMS).toList();
        // Ảnh chỉ cho người trong danh sách trả về (refs là cả phạm vi, kể cả người đã nghỉ)
        DashboardPeople.Refs shown = refs.withAvatars(listed.stream().map(ContractSummary::employeeId).distinct().toList());
        List<ExpiringContract> items = listed.stream()
                .map(c -> new ExpiringContract(shown.person(byId.get(c.employeeId())), c.contractNumber(),
                        c.type().name(), c.endDate()))
                .toList();
        return new ContractsExpiring(within30, expiring.size(), items, weeks);
    }

    /** Đang trong công ty ngày {@code day}: đã tới ngày vào, chưa tới ngày nghỉ (ngày nghỉ là ngày làm cuối). */
    static boolean employedOn(EmployeeSummary e, LocalDate day) {
        return e.hireDate() != null && !e.hireDate().isAfter(day)
                && (e.terminationDate() == null || !e.terminationDate().isBefore(day));
    }

    /** Ngày nằm trong tháng và không sau {@code end} (tháng này: hôm nay), tức đã xảy ra. */
    private static boolean happened(LocalDate date, YearMonth month, LocalDate end) {
        return date != null && YearMonth.from(date).equals(month) && !date.isAfter(end);
    }
}
