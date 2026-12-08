package com.hrmworkforce.backend.modules.dashboard.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.approval.service.ApprovalQueryService;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.AwayDay;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.AwayKind;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.AwayPerson;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.PersonUtilization;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.TeamDashboard;
import com.hrmworkforce.backend.modules.dashboard.spi.TimesheetSource;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveDay;
import com.hrmworkforce.backend.modules.leave.enums.LeavePart;
import com.hrmworkforce.backend.modules.leave.service.LeaveQueryService;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.project.service.CapacityCalculator;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Khối Đội (3.6): cho người có cấp dưới trên sơ đồ tổ chức (trưởng team, trưởng phòng, giám đốc), dù role là gì. Đội =
 * mọi cấp dưới, không gồm chính mình, chưa nghỉ việc.
 */
@Service
@RequiredArgsConstructor
public class TeamDashboardService {

    /** Utilization của đội tính cho 4 tuần, từ thứ Hai tuần này. */
    static final int PLAN_WEEKS = 4;

    private final CurrentUserProvider currentUserProvider;
    private final OrgQueryService orgQueryService;
    private final DashboardPeople dashboardPeople;
    private final ApprovalQueryService approvalQueryService;
    private final LeaveQueryService leaveQueryService;
    private final ResourceDashboardService resourceDashboardService;
    private final TimesheetSource timesheetSource;
    private final Clock clock;

    public boolean available() {
        return !subordinates().isEmpty();
    }

    public TeamDashboard dashboard() {
        Set<UUID> ids = subordinates();
        if (ids.isEmpty()) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        List<EmployeeSummary> team = dashboardPeople.resolve(Optional.of(ids), null, null,
                e -> e.status() != EmployeeStatus.TERMINATED);
        LocalDate today = LocalDate.now(clock.withZone(OrgConstants.BUSINESS_ZONE));
        LocalDate monday = CapacityCalculator.mondayOf(today);
        LocalDate sunday = monday.plusDays(6);
        List<UUID> teamIds = team.stream().map(EmployeeSummary::id).toList();

        Map<UUID, Map<LocalDate, LeaveDay>> leave = leaveQueryService.approvedLeaveDays(teamIds, monday, sunday);
        Map<UUID, Map<LocalDate, LeavePart>> remote = leaveQueryService.approvedRemoteDays(teamIds, monday, sunday);
        // Cả đội đều hiện trên khối (danh sách đội, người vắng): ký ảnh một lần cho cả đội
        DashboardPeople.Refs refs = dashboardPeople.refs(team).withAvatars(teamIds);
        List<AwayPerson> away = new ArrayList<>();
        for (EmployeeSummary person : team) {
            List<AwayDay> days = new ArrayList<>();
            leave.getOrDefault(person.id(), Map.of()).values()
                    .forEach(day -> days.add(new AwayDay(day.day(), AwayKind.LEAVE, day.part())));
            remote.getOrDefault(person.id(), Map.of())
                    .forEach((day, part) -> days.add(new AwayDay(day, AwayKind.REMOTE, part)));
            if (!days.isEmpty()) {
                days.sort(Comparator.comparing(AwayDay::date).thenComparing(AwayDay::kind));
                away.add(new AwayPerson(refs.person(person), days));
            }
        }

        List<EmployeeSummary> working = team.stream().filter(e -> e.status() == EmployeeStatus.ACTIVE).toList();
        ResourceDashboardService.Snapshot plan = resourceDashboardService.compute(working, monday,
                monday.plusWeeks(PLAN_WEEKS).minusDays(1));
        // Người đỏ, vàng lên đầu (cần xử lý trước), rồi theo % kế hoạch.
        List<PersonUtilization> members = plan.peopleWithAvatars().stream()
                .sorted(Comparator.comparing(PersonUtilization::zone).reversed()
                        .thenComparing(Comparator.comparingInt(PersonUtilization::plannedPercent).reversed())
                        .thenComparing(member -> member.person().fullName()))
                .toList();
        long pending = approvalQueryService.inbox(null, PageRequest.of(0, 1)).getTotalElements();
        return new TeamDashboard(team.size(), pending, monday, away, plan.plannedPercent(), members,
                timesheetSource.lateness(teamIds, today.withDayOfMonth(1), today).orElse(null));
    }

    private Set<UUID> subordinates() {
        return currentUserProvider.employeeId().map(me -> orgQueryService.subordinatesOf(me, false))
                .orElse(Set.of());
    }
}
