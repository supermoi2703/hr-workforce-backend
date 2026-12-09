package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.AssignRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.BaselineRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.LinkedTask;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.MoveSprintRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.TaskBaseline;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.TaskCard;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.TaskRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.TaskResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.TaskSkillInput;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.TaskSkillRef;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.TransitionRequest;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.Sprint;
import com.hrmworkforce.backend.modules.project.entity.Task;
import com.hrmworkforce.backend.modules.project.entity.TaskLink;
import com.hrmworkforce.backend.modules.project.entity.TaskSkill;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.enums.SprintStatus;
import com.hrmworkforce.backend.modules.project.enums.TaskEventKind;
import com.hrmworkforce.backend.modules.project.enums.TaskPriority;
import com.hrmworkforce.backend.modules.project.enums.TaskStatus;
import com.hrmworkforce.backend.modules.project.enums.TaskType;
import com.hrmworkforce.backend.modules.project.repository.ProjectRepository;
import com.hrmworkforce.backend.modules.project.repository.SprintRepository;
import com.hrmworkforce.backend.modules.project.repository.TaskCommentRepository;
import com.hrmworkforce.backend.modules.project.repository.TaskLinkRepository;
import com.hrmworkforce.backend.modules.project.repository.TaskRepository;
import com.hrmworkforce.backend.modules.project.repository.TaskSkillRepository;
import com.hrmworkforce.backend.modules.skill.service.SkillQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TaskService {

    // Cột "Xong" trên Board chỉ hiện việc xong gần đây.
    private static final Duration DONE_ON_BOARD = Duration.ofDays(14);
    // Ghi chú của BASELINE_SET khi chụp lại mốc vì đổi người làm (FE dịch).
    static final String BASELINE_REASSIGNED = "reassigned";

    private final TaskRepository taskRepository;
    private final TaskLinkRepository linkRepository;
    private final TaskSkillRepository skillRepository;
    private final ProjectRepository projectRepository;
    private final SprintRepository sprintRepository;
    private final TaskCommentRepository commentRepository;
    private final SkillQueryService skillQueryService;
    private final WorkCategoryService workCategoryService;
    private final ProjectWorkAccess access;
    private final TaskEventRecorder events;
    private final TaskViews views;
    private final ProjectPeople people;
    private final CurrentUserProvider currentUser;
    private final Clock clock;

    public PageResponse<TaskCard> list(UUID projectId, TaskStatus status, UUID assigneeId, String q, Pageable pageable) {
        access.require(access.load(projectId), ProjectAction.VIEW_TASK_CONTENT);
        String pattern = q == null || q.isBlank() ? "%" : "%" + q.trim().toLowerCase() + "%";
        Page<Task> page = taskRepository.search(projectId, status == null, status == null ? TaskStatus.TODO : status,
                assigneeId == null, assigneeId == null ? new UUID(0, 0) : assigneeId, pattern, pageable);
        return PageResponse.from(new PageImpl<>(views.cards(page.getContent()), pageable, page.getTotalElements()));
    }

    public List<TaskCard> board(UUID projectId, UUID sprintId, UUID assigneeId) {
        access.require(access.load(projectId), ProjectAction.VIEW_TASK_CONTENT);
        Instant doneSince = clock.instant().minus(DONE_ON_BOARD);
        List<Task> tasks = taskRepository.findByProjectId(projectId).stream()
                .filter(t -> t.getStatus() != TaskStatus.CANCELLED && !t.isCommon())
                .filter(t -> t.getStatus() != TaskStatus.DONE || t.getCompletedAt() == null
                        || t.getCompletedAt().isAfter(doneSince))
                .filter(t -> sprintId == null || sprintId.equals(t.getSprintId()))
                .filter(t -> assigneeId == null || assigneeId.equals(t.getAssigneeEmployeeId()))
                .sorted(Comparator.comparing((Task t) -> t.getPriority().ordinal()).reversed()
                        .thenComparing(Task::getDueDate, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(Task::getNumber))
                .toList();
        return views.cards(tasks);
    }

    public TaskResponse getByKey(String key) {
        Task task = taskRepository.findByTaskKey(key.toUpperCase())
                .orElseThrow(() -> new BusinessException(ErrorCode.TASK_NOT_FOUND));
        Project project = access.load(task.getProjectId());
        requireVisible(project);
        return response(project, task);
    }

    @Transactional
    public TaskResponse create(UUID projectId, TaskRequest request) {
        Project project = access.load(projectId);
        access.requireWrite(project, ProjectAction.CREATE_TASK);
        boolean common = Boolean.TRUE.equals(request.common());
        validateAssignee(projectId, common ? null : request.assigneeId());
        requireAssignable(project, null, common ? null : request.assigneeId());
        validateParent(projectId, null, request.parentId());
        validateSprint(project, request.sprintId());
        validateDates(request.startDate(), request.dueDate());
        workCategoryService.requireUsable(request.workCategoryId(), null);
        int number = projectRepository.nextTaskNumber(projectId);
        Task task = new Task();
        task.setProjectId(projectId);
        task.setNumber(number);
        task.setTaskKey(project.getCode() + "-" + number);
        task.setReporterEmployeeId(currentUser.employeeId().orElse(null));
        task.setType(request.type() == null ? TaskType.TASK : request.type());
        task.setCommon(common);
        task.setTitle(request.title().trim());
        task.setDescription(request.description());
        task.setPriority(request.priority() == null ? TaskPriority.MEDIUM : request.priority());
        task.setAssigneeEmployeeId(common ? null : request.assigneeId());
        task.setParentId(request.parentId());
        task.setSprintId(request.sprintId());
        task.setDueDate(request.dueDate());
        task.setPlannedStartDate(request.startDate());
        task.setWorkCategoryId(request.workCategoryId());
        task.setEstimateMinutes(request.estimateMinutes());
        task.setRemainingMinutes(request.remainingMinutes() != null ? request.remainingMinutes() : request.estimateMinutes());
        taskRepository.saveAndFlush(task);
        replaceSkills(task, skillInputs(request, Map.of()));
        events.record(task, TaskEventKind.CREATED, null, task.getStatus().name());
        if (task.getAssigneeEmployeeId() != null) {
            events.record(task, TaskEventKind.ASSIGNEE_CHANGED, null, task.getAssigneeEmployeeId().toString());
        }
        return response(project, task);
    }

    @Transactional
    public TaskResponse update(UUID id, TaskRequest request) {
        Task task = load(id);
        Project project = access.load(task.getProjectId());
        access.requireEdit(project, task);
        ProjectWorkAccess.requireVersion(task.getVersion(), request.version());
        validateAssignee(project.getId(), request.assigneeId());
        requireAssignable(project, task.getAssigneeEmployeeId(), request.assigneeId());
        validateParent(project.getId(), task.getId(), request.parentId());
        validateDates(request.startDate(), request.dueDate());
        workCategoryService.requireUsable(request.workCategoryId(), task.getWorkCategoryId());

        if (!task.getTitle().equals(request.title().trim())) {
            events.record(task, TaskEventKind.TITLE_CHANGED, clip(task.getTitle()), clip(request.title().trim()));
            task.setTitle(request.title().trim());
        }
        boolean reassigned = changeAssignee(task, request.assigneeId());
        if (!Objects.equals(task.getDueDate(), request.dueDate())) {
            events.record(task, TaskEventKind.DUE_CHANGED, text(task.getDueDate()), text(request.dueDate()));
            task.setDueDate(request.dueDate());
        }
        if (!Objects.equals(task.getPlannedStartDate(), request.startDate())) {
            events.record(task, TaskEventKind.START_CHANGED, text(task.getPlannedStartDate()), text(request.startDate()));
            task.setPlannedStartDate(request.startDate());
        }
        task.setWorkCategoryId(request.workCategoryId());
        if (!Objects.equals(task.getEstimateMinutes(), request.estimateMinutes())) {
            events.record(task, TaskEventKind.ESTIMATE_CHANGED, text(task.getEstimateMinutes()), text(request.estimateMinutes()));
            if (request.remainingMinutes() == null) {
                int spent = task.getLoggedMinutes();
                task.setRemainingMinutes(request.estimateMinutes() == null ? null : Math.max(request.estimateMinutes() - spent, 0));
            }
            task.setEstimateMinutes(request.estimateMinutes());
        }
        if (request.remainingMinutes() != null) {
            if (!Objects.equals(task.getRemainingMinutes(), request.remainingMinutes())) {
                events.record(task, TaskEventKind.REMAINING_CHANGED, text(task.getRemainingMinutes()),
                        text(request.remainingMinutes()));
            }
            task.setRemainingMinutes(request.remainingMinutes());
        }
        TaskPriority priority = request.priority() == null ? task.getPriority() : request.priority();
        if (priority != task.getPriority()) {
            events.record(task, TaskEventKind.PRIORITY_CHANGED, task.getPriority().name(), priority.name());
            task.setPriority(priority);
        }
        task.setType(request.type() == null ? task.getType() : request.type());
        task.setDescription(request.description());
        task.setParentId(request.parentId());
        if (request.skills() != null || request.skillIds() != null) {
            Map<UUID, Integer> currentLevels = new HashMap<>();
            skillRepository.findByTaskId(task.getId()).forEach(row -> currentLevels.put(row.getSkillId(), row.getMinLevel()));
            replaceSkills(task, skillInputs(request, currentLevels));
        }
        if (reassigned) {
            resnapshotForNewAssignee(task);
        }
        taskRepository.flush();
        return response(project, task);
    }

    @Transactional
    public TaskResponse transition(UUID id, TransitionRequest request) {
        Task task = load(id);
        Project project = access.load(task.getProjectId());
        access.requireEdit(project, task);
        ProjectWorkAccess.requireVersion(task.getVersion(), request.version());
        TaskStatus from = task.getStatus();
        TaskStatus to = request.to();
        if (from == to) {
            return response(project, task);
        }
        if ((from == TaskStatus.CANCELLED || to == TaskStatus.CANCELLED)
                && !access.can(project, ProjectAction.EDIT_ANY_TASK)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        applyTransition(task, from, to);
        events.record(task, TaskEventKind.STATUS_CHANGED, from.name(), to.name());
        if (to == TaskStatus.IN_PROGRESS && task.getBaselineSetAt() == null) {
            snapshotBaseline(task, null);
        }
        taskRepository.flush();
        return response(project, task);
    }

    @Transactional
    public TaskResponse assign(UUID id, AssignRequest request) {
        Task task = load(id);
        Project project = access.load(task.getProjectId());
        access.requireEdit(project, task);
        ProjectWorkAccess.requireVersion(task.getVersion(), request.version());
        validateAssignee(project.getId(), request.assigneeId());
        requireAssignable(project, task.getAssigneeEmployeeId(), request.assigneeId());
        if (changeAssignee(task, request.assigneeId())) {
            resnapshotForNewAssignee(task);
        }
        taskRepository.flush();
        return response(project, task);
    }

    /*
     PM của dự án (hôm nay) sửa mốc, bắt buộc lý do. Trường null giữ mốc cũ (chưa có mốc thì lấy giá trị hiện tại).
     Đã có mốc thì lần đầu sang IN_PROGRESS không chụp đè nữa.
     */
    @Transactional
    public TaskResponse changeBaseline(UUID id, BaselineRequest request) {
        Task task = load(id);
        Project project = access.load(task.getProjectId());
        requireVisible(project);
        access.requireOpen(project);
        if (!isManagerToday(project)) {
            throw new BusinessException(ErrorCode.TASK_BASELINE_FORBIDDEN);
        }
        if (request.reason() == null || request.reason().isBlank()) {
            throw new BusinessException(ErrorCode.TASK_BASELINE_REASON_REQUIRED);
        }
        boolean has = task.getBaselineSetAt() != null;
        Integer estimate = request.estimateMinutes() != null ? request.estimateMinutes()
                : has ? task.getBaselineEstimateMinutes() : task.getEstimateMinutes();
        LocalDate due = request.dueDate() != null ? request.dueDate() : has ? task.getBaselineDueDate() : task.getDueDate();
        if (has && Objects.equals(estimate, task.getBaselineEstimateMinutes())
                && Objects.equals(due, task.getBaselineDueDate())) {
            return response(project, task);
        }
        String from = has ? baselineText(task.getBaselineEstimateMinutes(), task.getBaselineDueDate()) : null;
        task.setBaselineEstimateMinutes(estimate);
        task.setBaselineDueDate(due);
        task.setBaselineSetAt(clock.instant());
        events.record(task, TaskEventKind.BASELINE_CHANGED, from, baselineText(estimate, due), request.reason().trim());
        taskRepository.flush();
        return response(project, task);
    }

    @Transactional
    public TaskResponse moveToSprint(UUID id, MoveSprintRequest request) {
        Task task = load(id);
        Project project = access.load(task.getProjectId());
        access.requireWrite(project, ProjectAction.MANAGE_SPRINT);
        ProjectWorkAccess.requireVersion(task.getVersion(), request.version());
        validateSprint(project, request.sprintId());
        if (!Objects.equals(task.getSprintId(), request.sprintId())) {
            events.record(task, TaskEventKind.SPRINT_CHANGED, text(task.getSprintId()), text(request.sprintId()));
            task.setSprintId(request.sprintId());
            taskRepository.flush();
        }
        return response(project, task);
    }

    @Transactional
    public void delete(UUID id) {
        Task task = load(id);
        Project project = access.load(task.getProjectId());
        access.requireWrite(project, ProjectAction.EDIT_ANY_TASK);
        if (task.getLoggedMinutes() > 0) {
            throw new BusinessException(ErrorCode.TASK_HAS_WORKLOG);
        }
        // Xoá kéo theo bình luận và lịch sử nên chỉ cho việc vừa tạo nhầm. Còn lại dùng huỷ để giữ dữ liệu.
        boolean hasChildren = !taskRepository.findByParentId(id).isEmpty();
        if (task.getStatus() != TaskStatus.TODO || hasChildren || commentRepository.existsByTaskId(id)) {
            throw new BusinessException(ErrorCode.TASK_NOT_DELETABLE);
        }
        taskRepository.delete(task);
    }

    public Task load(UUID id) {
        return taskRepository.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.TASK_NOT_FOUND));
    }

    public void requireVisible(Project project) {
        if (!access.can(project, ProjectAction.VIEW_TASK_CONTENT)) {
            throw new BusinessException(ErrorCode.TASK_NOT_FOUND);
        }
    }

    // Thời điểm hoàn thành và giờ còn lại đổi theo trạng thái (đặc tả mục 5.3). Hàm thuần theo dữ liệu việc để dễ test.
    void applyTransition(Task task, TaskStatus from, TaskStatus to) {
        task.setStatus(to);
        if (to == TaskStatus.IN_PROGRESS && task.getStartedAt() == null) {
            task.setStartedAt(clock.instant());
        }
        if (to == TaskStatus.DONE) {
            task.setCompletedAt(clock.instant());
            task.setRemainingMinutes(0);
        } else if (from == TaskStatus.DONE) {
            task.setCompletedAt(null);
            if (task.getEstimateMinutes() != null) {
                task.setRemainingMinutes(Math.max(task.getEstimateMinutes() - task.getLoggedMinutes(), 0));
            }
        }
    }

    private boolean changeAssignee(Task task, UUID assigneeId) {
        if (!Objects.equals(task.getAssigneeEmployeeId(), assigneeId)) {
            events.record(task, TaskEventKind.ASSIGNEE_CHANGED, text(task.getAssigneeEmployeeId()), text(assigneeId));
            task.setAssigneeEmployeeId(assigneeId);
            return true;
        }
        return false;
    }

    // Mốc = ước lượng và hạn hiện tại. Sửa ước lượng / hạn bình thường không đi qua đây.
    private void snapshotBaseline(Task task, String note) {
        String from = task.getBaselineSetAt() == null ? null
                : baselineText(task.getBaselineEstimateMinutes(), task.getBaselineDueDate());
        task.setBaselineEstimateMinutes(task.getEstimateMinutes());
        task.setBaselineDueDate(task.getDueDate());
        task.setBaselineSetAt(clock.instant());
        events.record(task, TaskEventKind.BASELINE_SET, from, baselineText(task.getEstimateMinutes(), task.getDueDate()),
                note);
    }

    // Đổi người khi đã có mốc: chụp lại cho người mới. Bỏ giao (null) thì giữ mốc tới khi có người mới.
    private void resnapshotForNewAssignee(Task task) {
        if (task.getBaselineSetAt() != null && task.getAssigneeEmployeeId() != null) {
            snapshotBaseline(task, BASELINE_REASSIGNED);
        }
    }

    private boolean isManagerToday(Project project) {
        UUID me = currentUser.employeeId().orElse(null);
        return me != null && access.roleOn(project.getId(), me, access.today())
                .filter(role -> role == ProjectRole.PM).isPresent();
    }

    // Giá trị mốc trong lịch sử: "ước lượng|hạn", phần trống là không có.
    private static String baselineText(Integer estimate, LocalDate due) {
        return (estimate == null ? "" : estimate.toString()) + "|" + (due == null ? "" : due.toString());
    }

    private void validateAssignee(UUID projectId, UUID assigneeId) {
        if (assigneeId == null) {
            return;
        }
        ProjectRole role = access.currentRole(projectId, assigneeId).orElse(null);
        boolean available = people.summaries(List.of(assigneeId)).stream().anyMatch(ProjectPeople::isAvailable);
        if (role == null || role == ProjectRole.OBSERVER || !available) {
            throw new BusinessException(ErrorCode.PROJECT_MEMBER_INVALID);
        }
    }

    /*
     Người không điều phối dự án (thành viên tạo / sửa việc của mình) chỉ giao cho chính mình hoặc để trống: giao việc cho
     người khác là việc của PM. Người làm không đổi thì không kiểm (thành viên sửa việc PM đã giao cho người khác).
     */
    private void requireAssignable(Project project, UUID current, UUID next) {
        if (next == null || next.equals(current) || access.can(project, ProjectAction.EDIT_ANY_TASK)) {
            return;
        }
        if (!next.equals(currentUser.employeeId().orElse(null))) {
            throw new BusinessException(ErrorCode.TASK_ASSIGN_OTHERS_FORBIDDEN);
        }
    }

    private void validateParent(UUID projectId, UUID taskId, UUID parentId) {
        if (parentId == null) {
            return;
        }
        Task parent = taskRepository.findById(parentId).orElseThrow(() -> new BusinessException(ErrorCode.TASK_INVALID_PARENT));
        boolean hasChildren = taskId != null && !taskRepository.findByParentId(taskId).isEmpty();
        if (!parent.getProjectId().equals(projectId) || parent.getParentId() != null || parentId.equals(taskId) || hasChildren) {
            throw new BusinessException(ErrorCode.TASK_INVALID_PARENT);
        }
    }

    private void validateSprint(Project project, UUID sprintId) {
        if (sprintId == null) {
            return;
        }
        if (!project.isSprintEnabled()) {
            throw new BusinessException(ErrorCode.SPRINT_DISABLED);
        }
        Sprint sprint = sprintRepository.findById(sprintId).orElseThrow(() -> new BusinessException(ErrorCode.SPRINT_NOT_FOUND));
        if (!sprint.getProjectId().equals(project.getId())) {
            throw new BusinessException(ErrorCode.SPRINT_NOT_FOUND);
        }
        if (sprint.getStatus() == SprintStatus.CLOSED) {
            throw new BusinessException(ErrorCode.SPRINT_INVALID_STATE);
        }
    }

    private static void validateDates(LocalDate start, LocalDate due) {
        if (start != null && due != null && start.isAfter(due)) {
            throw new BusinessException(ErrorCode.TASK_INVALID_DATES);
        }
    }

    /*
     Kỹ năng và mức tối thiểu từ yêu cầu. Có `skills` thì dùng `skills`. Client cũ chỉ gửi `skillIds`: giữ mức đã lưu của
     kỹ năng vẫn còn, kỹ năng mới thì không có mức. Không gửi gì: danh sách rỗng.
     */
    private static Map<UUID, Integer> skillInputs(TaskRequest request, Map<UUID, Integer> currentLevels) {
        Map<UUID, Integer> levels = new LinkedHashMap<>();
        if (request.skills() != null) {
            for (TaskSkillInput input : request.skills()) {
                levels.putIfAbsent(input.skillId(), input.minLevel());
            }
        } else if (request.skillIds() != null) {
            request.skillIds().forEach(id -> levels.putIfAbsent(id, currentLevels.get(id)));
        }
        return levels;
    }

    private void replaceSkills(Task task, Map<UUID, Integer> levels) {
        skillRepository.deleteByTaskId(task.getId());
        skillRepository.flush();
        for (Map.Entry<UUID, Integer> entry : levels.entrySet()) {
            if (!skillQueryService.skillExists(entry.getKey())) {
                throw new BusinessException(ErrorCode.SKILL_NOT_FOUND);
            }
            TaskSkill row = new TaskSkill();
            row.setTaskId(task.getId());
            row.setSkillId(entry.getKey());
            row.setMinLevel(entry.getValue());
            skillRepository.save(row);
        }
        skillRepository.flush();
    }

    private TaskResponse response(Project project, Task task) {
        List<TaskLink> blocks = linkRepository.findByBlockerTaskId(task.getId());
        List<TaskLink> blockedBy = linkRepository.findByBlockedTaskId(task.getId());
        Set<UUID> ids = new HashSet<>();
        blocks.forEach(l -> ids.add(l.getBlockedTaskId()));
        blockedBy.forEach(l -> ids.add(l.getBlockerTaskId()));
        if (task.getParentId() != null) {
            ids.add(task.getParentId());
        }
        Map<UUID, Task> related = taskRepository.findAllById(ids).stream().collect(Collectors.toMap(Task::getId, Function.identity()));
        List<LinkedTask> children = taskRepository.findByParentId(task.getId()).stream()
                .sorted(Comparator.comparing(Task::getNumber)).map(t -> linked(null, t)).toList();
        Task parent = task.getParentId() == null ? null : related.get(task.getParentId());
        List<TaskSkill> skills = skillRepository.findByTaskId(task.getId()).stream()
                .sorted(Comparator.comparing(TaskSkill::getId)) // uuidv7: theo thứ tự thêm
                .toList();
        return new TaskResponse(views.card(task), project.getId(), project.getCode(), task.getDescription(),
                people.of(task.getReporterEmployeeId()), task.isCommon(), task.getStartedAt(), task.getCompletedAt(),
                task.getCreatedAt(), parent == null ? null : linked(null, parent), children,
                new ArrayList<>(blocks.stream().map(l -> linked(l.getId(), related.get(l.getBlockedTaskId()))).toList()),
                new ArrayList<>(blockedBy.stream().map(l -> linked(l.getId(), related.get(l.getBlockerTaskId()))).toList()),
                skills.stream().map(TaskSkill::getSkillId).toList(),
                access.taskCan(project, task),
                skills.stream().map(row -> new TaskSkillRef(row.getSkillId(), row.getMinLevel())).toList(),
                workCategoryService.ref(task.getWorkCategoryId()),
                new TaskBaseline(task.getBaselineEstimateMinutes(), task.getBaselineDueDate(), task.getBaselineSetAt(),
                        !project.isClosed() && isManagerToday(project)));
    }

    private static LinkedTask linked(UUID linkId, Task t) {
        return new LinkedTask(linkId, t.getId(), t.getTaskKey(), t.getTitle(), t.getStatus());
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }

    private static String clip(String value) {
        return value.length() <= 100 ? value : value.substring(0, 100);
    }
}
