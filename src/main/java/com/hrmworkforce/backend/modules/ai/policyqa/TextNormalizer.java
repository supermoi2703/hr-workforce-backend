package com.hrmworkforce.backend.modules.ai.policyqa;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static java.util.Map.entry;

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

    /**
     * Viết tắt hay gặp khi gõ nhanh (đã bỏ dấu) → từ đầy đủ như trong tài liệu. Chỉ áp cho câu hỏi; từ đầy đủ là từ
     * thông dụng (được, không) thì sau đó bị bỏ như mọi từ thông dụng khác.
     */
    private static final Map<String, List<String>> ABBREVIATIONS = Map.ofEntries(
            entry("dc", List.of("duoc")), entry("dk", List.of("duoc")), entry("ko", List.of("khong")),
            entry("k", List.of("khong")), entry("kh", List.of("khong")), entry("hok", List.of("khong")),
            entry("nv", List.of("nhan", "vien")), entry("cty", List.of("cong", "ty")),
            entry("hd", List.of("hop", "dong")), entry("bh", List.of("bao", "hiem")),
            entry("bhxh", List.of("bao", "hiem", "xa", "hoi")), entry("bhyt", List.of("bao", "hiem", "te")),
            entry("pc", List.of("phu", "cap")), entry("tk", List.of("tai", "khoan")),
            entry("mk", List.of("mat", "khau")), entry("sep", List.of("quan", "ly")),
            entry("ot", List.of("ot", "lam", "them", "gio")), entry("wfh", List.of("wfh", "lam", "xa")));

    /** Câu hỏi về phạm vi của trợ lý ("hỏi được gì", "có những chính sách nào"), đã bỏ dấu. */
    private static final List<String> TOPIC_QUESTIONS = List.of(
            "hoi ve nhung gi", "hoi nhung gi", "hoi gi", "hoi ve gi", "hoi duoc gi", "ho tro nhung gi",
            "nhung chinh sach nao", "co nhung chinh sach", "cac chinh sach nao", "danh sach chinh sach",
            "nhung chu de", "chu de nao", "hoi duoc nhung gi", "giup duoc gi", "giup duoc nhung gi", "giup gi duoc",
            "ban giup gi", "ban lam duoc gi", "ban lam duoc nhung gi", "ban la ai",
            "what can i ask", "what can you answer", "which policies", "what policies", "what topics", "which topics",
            "what can you do", "who are you", "how can you help");

    /** Lời chào đứng một mình ("xin chào bạn") cũng là lúc nên giới thiệu trợ lý hỏi được gì. */
    private static final Set<String> GREETINGS = Set.of("chao", "hello", "hi", "hey", "alo");
    private static final Set<String> GREETING_WORDS = Set.of(
            "chao", "hello", "hi", "hey", "alo", "xin", "ban", "bot", "ad", "em", "anh", "chi", "oi", "a", "nhe", "there");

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
            addIfMeaningful(result, token);
        }
        return result;
    }

    /**
     * Từ của câu hỏi: như {@link #tokens} nhưng mở rộng từ viết tắt, và thêm "phép" khi hỏi "nghỉ … ngày" mà không
     * nói loại nghỉ (người hỏi gần như luôn muốn biết phép năm).
     */
    static List<String> queryTokens(String text) {
        List<String> result = new ArrayList<>();
        for (String token : fold(text).split("[^a-z0-9]+")) {
            for (String expanded : ABBREVIATIONS.getOrDefault(token, List.of(token))) {
                addIfMeaningful(result, expanded);
            }
        }
        if (result.contains("nghi") && result.contains("ngay") && !result.contains("phep")
                && !result.contains("viec") && !result.contains("om") && !result.contains("le")) {
            result.add("phep");
        }
        return result;
    }

    /** Câu hỏi về việc trợ lý trả lời được những gì, hoặc chỉ là lời chào. */
    static boolean asksForTopics(String text) {
        String folded = " " + String.join(" ", fold(text).split("[^a-z0-9]+")).strip() + " ";
        List<String> words = List.of(folded.strip().split(" "));
        boolean greeting = words.stream().anyMatch(GREETINGS::contains) && GREETING_WORDS.containsAll(words);
        return greeting || TOPIC_QUESTIONS.stream().anyMatch(phrase -> folded.contains(" " + phrase + " "));
    }

    private static void addIfMeaningful(List<String> result, String raw) {
        // Số bỏ số 0 đầu để "tháng 6" khớp "12/06"
        String token = raw.matches("0+[0-9]+") ? raw.replaceFirst("^0+(?=[0-9])", "") : raw;
        if (token.isEmpty() || STOP_WORDS.contains(token)) {
            return;
        }
        if (token.length() < 2 && !Character.isDigit(token.charAt(0))) {
            return;
        }
        result.add(token);
    }
}
