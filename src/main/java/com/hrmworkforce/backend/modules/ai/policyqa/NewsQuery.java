package com.hrmworkforce.backend.modules.ai.policyqa;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Hiểu câu hỏi về bảng tin (đã bỏ dấu): xin xem danh sách hay hỏi một chủ đề, nói về thời gian nào, và các cách gọi khác
 * của cùng chủ đề. Chỉ ảnh hưởng cách tìm bài đăng, không đổi câu hỏi gửi cho mô hình.
 */
final class NewsQuery {

    /** Cách gọi khác của cùng một việc. Danh sách nhỏ, thêm khi gặp từ mới. */
    private static final List<List<String>> SYNONYMS = List.of(
            List.of("tat nien", "tiec cuoi nam", "year end party", "yep"),
            List.of("du lich", "team building", "company trip", "nghi mat"),
            List.of("kham suc khoe", "kham dinh ky", "health check"));

    /** Từ gọi tên bảng tin: câu có từ này mà không nêu chủ đề là muốn xem bài đăng, không hỏi quy định. */
    private static final List<String> BOARD_WORDS = List.of(
            "bang tin", "thong bao", "bai dang", "tin tuc", "tin moi", "tin gi", "bulletin", "announcement",
            "announcements", "news");

    /** Cũng là muốn xem danh sách khi không nêu chủ đề. */
    private static final List<String> LIST_PHRASES = List.of(
            "su kien", "hoat dong", "co gi moi", "co gi vui", "sap toi co gi", "co lich gi", "lich gi sap toi",
            "tuan nay co gi", "thang nay co gi", "thang sau co gi", "thang toi co gi",
            "event", "events", "what is new", "what s new", "what s coming");

    /** Câu hỏi về chính trợ lý, ngoài các từ trong {@link #NO_TOPIC}. */
    private static final Set<String> SCOPE_WORDS = Set.of(
            "hoi", "giup", "lam", "ho", "tro", "chinh", "sach", "chu", "de", "xin", "chao", "hello", "hi", "hey",
            "alo", "bot", "ad", "em", "anh", "chi", "oi", "la", "who", "help", "ask", "answer", "policies", "topics",
            "about", "which");

    /** Từ không nêu chủ đề: câu chỉ gồm những từ này (và số) là xin xem danh sách. */
    private static final Set<String> NO_TOPIC = Set.of(
            "thong", "bao", "tin", "moi", "bai", "dang", "gan", "day", "nhat", "bang", "cong", "ty", "hom", "tuan",
            "thang", "nam", "su", "kien", "hoat", "dong", "sap", "toi", "cuoi", "dau", "sau", "truoc", "ngoai", "lich",
            "thoi", "gian", "dien", "khong", "chua", "nhe", "vay", "xem", "suc", "khoe",
            "latest", "news", "announcement", "announcements", "recent", "new", "any", "there", "company", "event",
            "events", "upcoming", "which", "next", "month", "year", "last",
            "tuc", "liet", "ke", "tom", "tat", "ca", "danh", "sach", "tren", "vui", "noi", "dung", "hien", "tai",
            "giup", "bulletin", "board", "show", "list", "all", "see", "coming", "today", "week", "about");

    /** Từ làm loãng tỷ lệ trùng khi tìm theo chủ đề. "lịch" chỉ bỏ khi không phải trong "du lịch". */
    private static final Set<String> DILUTING = Set.of(
            "cuoi", "nam", "ngay", "thang", "thong", "moi", "ngoai", "truoc", "sau", "toi", "sap", "year", "this",
            "next", "last");

    private static final Pattern YEAR = Pattern.compile(" (20\\d\\d) ");
    private static final Pattern MONTH = Pattern.compile(" thang (0?[1-9]|1[0-2]) ");

    private final boolean overview;
    private final boolean list;
    private final boolean namesBoard;
    private final Integer year;
    private final Integer month;
    private final String folded;
    private final List<Set<String>> topics;

    private NewsQuery(boolean overview, boolean list, boolean namesBoard, Integer year, Integer month, String folded,
                      List<Set<String>> topics) {
        this.overview = overview;
        this.list = list;
        this.namesBoard = namesBoard;
        this.year = year;
        this.month = month;
        this.folded = folded;
        this.topics = topics;
    }

    /**
     * @param question   câu người dùng vừa gõ: quyết định xin danh sách và thời gian
     * @param searchText văn bản để tìm chủ đề (câu nối tiếp có ghép câu trước)
     */
    static NewsQuery of(String question, String searchText, LocalDate today) {
        String asked = words(question);
        List<String> tokens = TextNormalizer.queryTokens(question);
        boolean namesBoard = containsAny(asked, BOARD_WORDS);
        boolean overview = TextNormalizer.asksForTopics(question)
                && tokens.stream().allMatch(t -> noTopic(t) || SCOPE_WORDS.contains(t));
        boolean list = !overview && tokens.stream().allMatch(NewsQuery::noTopic)
                && (namesBoard || containsAny(asked, LIST_PHRASES));
        return new NewsQuery(overview, list, namesBoard, yearOf(asked, today), monthOf(asked, today), asked,
                topicsOf(words(searchText)));
    }

