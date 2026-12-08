package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Person;
import com.hrmworkforce.backend.modules.project.dto.TimelineDtos.ProjectTimeline;
import com.hrmworkforce.backend.modules.project.dto.TimelineDtos.TimelinePerson;
import com.hrmworkforce.backend.modules.project.dto.TimelineDtos.TimelineSprint;
import com.hrmworkforce.backend.modules.project.dto.TimelineDtos.TimelineTask;
import com.hrmworkforce.backend.modules.project.dto.response.ProjectMemberResponse;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.Sprint;
import com.hrmworkforce.backend.modules.project.entity.Task;
import com.hrmworkforce.backend.modules.project.entity.WorkCategory;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.enums.TaskStatus;
import com.hrmworkforce.backend.modules.project.enums.WorkloadZone;
import com.hrmworkforce.backend.modules.project.repository.SprintRepository;
import com.hrmworkforce.backend.modules.project.repository.TaskRepository;
import com.hrmworkforce.backend.modules.project.repository.WorkCategoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Gantt của một dự án (workload bước 5, README module project mục 7.5): việc lá theo ngày hiệu lực, sprint, người làm kèm
 * vùng tải giống tab Thành viên. Chỉ xem.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectTimelineService {

    /** Khoảng mặc định: 10 tuần từ thứ Hai tuần trước. */
    static final int DEFAULT_DAYS = 70;
    /** Khoảng dài nhất một lần xem (mức Quý). */
    static final int MAX_DAYS = 26 * 7;
    /** Quá số việc này thì nhờ thu hẹp khoảng, để giữ màn hình và API nhẹ. */
    static final int MAX_TASKS = 500;

    private final ProjectWorkAccess access;
    private final TaskRepository taskRepository;
    private final TaskViews taskViews;
    private final SprintRepository sprintRepository;
    private final WorkCategoryRepository categoryRepository;
    private final ProjectMemberService memberService;
    private final ProjectPeople people;
    private final Clock clock;

    public ProjectTimeline timeline(UUID projectId, LocalDate from, LocalDate to) {
        Project project = access.load(projectId);
        access.require(project, ProjectAction.VIEW_TASK_CONTENT);
        LocalDate today = LocalDate.now(clock);
        Range range = range(from, to, today);

        List<Task> all = taskRepository.findByProjectId(projectId);
        Map<UUID, TaskSchedule> schedules = taskViews.schedules(all);
        Selection selection = select(all, schedules, range.from(), range.to(), today);
        if (selection.tasks().size() > MAX_TASKS) {
            throw new BusinessException(ErrorCode.TIMELINE_TOO_MANY_TASKS);
        }

        Map<UUID, String> keys = all.stream().collect(Collectors.toMap(Task::getId, Task::getTaskKey));
        Map<UUID, WorkCategory> categories = categoryRepository.findAllById(selection.tasks().stream()
                        .map(Task::getWorkCategoryId).filter(Objects::nonNull).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(WorkCategory::getId, Function.identity()));
        List<TimelineTask> tasks = selection.tasks().stream()
                .map(task -> view(task, schedules.get(task.getId()), keys, categories, today))
                .sorted(Comparator.comparing((TimelineTask t) -> t.start() == null ? t.end() : t.start())
                        .thenComparing(TimelineTask::end).thenComparing(TimelineTask::key))
                .toList();

        List<TimelineSprint> sprints = !project.isSprintEnabled() ? List.of()
                : sprintRepository.findByProjectIdOrderByStartDateDesc(projectId).stream()
                .filter(s -> !s.getEndDate().isBefore(range.from()) && !s.getStartDate().isAfter(range.to()))
                .sorted(Comparator.comparing(Sprint::getStartDate))
                .map(s -> new TimelineSprint(s.getId(), s.getName(), s.getStartDate(), s.getEndDate()))
                .toList();

        return new ProjectTimeline(range.from(), range.to(), today, sprints, persons(projectId, tasks), tasks,
                selection.unscheduledCount());
    }

    /** Người trên Gantt: thành viên đang ở dự án (PM, thành viên) và người làm của các việc trong khoảng. */
    private List<TimelinePerson> persons(UUID projectId, List<TimelineTask> tasks) {
        Map<UUID, ProjectMemberResponse> members = new LinkedHashMap<>();
        memberService.list(projectId, null).stream()
                .filter(m -> m.role() != ProjectRole.OBSERVER)
                .forEach(m -> members.putIfAbsent(m.employee().id(), m));
        Map<UUID, List<TimelineTask>> byPerson = tasks.stream().filter(t -> t.assigneeId() != null)
                .collect(Collectors.groupingBy(TimelineTask::assigneeId));
        List<UUID> others = byPerson.keySet().stream().filter(id -> !members.containsKey(id)).toList();
        Map<UUID, Person> former = others.isEmpty() ? Map.of() : people.of(others);

        List<TimelinePerson> result = new ArrayList<>();
        members.forEach((id, m) -> result.add(person(new Person(id, m.employee().employeeCode(), m.employee().fullName(), m.employee().avatarUrl()),
                m.role(), m.zone(), byPerson.getOrDefault(id, List.of()))));
        others.stream().filter(former::containsKey)
                .forEach(id -> result.add(person(former.get(id), null, null, byPerson.get(id))));
        result.sort(Comparator.comparing((TimelinePerson p) -> p.role() == null)
                .thenComparing(p -> p.person().fullName()));
        return result;
    }

    private static TimelinePerson person(Person person, ProjectRole role, WorkloadZone zone,
                                         List<TimelineTask> tasks) {
        List<TimelineTask> open = tasks.stream().filter(t -> t.status().isOpen()).toList();
        return new TimelinePerson(person, role, zone, open.size(),
                open.stream().mapToInt(TimelineTask::remainingMinutes).sum());
    }

    static TimelineTask view(Task task, TaskSchedule schedule, Map<UUID, String> keys,
                             Map<UUID, WorkCategory> categories, LocalDate today) {
        WorkCategory category = task.getWorkCategoryId() == null ? null : categories.get(task.getWorkCategoryId());
        return new TimelineTask(task.getId(), task.getTaskKey(), task.getTitle(), task.getStatus(),
                task.getAssigneeEmployeeId(), task.getParentId() == null ? null : keys.get(task.getParentId()),
                category == null ? null : category.getName(), category == null ? null : category.getPhase(),
                schedule.start(), schedule.end(),
                task.getPlannedStartDate() == null && schedule.start() != null,
                task.getDueDate() == null && schedule.end() != null,
                task.getEstimateMinutes(), task.getLoggedMinutes(), task.remaining(),
                task.getStatus().isOpen() && schedule.end().isBefore(today));
    }

    // ===== Luật thuần (TimelineRulesTest)

    record Range(LocalDate from, LocalDate to) {
    }

    /** Khoảng xem: mặc định 10 tuần từ thứ Hai tuần trước; dài nhất 26 tuần. */
    static Range range(LocalDate from, LocalDate to, LocalDate today) {
        LocalDate start = from != null ? from : CapacityCalculator.mondayOf(today).minusWeeks(1);
        LocalDate end = to != null ? to : start.plusDays(DEFAULT_DAYS - 1);
        if (end.isBefore(start)) {
            throw new BusinessException(ErrorCode.ALLOCATION_DATES_INVALID);
        }
        if (ChronoUnit.DAYS.between(start, end) + 1 > MAX_DAYS) {
            throw new BusinessException(ErrorCode.TIMELINE_RANGE_TOO_LONG);
        }
        return new Range(start, end);
    }

    record Selection(List<Task> tasks, int unscheduledCount) {
    }

    /**
     * Việc vẽ được trong [from, to]: việc lá (không có việc con, giống tính tải), không huỷ, có hạn hiệu lực, khoảng ngày
     * giao với [from, to]; thêm việc còn mở đã quá hạn khi hôm nay nằm trong khoảng (để vẽ phần trễ tới hôm nay). Việc
     * còn mở chưa có hạn hiệu lực chỉ được đếm.
     */
    static Selection select(Collection<Task> all, Map<UUID, TaskSchedule> schedules, LocalDate from, LocalDate to,
                            LocalDate today) {
        Set<UUID> parents = all.stream().map(Task::getParentId).filter(Objects::nonNull).collect(Collectors.toSet());
        boolean todayInRange = !today.isBefore(from) && !today.isAfter(to);
        List<Task> shown = new ArrayList<>();
        int unscheduled = 0;
        for (Task task : all) {
            if (parents.contains(task.getId()) || task.getStatus() == TaskStatus.CANCELLED) {
                continue;
            }
            TaskSchedule schedule = schedules.getOrDefault(task.getId(), TaskSchedule.UNSCHEDULED);
            if (schedule.end() == null) {
                if (task.getStatus().isOpen()) {
                    unscheduled++;
                }
                continue;
            }
            LocalDate start = schedule.start() == null ? schedule.end() : schedule.start();
            boolean overlaps = !schedule.end().isBefore(from) && !start.isAfter(to);
            boolean lateTail = todayInRange && task.getStatus().isOpen() && schedule.end().isBefore(today);
            if (overlaps || lateTail) {
                shown.add(task);
            }
        }
        return new Selection(shown, unscheduled);
    }
}
