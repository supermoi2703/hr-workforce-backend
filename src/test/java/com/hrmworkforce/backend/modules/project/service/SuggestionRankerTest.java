package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveDay;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.SuggestionCandidate;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.SuggestionReason;
import com.hrmworkforce.backend.modules.project.enums.SuggestionReasonCode;
import com.hrmworkforce.backend.modules.project.enums.WorkloadZone;
import com.hrmworkforce.backend.modules.project.service.CapacityCalculator.PersonDays;
import com.hrmworkforce.backend.modules.project.service.SuggestionRanker.Context;
import com.hrmworkforce.backend.modules.project.service.SuggestionRanker.Input;
import com.hrmworkforce.backend.modules.project.service.SuggestionRanker.Requirement;
import com.hrmworkforce.backend.modules.project.service.SuggestionRanker.Result;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.LoadItem;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.Spread;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.Thresholds;
import com.hrmworkforce.backend.modules.project.service.WorkloadService.PersonWorkload;
import com.hrmworkforce.backend.modules.skill.dto.EmployeeSkillView;
import com.hrmworkforce.backend.modules.skill.enums.SkillCategory;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/*
 Gợi ý người (README module project mục 7.3). Lịch mẫu: thứ Hai – thứ Sáu là ngày làm việc. Việc cần giao thuộc dự án CRM.
 */
class SuggestionRankerTest {

    private static final UUID HRM = UUID.randomUUID();
    private static final UUID CRM = UUID.randomUUID();
    private static final UUID JAVA = UUID.randomUUID();
    private static final UUID SQL = UUID.randomUUID();
    private static final List<Requirement> JAVA_2 = List.of(new Requirement(JAVA, 2));

    // ===== Ví dụ HRM / CRM (ghi chú workload mục 3.5): ngưỡng minh hoạ 20 giờ/tuần = 4 giờ/ngày

