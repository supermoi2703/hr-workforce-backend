package com.hrmworkforce.backend.modules.project.dto;

import com.hrmworkforce.backend.modules.project.enums.CapacityFlag;
import com.hrmworkforce.backend.modules.project.enums.MemberSource;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.enums.ProjectStatus;
import com.hrmworkforce.backend.modules.project.enums.ProjectType;
import com.hrmworkforce.backend.modules.project.enums.RiskCode;
import com.hrmworkforce.backend.modules.project.enums.SprintStatus;
import com.hrmworkforce.backend.modules.project.enums.TaskEventKind;
import com.hrmworkforce.backend.modules.project.enums.TaskPriority;
import com.hrmworkforce.backend.modules.project.enums.TaskStatus;
import com.hrmworkforce.backend.modules.project.enums.TaskType;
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

    // ===== Đội

    public record WorkTeamRequest(
            @NotBlank @Pattern(regexp = "^[A-Z0-9][A-Z0-9_-]{1,19}$") String code,
            @NotBlank @Size(max = 150) String name,
            @Size(max = 500) String description,
            UUID leadEmployeeId,
            Boolean active) {
    }

    public record WorkTeamResponse(UUID id, String code, String name, String description, Person lead, boolean active,
                                   int memberCount, boolean canManage, Long version) {
    }

    public record WorkTeamDetail(WorkTeamResponse team, List<Person> members) {
    }

    // ===== Dự án

    public record ProjectCreateRequest(
            @NotBlank @Pattern(regexp = "^[A-Z][A-Z0-9]{1,9}$") String code,
            @NotBlank @Size(max = 200) String name,
            @Size(max = 2000) String description,
            @NotNull ProjectType type,
            Boolean billable,
            @NotNull UUID pmEmployeeId,
            UUID ownerDepartmentId,
            Boolean sprintEnabled,
            LocalDate startDate,
            LocalDate endDate) {
    }

    public record ProjectUpdateRequest(
            @NotBlank @Size(max = 200) String name,
            @Size(max = 2000) String description,
            @NotNull ProjectType type,
            Boolean billable,
            @NotNull UUID pmEmployeeId,
            UUID ownerDepartmentId,
            Boolean sprintEnabled,
            LocalDate startDate,
            LocalDate endDate,
            @NotNull Long version) {
    }

    public record ProjectListItem(UUID id, String code, String name, ProjectType type, ProjectStatus status,
                                  boolean sprintEnabled, Person pm, LocalDate startDate, LocalDate endDate,
                                  int memberCount, int taskCount, ProjectRole myRole) {
    }

    public record ProjectCan(boolean viewTasks, boolean manageProject, boolean manageMembers, boolean createTask,
                             boolean editAnyTask, boolean manageSprint, boolean logWork) {
    }

    public record ProjectResponse(UUID id, String code, String name, String description, ProjectType type,
                                  boolean billable, ProjectStatus status, boolean sprintEnabled, Person pm,
                                  UUID ownerDepartmentId, LocalDate startDate, LocalDate endDate, Long version,
                                  ProjectRole myRole, ProjectCan can) {
    }

    // ===== Thành viên

    public record MemberRequest(@NotNull UUID employeeId, @NotNull ProjectRole role,
                                @Min(0) @Max(100) Integer allocationPercent) {
    }

    public record MemberUpdateRequest(@NotNull ProjectRole role, @NotNull @Min(0) @Max(100) Integer allocationPercent) {
    }

    public record AttachTeamRequest(@NotNull UUID workTeamId) {
    }

    public record MemberResponse(Person person, ProjectRole role, MemberSource source, String sourceTeamName,
                                 int allocationPercent, int totalAllocationPercent, LocalDate joinedOn,
                                 int openTasks) {
    }

    public record AttachedTeam(UUID workTeamId, String code, String name, int memberCount) {
    }

    public record MembersResponse(List<AttachedTeam> teams, List<MemberResponse> members) {
    }

    // ===== Việc

    public record TaskRequest(
            TaskType type,
            @NotBlank @Size(max = 300) String title,
            @Size(max = 20000) String description,
            TaskPriority priority,
            UUID assigneeId,
            UUID parentId,
            UUID workTeamId,
            UUID sprintId,
            LocalDate dueDate,
            @Min(0) @Max(100000) Integer estimateMinutes,
            @Min(0) @Max(100000) Integer remainingMinutes,
            List<UUID> skillIds,
            Long version) {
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
                           Long version) {
    }

    public record TaskCan(boolean edit, boolean transition, boolean cancel, boolean delete, boolean assign,
                          boolean comment, boolean logWork) {
    }

    public record LinkedTask(UUID linkId, UUID taskId, String key, String title, TaskStatus status) {
    }

    public record SkillRef(UUID id) {
    }

    public record TaskResponse(TaskCard card, UUID projectId, String projectCode, String description, Person reporter,
                               UUID workTeamId, Instant startedAt, Instant completedAt, Instant createdAt,
                               LinkedTask parent, List<LinkedTask> children, List<LinkedTask> blocks,
                               List<LinkedTask> blockedBy, List<UUID> skillIds, TaskCan can) {
    }

    public record CommentResponse(UUID id, Person author, String body, Instant createdAt) {
    }

    public record EventResponse(UUID id, String taskKey, Person actor, TaskEventKind kind, String from, String to,
                                Instant occurredAt) {
    }

    public record MyWorkItem(TaskCard card, UUID projectId, String projectCode, String projectName) {
    }

    public record MyWorkResponse(List<MyWorkItem> tasks, int weekCapacityMinutes, int weekLoadMinutes) {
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

    public record WeekCell(LocalDate weekStart, int capacityMinutes, int loadMinutes, int leaveDays,
                           List<CapacityFlag> flags) {
    }

    public record PersonCapacity(Person person, int allocationPercent, List<WeekCell> weeks) {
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
