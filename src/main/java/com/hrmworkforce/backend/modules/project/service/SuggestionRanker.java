package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.LoadSummary;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.OverloadedCandidate;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.SkillFit;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.SuggestionCandidate;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.SuggestionReason;
import com.hrmworkforce.backend.modules.project.enums.SuggestionReasonCode;
import com.hrmworkforce.backend.modules.project.enums.WorkloadZone;
import com.hrmworkforce.backend.modules.project.service.CapacityCalculator.PersonDays;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.Spread;
import com.hrmworkforce.backend.modules.project.service.WorkloadService.PersonWorkload;
import com.hrmworkforce.backend.modules.skill.dto.EmployeeSkillView;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Hàm thuần lọc, xếp hạng và viết lý do cho gợi ý người (workload bước 4, README module project mục 7.3). Không đọc DB
 * ({@code SuggestionRankerTest}); đọc dữ liệu ở {@link AssigneeSuggestionService}.
 * <ul>
 *     <li>Loại: thiếu hẳn một kỹ năng yêu cầu; vùng đỏ (đếm riêng, PM xem được).</li>
 *     <li>Xếp: vùng (xanh trước) → số kỹ năng dưới mức (ít trước) → số kỹ năng mới tự khai (ít trước) → tổng mức kỹ năng
 *     yêu cầu (cao trước) → tuần nặng nhất (nhẹ trước) → không nghỉ ngày hạn → tên.</li>
 *     <li>Lý do: mã + tham số theo thứ tự hiển thị; việc ở dự án khác không nêu tên (luật xem 8.6).</li>
 * </ul>
 */
public final class SuggestionRanker {

    private SuggestionRanker() {
    }

    /** Một kỹ năng yêu cầu của việc; mức tối thiểu trống thì là 1. */
    public record Requirement(UUID skillId, int minLevel) {
    }

    /**
     * Một ứng viên.
     *
     * @param member   đang là PM hoặc thành viên dự án
     * @param skills   mọi kỹ năng của người đó (mức hiệu lực)
     * @param workload tải trong khoảng đang xét, đã cộng việc nếu việc đủ giờ và ngày
     */
    public record Input(EmployeeSummary person, boolean member, List<EmployeeSkillView> skills,
                        PersonWorkload workload) {
    }

    /**
     * @param projectId dự án của việc
     * @param today     hôm nay theo đồng hồ nghiệp vụ
     * @param from      đầu khoảng đang xét (≥ hôm nay)
     * @param to        cuối khoảng đang xét
     * @param due       hạn hiệu lực của việc; null = việc chưa lên lịch
     * @param taskKeys  mã của các việc cùng dự án (để nêu trong lý do); việc không có ở đây coi như dự án khác
     */
    public record Context(UUID projectId, LocalDate today, LocalDate from, LocalDate to, LocalDate due,
                          Map<UUID, String> taskKeys) {
    }

    /**
     * @param ranked       người được gợi ý, đã xếp hạng
     * @param missingSkill số người bị loại vì thiếu hẳn một kỹ năng yêu cầu
     * @param overloaded   người ở vùng đỏ, nhẹ nhất trước
     */
    public record Result(List<SuggestionCandidate> ranked, int missingSkill, List<OverloadedCandidate> overloaded) {
    }

    private record Scored(SuggestionCandidate candidate, WorkloadZone zone, int belowMin, int unconfirmed,
                          int levelSum, double peak, boolean leaveOnDue, String name) {
    }

