package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveDay;
import com.hrmworkforce.backend.modules.project.dto.AllocationDtos.DayLeave;
import com.hrmworkforce.backend.modules.project.dto.AllocationDtos.LoadDay;
import com.hrmworkforce.backend.modules.project.dto.AllocationDtos.PersonProjectTasks;
import com.hrmworkforce.backend.modules.project.dto.AllocationDtos.TeamLoadRow;
import com.hrmworkforce.backend.modules.project.dto.AllocationDtos.TeamLoadWeek;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Person;
import com.hrmworkforce.backend.modules.project.dto.TimelineDtos.TimelineTask;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.Task;
import com.hrmworkforce.backend.modules.project.enums.TaskStatus;
import com.hrmworkforce.backend.modules.project.enums.WorkloadZone;
import com.hrmworkforce.backend.modules.project.service.CapacityCalculator.PersonDays;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.LoadAssessment;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.Spread;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.WorkloadWeek;
import com.hrmworkforce.backend.modules.project.service.WorkloadService.PersonWorkload;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/*
 Luật thuần của Gantt và lịch tải (workload bước 5, README module project mục 7.5, 8.6). Hôm nay: thứ Tư 25/11/2026.
 */
class TimelineRulesTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 25);
    private static final LocalDate MON = LocalDate.of(2026, 11, 23);

    // ===== Khoảng xem

    @Test
    void defaultRangeIsTenWeeksFromLastMonday() {
        ProjectTimelineService.Range range = ProjectTimelineService.range(null, null, TODAY);
        assertThat(range.from()).isEqualTo(LocalDate.of(2026, 11, 16));
        assertThat(range.to()).isEqualTo(LocalDate.of(2027, 1, 24));
    }

    @Test
    void rangeLongerThanTwentySixWeeksOrBackwardsIsRefused() {
        assertThat(ProjectTimelineService.range(MON, MON.plusDays(181), TODAY).to()).isEqualTo(MON.plusDays(181));
        assertThatThrownBy(() -> ProjectTimelineService.range(MON, MON.plusDays(182), TODAY))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(ErrorCode.TIMELINE_RANGE_TOO_LONG));
        assertThatThrownBy(() -> ProjectTimelineService.range(MON, MON.minusDays(1), TODAY))
                .isInstanceOf(BusinessException.class);
    }

    // ===== Chọn việc

    @Test
    void onlyLeafTasksThatAreNotCancelledAndOverlapTheRange() {
        LocalDate from = MON;
        LocalDate to = MON.plusDays(13);
        Task parent = task(TaskStatus.IN_PROGRESS);
        Task child = task(TaskStatus.TODO);
        child.setParentId(parent.getId());
        Task cancelled = task(TaskStatus.CANCELLED);
        Task done = task(TaskStatus.DONE);
        Task later = task(TaskStatus.TODO);
        Task backlog = task(TaskStatus.TODO);
        Task doneBacklog = task(TaskStatus.DONE);
        Map<UUID, TaskSchedule> schedules = new HashMap<>();
        schedules.put(parent.getId(), new TaskSchedule(MON, MON.plusDays(4)));
        schedules.put(child.getId(), new TaskSchedule(MON, MON.plusDays(4)));
        schedules.put(cancelled.getId(), new TaskSchedule(MON, MON.plusDays(4)));
        schedules.put(done.getId(), new TaskSchedule(MON.minusDays(7), MON.minusDays(1)));
        schedules.put(later.getId(), new TaskSchedule(to.plusDays(1), to.plusDays(5)));
        schedules.put(backlog.getId(), TaskSchedule.UNSCHEDULED);
        schedules.put(doneBacklog.getId(), TaskSchedule.UNSCHEDULED);

        ProjectTimelineService.Selection selection = ProjectTimelineService.select(
                List.of(parent, child, cancelled, done, later, backlog, doneBacklog), schedules, from, to, TODAY);

        assertThat(selection.tasks()).containsExactly(child);
        assertThat(selection.unscheduledCount()).isEqualTo(1);
    }

    @Test
    void anOpenOverdueTaskStaysWhileTodayIsInTheRangeAndADueOnlyTaskCountsAsOneDay() {
        Task late = task(TaskStatus.IN_PROGRESS);
        Task lateDone = task(TaskStatus.DONE);
        Task dueOnly = task(TaskStatus.TODO);
        Map<UUID, TaskSchedule> schedules = Map.of(
                late.getId(), new TaskSchedule(MON.minusDays(20), MON.minusDays(10)),
                lateDone.getId(), new TaskSchedule(MON.minusDays(20), MON.minusDays(10)),
                dueOnly.getId(), new TaskSchedule(null, MON.plusDays(2)));

        List<Task> all = List.of(late, lateDone, dueOnly);
        assertThat(ProjectTimelineService.select(all, schedules, MON, MON.plusDays(13), TODAY).tasks())
                .containsExactlyInAnyOrder(late, dueOnly);
        // Khoảng ở tương lai, không chứa hôm nay: không kéo việc trễ vào
        assertThat(ProjectTimelineService.select(all, schedules, MON.plusDays(14), MON.plusDays(27), TODAY).tasks())
                .isEmpty();
    }

    @Test
    void viewMarksSprintDatesAndOverdue() {
        Task task = task(TaskStatus.IN_PROGRESS);
        task.setTaskKey("HRM-1");
        task.setDueDate(MON.minusDays(1));
        task.setEstimateMinutes(600);
        task.setRemainingMinutes(240);
        task.setLoggedMinutes(360);

        TimelineTask view = ProjectTimelineService.view(task, new TaskSchedule(MON.minusDays(7), MON.minusDays(1)),
                Map.of(), Map.of(), TODAY);

        assertThat(view.startFromSprint()).isTrue();
        assertThat(view.endFromSprint()).isFalse();
        assertThat(view.overdue()).isTrue();
        assertThat(view.remainingMinutes()).isEqualTo(240);
        assertThat(view.loggedMinutes()).isEqualTo(360);
    }

    // ===== Lịch một người

    @Test
    void aProjectTheViewerCannotOpenShowsOnlyCountMinutesAndSpan() {
        Project project = new Project();
        project.setId(UUID.randomUUID());
        project.setCode("CRM");
        project.setName("Khách hàng");
        List<TimelineTask> tasks = List.of(
                timelineTask(MON, MON.plusDays(4), 300),
                timelineTask(null, MON.plusDays(20), 120));

        PersonProjectTasks hidden = PersonTimelineReader.hidden(project, new Person(UUID.randomUUID(), "E1", "Minh", null),
                tasks);

        assertThat(hidden.canViewTasks()).isFalse();
        assertThat(hidden.tasks()).isEmpty();
        assertThat(hidden.hiddenTaskCount()).isEqualTo(2);
        assertThat(hidden.hiddenMinutes()).isEqualTo(420);
        assertThat(hidden.hiddenStart()).isEqualTo(MON);
        assertThat(hidden.hiddenEnd()).isEqualTo(MON.plusDays(20));
    }

    @Test
    void dailyRowsCarryCapacityLoadOvertimeAndLeaveOnlyForShortRanges() {
        LocalDate thu = MON.plusDays(3);
        LocalDate sat = MON.plusDays(5);
        PersonDays days = CapacityCalculator.personDays(weekdays(MON, MON.plusDays(6)),
                Map.of(thu, new LeaveDay(thu, true, false, new BigDecimal("0.5"), "ANNUAL")), 480, Map.of(sat, 240));
        TreeMap<LocalDate, Integer> minutes = new TreeMap<>(Map.of(MON, 300, sat, 240));
        PersonWorkload load = new PersonWorkload(days,
                List.of(new Spread(UUID.randomUUID(), UUID.randomUUID(), minutes, false)), 0, emptyAssessment());

        List<LoadDay> rows = PersonTimelineReader.days(load, MON, MON.plusDays(6));

        assertThat(rows).hasSize(7);
        assertThat(rows.get(0)).isEqualTo(new LoadDay(MON, 480, 300, 0, DayLeave.NONE));
        assertThat(rows.get(3)).isEqualTo(new LoadDay(thu, 240, 0, 0, DayLeave.HALF));
        assertThat(rows.get(5)).isEqualTo(new LoadDay(sat, 240, 240, 240, DayLeave.NONE));
        assertThat(rows.get(6)).isEqualTo(new LoadDay(MON.plusDays(6), 0, 0, 0, DayLeave.NONE));
        assertThat(PersonTimelineReader.days(load, MON, MON.plusDays(31))).isEmpty();
    }

    // ===== Cả nhóm

    @Test
    void aWeekOfFullLeaveWithoutOvertimeIsMarked() {
        Map<LocalDate, LeaveDay> leave = new HashMap<>();
        for (LocalDate day : weekdays(MON, MON.plusDays(4))) {
            leave.put(day, new LeaveDay(day, true, true, BigDecimal.ONE, "ANNUAL"));
        }
        PersonDays days = CapacityCalculator.personDays(weekdays(MON, MON.plusDays(13)), leave, 480, Map.of());

        TeamLoadWeek away = AllocationTeamService.week(new WorkloadWeek(MON, 0, 0, 0, 0, WorkloadZone.GREEN, 0), days);
        TeamLoadWeek back = AllocationTeamService.week(
                new WorkloadWeek(MON.plusWeeks(1), 2400, 1200, 0, 50, WorkloadZone.GREEN, 0), days);

        assertThat(away.fullLeave()).isTrue();
        assertThat(back.fullLeave()).isFalse();
    }

    @Test
    void heaviestWeekDecidesTheOrderAndNoCapacityWithWorkIsHeaviest() {
        TeamLoadRow light = row(new TeamLoadWeek(MON, 2400, 1200, 50, WorkloadZone.GREEN, 0, false));
        TeamLoadRow busy = row(new TeamLoadWeek(MON, 2400, 3000, 125, WorkloadZone.YELLOW, 0, false));
        TeamLoadRow noCapacity = row(new TeamLoadWeek(MON, 0, 60, null, WorkloadZone.RED, 0, false));

        assertThat(AllocationTeamService.peakRatio(light)).isEqualTo(0.5);
        assertThat(AllocationTeamService.peakRatio(busy)).isEqualTo(1.25);
        assertThat(AllocationTeamService.peakRatio(noCapacity)).isEqualTo(Double.POSITIVE_INFINITY);
    }

    // ===== Hỗ trợ

    private static Task task(TaskStatus status) {
        Task task = new Task();
        task.setId(UUID.randomUUID());
        task.setStatus(status);
        task.setTitle("Việc");
        return task;
    }

    private static TimelineTask timelineTask(LocalDate start, LocalDate end, int remaining) {
        return new TimelineTask(UUID.randomUUID(), "CRM-1", "Việc", TaskStatus.TODO, null, null, null, null, start, end,
                false, false, remaining, 0, remaining, false);
    }

    private static TeamLoadRow row(TeamLoadWeek week) {
        return new TeamLoadRow(new Person(UUID.randomUUID(), "E1", "An", null), null, null, week.zone(), week.weekStart(),
                List.of(week));
    }

    private static LoadAssessment emptyAssessment() {
        return new LoadAssessment(WorkloadZone.GREEN, List.of(), new ArrayList<>(), null, null, Map.of());
    }

    private static Set<LocalDate> weekdays(LocalDate from, LocalDate to) {
        Set<LocalDate> days = new TreeSet<>();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            if (day.getDayOfWeek().getValue() <= 5) {
                days.add(day);
            }
        }
        return days;
    }
}
