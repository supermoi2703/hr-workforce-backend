package com.hrmworkforce.backend.modules.ai.policyqa;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Chuẩn hóa văn bản để tìm từ khóa: bỏ dấu tiếng Việt, hạ chữ thường, tách từ, bỏ từ thông dụng. */
final class TextNormalizer {

    /** Từ thông dụng (đã bỏ dấu) không giúp phân biệt đoạn: tiếng Việt và tiếng Anh. */
    private static final Set<String> STOP_WORDS = Set.copyOf(java.util.Arrays.asList(
            "la", "va", "cua", "co", "khong", "duoc", "cac", "mot", "nhu", "the", "nao", "bao", "nhieu", "may", "thi",
            "khi", "de", "cho", "voi", "trong", "tai", "di", "hay", "hoac", "ve", "toi", "minh", "ban", "nay", "do",
            "ra", "vao", "tu", "den", "theo", "se", "da", "dang", "bi", "phai", "can", "nen", "muon", "gi", "sao",
            "ai", "nhung", "neu",
            "a", "an", "is", "are", "of", "to", "in", "for", "how", "many", "much", "what", "can", "i", "do", "does",
            "my", "and", "or", "on", "be", "at", "by", "with", "it", "that", "this", "me", "we", "you"));

    private TextNormalizer() {
    }

    /** Hạ chữ thường và bỏ dấu; "đ" thành "d". */
    static String fold(String text) {
        String lower = text.toLowerCase(Locale.ROOT).replace('đ', 'd');
        return Normalizer.normalize(lower, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
    }

    /** Các từ có nghĩa (đã bỏ dấu, bỏ từ thông dụng), giữ thứ tự và trùng lặp. */
    static List<String> tokens(String text) {
        List<String> result = new ArrayList<>();
        for (String token : fold(text).split("[^a-z0-9]+")) {
            if (token.isEmpty() || STOP_WORDS.contains(token)) {
                continue;
            }
            if (token.length() < 2 && !Character.isDigit(token.charAt(0))) {
                continue;
            }
            result.add(token);
        }
        return result;
    }
}
