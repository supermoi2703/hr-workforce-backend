package com.hrmworkforce.backend.modules.dashboard.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.approval.service.ApprovalQueryService;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.LeaveBalance;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.MyDashboard;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.MyProject;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.MyWeek;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.TodayAttendance;
import com.hrmworkforce.backend.modules.dashboard.spi.PayrollSource;
import com.hrmworkforce.backend.modules.dashboard.spi.WorklogSource;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveBalanceResponse;
import com.hrmworkforce.backend.modules.leave.service.LeaveBalanceService;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.project.dto.AllocationView;
import com.hrmworkforce.backend.modules.project.dto.ProjectSummary;
import com.hrmworkforce.backend.modules.project.service.AllocationQueryService;
import com.hrmworkforce.backend.modules.project.service.CapacityCalculator;
import com.hrmworkforce.backend.modules.project.service.CapacityCalculator.PersonDays;
import com.hrmworkforce.backend.modules.project.service.CapacityService;
import com.hrmworkforce.backend.modules.project.service.ProjectQueryService;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.TimesheetDayResponse;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Khối Của tôi (3.6): mọi người đăng nhập; phần cần hồ sơ nhân viên để trống nếu tài khoản chưa gắn hồ sơ. */
@Slf4j
@Service
@RequiredArgsConstructor
public class MyDashboardService {

    private final CurrentUserProvider currentUserProvider;
    private final EmployeeQueryService employeeQueryService;
    private final ApprovalQueryService approvalQueryService;
    private final LeaveBalanceService leaveBalanceService;
    private final AllocationQueryService allocationQueryService;
    private final ProjectQueryService projectQueryService;
    private final TimesheetService timesheetService;
    private final PayrollSource payrollSource;
    private final ResourceDashboardService resourceDashboardService;
    private final WorklogSource worklogSource;
    private final CapacityService capacityService;
    private final Clock clock;

    public MyDashboard dashboard() {
        long pending = approvalQueryService.mine(ApprovalStatus.PENDING, null, PageRequest.of(0, 1))
                .getTotalElements();
        Optional<EmployeeSummary> me = currentUserProvider.employeeId().flatMap(employeeQueryService::findById);
        if (me.isEmpty()) {
            return new MyDashboard(pending, null, List.of(), 0, null, null, List.of());
        }
        EmployeeSummary employee = me.get();
        LocalDate today = LocalDate.now(clock.withZone(OrgConstants.BUSINESS_ZONE));

        LeaveBalanceResponse balance = leaveBalanceService.balanceOf(employee, today.getYear());
        List<AllocationView> allocations = allocationQueryService.allocationsOf(employee.id(), today, today);
        Map<UUID, ProjectSummary> projects = projectQueryService.findAll(allocations.stream()
                        .map(AllocationView::projectId).distinct().toList()).stream()
                .collect(Collectors.toMap(ProjectSummary::id, Function.identity()));
        List<MyProject> mine = allocations.stream()
                .sorted(Comparator.comparingInt(AllocationView::percent).reversed())
                .map(view -> new MyProject(view.projectId(), view.projectCode(),
                        Optional.ofNullable(projects.get(view.projectId())).map(ProjectSummary::name).orElse(null),
                        view.role(), view.percent()))
                .toList();
        return new MyDashboard(pending,
                new LeaveBalance(balance.year(), balance.annualDays(), balance.accrued(), balance.used(),
                        balance.held(), balance.available()),
                mine, mine.stream().mapToInt(MyProject::percent).sum(), today(employee.id(), today),
                payrollSource.latestPayslip(employee.id()).orElse(null), weeks(employee, today));
    }

    /** Số tuần tính từ tuần này (kể cả tuần này) cho phần kế hoạch của biểu đồ tải theo tuần. */
    static final int PLAN_WEEKS = 8;

    /**
     * Tải theo tuần: {@link UtilizationCalculator#ACTUAL_WEEKS} tuần đã qua theo giờ log, rồi {@link #PLAN_WEEKS} tuần từ
     * tuần này theo kế hoạch (cùng cách tính với khối Nguồn lực, chỉ cho một người).
     */
    private List<MyWeek> weeks(EmployeeSummary me, LocalDate today) {
        LocalDate monday = CapacityCalculator.mondayOf(today);
        List<MyWeek> result = new ArrayList<>();

        LocalDate pastStart = monday.minusWeeks(UtilizationCalculator.ACTUAL_WEEKS);
        PersonDays past = capacityService.availability(List.of(me), pastStart, monday.minusDays(1)).get(me.id());
        for (LocalDate week = pastStart; week.isBefore(monday); week = week.plusWeeks(1)) {
            LocalDate start = week;
            int capacity = past == null ? 0 : past.minutes().subMap(start, true, start.plusDays(6), true).entrySet()
                    .stream()
                    .filter(day -> HrDashboardService.employedOn(me, day.getKey()))
                    .mapToInt(Map.Entry::getValue)
                    .sum();
            Integer actual = capacity <= 0 ? null : worklogSource.loggedMinutes(List.of(me.id()), start, start.plusDays(6))
                    .map(minutes -> UtilizationCalculator.actualPercent(minutes.getOrDefault(me.id(), 0), capacity))
                    .orElse(null);
            result.add(new MyWeek(start, null, actual));
        }

        ResourceDashboardService.Snapshot plan = resourceDashboardService.compute(List.of(me), monday,
                monday.plusWeeks(PLAN_WEEKS).minusDays(1));
        List<Integer> planned = plan.rows().isEmpty() ? List.of() : plan.rows().getFirst().load().weeks();
        for (int i = 0; i < PLAN_WEEKS; i++) {
            result.add(new MyWeek(monday.plusWeeks(i), i < planned.size() ? planned.get(i) : null, null));
        }
        return result;
    }

    /** Bảng công hôm nay của chính mình; không đọc được (chưa có lịch, không phải ngày làm việc...) thì null. */
    private TodayAttendance today(UUID employeeId, LocalDate today) {
        try {
            return timesheetService.of(employeeId, today, today).days().stream()
                    .filter(day -> day.workDate().equals(today))
                    .findFirst()
                    .filter(day -> day.status() != null)
                    .map(MyDashboardService::attendance)
                    .orElse(null);
        } catch (BusinessException e) {
            log.debug("Dashboard: no timesheet today for {}: {}", employeeId, e.getMessage());
            return null;
        }
    }

    private static TodayAttendance attendance(TimesheetDayResponse day) {
        return new TodayAttendance(day.status().name(), day.firstIn(), day.lastOut(), day.lateMinutes());
    }
}
