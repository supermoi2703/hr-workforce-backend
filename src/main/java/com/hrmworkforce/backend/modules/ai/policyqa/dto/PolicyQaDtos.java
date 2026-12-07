package com.hrmworkforce.backend.modules.ai.policyqa.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class PolicyQaDtos {

    private PolicyQaDtos() {
    }

    /** Một lượt hỏi đáp trước đó. Do client gửi lên nên chỉ dùng để hiểu câu hỏi nối tiếp, không tin cậy. */
    public record Turn(
            @NotBlank @Size(max = 2000) String question,
            @Size(max = 8000) String answer) {
    }

    /**
     * @param question câu hỏi (độ dài tối đa thực tế theo cấu hình, ở đây chỉ chặn trên cứng)
     * @param history  tối đa vài lượt gần nhất; thừa thì lấy các lượt cuối
     */
    public record AskRequest(
            @NotBlank @Size(max = 2000) String question,
            @Size(max = 20) List<@Valid Turn> history) {
    }

    public enum SourceType {POLICY, ANNOUNCEMENT}

    /**
     * Đoạn làm căn cứ.
     *
     * @param announcementId chỉ có khi {@code type} = ANNOUNCEMENT, để mở bài
     * @param publishedOn    ngày đăng bài, chỉ có khi {@code type} = ANNOUNCEMENT
     */
    public record SourceRef(String id, String file, String section, String excerpt, SourceType type,
                            UUID announcementId, LocalDate publishedOn) {
    }

    /** Tham số chính sách có giá trị hiện hành, kèm thay đổi đã lên lịch (nếu có). */
    public record ParameterValue(String key, String value, String nextValue, LocalDate nextFrom) {
    }

    /**
     * @param answered false khi tài liệu không có câu trả lời (frontend hiện câu "chưa quy định" theo ngôn ngữ giao diện)
     * @param answer   Markdown; rỗng khi {@code answered} = false
     */
    public record AnswerResponse(boolean answered, String answer, List<SourceRef> sources,
                                 List<ParameterValue> parameters, long latencyMs) {
    }

    /** Trạng thái tính năng cho trang Lab. {@code mode}: HYBRID, KEYWORD_ONLY, NOT_READY. */
    public record StatusResponse(boolean enabled, String mode, int documents, int chunks, String chatModel,
                                 String embeddingModel) {
    }
}
