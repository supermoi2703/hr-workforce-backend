package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.project.dto.AllocationDtos.DayLeave;
import com.hrmworkforce.backend.modules.project.dto.AllocationDtos.LoadDay;
import com.hrmworkforce.backend.modules.project.dto.AllocationDtos.PersonProjectTasks;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Person;
import com.hrmworkforce.backend.modules.project.dto.TimelineDtos.TimelineTask;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.entity.Task;
import com.hrmworkforce.backend.modules.project.entity.WorkCategory;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.project.repository.ProjectRepository;
import com.hrmworkforce.backend.modules.project.repository.TaskRepository;
import com.hrmworkforce.backend.modules.project.repository.WorkCategoryRepository;
import com.hrmworkforce.backend.modules.project.service.CapacityCalculator.PersonDays;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.Spread;
import com.hrmworkforce.backend.modules.project.service.WorkloadService.PersonWorkload;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Phần "việc theo dự án" và "tải theo ngày" của lịch một người (`GET /api/allocations`, workload bước 5, README mục 8.6).
 * Việc lấy từ chính tải đã tính ({@link PersonWorkload#spreads()}), nên thanh việc và cột tải luôn khớp nhau.
 */
@Component
@RequiredArgsConstructor
class PersonTimelineReader {

    /** Tải từng ngày chỉ trả cho khoảng ngắn (thang Tuần). */
    static final int MAX_DAY_ROWS = 31;

    private final TaskRepository taskRepository;
    private final TaskViews taskViews;
    private final WorkCategoryRepository categoryRepository;
    private final ProjectRepository projectRepository;
    private final ProjectMemberRepository memberRepository;
    private final ProjectAccessService accessService;
    private final ProjectPeople people;
    private final Clock clock;

    /**
     * @param memberProjects dự án người đó đang tham gia trong khoảng (luôn có dòng, kể cả không có việc)
     */
    List<PersonProjectTasks> projects(PersonWorkload load, Collection<UUID> memberProjects, LocalDate from,
                                      LocalDate to) {
        LocalDate today = LocalDate.now(clock);
        List<UUID> taskIds = load == null ? List.of()
                : load.spreads().stream().map(Spread::taskId).filter(Objects::nonNull).distinct().toList();
        List<Task> loaded = taskIds.isEmpty() ? List.of() : taskRepository.findAllById(taskIds);
        Map<UUID, TaskSchedule> schedules = taskViews.schedules(loaded);
        List<Task> shown = ProjectTimelineService.select(loaded, schedules, from, to, today).tasks();

        Set<UUID> projectIds = new LinkedHashSet<>(memberProjects);
        shown.forEach(task -> projectIds.add(task.getProjectId()));
        if (projectIds.isEmpty()) {
            return List.of();
        }
        Map<UUID, Project> projects = projectRepository.findAllById(projectIds).stream()
                .collect(Collectors.toMap(Project::getId, Function.identity()));
        Map<UUID, Person> pms = pms(projectIds, today);
        Map<UUID, String> parentKeys = taskRepository.findAllById(shown.stream().map(Task::getParentId)
                        .filter(Objects::nonNull).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(Task::getId, Task::getTaskKey));
        Map<UUID, WorkCategory> categories = categoryRepository.findAllById(shown.stream()
                        .map(Task::getWorkCategoryId).filter(Objects::nonNull).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(WorkCategory::getId, Function.identity()));
        Map<UUID, List<Task>> byProject = shown.stream().collect(Collectors.groupingBy(Task::getProjectId));

        List<PersonProjectTasks> result = new ArrayList<>();
        for (UUID projectId : projectIds) {
            Project project = projects.get(projectId);
            if (project == null) {
                continue;
            }
            List<TimelineTask> tasks = byProject.getOrDefault(projectId, List.of()).stream()
                    .map(task -> ProjectTimelineService.view(task, schedules.get(task.getId()), parentKeys,
                            categories, today))
                    .sorted(Comparator.comparing((TimelineTask t) -> t.start() == null ? t.end() : t.start())
                            .thenComparing(TimelineTask::key))
                    .toList();
            result.add(accessService.can(projectId, ProjectAction.VIEW_TASK_CONTENT)
                    ? new PersonProjectTasks(projectId, project.getCode(), project.getName(), pms.get(projectId), true,
                    tasks, 0, 0, null, null)
                    : hidden(project, pms.get(projectId), tasks));
        }
        result.sort(Comparator.comparing(PersonProjectTasks::code));
        return result;
    }

    /** Dự án người xem không được xem nội dung việc: chỉ số việc, số phút, khoảng ngày gộp (luật 8.6). */
    static PersonProjectTasks hidden(Project project, Person pm, List<TimelineTask> tasks) {
        LocalDate start = tasks.stream().map(t -> t.start() == null ? t.end() : t.start())
                .min(LocalDate::compareTo).orElse(null);
        LocalDate end = tasks.stream().map(TimelineTask::end).max(LocalDate::compareTo).orElse(null);
        return new PersonProjectTasks(project.getId(), project.getCode(), project.getName(), pm, false, List.of(),
                tasks.size(), tasks.stream().mapToInt(TimelineTask::remainingMinutes).sum(), start, end);
    }

    private Map<UUID, Person> pms(Collection<UUID> projectIds, LocalDate today) {
        Map<UUID, UUID> pmOf = new HashMap<>();
        for (ProjectMember row : memberRepository.findAllByProjectIdInAndRole(projectIds, ProjectRole.PM)) {
            if (row.isCurrentOn(today)) {
                pmOf.putIfAbsent(row.getProjectId(), row.getEmployeeId());
            }
        }
        Map<UUID, Person> persons = pmOf.isEmpty() ? Map.of() : people.of(pmOf.values());
        Map<UUID, Person> result = new HashMap<>();
        pmOf.forEach((project, employee) -> {
            if (persons.containsKey(employee)) {
                result.put(project, persons.get(employee));
            }
        });
        return result;
    }

    /** Tải từng ngày trong [from, to]; rỗng khi khoảng dài hơn {@link #MAX_DAY_ROWS} ngày. */
    static List<LoadDay> days(PersonWorkload load, LocalDate from, LocalDate to) {
        if (load == null || ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAY_ROWS) {
            return List.of();
        }
        PersonDays days = load.days();
        Map<LocalDate, Integer> loadByDay = new HashMap<>();
        load.spreads().forEach(spread -> spread.minutes().forEach((day, minutes) ->
                loadByDay.merge(day, minutes, Integer::sum)));
        List<LoadDay> result = new ArrayList<>();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            DayLeave leave = days.fullLeaveDays().contains(day) ? DayLeave.FULL
                    : days.leaveDays().contains(day) ? DayLeave.HALF : DayLeave.NONE;
            result.add(new LoadDay(day, days.minutes().getOrDefault(day, 0), loadByDay.getOrDefault(day, 0),
                    days.extraMinutes().getOrDefault(day, 0), leave));
        }
        return result;
    }
}
