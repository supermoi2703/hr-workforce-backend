package com.hrmworkforce.backend.modules.project.dto;

import com.hrmworkforce.backend.modules.project.enums.CapacityFlag;
import com.hrmworkforce.backend.modules.project.enums.RiskCode;
import com.hrmworkforce.backend.modules.project.enums.SprintStatus;
import com.hrmworkforce.backend.modules.project.enums.SuggestionReasonCode;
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

    /**
     * Một người trong các response của module dự án.
     *
     * @param avatarUrl link xem ảnh hồ sơ, có hạn ngắn (khoảng 10 phút); null = chưa có ảnh hoặc không ký được link,
     *                  giao diện hiện chữ cái đầu
     */
    public record Person(UUID id, String employeeCode, String fullName, String avatarUrl) {

        public Person withAvatarUrl(String url) {
            return new Person(id, employeeCode, fullName, url);
        }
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
                           WorkloadZone zone, int overtimeMinutes) {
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
                               List<TaskSkillRef> skills, WorkCategoryRef workCategory, TaskBaseline baseline) {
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
                                       List<WorkCategorySkillRef> skills, long taskCount) {
    }

    public record CommentResponse(UUID id, Person author, String body, Instant createdAt) {
    }

    public record EventResponse(UUID id, String taskKey, Person actor, TaskEventKind kind, String from, String to,
                                Instant occurredAt, String note) {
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

    // ===== Gợi ý người cho một việc (workload bước 4, README mục 7.3)

    /**
     * Gợi ý người cho một việc. Hệ thống chỉ gợi ý, không tự giao.
     *
     * @param scheduled          việc có hạn hiệu lực (của việc hoặc của sprint); false = chỉ xét tải hiện tại
     * @param missingEstimate    việc chưa có giờ còn lại; true = chỉ xét tải hiện tại, không cộng việc này
     * @param outsideNeedsSkills việc chưa khai kỹ năng nên không tìm người ngoài dự án
     * @param from               đầu khoảng đã xét
     * @param to                 cuối khoảng đã xét
     * @param members            thành viên dự án, đã xếp hạng
     * @param outside            người ngoài dự án đã xếp hạng, tối đa {@code outsideLimit}
     * @param outsideTotal       số người ngoài dự án qua được lọc (để hiện "xem thêm")
     */
    public record AssigneeSuggestions(boolean scheduled, boolean missingEstimate, boolean outsideNeedsSkills,
                                      LocalDate from, LocalDate to, List<SuggestionCandidate> members,
                                      List<SuggestionCandidate> outside, int outsideTotal,
                                      SuggestionExclusions excluded) {
    }

    /**
     * Một người được gợi ý.
     *
     * @param member     đang là PM hoặc thành viên dự án (giao được ngay); false = phải đề xuất vào dự án trước
     * @param load       tải trong khoảng đã xét, đã cộng việc này nếu việc đủ giờ và ngày (không kèm từng tuần)
     * @param skills     kỹ năng yêu cầu của việc và mức của người đó
     * @param reasons    lý do theo thứ tự ưu tiên hiển thị; giao diện lấy tối đa 3 ý
     * @param leaveDays  số ngày nghỉ đã duyệt trong khoảng
     * @param leaveOnDue nghỉ cả ngày đúng ngày hạn
     */
    public record SuggestionCandidate(Person person, UUID officeId, boolean member, LoadSummary load,
                                      List<SkillFit> skills, List<SuggestionReason> reasons, int leaveDays,
                                      boolean leaveOnDue) {

        public SuggestionCandidate withPerson(Person replacement) {
            return new SuggestionCandidate(replacement, officeId, member, load, skills, reasons, leaveDays, leaveOnDue);
        }
    }

    /**
     * Một kỹ năng yêu cầu và mức của người được gợi ý.
     *
     * @param level     mức hiệu lực (đã xác nhận nếu có, không thì tự khai)
     * @param confirmed mức đã được quản lý xác nhận
     */
    public record SkillFit(UUID skillId, String skillName, int level, int minLevel, boolean confirmed) {
    }

    /**
     * Một lý do. Giao diện dịch theo {@code code}; các trường khác chỉ có khi mã cần.
     *
     * @param taskKey mã việc cùng dự án ({@code ENDS_BEFORE_START}); null = việc ở dự án khác, không nêu tên
     * @param date    ngày việc kết thúc ({@code ENDS_BEFORE_START})
     * @param amount  số phút ({@code UNSCHEDULED_WORK}) hoặc số ngày ({@code LEAVE_IN_RANGE})
     */
    public record SuggestionReason(SuggestionReasonCode code, String taskKey, LocalDate date, Integer amount) {

        public static SuggestionReason of(SuggestionReasonCode code) {
            return new SuggestionReason(code, null, null, null);
        }
    }

    /**
     * Người bị loại khỏi danh sách.
     *
     * @param missingSkill    thành viên dự án thiếu hẳn một kỹ năng yêu cầu
     * @param overloadedTotal số người ở vùng đỏ
     * @param overloaded      người ở vùng đỏ, nhẹ nhất trước, tối đa 10
     */
    public record SuggestionExclusions(int missingSkill, int overloadedTotal, List<OverloadedCandidate> overloaded) {
    }

    public record OverloadedCandidate(Person person, boolean member, LoadSummary load) {

        public OverloadedCandidate withPerson(Person replacement) {
            return new OverloadedCandidate(replacement, member, load);
        }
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

    // Chỉ số giao việc trong cửa sổ từ ngày from (thứ Hai, 12 tuần gần nhất tính cả tuần này) tới nay.
    public record ProjectMetrics(LocalDate from, Double avgCycleHours, Double onTimeRate, Double estimateErrorRate,
                                 int reassignCount, Map<TaskStatus, Double> avgHoursInStatus,
                                 List<WeekCount> throughput, List<SprintResult> sprints) {
    }

    // Mốc cho KPI (các trường null khi việc chưa từng bắt đầu). canEdit: người xem là PM của dự án hôm nay.
    public record TaskBaseline(Integer estimateMinutes, LocalDate dueDate, Instant setAt, boolean canEdit) {
    }

    // PM sửa mốc: trường null giữ nguyên, lý do bắt buộc.
    public record BaselineRequest(@Min(0) @Max(100000) Integer estimateMinutes, LocalDate dueDate,
                                  @Size(max = 500) String reason) {
    }
}
