package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.AssigneeSuggestions;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.OverloadedCandidate;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.SuggestionCandidate;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.SuggestionExclusions;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.entity.Task;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.SuggestionScope;
import com.hrmworkforce.backend.modules.project.repository.TaskRepository;
import com.hrmworkforce.backend.modules.project.repository.TaskSkillRepository;
import com.hrmworkforce.backend.modules.project.service.SuggestionRanker.Requirement;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.LoadItem;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.Spread;
import com.hrmworkforce.backend.modules.project.service.WorkloadService.PersonWorkload;
import com.hrmworkforce.backend.modules.skill.dto.EmployeeSkillView;
import com.hrmworkforce.backend.modules.skill.dto.SkillRequirement;
import com.hrmworkforce.backend.modules.skill.service.SkillQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Gợi ý người cho một việc (workload bước 4, README module project mục 7.3): thành viên dự án và người ngoài dự án có đủ
 * kỹ năng yêu cầu, xếp theo vùng tải nếu nhận việc này, kèm lý do. Chỉ gợi ý, không tự giao; người ngoài dự án phải được
 * đề xuất vào dự án (3.4) trước khi giao. Luật lọc, xếp, lý do ở {@link SuggestionRanker}.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AssigneeSuggestionService {

    /** Việc chưa đủ giờ hoặc ngày: xét tải hiện tại trong 2 tuần tới. */
    static final int WINDOW_WITHOUT_SCHEDULE_DAYS = 14;
    static final int DEFAULT_OUTSIDE_LIMIT = 10;
    static final int MAX_OUTSIDE_LIMIT = 50;
    /** Khoảng xét dài nhất khi người gọi tự chọn ngày (trợ lý phân bổ AI). */
    static final int MAX_RANGE_DAYS = 90;
    private static final int MAX_OVERLOADED_SHOWN = 10;

    private final TaskService taskService;
    private final TaskRepository taskRepository;
    private final TaskViews taskViews;
    private final ProjectWorkAccess access;
    private final TaskSkillRepository taskSkillRepository;
    private final SkillQueryService skillQueryService;
    private final WorkloadService workloadService;
    private final ProjectPeople people;
    private final Clock clock;

    /**
     * Tiêu chí gợi ý. Hộp "Gợi ý người" chỉ dùng ba trường đầu; trợ lý phân bổ AI (README mục 7.6) điền thêm.
     *
     * @param scope        tìm cả ngoài dự án hay chỉ trong dự án
     * @param officeId     chỉ lấy người ngoài dự án ở văn phòng này; null = mọi văn phòng
     * @param outsideLimit số người ngoài dự án trả về (1–50)
     * @param extraSkills  kỹ năng yêu cầu thêm, gộp với kỹ năng của việc (trùng thì lấy mức cao hơn)
     * @param from         đầu khoảng xét thay cho khoảng tính từ lịch việc; null = theo lịch việc
     * @param to           cuối khoảng xét; null = theo lịch việc
     */
    public record SuggestionCriteria(SuggestionScope scope, UUID officeId, int outsideLimit,
                                     List<Requirement> extraSkills, LocalDate from, LocalDate to) {

        public SuggestionCriteria {
            extraSkills = extraSkills == null ? List.of() : List.copyOf(extraSkills);
        }

        public static SuggestionCriteria of(SuggestionScope scope, UUID officeId, Integer outsideLimit) {
            int limit = outsideLimit == null ? DEFAULT_OUTSIDE_LIMIT
                    : Math.max(1, Math.min(MAX_OUTSIDE_LIMIT, outsideLimit));
            return new SuggestionCriteria(scope == null ? SuggestionScope.ALL : scope, officeId, limit, List.of(),
                    null, null);
        }

        /** Bản sao có thêm kỹ năng yêu cầu và khoảng ngày. */
        public SuggestionCriteria with(List<Requirement> skills, LocalDate rangeFrom, LocalDate rangeTo) {
            return new SuggestionCriteria(scope, officeId, outsideLimit, skills, rangeFrom, rangeTo);
        }
    }

    /**
     * Việc chưa tạo ("việc ảo") để tìm người trước khi tạo việc. Chỉ dùng để xem trước tải, không lưu gì.
     *
     * @param requirements kỹ năng và mức tối thiểu
     * @param minutes      số phút ước lượng
     * @param start        ngày bắt đầu (null = theo {@code end})
     * @param end          hạn
     */
    public record WorkSpec(List<Requirement> requirements, int minutes, LocalDate start, LocalDate end) {

        public WorkSpec {
            requirements = requirements == null ? List.of() : List.copyOf(requirements);
        }
    }

    /** Thứ cần gợi ý người: một việc thật hoặc việc ảo. */
    private record Work(UUID taskId, int minutes, TaskSchedule schedule, UUID assigneeId,
                        List<Requirement> requirements) {
    }

    public AssigneeSuggestions suggest(UUID taskId, SuggestionCriteria criteria) {
        Task task = taskService.load(taskId);
        Project project = access.load(task.getProjectId());
        access.require(project, ProjectAction.EDIT_ANY_TASK);
        TaskSchedule schedule = taskViews.schedules(List.of(task)).getOrDefault(task.getId(), TaskSchedule.UNSCHEDULED);
        List<Requirement> own = taskSkillRepository.findByTaskId(taskId).stream()
                .map(skill -> new Requirement(skill.getSkillId(), skill.getMinLevel() == null ? 1 : skill.getMinLevel()))
                .toList();
        return rank(project, new Work(task.getId(), task.remaining(), schedule, task.getAssigneeEmployeeId(),
                merge(own, criteria.extraSkills())), criteria);
    }

    /**
     * Gợi ý người cho việc chưa tạo (trợ lý phân bổ AI): cùng luật như {@link #suggest}, việc ảo được cộng vào tải của
     * từng người để xem trước. Quyền như hộp "Gợi ý người": {@code EDIT_ANY_TASK}.
     */
    public AssigneeSuggestions suggestForWork(UUID projectId, WorkSpec spec, SuggestionCriteria criteria) {
        Project project = access.load(projectId);
        access.require(project, ProjectAction.EDIT_ANY_TASK);
        LocalDate start = spec.start() == null ? spec.end() : spec.start();
        TaskSchedule schedule = spec.end() == null ? TaskSchedule.UNSCHEDULED : new TaskSchedule(start, spec.end());
        // Mã ngẫu nhiên: không trùng việc thật nào, nên tải chỉ cộng thêm việc này, không thay việc có sẵn
        return rank(project, new Work(UUID.randomUUID(), spec.minutes(), schedule, null,
                merge(spec.requirements(), criteria.extraSkills())), criteria);
    }

    /** Số kỹ năng thêm tối đa nhận qua query {@code skills}. */
    static final int MAX_EXTRA_SKILLS = 10;

    /**
     * Đọc query {@code skills=<uuid>:<mức>,<uuid>:<mức>} của hộp "Gợi ý người" (mở từ trợ lý AI). Trống → rỗng.
     *
     * @throws BusinessException VALIDATION_ERROR khi sai dạng, mức ngoài 1–5 hoặc quá 10 kỹ năng
     */
    public static List<Requirement> parseSkills(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        List<Requirement> result = new ArrayList<>();
        for (String part : raw.split(",")) {
            String[] pieces = part.strip().split(":");
            try {
                int level = pieces.length == 2 ? Integer.parseInt(pieces[1].strip()) : -1;
                if (level < 1 || level > 5) {
                    throw new IllegalArgumentException("level");
                }
                result.add(new Requirement(UUID.fromString(pieces[0].strip()), level));
            } catch (IllegalArgumentException e) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                        "skills must look like <skillId>:<level 1-5>, separated by commas");
            }
        }
        if (result.size() > MAX_EXTRA_SKILLS) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "At most " + MAX_EXTRA_SKILLS + " skills");
        }
        return merge(result, List.of());
    }

    /** Gộp hai danh sách kỹ năng, trùng thì lấy mức cao hơn, giữ thứ tự xuất hiện. */
    static List<Requirement> merge(List<Requirement> first, List<Requirement> second) {
        Map<UUID, Integer> levels = new LinkedHashMap<>();
        for (List<Requirement> list : List.of(first, second)) {
            for (Requirement requirement : list) {
                levels.merge(requirement.skillId(), requirement.minLevel(), Math::max);
            }
        }
        return levels.entrySet().stream().map(entry -> new Requirement(entry.getKey(), entry.getValue())).toList();
    }

    /** Khoảng xét: theo lịch việc, hoặc theo ngày người gọi chọn (không trước hôm nay, tối đa 90 ngày). */
    static LocalDate[] range(TaskSchedule schedule, boolean withTask, SuggestionCriteria criteria, LocalDate today) {
        LocalDate from;
        LocalDate to;
        if (withTask) {
            from = schedule.start() == null || schedule.start().isBefore(today) ? today : schedule.start();
            to = schedule.end().isBefore(from) ? from : schedule.end();
        } else {
            from = today;
            to = today.plusDays(WINDOW_WITHOUT_SCHEDULE_DAYS - 1);
        }
        if (criteria.from() == null && criteria.to() == null) {
            return new LocalDate[]{from, to};
        }
        if (criteria.from() != null) {
            from = criteria.from().isBefore(today) ? today : criteria.from();
        }
        if (criteria.to() != null) {
            to = criteria.to();
        }
        if (to.isBefore(from)) {
            to = from;
        }
        LocalDate last = from.plusDays(MAX_RANGE_DAYS - 1);
        return new LocalDate[]{from, to.isAfter(last) ? last : to};
    }

    private AssigneeSuggestions rank(Project project, Work work, SuggestionCriteria criteria) {
        LocalDate today = LocalDate.now(clock);
        TaskSchedule schedule = work.schedule();
        boolean scheduled = schedule.end() != null;
        boolean missingEstimate = work.minutes() <= 0;
        boolean withTask = scheduled && !missingEstimate;
        LocalDate[] window = range(schedule, withTask, criteria, today);
        LocalDate from = window[0];
        LocalDate to = window[1];

        List<Requirement> requirements = work.requirements();
        Set<UUID> workerIds = access.workers(project.getId()).stream().map(ProjectMember::getEmployeeId)
                .collect(Collectors.toSet());
        List<EmployeeSummary> members = people.summaries(workerIds).stream()
                .filter(person -> !person.id().equals(work.assigneeId()))
                .filter(ProjectPeople::isAvailable).toList();

        boolean outsideNeedsSkills = criteria.scope() == SuggestionScope.ALL && requirements.isEmpty();
        List<EmployeeSummary> outsiders = List.of();
        if (criteria.scope() == SuggestionScope.ALL && !requirements.isEmpty()) {
            Set<UUID> matching = new HashSet<>(skillQueryService.employeesMatching(requirements.stream()
                    .map(requirement -> new SkillRequirement(requirement.skillId(), 1)).toList(), false));
            matching.removeAll(workerIds);
            if (work.assigneeId() != null) {
                matching.remove(work.assigneeId());
            }
            outsiders = matching.isEmpty() ? List.of() : people.summaries(matching).stream()
                    .filter(ProjectPeople::isAvailable)
                    .filter(person -> criteria.officeId() == null || criteria.officeId().equals(person.officeId()))
                    .toList();
        }

        List<EmployeeSummary> everyone = new ArrayList<>(members);
        everyone.addAll(outsiders);
        if (everyone.isEmpty()) {
            return new AssigneeSuggestions(scheduled, missingEstimate, outsideNeedsSkills, from, to, List.of(),
                    List.of(), 0, new SuggestionExclusions(0, 0, List.of()));
        }
        Map<UUID, List<EmployeeSkillView>> skills = skillQueryService.skillsOf(
                everyone.stream().map(EmployeeSummary::id).toList());
        Map<UUID, PersonWorkload> workloads = withTask
                ? workloadService.previewAll(everyone, new LoadItem(work.taskId(), project.getId(), work.minutes(),
                schedule), from, to)
                : workloadService.workload(everyone, from, to);

        Set<UUID> memberIds = members.stream().map(EmployeeSummary::id).collect(Collectors.toSet());
        List<SuggestionRanker.Input> inputs = everyone.stream()
                .map(person -> new SuggestionRanker.Input(person, memberIds.contains(person.id()),
                        skills.getOrDefault(person.id(), List.of()), workloads.get(person.id())))
                .filter(input -> input.workload() != null)
                .toList();
        SuggestionRanker.Result result = SuggestionRanker.rank(inputs, requirements,
                new SuggestionRanker.Context(project.getId(), today, from, to, withTask ? schedule.end() : null,
                        taskKeys(project.getId(), workloads.values())));

        List<SuggestionCandidate> inProject = result.ranked().stream().filter(SuggestionCandidate::member).toList();
        List<SuggestionCandidate> outside = result.ranked().stream().filter(candidate -> !candidate.member()).toList();
        List<OverloadedCandidate> overloaded = result.overloaded();
        List<SuggestionCandidate> outsideShown = outside.stream().limit(criteria.outsideLimit()).toList();
        List<OverloadedCandidate> overloadedShown = overloaded.stream().limit(MAX_OVERLOADED_SHOWN).toList();
        // Ký link ảnh một lần, chỉ cho người được trả về (không cho cả tập ứng viên đã xét)
        Set<UUID> shownIds = new HashSet<>();
        inProject.forEach(candidate -> shownIds.add(candidate.person().id()));
        outsideShown.forEach(candidate -> shownIds.add(candidate.person().id()));
        overloadedShown.forEach(candidate -> shownIds.add(candidate.person().id()));
        Map<UUID, String> avatarUrls = people.avatarUrls(shownIds);
        return new AssigneeSuggestions(scheduled, missingEstimate, outsideNeedsSkills, from, to,
                inProject.stream().map(c -> c.withPerson(c.person().withAvatarUrl(avatarUrls.get(c.person().id())))).toList(),
                outsideShown.stream().map(c -> c.withPerson(c.person().withAvatarUrl(avatarUrls.get(c.person().id())))).toList(),
                outside.size(),
                new SuggestionExclusions(result.missingSkill(), overloaded.size(), overloadedShown.stream()
                        .map(c -> c.withPerson(c.person().withAvatarUrl(avatarUrls.get(c.person().id())))).toList()));
    }

    // Mã của các việc cùng dự án trong tải của ứng viên, để lý do "kết thúc trước khi bắt đầu" nêu được tên việc.
    private Map<UUID, String> taskKeys(UUID projectId, Iterable<PersonWorkload> workloads) {
        Set<UUID> ids = new HashSet<>();
        for (PersonWorkload workload : workloads) {
            for (Spread spread : workload.spreads()) {
                if (projectId.equals(spread.projectId()) && spread.taskId() != null) {
                    ids.add(spread.taskId());
                }
            }
        }
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<UUID, String> keys = new HashMap<>();
        taskRepository.findAllById(ids).forEach(found -> keys.put(found.getId(), found.getTaskKey()));
        keys.values().removeIf(Objects::isNull);
        return keys;
    }
}
