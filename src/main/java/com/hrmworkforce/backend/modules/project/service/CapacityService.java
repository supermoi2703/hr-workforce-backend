package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.calendar.service.OfficeCalendarService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveDay;
import com.hrmworkforce.backend.modules.leave.service.LeaveQueryService;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.CapacityResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.PersonCapacity;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.SprintPersonCapacity;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.WeekCell;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.entity.Sprint;
import com.hrmworkforce.backend.modules.project.entity.Task;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.project.repository.TaskRepository;
import com.hrmworkforce.backend.modules.project.service.CapacityCalculator.PersonDays;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/*
 Đọc lịch văn phòng và đơn nghỉ đã duyệt rồi gọi CapacityCalculator. Đây là chỗ khác Jira: năng lực lấy từ dữ liệu nhân sự,
 không nhập tay.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CapacityService {

    private static final int DEFAULT_WEEKS = 6;
    private static final int MAX_WEEKS = 12;

    private final OfficeCalendarService calendarService;
    private final LeaveQueryService leaveQueryService;
    private final ProjectMemberRepository memberRepository;
    private final TaskRepository taskRepository;
    private final ProjectAccessService access;
    private final ProjectPeople people;
    private final Clock clock;

    public Map<UUID, PersonDays> availability(Collection<EmployeeSummary> employees, LocalDate from, LocalDate to) {
        if (employees.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Map<LocalDate, LeaveDay>> leave = leaveQueryService.approvedLeaveDays(
                employees.stream().map(EmployeeSummary::id).toList(), from, to);
        Map<UUID, Set<LocalDate>> workingByOffice = new HashMap<>();
        Map<UUID, PersonDays> result = new HashMap<>();
        for (EmployeeSummary employee : employees) {
            Set<LocalDate> working = workingByOffice.computeIfAbsent(employee.officeId(), office ->
                    calendarService.schedulesOf(office, from, to).entrySet().stream()
                            .filter(e -> e.getValue().isWorkingDay())
                            .map(Map.Entry::getKey).collect(Collectors.toSet()));
            result.put(employee.id(), CapacityCalculator.personDays(working, leave.getOrDefault(employee.id(), Map.of())));
        }
        return result;
    }

    public CapacityResponse projectCapacity(UUID projectId, LocalDate from, Integer weeks) {
        Project project = access.load(projectId);
        access.require(project, ProjectAction.VIEW_PROJECT);
        LocalDate today = LocalDate.now(clock);
        LocalDate start = CapacityCalculator.mondayOf(from == null ? today : from);
        int count = Math.clamp(weeks == null ? DEFAULT_WEEKS : weeks, 1, MAX_WEEKS);
        List<ProjectMember> members = workers(projectId);
        List<EmployeeSummary> employees = people.summaries(members.stream().map(ProjectMember::getEmployeeId).toList());
        Map<UUID, Integer> percents = members.stream()
                .collect(Collectors.toMap(ProjectMember::getEmployeeId, ProjectMember::getAllocationPercent));
        Map<UUID, PersonDays> days = availability(employees, start, start.plusWeeks(count).minusDays(1));
        Map<UUID, List<Task>> open = openByPerson(employees);
        List<LocalDate> starts = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            starts.add(start.plusWeeks(i));
        }
        List<PersonCapacity> rows = employees.stream().sorted(Comparator.comparing(EmployeeSummary::fullName)).map(e -> {
            PersonDays personDays = days.get(e.id());
            List<Task> tasks = open.getOrDefault(e.id(), List.of());
            List<WeekCell> cells = starts.stream().map(week -> {
                int capacity = personDays.capacity(week, week.plusDays(6));
                int load = tasks.stream().filter(t -> CapacityCalculator.countsInWeek(t.getDueDate(), today, week))
                        .mapToInt(Task::remaining).sum();
                int leaveDays = personDays.leaveBetween(week, week.plusDays(6)).size();
                return new WeekCell(week, capacity, load, leaveDays, CapacityCalculator.flags(capacity, load, leaveDays));
            }).toList();
            return new PersonCapacity(ProjectPeople.toPerson(e), percents.getOrDefault(e.id(), 0), cells);
        }).toList();
        return new CapacityResponse(starts, rows);
    }

    // Giờ năng lực của cả sprint so với giờ đã nhận trong sprint: dùng khi lập kế hoạch.
    public List<SprintPersonCapacity> sprintCapacity(Sprint sprint) {
        List<EmployeeSummary> employees = people.summaries(workers(sprint.getProjectId()).stream()
                .map(ProjectMember::getEmployeeId).toList());
        Map<UUID, PersonDays> days = availability(employees, sprint.getStartDate(), sprint.getEndDate());
        Map<UUID, Integer> assigned = taskRepository.findBySprintId(sprint.getId()).stream()
                .filter(t -> t.getStatus().isOpen() && t.getAssigneeEmployeeId() != null)
                .collect(Collectors.groupingBy(Task::getAssigneeEmployeeId, Collectors.summingInt(Task::remaining)));
        return employees.stream().sorted(Comparator.comparing(EmployeeSummary::fullName)).map(e -> {
            PersonDays d = days.get(e.id());
            int capacity = d.capacity(sprint.getStartDate(), sprint.getEndDate());
            int load = assigned.getOrDefault(e.id(), 0);
            return new SprintPersonCapacity(ProjectPeople.toPerson(e), capacity, load,
                    d.leaveBetween(sprint.getStartDate(), sprint.getEndDate()).size(), load > capacity);
        }).toList();
    }

    public Map<UUID, List<Task>> openByPerson(Collection<EmployeeSummary> employees) {
        if (employees.isEmpty()) {
            return Map.of();
        }
        return taskRepository.openAssignedTo(employees.stream().map(EmployeeSummary::id).toList()).stream()
                .collect(Collectors.groupingBy(Task::getAssigneeEmployeeId));
    }

    private List<ProjectMember> workers(UUID projectId) {
        return memberRepository.findByProjectIdAndLeftOnIsNull(projectId).stream()
                .filter(m -> m.getRole() != ProjectRole.VIEWER).toList();
    }
}