    private static boolean noTopic(String token) {
        return NO_TOPIC.contains(token) || token.chars().allMatch(Character::isDigit);
    }

    /** "Bạn giúp được gì", "hỏi được gì về bảng tin", lời chào: giới thiệu vài bài mới nhất. */
    boolean asksForOverview() {
        return overview;
    }

    /** "Cho tôi xem thông báo", "sắp tới có sự kiện gì": đưa danh sách (lọc theo loại, thời gian nếu có). */
    boolean asksForList() {
        return list;
    }

    /** Câu có gọi tên bảng tin / thông báo / bài đăng. */
    boolean namesBoard() {
        return namesBoard;
    }

    Integer year() {
        return year;
    }

    Integer month() {
        return month;
    }

    /** Câu hỏi có nhắc tên loại bài này không. */
    boolean mentions(String category) {
        return category != null && !category.isBlank() && folded.contains(words(category));
    }

    /** Mỗi phần tử là bộ từ chủ đề của một cách gọi; đoạn trùng cách nào cũng được. */
    List<Set<String>> topics() {
        return topics;
    }

    /** Năm, tháng được hỏi, để xếp bài đúng kỳ lên trước. */
    Set<String> timeTerms() {
        Set<String> terms = new LinkedHashSet<>();
        if (year != null) {
            terms.add(String.valueOf(year));
        }
        if (month != null) {
            terms.add(String.valueOf(month));
        }
        return terms;
    }

    private static List<Set<String>> topicsOf(String text) {
        List<String> variants = new ArrayList<>(List.of(text));
        for (List<String> group : SYNONYMS) {
            for (String phrase : group) {
                if (text.contains(" " + phrase + " ")) {
                    group.stream().filter(other -> !other.equals(phrase))
                            .forEach(other -> variants.add(text.replace(" " + phrase + " ", " " + other + " ")));
                    break;
                }
            }
        }
        return variants.stream().map(NewsQuery::topic).filter(terms -> !terms.isEmpty()).toList();
    }

    private static Set<String> topic(String text) {
        List<String> tokens = TextNormalizer.queryTokens(text);
        Set<String> result = new LinkedHashSet<>();
        for (int i = 0; i < tokens.size(); i++) {
            String token = tokens.get(i);
            boolean travel = token.equals("lich") && i > 0 && tokens.get(i - 1).equals("du");
            if (DILUTING.contains(token) || (token.equals("lich") && !travel) || YEAR.matcher(" " + token + " ").matches()) {
                continue;
            }
            result.add(token);
        }
        // Bỏ hết thì giữ nguyên: còn hơn không có gì để tìm
        return result.isEmpty() ? new LinkedHashSet<>(tokens) : result;
    }

    private static Integer yearOf(String text, LocalDate today) {
        Matcher matcher = YEAR.matcher(text);
        if (matcher.find()) {
            return Integer.valueOf(matcher.group(1));
        }
        if (containsAny(text, List.of("nam nay", "this year"))) {
            return today.getYear();
        }
        if (containsAny(text, List.of("nam ngoai", "nam truoc", "last year"))) {
            return today.getYear() - 1;
        }
        return containsAny(text, List.of("nam sau", "nam toi", "next year")) ? today.getYear() + 1 : null;
    }

    private static Integer monthOf(String text, LocalDate today) {
        Matcher matcher = MONTH.matcher(text);
        if (matcher.find()) {
            return Integer.valueOf(matcher.group(1));
        }
        if (containsAny(text, List.of("thang nay", "this month"))) {
            return today.getMonthValue();
        }
        if (containsAny(text, List.of("thang sau", "thang toi", "next month"))) {
            return today.plusMonths(1).getMonthValue();
        }
        return containsAny(text, List.of("thang truoc", "thang ngoai", "last month"))
                ? today.minusMonths(1).getMonthValue() : null;
    }

    /** Bỏ dấu, chỉ giữ từ, có khoảng trắng hai đầu để so cụm từ trọn vẹn. */
    private static String words(String text) {
        return " " + String.join(" ", TextNormalizer.fold(text).split("[^a-z0-9]+")).strip() + " ";
    }

    private static boolean containsAny(String text, List<String> phrases) {
        return phrases.stream().anyMatch(phrase -> text.contains(" " + phrase + " "));
    }
}
