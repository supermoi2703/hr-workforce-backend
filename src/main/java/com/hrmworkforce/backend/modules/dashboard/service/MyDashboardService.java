package com.hrmworkforce.backend.modules.dashboard.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.approval.service.ApprovalQueryService;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.LeaveBalance;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.MyDashboard;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.MyProject;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.TodayAttendance;
import com.hrmworkforce.backend.modules.dashboard.spi.PayrollSource;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveBalanceResponse;
import com.hrmworkforce.backend.modules.leave.service.LeaveBalanceService;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.project.dto.AllocationView;
import com.hrmworkforce.backend.modules.project.dto.ProjectSummary;
import com.hrmworkforce.backend.modules.project.service.AllocationQueryService;
import com.hrmworkforce.backend.modules.project.service.ProjectQueryService;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.TimesheetDayResponse;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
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
    private final Clock clock;

    public MyDashboard dashboard() {
        long pending = approvalQueryService.mine(ApprovalStatus.PENDING, null, PageRequest.of(0, 1))
                .getTotalElements();
        Optional<EmployeeSummary> me = currentUserProvider.employeeId().flatMap(employeeQueryService::findById);
        if (me.isEmpty()) {
            return new MyDashboard(pending, null, List.of(), 0, null, null);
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
                new LeaveBalance(balance.year(), balance.annualDays(), balance.used(), balance.available()),
                mine, mine.stream().mapToInt(MyProject::percent).sum(), today(employee.id(), today),
                payrollSource.latestPayslip(employee.id()).orElse(null));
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