    public static Result rank(List<Input> inputs, List<Requirement> requirements, Context context) {
        List<Scored> scored = new ArrayList<>();
        List<Scored> overloaded = new ArrayList<>();
        int missingSkill = 0;
        for (Input input : inputs) {
            Map<UUID, EmployeeSkillView> own = input.skills() == null ? Map.of() : input.skills().stream()
                    .filter(skill -> skill.skillId() != null)
                    .collect(Collectors.toMap(EmployeeSkillView::skillId, Function.identity(), (a, b) -> a));
            List<SkillFit> fits = new ArrayList<>();
            boolean missing = false;
            int below = 0;
            int unconfirmed = 0;
            int levelSum = 0;
            for (Requirement requirement : requirements) {
                EmployeeSkillView skill = own.get(requirement.skillId());
                if (skill == null) {
                    missing = true;
                    break;
                }
                fits.add(new SkillFit(skill.skillId(), skill.skillName(), skill.level(), requirement.minLevel(),
                        skill.confirmed()));
                levelSum += skill.level();
                if (skill.level() < requirement.minLevel()) {
                    below++;
                }
                if (!skill.confirmed()) {
                    unconfirmed++;
                }
            }
            if (missing) {
                missingSkill++;
                continue;
            }

            PersonWorkload workload = input.workload();
            LoadSummary load = WorkloadViews.summary(workload, false);
            PersonDays days = workload.days();
            int leaveDays = days == null ? 0 : days.leaveBetween(context.from(), context.to()).size();
            boolean leaveOnDue = days != null && context.due() != null && !context.due().isBefore(context.from())
                    && days.fullLeaveDays().contains(context.due());

            List<SuggestionReason> reasons = new ArrayList<>();
            if (!requirements.isEmpty()) {
                reasons.add(SuggestionReason.of(below > 0 ? SuggestionReasonCode.BELOW_MIN_LEVEL
                        : SuggestionReasonCode.SKILLS_MATCH));
                if (unconfirmed > 0) {
                    reasons.add(SuggestionReason.of(SuggestionReasonCode.SKILL_UNCONFIRMED));
                }
            }
            if (leaveOnDue) {
                reasons.add(SuggestionReason.of(SuggestionReasonCode.LEAVE_ON_DUE));
            }
            endsBeforeStart(workload, context).ifPresent(reasons::add);
            if (!leaveOnDue && leaveDays > 0) {
                reasons.add(new SuggestionReason(SuggestionReasonCode.LEAVE_IN_RANGE, null, null, leaveDays));
            }
            if (workload.unscheduledMinutes() > 0) {
                reasons.add(new SuggestionReason(SuggestionReasonCode.UNSCHEDULED_WORK, null, null,
                        workload.unscheduledMinutes()));
            }
            if (!input.member()) {
                reasons.add(SuggestionReason.of(SuggestionReasonCode.NOT_MEMBER));
            }

            EmployeeSummary person = input.person();
            SuggestionCandidate candidate = new SuggestionCandidate(ProjectPeople.toPerson(person), person.officeId(),
                    input.member(), load, List.copyOf(fits), List.copyOf(reasons), leaveDays, leaveOnDue);
            Scored row = new Scored(candidate, load.zone(), below, unconfirmed, levelSum, peak(load), leaveOnDue,
                    Objects.requireNonNullElse(person.fullName(), ""));
            (load.zone() == WorkloadZone.RED ? overloaded : scored).add(row);
        }

        scored.sort(Comparator.comparing(Scored::zone)
                .thenComparingInt(Scored::belowMin)
                .thenComparingInt(Scored::unconfirmed)
                .thenComparing(Comparator.comparingInt(Scored::levelSum).reversed())
                .thenComparingDouble(Scored::peak)
                .thenComparing(Scored::leaveOnDue)
                .thenComparing(Scored::name));
        overloaded.sort(Comparator.comparingDouble(Scored::peak).thenComparing(Scored::name));
        return new Result(scored.stream().map(Scored::candidate).toList(), missingSkill,
                overloaded.stream().map(row -> new OverloadedCandidate(row.candidate().person(),
                        row.candidate().member(), row.candidate().load())).toList());
    }

    /**
     * Việc đang làm kết thúc trong [hôm nay, ngày bắt đầu xét): chọn việc kết thúc muộn nhất. Chỉ có ý nghĩa khi việc bắt
     * đầu sau hôm nay. Việc cùng dự án nêu mã; dự án khác chỉ nêu ngày.
     */
    static Optional<SuggestionReason> endsBeforeStart(PersonWorkload workload, Context context) {
        if (context.due() == null || !context.from().isAfter(context.today())) {
            return Optional.empty();
        }
        Spread latest = null;
        for (Spread spread : workload.spreads()) {
            if (spread.minutes().isEmpty() || spread.overdue()) {
                continue;
            }
            LocalDate last = spread.minutes().lastKey();
            if (!last.isBefore(context.from())) {
                continue;
            }
            if (latest == null || last.isAfter(latest.minutes().lastKey())) {
                latest = spread;
            }
        }
        if (latest == null) {
            return Optional.empty();
        }
        String key = latest.projectId().equals(context.projectId()) ? context.taskKeys().get(latest.taskId()) : null;
        return Optional.of(new SuggestionReason(SuggestionReasonCode.ENDS_BEFORE_START, key,
                latest.minutes().lastKey(), null));
    }

    private static double peak(LoadSummary load) {
        if (load.peakWeek() == null) {
            return 0;
        }
        if (load.peakWeek().capacityMinutes() == 0) {
            return load.peakWeek().loadMinutes() == 0 ? 0 : Double.POSITIVE_INFINITY;
        }
        return (double) load.peakWeek().loadMinutes() / load.peakWeek().capacityMinutes();
    }
}
