package com.hrmworkforce.backend.modules.project.dto;

import com.hrmworkforce.backend.modules.project.dto.AllocationDtos.TeamLoadResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.AssigneeSuggestions;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Person;
import com.hrmworkforce.backend.modules.project.enums.SuggestionScope;
import com.hrmworkforce.backend.modules.project.enums.WorkPhase;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** DTO của trợ lý phân bổ AI (workload bước 6, README module project mục 7.6). */
public final class AllocationAiDtos {

    private AllocationAiDtos() {
    }

    /**
     * Trạng thái để giao diện ẩn / hiện nút AI.
     *
     * @param enabled đã bật và có khoá Gemini
     * @param mode    {@code HYBRID} (tìm theo nghĩa + từ khoá) hoặc {@code KEYWORD_ONLY}
     */
    public record AssistantStatus(boolean enabled, String mode) {
    }

    /** Chữ của việc để đoán nhóm công việc và kỹ năng. Mô tả dài chỉ dùng phần đầu. */
    public record TaskProfileRequest(@NotBlank @Size(max = 300) String title, @Size(max = 20000) String description) {
    }

    /** Nguồn của gợi ý: LLM chọn trong danh sách ứng viên, hay chỉ từ tìm theo nghĩa / từ khoá (LLM lỗi). */
    public enum ProfileSource {AI, SEARCH_ONLY}

    /**
     * Gợi ý cho form việc. PM bấm "Áp dụng" thì giao diện điền nhóm, giờ mặc định của nhóm, rồi thay kỹ năng bằng
     * {@code skills}.
     *
     * @param category nhóm công việc gợi ý; null nếu không nhóm nào hợp
     * @param skills   kỹ năng gợi ý (đều có trong danh mục đang dùng), mức null = chưa đoán mức
     * @param source   {@link ProfileSource}
     * @param mode     chế độ tìm: {@code HYBRID} hoặc {@code KEYWORD_ONLY}
     */
    public record TaskProfileResponse(ProfileCategory category, List<ProfileSkill> skills, ProfileSource source,
                                      String mode) {
    }

    public record ProfileCategory(UUID id, String name, WorkPhase phase, int defaultMinutes) {
    }

    public record ProfileSkill(UUID skillId, String name, Integer minLevel) {
    }

    // ===== Phần B: trợ lý hỏi bằng câu

    /**
     * Một câu hỏi cho trợ lý.
     *
     * @param question câu PM gõ (1–300 ký tự)
     * @param taskId   việc đang mở khi hỏi (ngữ cảnh "việc này"); null = không có
     * @param history  tối đa 2 lượt trước, chỉ điều kiện đã hiểu (câu trả lời không gửi lại)
     */
    public record AssistantRequest(@NotBlank @Size(max = 300) String question, UUID taskId,
                                   @Valid @Size(max = 5) List<AssistantTurn> history) {
    }

    /** Lượt trước: câu hỏi (chỉ để giao diện hiện lại, không gửi Gemini) và điều kiện trợ lý đã hiểu. */
    public record AssistantTurn(@Size(max = 300) String question, Understood understood) {
    }

    public enum AnswerKind {PEOPLE, TEAM, RISKS, CLARIFY, UNSUPPORTED}

    /**
     * Câu trả lời. Đúng một trong {@code people}, {@code team}, {@code risks} có giá trị theo {@code kind}.
     *
     * @param understood điều kiện trợ lý đã hiểu (giao diện hiện thành chip)
     * @param notes      mã ghi chú để giao diện dịch: TASK_NOT_FOUND, RANGE_CLAMPED, DATE_IGNORED,
     *                   SKILL_NOT_IN_CATALOG, OFFICE_NOT_FOUND, SKILLS_FROM_DESCRIPTION
     */
    public record AssistantAnswer(AnswerKind kind, Understood understood, List<String> notes,
                                  AssigneeSuggestions people, TeamLoadResponse team, List<AssistantRisk> risks) {
    }

    /**
     * Điều kiện trợ lý hiểu từ câu hỏi, sau khi server kiểm và đổi sang mã trong hệ thống.
     *
     * @param intent          FIND_PEOPLE, TEAM_AVAILABILITY, PROJECT_RISK, UNSUPPORTED
     * @param task            việc có sẵn được nhắc tới (mã hoặc việc đang mở); null = không có
     * @param virtualWork     tìm người cho việc chưa tạo
     * @param workDescription mô tả ngắn của việc chưa tạo (nếu câu có)
     * @param skills          kỹ năng đã khớp với danh mục
     * @param unmatchedSkills kỹ năng câu nêu nhưng không có trong danh mục
     * @param headcount       số người cần; null = không nói
     * @param hours           số giờ của việc chưa tạo; null = không nói
     * @param scope           ALL = gồm người ngoài dự án
     */
    public record Understood(String intent, TaskRef task, boolean virtualWork, String workDescription,
                             List<ProfileSkill> skills, List<String> unmatchedSkills, Integer headcount,
                             Integer hours, SuggestionScope scope, UUID officeId, String officeName,
                             LocalDate from, LocalDate to) {
    }

    public record TaskRef(UUID id, String key) {
    }

    /**
     * Một việc có nguy cơ trễ.
     *
     * @param codes OVERDUE, ASSIGNEE_RED, ASSIGNEE_YELLOW, UNASSIGNED_STARTING
     */
    public record AssistantRisk(UUID taskId, String key, String title, Person assignee, LocalDate start,
                                LocalDate end, List<String> codes) {
    }
}