    @Test
    void hrmCrmPersonWhoseTaskEndsBeforeTheStartIsSuggestedWithoutNamingTheOtherProject() {
        Thresholds twentyHours = new Thresholds(240, 125, 720, 2400);
        LocalDate today = LocalDate.of(2026, 2, 2);
        LocalDate from = LocalDate.of(2026, 4, 4);
        LocalDate to = LocalDate.of(2026, 6, 4);
        PersonDays days = CapacityCalculator.personDays(weekdays(today, LocalDate.of(2026, 6, 30)), Map.of(), 240,
                Map.of());
        LoadItem crm1 = perWeek(CRM, 8, from, to);
        LoadItem hrm2 = perWeek(HRM, 6, LocalDate.of(2026, 2, 1), LocalDate.of(2026, 5, 3));

        Input an = input("An", true, skills(JAVA, 3, true),
                workload(twentyHours, days, today, from, to,
                        perWeek(HRM, 8, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 4, 3)), hrm2, crm1));
        Input binh = input("Bình", true, skills(JAVA, 3, true),
                workload(twentyHours, days, today, from, to,
                        perWeek(HRM, 8, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 6, 3)), hrm2, crm1));
        Input cuong = input("Cường", false, skills(JAVA, 4, true),
                workload(twentyHours, days, today, from, to, perWeek(HRM, 20, from, to), crm1));

        Result result = SuggestionRanker.rank(List.of(binh, cuong, an), JAVA_2, context(today, from, to, Map.of()));

        assertThat(result.ranked()).extracting(c -> c.person().fullName()).containsExactly("An", "Bình");
        SuggestionCandidate first = result.ranked().getFirst();
        assertThat(first.load().zone()).isEqualTo(WorkloadZone.GREEN);
        assertThat(first.load().peakWeek().loadMinutes()).isEqualTo(14 * 60);
        assertThat(first.reasons()).extracting(SuggestionReason::code)
                .containsExactly(SuggestionReasonCode.SKILLS_MATCH, SuggestionReasonCode.ENDS_BEFORE_START);
        SuggestionReason ends = first.reasons().get(1);
        assertThat(ends.taskKey()).isNull(); // dự án khác: không nêu tên
        assertThat(ends.date()).isEqualTo(LocalDate.of(2026, 4, 3));
        assertThat(result.ranked().get(1).load().zone()).isEqualTo(WorkloadZone.YELLOW);

        assertThat(result.overloaded()).extracting(c -> c.person().fullName()).containsExactly("Cường");
        assertThat(result.overloaded().getFirst().member()).isFalse();
    }

    @Test
    void taskInTheSameProjectIsNamed() {
        LocalDate today = LocalDate.of(2026, 4, 6);
        LocalDate from = today.plusWeeks(1);
        LocalDate to = from.plusDays(4);
        PersonDays days = days(today, to.plusDays(30));
        LoadItem done = new LoadItem(UUID.randomUUID(), CRM, 600, TaskSchedule.of(today, today.plusDays(2), null, null));

        Input an = input("An", true, skills(JAVA, 2, true),
                workload(Thresholds.DEFAULT, days, today, from, to, done, perWeek(CRM, 10, from, to)));
        Result result = SuggestionRanker.rank(List.of(an), JAVA_2,
                context(today, from, to, Map.of(done.taskId(), "CRM-3")));

        SuggestionReason ends = result.ranked().getFirst().reasons().get(1);
        assertThat(ends.code()).isEqualTo(SuggestionReasonCode.ENDS_BEFORE_START);
        assertThat(ends.taskKey()).isEqualTo("CRM-3");
        assertThat(ends.date()).isEqualTo(today.plusDays(2));
    }

    // ===== Kỹ năng

    @Test
    void missingSkillIsLeftOutBelowMinimumAndSelfDeclaredRankLower() {
        LocalDate today = LocalDate.of(2026, 4, 6);
        LocalDate to = today.plusDays(4);
        PersonDays days = days(today, to.plusDays(30));
        PersonWorkload free = workload(Thresholds.DEFAULT, days, today, today, to);

        Input confirmed = input("Dũng", true, skills(JAVA, 2, true), free);
        Input selfDeclared = input("An", true, skills(JAVA, 5, false), free);
        Input below = input("Bình", true, skills(JAVA, 1, true), free);
        Input noJava = input("Chi", true, List.of(skill(SQL, 4, true)), free);

        Result result = SuggestionRanker.rank(List.of(below, noJava, selfDeclared, confirmed), JAVA_2,
                context(today, today, to, Map.of()));

        assertThat(result.ranked()).extracting(c -> c.person().fullName()).containsExactly("Dũng", "An", "Bình");
        assertThat(result.missingSkill()).isEqualTo(1);
        assertThat(result.ranked().get(1).reasons()).extracting(SuggestionReason::code)
                .containsExactly(SuggestionReasonCode.SKILLS_MATCH, SuggestionReasonCode.SKILL_UNCONFIRMED);
        assertThat(result.ranked().get(2).reasons()).extracting(SuggestionReason::code)
                .containsExactly(SuggestionReasonCode.BELOW_MIN_LEVEL);
        assertThat(result.ranked().get(2).skills().getFirst().minLevel()).isEqualTo(2);
    }

    @Test
    void higherLevelWinsAmongConfirmedThenLighterLoad() {
        LocalDate today = LocalDate.of(2026, 4, 6);
        LocalDate to = today.plusDays(4);
        PersonDays days = days(today, to.plusDays(30));
        PersonWorkload free = workload(Thresholds.DEFAULT, days, today, today, to);
        PersonWorkload busy = workload(Thresholds.DEFAULT, days, today, today, to, perWeek(HRM, 30, today, to));

        Result result = SuggestionRanker.rank(List.of(
                input("Busy", true, skills(JAVA, 3, true), busy),
                input("Free", true, skills(JAVA, 3, true), free),
                input("Expert", true, skills(JAVA, 5, true), busy)), JAVA_2, context(today, today, to, Map.of()));

        assertThat(result.ranked()).extracting(c -> c.person().fullName()).containsExactly("Expert", "Free", "Busy");
    }

    // ===== Nghỉ, ngoài dự án, chưa lên lịch

    @Test
    void leaveOnDueComesFirstAmongOtherReasonsAndOutsidersAreMarked() {
        LocalDate today = LocalDate.of(2026, 4, 6);
        LocalDate to = today.plusDays(4);
        PersonDays onLeave = CapacityCalculator.personDays(weekdays(today, to.plusDays(30)),
                Map.of(to, leave(to)), 480, Map.of());
        PersonWorkload workload = workload(Thresholds.DEFAULT, onLeave, today, today, to);
        PersonWorkload withUnscheduled = new PersonWorkload(workload.days(), workload.spreads(), 300,
                workload.assessment());

        Result result = SuggestionRanker.rank(List.of(input("An", false, skills(JAVA, 3, true), withUnscheduled)),
                JAVA_2, new Context(CRM, today, today, to, to, Map.of()));

        SuggestionCandidate an = result.ranked().getFirst();
        assertThat(an.leaveOnDue()).isTrue();
        assertThat(an.leaveDays()).isEqualTo(1);
        assertThat(an.member()).isFalse();
        assertThat(an.reasons()).extracting(SuggestionReason::code).containsExactly(SuggestionReasonCode.SKILLS_MATCH,
                SuggestionReasonCode.LEAVE_ON_DUE, SuggestionReasonCode.UNSCHEDULED_WORK, SuggestionReasonCode.NOT_MEMBER);
        assertThat(an.reasons().get(2).amount()).isEqualTo(300);
    }

    @Test
    void noRequirementsMeansNoSkillReason() {
        LocalDate today = LocalDate.of(2026, 4, 6);
        PersonDays days = days(today, today.plusDays(30));
        Result result = SuggestionRanker.rank(
                List.of(input("An", true, List.of(), workload(Thresholds.DEFAULT, days, today, today, today.plusDays(13)))),
                List.of(), new Context(CRM, today, today, today.plusDays(13), null, Map.of()));

        assertThat(result.ranked()).hasSize(1);
        assertThat(result.ranked().getFirst().reasons()).isEmpty();
        assertThat(result.ranked().getFirst().skills()).isEmpty();
    }

    // ===== Hỗ trợ

    private static Context context(LocalDate today, LocalDate from, LocalDate to, Map<UUID, String> keys) {
        return new Context(CRM, today, from, to, to, keys);
    }

    private static Input input(String name, boolean member, List<EmployeeSkillView> skills, PersonWorkload workload) {
        EmployeeSummary person = new EmployeeSummary(UUID.randomUUID(), name.toUpperCase(), name, null, null, null, null,
                null, null, null, EmployeeStatus.ACTIVE, null, null);
        return new Input(person, member, skills, workload);
    }

    private static List<EmployeeSkillView> skills(UUID skillId, int level, boolean confirmed) {
        return List.of(skill(skillId, level, confirmed));
    }

    private static EmployeeSkillView skill(UUID skillId, int level, boolean confirmed) {
        return new EmployeeSkillView(null, skillId, "S", "Skill", SkillCategory.PROGRAMMING_LANGUAGE, level, confirmed,
                BigDecimal.ONE, true);
    }

    private static PersonWorkload workload(Thresholds thresholds, PersonDays days, LocalDate today, LocalDate from,
                                           LocalDate to, LoadItem... items) {
        List<Spread> spreads = Arrays.stream(items)
                .map(item -> WorkloadCalculator.spread(item, days, today).orElseThrow()).toList();
        return new PersonWorkload(days, spreads, 0, WorkloadCalculator.assess(spreads, days, from, to, thresholds));
    }

    /** Việc {@code hours} giờ mỗi tuần, tức {@code hours}/5 mỗi ngày làm việc, trong [start, end]. */
    private static LoadItem perWeek(UUID project, int hours, LocalDate start, LocalDate end) {
        return new LoadItem(UUID.randomUUID(), project, weekdays(start, end).size() * hours * 12,
                TaskSchedule.of(start, end, null, null));
    }

    private static PersonDays days(LocalDate from, LocalDate to) {
        return CapacityCalculator.personDays(weekdays(from, to), Map.of(), 480, Map.of());
    }

    private static Set<LocalDate> weekdays(LocalDate from, LocalDate to) {
        Set<LocalDate> days = new TreeSet<>();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            if (day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY) {
                days.add(day);
            }
        }
        return days;
    }

    private static LeaveDay leave(LocalDate day) {
        return new LeaveDay(day, true, true, BigDecimal.ONE, "ANNUAL");
    }
}
