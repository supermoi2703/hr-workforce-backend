package com.hrmworkforce.backend.modules.project.service;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class TaskScheduleTest {

    private static final LocalDate SPRINT_START = LocalDate.of(2026, 4, 6);
    private static final LocalDate SPRINT_END = LocalDate.of(2026, 4, 17);

    @Test
    void ownDatesWin() {
        TaskSchedule s = TaskSchedule.of(LocalDate.of(2026, 4, 8), LocalDate.of(2026, 4, 10), SPRINT_START, SPRINT_END);
        assertThat(s).isEqualTo(new TaskSchedule(LocalDate.of(2026, 4, 8), LocalDate.of(2026, 4, 10)));
        assertThat(s.scheduled()).isTrue();
    }

    @Test
    void missingDatesComeFromTheSprint() {
        assertThat(TaskSchedule.of(null, null, SPRINT_START, SPRINT_END))
                .isEqualTo(new TaskSchedule(SPRINT_START, SPRINT_END));
        assertThat(TaskSchedule.of(null, LocalDate.of(2026, 4, 9), SPRINT_START, SPRINT_END))
                .isEqualTo(new TaskSchedule(SPRINT_START, LocalDate.of(2026, 4, 9)));
        assertThat(TaskSchedule.of(LocalDate.of(2026, 4, 13), null, SPRINT_START, SPRINT_END))
                .isEqualTo(new TaskSchedule(LocalDate.of(2026, 4, 13), SPRINT_END));
    }

    @Test
    void noSprintAndNoDatesIsUnscheduled() {
        assertThat(TaskSchedule.of(null, null, null, null)).isEqualTo(TaskSchedule.UNSCHEDULED);
        assertThat(TaskSchedule.of(null, LocalDate.of(2026, 4, 9), null, null).scheduled()).isFalse();
    }

    @Test
    void sprintSideShrinksToTheTasksOwnDate() {
        // Hạn trước khi sprint bắt đầu (việc mang sang): chỉ còn một ngày là hạn
        assertThat(TaskSchedule.of(null, LocalDate.of(2026, 4, 1), SPRINT_START, SPRINT_END))
                .isEqualTo(new TaskSchedule(LocalDate.of(2026, 4, 1), LocalDate.of(2026, 4, 1)));
        // Bắt đầu sau khi sprint kết thúc, không có hạn: một ngày là ngày bắt đầu
        assertThat(TaskSchedule.of(LocalDate.of(2026, 4, 20), null, SPRINT_START, SPRINT_END))
                .isEqualTo(new TaskSchedule(LocalDate.of(2026, 4, 20), LocalDate.of(2026, 4, 20)));
    }
}
