package com.hrmworkforce.backend.modules.project.ai;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.ai.llm.ChatGateway;
import com.hrmworkforce.backend.modules.ai.llm.ChatGateway.ChatReply;
import com.hrmworkforce.backend.modules.organization.dto.response.OrgUnitRefResponse;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.project.ai.AssistantIntentParser.Parsed;
import com.hrmworkforce.backend.modules.project.ai.AssistantIntentParser.SkillAsk;
import com.hrmworkforce.backend.modules.project.dto.AllocationAiDtos.AnswerKind;
import com.hrmworkforce.backend.modules.project.dto.AllocationAiDtos.AssistantAnswer;
import com.hrmworkforce.backend.modules.project.dto.AllocationAiDtos.AssistantRequest;
import com.hrmworkforce.backend.modules.project.dto.AllocationAiDtos.AssistantTurn;
import com.hrmworkforce.backend.modules.project.dto.AllocationAiDtos.ProfileSkill;
import com.hrmworkforce.backend.modules.project.dto.AllocationAiDtos.TaskProfileResponse;
import com.hrmworkforce.backend.modules.project.dto.AllocationAiDtos.TaskRef;
import com.hrmworkforce.backend.modules.project.dto.AllocationAiDtos.Understood;
import com.hrmworkforce.backend.modules.project.dto.AllocationDtos.TeamLoadResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.AssigneeSuggestions;
import com.hrmworkforce.backend.modules.project.dto.TimelineDtos.ProjectTimeline;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.Task;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.SuggestionScope;
import com.hrmworkforce.backend.modules.project.repository.TaskRepository;
import com.hrmworkforce.backend.modules.project.service.AllocationTeamService;
import com.hrmworkforce.backend.modules.project.service.AssigneeSuggestionService;
import com.hrmworkforce.backend.modules.project.service.AssigneeSuggestionService.SuggestionCriteria;
import com.hrmworkforce.backend.modules.project.service.AssigneeSuggestionService.WorkSpec;
import com.hrmworkforce.backend.modules.project.service.ProjectTimelineService;
import com.hrmworkforce.backend.modules.project.service.ProjectWorkAccess;
import com.hrmworkforce.backend.modules.project.service.SuggestionRanker.Requirement;
import com.hrmworkforce.backend.modules.skill.dto.SkillCatalogEntry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Phần B của trợ lý phân bổ AI (README module project mục 7.6): PM hỏi bằng câu, LLM chỉ dịch câu thành điều kiện
 * ({@link AssistantIntentParser}), server kiểm điều kiện rồi gọi đúng hàm của lõi luật:
 * <ul>
 *     <li>tìm người: {@link AssigneeSuggestionService#suggest} (việc có sẵn) hoặc
 *     {@link AssigneeSuggestionService#suggestForWork} (việc chưa tạo);</li>
 *     <li>ai còn trống: {@link AllocationTeamService#forProject};</li>
 *     <li>rủi ro: {@link ProjectTimelineService#timeline} + {@link RiskRules}.</li>
 * </ul>
 * Danh sách người, tải, lý do đều do lõi sinh ra. Chỉ gửi ra ngoài câu hỏi, ngày, tên văn phòng và điều kiện lượt trước;
 * không ghi câu hỏi vào log. Chỉ người điều phối dự án ({@code EDIT_ANY_TASK}) dùng được.
 */
@Slf4j
@Service
@Transactional(readOnly = true)
public class AllocationAssistantService {

    static final int MAX_QUESTION_LENGTH = 300;
    static final int MAX_PREVIOUS_TURNS = 2;
    /** Việc chưa tạo không nêu giờ: tính như một ngày công. */
    static final int DEFAULT_HOURS = 8;
    /** Việc chưa tạo không nêu ngày: hai tuần tới. */
    static final int DEFAULT_WORK_DAYS = 14;
    /** Khoảng mặc định của câu "ai còn trống" và "rủi ro": 4 tuần, như vùng tải chung. */
    static final int DEFAULT_VIEW_DAYS = 28;
    static final int MAX_SUGGEST_DAYS = 90;
    static final int MAX_VIEW_DAYS = 26 * 7;
    /**
     * Chỉ có mô tả việc: lấy tối đa chừng này kỹ năng (theo thứ tự quan trọng của phần A). Lọc người cần đủ mọi kỹ
     * năng, nên nhiều hơn thì dễ ra 0 người.
     */
    static final int SKILLS_FROM_DESCRIPTION = 3;

    private final TaskProfileService profileService;
    private final ChatGateway chat;
    private final CatalogIndex index;
    private final AllocationAiRateLimiter rateLimiter;
    private final CurrentUserProvider currentUser;
    private final ProjectWorkAccess access;
    private final TaskRepository taskRepository;
    private final OrgQueryService orgQuery;
    private final AssigneeSuggestionService suggestionService;
    private final AllocationTeamService teamService;
    private final ProjectTimelineService timelineService;
    private final Clock clock;

    public AllocationAssistantService(TaskProfileService profileService, ChatGateway chat, CatalogIndex index,
                                      AllocationAiRateLimiter rateLimiter, CurrentUserProvider currentUser,
                                      ProjectWorkAccess access, TaskRepository taskRepository,
                                      OrgQueryService orgQuery, AssigneeSuggestionService suggestionService,
                                      AllocationTeamService teamService, ProjectTimelineService timelineService,
                                      Clock clock) {
        this.profileService = profileService;
        this.chat = chat;
        this.index = index;
        this.rateLimiter = rateLimiter;
        this.currentUser = currentUser;
        this.access = access;
        this.taskRepository = taskRepository;
        this.orgQuery = orgQuery;
        this.suggestionService = suggestionService;
        this.teamService = teamService;
        this.timelineService = timelineService;
        this.clock = clock;
    }

    public AssistantAnswer ask(UUID projectId, AssistantRequest request) {
        Instant start = clock.instant();
        Project project = access.load(projectId);
        access.require(project, ProjectAction.EDIT_ANY_TASK);
        String question = request.question() == null ? "" : request.question().strip();
        if (question.isEmpty() || question.length() > MAX_QUESTION_LENGTH) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "The question must be 1 to " + MAX_QUESTION_LENGTH + " characters");
        }
        if (!profileService.enabled()) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED);
        }
        rateLimiter.check(currentUser.userId());

        LocalDate today = LocalDate.now(clock);
        Task openTask = request.taskId() == null ? null : taskRepository.findById(request.taskId())
                .filter(task -> projectId.equals(task.getProjectId())).orElse(null);
        List<OrgUnitRefResponse> offices = orgQuery.activeOffices();
        ChatReply reply = chat.completeJson(AssistantIntentParser.SYSTEM_PROMPT,
                AssistantIntentParser.userPrompt(question, today, offices.stream().map(OrgUnitRefResponse::name).toList(),
                        openTask == null ? null : openTask.getTaskKey(), previous(request.history())));
        long llmMs = Duration.between(start, clock.instant()).toMillis();
        Parsed parsed;
        try {
            parsed = AssistantIntentParser.read(reply.text());
        } catch (IllegalArgumentException e) {
            log.warn("allocation-ai assistant: the model did not return the expected JSON");
            throw new BusinessException(ErrorCode.AI_SERVICE_UNAVAILABLE);
        }

        List<String> notes = new ArrayList<>(parsed.notes());
        Optional<OrgUnitRefResponse> office = office(parsed.office(), offices, notes);
        AssistantAnswer answer = switch (parsed.intent()) {
            case FIND_PEOPLE -> findPeople(project, parsed, openTask, office, notes, today);
            case TEAM_AVAILABILITY -> team(projectId, parsed, notes, today);
            case PROJECT_RISK -> risks(projectId, parsed, notes, today);
            case UNSUPPORTED -> new AssistantAnswer(AnswerKind.UNSUPPORTED,
                    understood(parsed, null, false, List.of(), List.of(), null, null, null), List.copyOf(notes),
                    null, null, null);
        };
        log.info("allocation-ai assistant intent={} kind={} notes={} inputTokens={} outputTokens={} llmMs={} "
                        + "latencyMs={}", parsed.intent(), answer.kind(), answer.notes().size(), reply.inputTokens(),
                reply.outputTokens(), llmMs, Duration.between(start, clock.instant()).toMillis());
        return answer;
    }

    private AssistantAnswer findPeople(Project project, Parsed parsed, Task openTask,
                                       Optional<OrgUnitRefResponse> office, List<String> notes, LocalDate today) {
        UUID projectId = project.getId();
        String taskKey = parsed.taskKey() != null ? parsed.taskKey()
                : withDash(parsed.malformedTaskKey(), project.getCode());
        Task task = null;
        if (taskKey != null) {
            task = taskRepository.findByTaskKey(taskKey).filter(t -> projectId.equals(t.getProjectId()))
                    .orElse(null);
            if (task == null) {
                notes.add("TASK_NOT_FOUND");
            }
        } else if (parsed.malformedTaskKey() != null) {
            // Câu nêu một mã nhưng sai dạng: báo không thấy, không lặng lẽ dùng việc đang mở
            notes.add("TASK_NOT_FOUND");
        } else if (openTask != null && parsed.skills().isEmpty() && parsed.workDescription() == null) {
            task = openTask;
        }

        List<ProfileSkill> skills = new ArrayList<>();
        List<String> unmatched = new ArrayList<>();
        matchSkills(parsed.skills(), skills, unmatched, notes);
        if (task == null && skills.isEmpty() && unmatched.isEmpty() && parsed.workDescription() != null) {
            skills.addAll(skillsFromDescription(parsed.workDescription()));
            if (!skills.isEmpty()) {
                notes.add("SKILLS_FROM_DESCRIPTION");
            }
        }
        List<Requirement> requirements = skills.stream()
                .map(skill -> new Requirement(skill.skillId(), skill.minLevel() == null ? 1 : skill.minLevel()))
                .toList();

        LocalDate from = parsed.from();
        LocalDate to = parsed.to();
        if (to != null && to.isBefore(today)) {
            // Cả khoảng đã qua: không còn gì để rải tải. Bỏ cả hai ngày: việc chưa tạo dùng khoảng mặc định từ hôm
            // nay, việc có sẵn dùng ngày của việc
            to = null;
            from = null;
            notes.add("RANGE_CLAMPED");
        }
        if (from != null && from.isBefore(today)) {
            from = today;
            notes.add("RANGE_CLAMPED");
        }
        if (from != null && to != null && ChronoUnit.DAYS.between(from, to) + 1 > MAX_SUGGEST_DAYS) {
            to = from.plusDays(MAX_SUGGEST_DAYS - 1L);
            notes.add("RANGE_CLAMPED");
        }
        SuggestionScope scope = parsed.scope() == null ? SuggestionScope.ALL : parsed.scope();
        SuggestionCriteria criteria = SuggestionCriteria.of(scope, office.map(OrgUnitRefResponse::id).orElse(null),
                null);

        if (task != null) {
            AssigneeSuggestions people = suggestionService.suggest(task.getId(),
                    criteria.with(requirements, from, to));
            Understood understood = understood(parsed, new TaskRef(task.getId(), task.getTaskKey()), false, skills,
                    unmatched, office.orElse(null), people.from(), people.to());
            return new AssistantAnswer(AnswerKind.PEOPLE, understood, distinct(notes), people, null, null);
        }
        if (requirements.isEmpty()) {
            Understood understood = understood(parsed, null, false, skills, unmatched, office.orElse(null), from, to);
            return new AssistantAnswer(AnswerKind.CLARIFY, understood, distinct(notes), null, null, null);
        }
        LocalDate workStart = from == null ? today : from;
        LocalDate workEnd = to == null ? workStart.plusDays(DEFAULT_WORK_DAYS - 1L) : to;
        int hours = parsed.hours() == null ? DEFAULT_HOURS : parsed.hours();
        AssigneeSuggestions people = suggestionService.suggestForWork(projectId,
                new WorkSpec(requirements, hours * 60, workStart, workEnd), criteria.with(List.of(), workStart, workEnd));
        Understood understood = understood(parsed, null, true, skills, unmatched, office.orElse(null), workStart,
                workEnd, hours);
        return new AssistantAnswer(AnswerKind.PEOPLE, understood, distinct(notes), people, null, null);
    }

    private AssistantAnswer team(UUID projectId, Parsed parsed, List<String> notes, LocalDate today) {
        LocalDate[] range = viewRange(parsed, notes,
                today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)));
        TeamLoadResponse team = teamService.forProject(projectId, range[0], range[1]);
        Understood understood = understood(parsed, null, false, List.of(), List.of(), null, team.from(), team.to());
        return new AssistantAnswer(AnswerKind.TEAM, understood, distinct(notes), null, team, null);
    }

    private AssistantAnswer risks(UUID projectId, Parsed parsed, List<String> notes, LocalDate today) {
        LocalDate[] range = viewRange(parsed, notes, today);
        ProjectTimeline timeline = timelineService.timeline(projectId, range[0], range[1]);
        Understood understood = understood(parsed, null, false, List.of(), List.of(), null, timeline.from(),
                timeline.to());
        return new AssistantAnswer(AnswerKind.RISKS, understood, distinct(notes), null, null,
                RiskRules.risks(timeline, today));
    }

    /**
     * Kỹ năng cho việc chỉ có mô tả: đúng quy trình của nút "Gợi ý bằng AI" (tìm ứng viên, LLM chọn trong ứng viên,
     * dùng chung bộ nhớ tạm). LLM không chọn kỹ năng nào mà có nhóm công việc thì lấy kỹ năng mặc định của nhóm, như
     * form việc. Bỏ mức (yêu cầu mức 1) và lấy tối đa {@link #SKILLS_FROM_DESCRIPTION} kỹ năng: mô tả ngắn không đủ để
     * đòi mức, và đòi quá nhiều thì không ai đạt. Lượt gọi LLM này không tính thêm vào giới hạn của người hỏi.
     */
    private List<ProfileSkill> skillsFromDescription(String description) {
        TaskProfileResponse profile = profileService.suggest(description.strip(), null, false);
        List<ProfileSkill> chosen = profile.skills();
        if (chosen.isEmpty() && profile.category() != null) {
            chosen = profileService.categoryDefaults(profile.category().id());
        }
        return chosen.stream().limit(SKILLS_FROM_DESCRIPTION)
                .map(skill -> new ProfileSkill(skill.skillId(), skill.name(), null)).toList();
    }

    /** "HRM16" khi dự án là HRM → "HRM-16"; dạng khác → null. */
    static String withDash(String malformed, String projectCode) {
        if (malformed == null || projectCode == null) {
            return null;
        }
        String code = projectCode.toUpperCase(java.util.Locale.ROOT);
        String compact = malformed.replaceAll("[\\s_.]", "");
        if (compact.startsWith(code) && compact.length() > code.length()
                && compact.substring(code.length()).matches("\\d+")) {
            return code + "-" + compact.substring(code.length());
        }
        return null;
    }

    /** Khoảng của câu "ai còn trống" / "rủi ro": mặc định 4 tuần từ {@code defaultFrom}, dài nhất 26 tuần. */
    private static LocalDate[] viewRange(Parsed parsed, List<String> notes, LocalDate defaultFrom) {
        LocalDate from = parsed.from() == null ? defaultFrom : parsed.from();
        LocalDate to = parsed.to() == null ? from.plusDays(DEFAULT_VIEW_DAYS - 1L) : parsed.to();
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_VIEW_DAYS) {
            to = from.plusDays(MAX_VIEW_DAYS - 1L);
            notes.add("RANGE_CLAMPED");
        }
        return new LocalDate[]{from, to};
    }

    /** Đổi kỹ năng câu nêu bằng chữ sang danh mục; không khớp thì giữ chữ để giao diện báo. */
    private void matchSkills(List<SkillAsk> asks, List<ProfileSkill> skills, List<String> unmatched,
                             List<String> notes) {
        Map<UUID, ProfileSkill> byId = new LinkedHashMap<>();
        for (SkillAsk ask : asks) {
            Optional<SkillCatalogEntry> found = index.matchSkill(ask.name());
            if (found.isEmpty()) {
                unmatched.add(ask.name());
                continue;
            }
            SkillCatalogEntry skill = found.get();
            byId.merge(skill.id(), new ProfileSkill(skill.id(), skill.name(), ask.minLevel()),
                    (a, b) -> a.minLevel() == null || (b.minLevel() != null && b.minLevel() > a.minLevel()) ? b : a);
        }
        skills.addAll(byId.values());
        if (!unmatched.isEmpty()) {
            notes.add("SKILL_NOT_IN_CATALOG");
        }
    }

    /** Văn phòng câu nêu: khớp tên không phân biệt dấu, hoa thường, hoặc tên chứa / nằm trong chữ đã nêu. */
    static Optional<OrgUnitRefResponse> office(String asked, List<OrgUnitRefResponse> offices, List<String> notes) {
        if (asked == null) {
            return Optional.empty();
        }
        String wanted = CatalogText.fold(asked).strip();
        Optional<OrgUnitRefResponse> exact = offices.stream()
                .filter(office -> CatalogText.fold(office.name()).strip().equals(wanted)).findFirst();
        Optional<OrgUnitRefResponse> found = exact.isPresent() ? exact : offices.stream()
                .filter(office -> {
                    String name = CatalogText.fold(office.name());
                    return !wanted.isEmpty() && (name.contains(wanted) || wanted.contains(name));
                })
                .findFirst();
        if (found.isEmpty()) {
            notes.add("OFFICE_NOT_FOUND");
        }
        return found;
    }

    private static List<Understood> previous(List<AssistantTurn> history) {
        if (history == null || history.isEmpty()) {
            return List.of();
        }
        List<Understood> list = history.stream().map(AssistantTurn::understood).filter(u -> u != null).toList();
        return list.size() > MAX_PREVIOUS_TURNS ? list.subList(list.size() - MAX_PREVIOUS_TURNS, list.size()) : list;
    }

    private static Understood understood(Parsed parsed, TaskRef task, boolean virtualWork, List<ProfileSkill> skills,
                                         List<String> unmatched, OrgUnitRefResponse office, LocalDate from,
                                         LocalDate to) {
        return understood(parsed, task, virtualWork, skills, unmatched, office, from, to, parsed.hours());
    }

    private static Understood understood(Parsed parsed, TaskRef task, boolean virtualWork, List<ProfileSkill> skills,
                                         List<String> unmatched, OrgUnitRefResponse office, LocalDate from,
                                         LocalDate to, Integer hours) {
        return new Understood(parsed.intent().name(), task, virtualWork, parsed.workDescription(), List.copyOf(skills),
                List.copyOf(unmatched), parsed.headcount(), hours, parsed.scope(),
                office == null ? null : office.id(), office == null ? null : office.name(), from, to);
    }

    private static List<String> distinct(List<String> notes) {
        return notes.stream().distinct().toList();
    }
}
