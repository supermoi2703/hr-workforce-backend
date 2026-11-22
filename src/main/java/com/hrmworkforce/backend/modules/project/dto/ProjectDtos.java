package com.hrmworkforce.backend.modules.project.dto;

import com.hrmworkforce.backend.modules.project.enums.CapacityFlag;
import com.hrmworkforce.backend.modules.project.enums.RiskCode;
import com.hrmworkforce.backend.modules.project.enums.SprintStatus;
import com.hrmworkforce.backend.modules.project.enums.TaskEventKind;
import com.hrmworkforce.backend.modules.project.enums.TaskPriority;
import com.hrmworkforce.backend.modules.project.enums.TaskStatus;
import com.hrmworkforce.backend.modules.project.enums.TaskType;
import com.hrmworkforce.backend.modules.project.enums.WorkPhase;
import com.hrmworkforce.backend.modules.project.enums.WorkloadZone;
import com.hrmworkforce.backend.modules.project.enums.ZoneReason;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// DTO của module project. Thời lượng luôn là số phút, ngày theo giờ văn phòng.
public final class ProjectDtos {

    private ProjectDtos() {
    }

    public record Person(UUID id, String employeeCode, String fullName) {
    }

    // ===== Chọn người cho đề xuất phân bổ (3.4)

    /**
     * Một người có thể đưa vào dự án.
     *
     * @param load tải của người đó trong khoảng đã hỏi (không kèm từng tuần); null khi chưa hỏi khoảng ngày
     */
    public record Candidate(Person person, boolean alreadyInProject, LoadSummary load) {
    }

    /**
     * Tải của một người trong một tuần (README mục 7.2).
     *
     * @param percent tải ÷ năng lực, làm tròn; null khi năng lực bằng 0 mà vẫn có tải
     */
    public record LoadWeek(LocalDate weekStart, int capacityMinutes, int loadMinutes, Integer percent,
                           WorkloadZone zone) {
    }

    /**
     * Tải của một người trong một khoảng: vùng chung, lý do, tuần nặng nhất (README mục 7.2).
     *
     * @param peakWeek           null khi khoảng không có tuần nào
     * @param unscheduledMinutes phần còn lại của việc chưa lên lịch (không có hạn, không trong sprint)
     * @param weeks              từng tuần; rỗng ở chỗ chỉ cần tóm tắt (danh sách ứng viên)
     */
    public record LoadSummary(WorkloadZone zone, List<ZoneReason> reasons, LoadWeek peakWeek, int unscheduledMinutes,
                              List<LoadWeek> weeks) {
    }

    /**
     * Giá trị đang có trên form việc, để xem trước tải nếu giao cho {@code employeeId}.
     *
     * @param taskId          việc đang sửa; null = việc mới
     * @param estimateMinutes ước lượng trên form; null = giữ của việc (việc mới thì 0)
     */
    public record AssignPreviewRequest(UUID taskId, @NotNull UUID employeeId, @Min(0) Integer estimateMinutes,
                                       LocalDate startDate, LocalDate dueDate, UUID sprintId) {
    }

    /**
     * @param scheduled false = việc chưa có hạn (không trong sprint): chưa lên lịch, không xét vùng
     * @param load      tải của người đó trong khoảng của việc, đã cộng việc này; null khi chưa lên lịch
     */
    public record AssignPreview(boolean scheduled, LoadSummary load) {
    }

    public record SprintModeRequest(@NotNull Boolean enabled) {
    }

    // ===== Việc

    public record TaskRequest(
            TaskType type,
            Boolean common,
            @NotBlank @Size(max = 300) String title,
            @Size(max = 20000) String description,
            TaskPriority priority,
            UUID assigneeId,
            UUID parentId,
            UUID sprintId,
            LocalDate dueDate,
            @Min(0) @Max(100000) Integer estimateMinutes,
            @Min(0) @Max(100000) Integer remainingMinutes,
            // Cách cũ: chỉ danh sách kỹ năng, không có mức. Giữ để client cũ chạy; có `skills` thì bỏ qua trường này.
            List<UUID> skillIds,
            Long version,
            LocalDate startDate,
            UUID workCategoryId,
            @Size(max = 20) List<@Valid @NotNull TaskSkillInput> skills) {
    }

    /** Kỹ năng của việc kèm mức tối thiểu 1–5; null = chỉ cần có kỹ năng. */
    public record TaskSkillInput(@NotNull UUID skillId, @Min(1) @Max(5) Integer minLevel) {
    }

    public record TransitionRequest(@NotNull TaskStatus to, @NotNull Long version) {
    }

    public record AssignRequest(UUID assigneeId, @NotNull Long version) {
    }

    public record MoveSprintRequest(UUID sprintId, @NotNull Long version) {
    }

    public record CommentRequest(@NotBlank @Size(max = 5000) String body) {
    }

    public record LinkRequest(@NotBlank String targetKey, @NotNull LinkDirection direction) {
    }

    public enum LinkDirection {
        BLOCKS, BLOCKED_BY
    }

    public record TaskCard(UUID id, String key, String title, TaskType type, TaskStatus status, TaskPriority priority,
                           Person assignee, LocalDate dueDate, Integer estimateMinutes, Integer remainingMinutes,
                           int loggedMinutes, UUID sprintId, UUID parentId, boolean blocked, boolean overdue,
                           boolean common, Long version, LocalDate startDate, UUID workCategoryId,
                           LocalDate scheduledStart, LocalDate scheduledEnd) {
    }

