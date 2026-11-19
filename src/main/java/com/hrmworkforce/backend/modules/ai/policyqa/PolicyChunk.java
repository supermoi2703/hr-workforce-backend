package com.hrmworkforce.backend.modules.ai.policyqa;

import java.util.List;

/**
 * Một đoạn tài liệu chính sách.
 *
 * @param id            mã ổn định trong một lần nạp, vd {@code remote-work#4}. LLM trích nguồn bằng mã này
 * @param file          tên file, vd {@code remote-work.md}
 * @param section       đường dẫn tiêu đề, vd "4. Giới hạn › 4.1 Theo tuần"
 * @param text          nội dung Markdown của đoạn
 * @param parameterKeys khóa tham số chính sách được nhắc trong đoạn (dạng {@code `leave.annual_days`})
 */
public record PolicyChunk(String id, String file, String section, String text, List<String> parameterKeys) {

    /** Văn bản dùng để tính vector và tìm từ khóa: tiêu đề giúp tìm đúng mục. */
    public String searchableText() {
        return section + "\n" + text;
    }
}
