package com.hrmworkforce.backend.modules.ai.policyqa;

import java.util.List;

/**
 * Một đoạn tài liệu chính sách.
 *
 * @param id            mã ổn định trong một lần nạp, vd {@code remote-work#4}. LLM trích nguồn bằng mã này
 * @param file          tên file, vd {@code remote-work.md}
 * @param section       đường dẫn tiêu đề, vd "Quy định làm việc từ xa › 4. Giới hạn › 4.1 Theo tuần"
 * @param text          nội dung Markdown của đoạn
 * @param parameterKeys khóa tham số chính sách được nhắc trong đoạn (dạng {@code `leave.annual_days`})
 */
public record PolicyChunk(String id, String file, String section, String text, List<String> parameterKeys) {

    private static final String SEPARATOR = " › ";

    /** Văn bản dùng để tính vector: cả tên tài liệu và tiêu đề mục giúp tìm đúng chủ đề. */
    public String searchableText() {
        return section + "\n" + text;
    }

    /**
     * Văn bản dùng để tìm từ khóa: bỏ tên tài liệu vì nó lặp ở mọi đoạn của file (vd "Quy chế tính lương") và làm
     * đoạn không liên quan của cùng file khớp mọi câu có chữ "lương". Đoạn mở đầu (chỉ có tên tài liệu) giữ nguyên.
     */
    public String keywordText() {
        int cut = section.indexOf(SEPARATOR);
        return (cut < 0 ? section : section.substring(cut + SEPARATOR.length())) + "\n" + text;
    }

    /**
     * Mục cấp 2 chứa đoạn này, vd "Quy định nghỉ phép › 2. Quỹ phép năm"; rỗng với đoạn mở đầu. Một mục dài bị cắt
     * thành nhiều đoạn có cùng giá trị này.
     */
    public String topSection() {
        int first = section.indexOf(SEPARATOR);
        if (first < 0) {
            return "";
        }
        int second = section.indexOf(SEPARATOR, first + SEPARATOR.length());
        return second < 0 ? section : section.substring(0, second);
    }
}
