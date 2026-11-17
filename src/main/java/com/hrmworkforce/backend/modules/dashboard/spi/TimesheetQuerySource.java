package com.hrmworkforce.backend.modules.dashboard.spi;

import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;
import com.hrmworkforce.backend.modules.calendar.service.OfficeCalendarService;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.AttendanceToday;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.MissingOutPending;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.TeamLateness;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveDay;
import com.hrmworkforce.backend.modules.leave.service.LeaveQueryService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * {@link TimesheetSource} đọc các dòng bảng công đã lưu qua {@link TimesheetQueryService} (không tính lại). Mỗi lần chấm
 * đều tính lại bảng công ngày đó, nên ngày có đi làm luôn có dòng; ngày không có dòng là ngày không ai chấm.
 */
@Component
@RequiredArgsConstructor
class TimesheetQuerySource implements TimesheetSource {

    private final TimesheetQueryService timesheetQueryService;
    private final OfficeCalendarService calendarService;
    private final LeaveQueryService leaveQueryService;
    private final Clock clock;

    @Override
    public Optional<TeamLateness> lateness(Collection<UUID> employeeIds, LocalDate from, LocalDate to) {
        if (employeeIds.isEmpty()) {
            return Optional.empty();
        }
        return TimesheetRates.lateness(from, timesheetQueryService.daysOf(employeeIds, from, to));
    }

    @Override
    public MissingOutPending missingOutPending(Collection<UUID> employeeIds, LocalDate from, LocalDate to) {
        if (employeeIds.isEmpty()) {
            return new MissingOutPending(0, 0);
        }
        return TimesheetRates.missingOut(YearMonth.from(to), timesheetQueryService.daysOf(employeeIds, from, to));
    }

    @Override
    public Optional<AttendanceToday> attendanceToday(Collection<EmployeeSummary> people, LocalDate day) {
        if (people.isEmpty()) {
            return Optional.empty();
        }
        Map<UUID, Map<LocalDate, LeaveDay>> leave = leaveQueryService.approvedLeaveDays(
                people.stream().map(EmployeeSummary::id).toList(), day, day);
        Map<UUID, Boolean> workingByOffice = new HashMap<>();
        Set<UUID> expected = new HashSet<>();
        int onLeave = 0;
        for (EmployeeSummary person : people) {
            boolean working = workingByOffice.computeIfAbsent(person.officeId(), office -> {
                WorkSchedule schedule = calendarService.schedulesOf(office, day, day).get(day);
                return schedule != null && schedule.isWorkingDay();
            });
            if (!working) {
                continue;
            }
            LeaveDay off = leave.getOrDefault(person.id(), Map.of()).get(day);
            // Nghỉ dài hạn không có đơn nghỉ từng ngày nên xét theo trạng thái hồ sơ (cùng cách CapacityService).
            if (person.status() == EmployeeStatus.ON_LEAVE || (off != null && off.fullDay())) {
                onLeave++;
            } else {
                expected.add(person.id());
            }
        }
        if (expected.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(TimesheetRates.attendance(clock.instant(), expected, onLeave,
                timesheetQueryService.daysOf(expected, day, day), day));
    }
}
