package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.time.BusinessTime;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Person;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.ProjectMetrics;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.ProjectOverview;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.RiskItem;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.SprintResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.SprintResult;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.WeekCount;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.WorkloadRow;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.entity.Task;
import com.hrmworkforce.backend.modules.project.entity.TaskEvent;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.RiskCode;
import com.hrmworkforce.backend.modules.project.enums.SprintStatus;
import com.hrmworkforce.backend.modules.project.enums.TaskEventKind;
import com.hrmworkforce.backend.modules.project.enums.TaskPriority;
import com.hrmworkforce.backend.modules.project.enums.TaskStatus;
import com.hrmworkforce.backend.modules.project.repository.TaskEventRepository;
import com.hrmworkforce.backend.modules.project.repository.TaskLinkRepository;
import com.hrmworkforce.backend.modules.project.repository.TaskRepository;
import com.hrmworkforce.backend.modules.project.service.CapacityCalculator.PersonDays;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

// Tổng quan, việc rủi ro, metric. Tính từ dữ liệu việc và lịch sử, không có bảng tổng hợp riêng.
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectInsightService {

    private static final int RECENT_EVENTS = 12;
    private static final int THROUGHPUT_WEEKS = 8;
    private static final int RISK_WINDOW_DAYS = 120;
    private static final Set<TaskPriority> HIGH = Set.of(TaskPriority.HIGH, TaskPriority.URGENT);

    private final TaskRepository taskRepository;
    private final TaskLinkRepository linkRepository;
    private final TaskEventRepository eventRepository;
    private final TaskActivityService activityService;
    private final SprintService sprintService;
    private final CapacityService capacityService;
    private final ProjectWorkAccess access;
    private final ProjectPeople people;
    private final Clock clock;

    public ProjectOverview overview(UUID projectId) {
        Project project = access.load(projectId);
        access.requireAny(project, ProjectAction.VIEW_TASK_CONTENT, ProjectAction.VIEW_ALLOCATION);
        boolean viewTasks = access.can(project, ProjectAction.VIEW_TASK_CONTENT);
        LocalDate today = LocalDate.now(clock);
        // Việc chung (họp, đào tạo) luôn mở và không có người làm nên không tính vào tiến độ, thẻ chưa giao.
        List<Task> tasks = taskRepository.findByProjectId(projectId).stream()
                .filter(t -> t.getStatus() != TaskStatus.CANCELLED && !t.isCommon()).toList();
        List<Task> open = tasks.stream().filter(t -> t.getStatus().isOpen()).toList();
        Set<UUID> blocked = open.isEmpty() ? Set.of() : linkRepository.blockedAmong(open.stream().map(Task::getId).toList());

        Map<TaskStatus, Integer> byStatus = new EnumMap<>(TaskStatus.class);
        tasks.forEach(t -> byStatus.merge(t.getStatus(), 1, Integer::sum));
        Map<TaskPriority, Integer> byPriority = new EnumMap<>(TaskPriority.class);
        open.forEach(t -> byPriority.merge(t.getPriority(), 1, Integer::sum));

        Map<UUID, List<Task>> byPerson = open.stream().filter(t -> t.getAssigneeEmployeeId() != null)
                .collect(Collectors.groupingBy(Task::getAssigneeEmployeeId));
        Map<UUID, Person> persons = people.of(byPerson.keySet());
        List<WorkloadRow> workload = byPerson.entrySet().stream()
                .filter(e -> persons.containsKey(e.getKey()))
                .map(e -> new WorkloadRow(persons.get(e.getKey()), e.getValue().size(),
                        e.getValue().stream().mapToInt(Task::remaining).sum()))
                .sorted(Comparator.comparingInt(WorkloadRow::remainingMinutes).reversed()).toList();

        SprintResponse activeSprint = project.isSprintEnabled() && viewTasks ? sprintService.active(projectId) : null;
        return new ProjectOverview(
                (int) open.stream().filter(t -> t.getAssigneeEmployeeId() == null).count(),
                (int) open.stream().filter(t -> HIGH.contains(t.getPriority())).count(),
                (int) open.stream().filter(t -> t.getDueDate() != null && t.getDueDate().isBefore(today)).count(),
                blocked.size(),
                access.can(project, ProjectAction.EDIT_ANY_TASK) ? riskRows(project, open).size() : 0,
                byStatus, byPriority,
                tasks.stream().mapToInt(t -> t.getEstimateMinutes() == null ? 0 : t.getEstimateMinutes()).sum(),
                tasks.stream().mapToInt(Task::getLoggedMinutes).sum(),
                open.stream().mapToInt(Task::remaining).sum(),
                workload, activeSprint,
                viewTasks ? activityService.recent(projectId, RECENT_EVENTS) : List.of());
    }

    public List<RiskItem> risks(UUID projectId) {
        Project project = access.load(projectId);
        // Cảnh báo có ngày nghỉ của từng người nên chỉ người điều phối xem, không mở cho mọi thành viên.
        access.require(project, ProjectAction.EDIT_ANY_TASK);
        List<Task> open = taskRepository.findByProjectId(projectId).stream().filter(t -> t.getStatus().isOpen()).toList();
        return riskRows(project, open);
    }

    public ProjectMetrics metrics(UUID projectId) {
        Project project = access.load(projectId);
        access.require(project, ProjectAction.VIEW_TASK_CONTENT);
        List<Task> tasks = taskRepository.findByProjectId(projectId);
        List<Task> done = tasks.stream().filter(t -> t.getStatus() == TaskStatus.DONE && t.getCompletedAt() != null).toList();
        List<TaskEvent> events = eventRepository.findByProjectIdOrderByOccurredAtAsc(projectId);

        Double cycle = done.stream().filter(t -> t.getStartedAt() != null)
                .mapToDouble(t -> hours(t.getStartedAt(), t.getCompletedAt())).average().stream().boxed().findFirst().orElse(null);
        List<Task> withDue = done.stream().filter(t -> t.getDueDate() != null).toList();
        Double onTime = withDue.isEmpty() ? null
                : (double) withDue.stream().filter(t -> !date(t.getCompletedAt()).isAfter(t.getDueDate())).count() / withDue.size();
        List<Task> measured = done.stream().filter(t -> t.getEstimateMinutes() != null && t.getEstimateMinutes() > 0
                && t.getLoggedMinutes() > 0).toList();
        int estimated = measured.stream().mapToInt(Task::getEstimateMinutes).sum();
        Double estimateError = estimated == 0 ? null
                : (measured.stream().mapToInt(Task::getLoggedMinutes).sum() - estimated) / (double) estimated;
        int reassigned = (int) events.stream()
                .filter(e -> e.getKind() == TaskEventKind.ASSIGNEE_CHANGED && e.getFromValue() != null).count();

        LocalDate thisWeek = CapacityCalculator.mondayOf(LocalDate.now(clock));
        Map<LocalDate, Long> completedByWeek = done.stream()
                .collect(Collectors.groupingBy(t -> CapacityCalculator.mondayOf(date(t.getCompletedAt())), Collectors.counting()));
        List<WeekCount> throughput = new ArrayList<>();
        for (int i = THROUGHPUT_WEEKS - 1; i >= 0; i--) {
            LocalDate week = thisWeek.minusWeeks(i);
            throughput.add(new WeekCount(week, completedByWeek.getOrDefault(week, 0L).intValue()));
        }
        List<SprintResult> sprints = project.isSprintEnabled()
                ? sprintService.list(projectId).stream().filter(s -> s.status() != SprintStatus.PLANNED)
                .map(s -> new SprintResult(s.name(), s.committedMinutes(), s.doneMinutes())).toList()
                : List.of();
        return new ProjectMetrics(cycle, onTime, estimateError, reassigned, hoursInStatus(events), throughput, sprints);
    }

    private List<RiskItem> riskRows(Project project, List<Task> open) {
        List<Task> tasks = open.stream().filter(t -> t.getAssigneeEmployeeId() != null).toList();
        if (tasks.isEmpty()) {
            return List.of();
        }
        LocalDate today = LocalDate.now(clock);
        LocalDate until = today.plusDays(RISK_WINDOW_DAYS);
        List<EmployeeSummary> employees = people.summaries(tasks.stream().map(Task::getAssigneeEmployeeId).distinct().toList());
        Map<UUID, PersonDays> days = capacityService.availability(employees, today, until);
        Set<UUID> blocked = linkRepository.blockedAmong(tasks.stream().map(Task::getId).toList());
        Map<UUID, Person> persons = new HashMap<>();
        employees.forEach(e -> persons.put(e.id(), ProjectPeople.toPerson(e)));
        Set<UUID> available = access.workers(project.getId()).stream().map(ProjectMember::getEmployeeId)
                .filter(id -> employees.stream().anyMatch(e -> e.id().equals(id) && ProjectPeople.isAvailable(e)))
                .collect(Collectors.toSet());
        List<RiskItem> rows = new ArrayList<>();
        for (Task t : tasks) {
            PersonDays d = days.get(t.getAssigneeEmployeeId());
            if (d == null) {
                continue;
            }
            List<RiskCode> codes = new ArrayList<>(
                    CapacityCalculator.risks(today, t.getDueDate(), t.remaining(), blocked.contains(t.getId()), d));
            if (!available.contains(t.getAssigneeEmployeeId())) {
                codes.add(0, RiskCode.ASSIGNEE_UNAVAILABLE);
                codes.remove(RiskCode.NOT_ENOUGH_TIME);
            }
            if (!codes.isEmpty()) {
                List<LocalDate> leave = t.getDueDate() == null || t.getDueDate().isBefore(today) ? List.of()
                        : d.leaveBetween(today, t.getDueDate());
                rows.add(new RiskItem(t.getId(), t.getTaskKey(), t.getTitle(), persons.get(t.getAssigneeEmployeeId()),
                        t.getDueDate(), t.getRemainingMinutes(), codes, leave, CapacityCalculator.isHigh(codes)));
            }
        }
        rows.sort(Comparator.comparing(RiskItem::high).reversed()
                .thenComparing(RiskItem::dueDate, Comparator.nullsLast(Comparator.naturalOrder())));
        return rows;
    }

    // Thời gian trung bình một lần ở mỗi trạng thái, đọc từ chuỗi sự kiện của từng việc.
    private static Map<TaskStatus, Double> hoursInStatus(List<TaskEvent> events) {
        Map<UUID, Instant> enteredAt = new HashMap<>();
        Map<TaskStatus, List<Double>> spans = new EnumMap<>(TaskStatus.class);
        for (TaskEvent event : events) {
            if (event.getKind() == TaskEventKind.CREATED) {
                enteredAt.put(event.getTaskId(), event.getOccurredAt());
            } else if (event.getKind() == TaskEventKind.STATUS_CHANGED && event.getFromValue() != null) {
                Instant since = enteredAt.get(event.getTaskId());
                if (since != null) {
                    spans.computeIfAbsent(TaskStatus.valueOf(event.getFromValue()), k -> new ArrayList<>())
                            .add(hours(since, event.getOccurredAt()));
                }
                enteredAt.put(event.getTaskId(), event.getOccurredAt());
            }
        }
        Map<TaskStatus, Double> average = new EnumMap<>(TaskStatus.class);
        spans.forEach((status, values) -> average.put(status,
                values.stream().filter(Objects::nonNull).mapToDouble(Double::doubleValue).average().orElse(0)));
        return average;
    }

    private static double hours(Instant from, Instant to) {
        return Duration.between(from, to).toMinutes() / 60.0;
    }

    private static LocalDate date(Instant instant) {
        return instant.atZone(BusinessTime.ZONE).toLocalDate();
    }
}