    public record TaskCan(boolean edit, boolean transition, boolean cancel, boolean delete, boolean assign,
                          boolean comment, boolean logWork) {
    }

    public record LinkedTask(UUID linkId, UUID taskId, String key, String title, TaskStatus status) {
    }

    public record SkillRef(UUID id) {
    }

    public record TaskSkillRef(UUID id, Integer minLevel) {
    }

    public record WorkCategoryRef(UUID id, String code, String name) {
    }

    public record TaskResponse(TaskCard card, UUID projectId, String projectCode, String description, Person reporter,
                               boolean common, Instant startedAt, Instant completedAt, Instant createdAt,
                               LinkedTask parent, List<LinkedTask> children, List<LinkedTask> blocks,
                               List<LinkedTask> blockedBy, List<UUID> skillIds, TaskCan can,
                               List<TaskSkillRef> skills, WorkCategoryRef workCategory) {
    }

    // ===== Nhóm công việc

    public record WorkCategorySkillInput(@NotNull UUID skillId, @NotNull @Min(1) @Max(5) Integer minLevel) {
    }

    public record WorkCategoryRequest(
            @NotBlank @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9_-]{1,39}$") String code,
            @NotBlank @Size(max = 100) String name,
            @Size(max = 500) String description,
            @NotNull WorkPhase phase,
            @NotNull @Min(1) @Max(100000) Integer defaultMinutes,
            @Min(0) @Max(1000) Integer sortOrder,
            @Size(max = 20) List<@Valid @NotNull WorkCategorySkillInput> skills) {
    }

    public record WorkCategorySkillRef(UUID skillId, int minLevel) {
    }

    public record WorkCategoryResponse(UUID id, String code, String name, String description, WorkPhase phase,
                                       int defaultMinutes, int sortOrder, boolean active,
                                       List<WorkCategorySkillRef> skills) {
    }

    public record CommentResponse(UUID id, Person author, String body, Instant createdAt) {
    }

    public record EventResponse(UUID id, String taskKey, Person actor, TaskEventKind kind, String from, String to,
                                Instant occurredAt) {
    }

    public record MyWorkItem(TaskCard card, UUID projectId, String projectCode, String projectName) {
    }

    /** @param weekZone vùng của tuần này (README mục 7.2) */
    public record MyWorkResponse(List<MyWorkItem> tasks, int weekCapacityMinutes, int weekLoadMinutes,
                                 WorkloadZone weekZone) {
    }

    // ===== Sprint

    public record SprintRequest(@NotBlank @Size(max = 100) String name, @Size(max = 500) String goal,
                                @NotNull LocalDate startDate, @NotNull LocalDate endDate) {
    }

    public record SprintCloseRequest(UUID moveToSprintId) {
    }

    public record SprintResponse(UUID id, String name, String goal, SprintStatus status, LocalDate startDate,
                                 LocalDate endDate, Integer committedMinutes, int taskCount, int doneCount,
                                 int plannedMinutes, int doneMinutes) {
    }

    public record SprintPersonCapacity(Person person, int capacityMinutes, int assignedMinutes, int leaveDays,
                                       boolean overloaded) {
    }

    // ===== Năng lực, rủi ro, tổng quan

    /** @param zone vùng của tuần (README mục 7.2); tải là tổng mọi dự án */
    public record WeekCell(LocalDate weekStart, int capacityMinutes, int loadMinutes, int leaveDays,
                           List<CapacityFlag> flags, WorkloadZone zone) {
    }

    /** @param unscheduledMinutes phần còn lại của việc chưa lên lịch, trên mọi dự án */
    public record PersonCapacity(Person person, List<WeekCell> weeks, int unscheduledMinutes) {
    }

    public record CapacityResponse(List<LocalDate> weeks, List<PersonCapacity> people) {
    }

    public record RiskItem(UUID taskId, String key, String title, Person assignee, LocalDate dueDate,
                           Integer remainingMinutes, List<RiskCode> codes, List<LocalDate> leaveDays, boolean high) {
    }

    public record Suggestion(Person person, int freeMinutes, boolean onLeaveOnDue, int leaveDays, int matchedSkills,
                             int requiredSkills, int openTasks, boolean enoughTime) {
    }

    public record WorkloadRow(Person person, int openTasks, int remainingMinutes) {
    }

    public record ProjectOverview(int unassigned, int highPriority, int overdue, int blocked, int risks,
                                  Map<TaskStatus, Integer> byStatus, Map<TaskPriority, Integer> byPriority,
                                  int estimateMinutes, int loggedMinutes, int remainingMinutes,
                                  List<WorkloadRow> workload, SprintResponse activeSprint,
                                  List<EventResponse> recentEvents) {
    }

    public record WeekCount(LocalDate weekStart, int completed) {
    }

    public record SprintResult(String name, Integer committedMinutes, int doneMinutes) {
    }

    public record ProjectMetrics(Double avgCycleHours, Double onTimeRate, Double estimateErrorRate, int reassignCount,
                                 Map<TaskStatus, Double> avgHoursInStatus, List<WeekCount> throughput,
                                 List<SprintResult> sprints) {
    }
}
