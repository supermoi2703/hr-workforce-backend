package com.hrmworkforce.backend.modules.project.dto;

import com.hrmworkforce.backend.modules.project.enums.WorkPhase;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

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
}
