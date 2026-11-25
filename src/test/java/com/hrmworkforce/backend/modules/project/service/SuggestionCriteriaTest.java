package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.modules.project.enums.SuggestionScope;
import com.hrmworkforce.backend.modules.project.service.AssigneeSuggestionService.SuggestionCriteria;
import com.hrmworkforce.backend.modules.project.service.SuggestionRanker.Requirement;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Điều kiện thêm của gợi ý người (trợ lý phân bổ AI): gộp kỹ năng, khoảng ngày, query {@code skills}. */
class SuggestionCriteriaTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 26);
    private final UUID react = UUID.randomUUID();
    private final UUID java = UUID.randomUUID();

    @Test
    void mergingKeepsTheHigherLevelAndTheOrder() {
        List<Requirement> merged = AssigneeSuggestionService.merge(
                List.of(new Requirement(react, 2), new Requirement(java, 3)),
                List.of(new Requirement(react, 4), new Requirement(java, 1)));

        assertThat(merged).containsExactly(new Requirement(react, 4), new Requirement(java, 3));
    }

    @Test
    void withoutChosenDatesTheRangeFollowsTheTaskAsBefore() {
        SuggestionCriteria plain = SuggestionCriteria.of(null, null, null);
        TaskSchedule schedule = new TaskSchedule(TODAY.plusDays(3), TODAY.plusDays(8));

        assertThat(plain.scope()).isEqualTo(SuggestionScope.ALL);
        assertThat(plain.extraSkills()).isEmpty();
        assertThat(AssigneeSuggestionService.range(schedule, true, plain, TODAY))
                .containsExactly(TODAY.plusDays(3), TODAY.plusDays(8));
        assertThat(AssigneeSuggestionService.range(TaskSchedule.UNSCHEDULED, false, plain, TODAY))
                .containsExactly(TODAY, TODAY.plusDays(13));
    }

    @Test
    void chosenDatesReplaceTheRangeButNotBeforeTodayAndAtMostNinetyDays() {
        TaskSchedule schedule = new TaskSchedule(TODAY.plusDays(3), TODAY.plusDays(8));
        SuggestionCriteria base = SuggestionCriteria.of(SuggestionScope.PROJECT, null, 5);

        assertThat(AssigneeSuggestionService.range(schedule, true,
                base.with(List.of(), TODAY.plusDays(10), TODAY.plusDays(14)), TODAY))
                .containsExactly(TODAY.plusDays(10), TODAY.plusDays(14));
        assertThat(AssigneeSuggestionService.range(schedule, true,
                base.with(List.of(), TODAY.minusDays(5), TODAY.plusDays(200)), TODAY))
                .containsExactly(TODAY, TODAY.plusDays(89));
        assertThat(AssigneeSuggestionService.range(schedule, true,
                base.with(List.of(), TODAY.plusDays(20), TODAY.plusDays(2)), TODAY))
                .containsExactly(TODAY.plusDays(20), TODAY.plusDays(20));
    }

    @Test
    void theSkillsQueryIsReadOrRejected() {
        assertThat(AssigneeSuggestionService.parseSkills(" ")).isEmpty();
        assertThat(AssigneeSuggestionService.parseSkills(react + ":3, " + java + ":2," + react + ":4"))
                .containsExactly(new Requirement(react, 4), new Requirement(java, 2));

        for (String bad : List.of("abc:3", react + ":0", react + ":6", react.toString(), react + ":x")) {
            assertThatThrownBy(() -> AssigneeSuggestionService.parseSkills(bad)).isInstanceOf(BusinessException.class);
        }
        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 11; i++) {
            many.append(i == 0 ? "" : ",").append(UUID.randomUUID()).append(":1");
        }
        assertThatThrownBy(() -> AssigneeSuggestionService.parseSkills(many.toString()))
                .isInstanceOf(BusinessException.class);
    }
}
