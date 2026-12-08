package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.CapacityResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Person;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.PersonCapacity;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.SprintPersonCapacity;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.WeekCell;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.entity.Sprint;
import com.hrmworkforce.backend.modules.project.entity.Task;
import com.hrmworkforce.backend.modules.project.enums.CapacityFlag;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.WorkloadZone;
import com.hrmworkforce.backend.modules.project.repository.TaskRepository;
import com.hrmworkforce.backend.modules.project.service.CapacityCalculator.PersonDays;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.WorkloadWeek;
import com.hrmworkforce.backend.modules.project.service.WorkloadService.PersonWorkload;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/*
 Năng lực và tải của người trong dự án: lưới theo tuần và năng lực sprint. Năng lực lấy từ lịch văn phòng và đơn nghỉ
 (không nhập tay), tải lấy từ giờ task rải theo ngày (WorkloadService, README mục 7.2), không còn % phân bổ.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CapacityService {

    private static final int DEFAULT_WEEKS = 6;
    private static final int MAX_WEEKS = 12;
    private static final double IDLE_RATIO = 0.2;

    private final AvailabilityReader availabilityReader;
    private final WorkloadService workloadService;
    private final TaskRepository taskRepository;
    private final ProjectWorkAccess access;
    private final ProjectPeople people;
    private final Clock clock;

    /** Năng lực theo ngày (8 giờ một ngày đủ), không kiểm tra quyền: module gọi tự lọc người. */
    public Map<UUID, PersonDays> availability(Collection<EmployeeSummary> employees, LocalDate from, LocalDate to) {
        return availabilityReader.availability(employees, from, to, CapacityCalculator.DAY_MINUTES);
    }

    /**
     * Lưới tuần của người làm trong dự án: năng lực, tải trên mọi dự án, vùng. Cờ: {@code OVERLOADED} khi tuần không xanh,
     * {@code ON_LEAVE} khi có ngày nghỉ, {@code IDLE} khi tải dưới 20% năng lực, {@code NOT_PLANNED} cho tuần sau hạn xa
     * nhất của các việc đã lên lịch (không biết người đó rảnh hay chưa được xếp việc, nên không ghi "rảnh").
     */
    public CapacityResponse projectCapacity(UUID projectId, LocalDate from, Integer weeks) {
        Project project = access.load(projectId);
        access.require(project, ProjectAction.VIEW_ALLOCATION);
        LocalDate today = LocalDate.now(clock);
        LocalDate start = CapacityCalculator.mondayOf(from == null ? today : from);
        int count = Math.clamp(weeks == null ? DEFAULT_WEEKS : weeks, 1, MAX_WEEKS);
        LocalDate end = start.plusWeeks(count).minusDays(1);
        List<EmployeeSummary> employees = people.summaries(access.workers(projectId).stream()
                .map(ProjectMember::getEmployeeId).distinct().toList());
        Map<UUID, PersonWorkload> loads = workloadService.workload(employees, start, end);
        Map<UUID, Person> persons = people.persons(employees);
        List<LocalDate> starts = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            starts.add(start.plusWeeks(i));
        }
        List<PersonCapacity> rows = employees.stream().sorted(Comparator.comparing(EmployeeSummary::fullName)).map(e -> {
            PersonWorkload load = loads.get(e.id());
            LocalDate lastPlanned = load.spreads().stream().filter(s -> !s.minutes().isEmpty())
                    .map(s -> s.minutes().lastKey()).max(LocalDate::compareTo).orElse(null);
            List<WeekCell> cells = load.assessment().weeks().stream()
                    .map(week -> cell(week, load.days(), lastPlanned)).toList();
            return new PersonCapacity(persons.get(e.id()), cells, load.unscheduledMinutes());
        }).toList();
        return new CapacityResponse(starts, rows);
    }

    private static WeekCell cell(WorkloadWeek week, PersonDays days, LocalDate lastPlanned) {
        LocalDate weekEnd = week.weekStart().plusDays(6);
        int leaveDays = days.leaveBetween(week.weekStart(), weekEnd).size();
        List<CapacityFlag> flags = new ArrayList<>();
        if (week.zone() != WorkloadZone.GREEN) {
            flags.add(CapacityFlag.OVERLOADED);
        } else if (week.loadMinutes() == 0 && (lastPlanned == null || lastPlanned.isBefore(week.weekStart()))) {
            flags.add(CapacityFlag.NOT_PLANNED);
        } else if (week.capacityMinutes() > 0 && week.loadMinutes() < week.capacityMinutes() * IDLE_RATIO) {
            flags.add(CapacityFlag.IDLE);
        }
        if (leaveDays > 0) {
            flags.add(CapacityFlag.ON_LEAVE);
        }
        return new WeekCell(week.weekStart(), week.capacityMinutes(), week.loadMinutes(), leaveDays, flags,
                week.zone());
    }

    /**
     * Giờ người đó còn cho dự án trong sprint so với giờ đã nhận trong sprint: dùng khi lập kế hoạch. Còn cho dự án =
     * năng lực cả sprint trừ tải ở các dự án khác trong khoảng sprint (README mục 8.7). Ví dụ An làm được 80 giờ, đang có
     * 30 giờ việc ở CRM thì còn 50 giờ cho dự án này.
     */
    public List<SprintPersonCapacity> sprintCapacity(Sprint sprint) {
        List<EmployeeSummary> employees = people.summaries(access.workers(sprint.getProjectId()).stream()
                .map(ProjectMember::getEmployeeId).distinct().toList());
        Map<UUID, PersonWorkload> loads = workloadService.workload(employees, sprint.getStartDate(), sprint.getEndDate());
        Map<UUID, Person> persons = people.persons(employees);
        Map<UUID, Integer> assigned = taskRepository.findBySprintId(sprint.getId()).stream()
                .filter(t -> t.getStatus().isOpen() && t.getAssigneeEmployeeId() != null)
                .collect(Collectors.groupingBy(Task::getAssigneeEmployeeId, Collectors.summingInt(Task::remaining)));
        return employees.stream().sorted(Comparator.comparing(EmployeeSummary::fullName)).map(e -> {
            PersonWorkload load = loads.get(e.id());
            int elsewhere = load.spreads().stream()
                    .filter(s -> !s.projectId().equals(sprint.getProjectId()))
                    .mapToInt(s -> s.minutesBetween(sprint.getStartDate(), sprint.getEndDate())).sum();
            int capacity = Math.max(0, load.days().capacity(sprint.getStartDate(), sprint.getEndDate()) - elsewhere);
            int taken = assigned.getOrDefault(e.id(), 0);
            return new SprintPersonCapacity(persons.get(e.id()), capacity, taken,
                    load.days().leaveBetween(sprint.getStartDate(), sprint.getEndDate()).size(), taken > capacity);
        }).toList();
    }

    /** Việc đang mở theo người trên mọi dự án đang chạy, không tính việc cha đã chia (gợi ý giao lại). */
    public Map<UUID, List<Task>> openByPerson(Collection<EmployeeSummary> employees) {
        if (employees.isEmpty()) {
            return Map.of();
        }
        return taskRepository.openLoadAssignedTo(employees.stream().map(EmployeeSummary::id).toList()).stream()
                .collect(Collectors.groupingBy(Task::getAssigneeEmployeeId));
    }
}
