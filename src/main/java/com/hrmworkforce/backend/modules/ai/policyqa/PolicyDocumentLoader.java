package com.hrmworkforce.backend.modules.ai.policyqa;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Đọc tài liệu chính sách (classpath {@code policies/*.md}, đóng gói từ {@code docs/policies} lúc build) và cắt thành
 * các đoạn theo tiêu đề.
 * <p>
 * Không đưa cho trợ lý: khối ghi chú {@code >} ngay sau tiêu đề file (ghi chú cho nhóm làm đồ án) và các mục chưa chốt
 * ("Điểm chờ chốt", "Cần đối chiếu"). Bảng không bị cắt ngang.
 */
@Slf4j
@Component
public class PolicyDocumentLoader {

    static final String LOCATION = "classpath*:policies/*.md";
    /** Tên "file" của đoạn danh mục tự sinh; không có file thật nào trùng tên này. */
    public static final String CATALOG_FILE = "catalog.md";
    static final String CATALOG_TITLE = "Danh mục chính sách";
    /** Số thứ tự đầu tiêu đề mục, vd "2. ", "2.2a. ". */
    private static final Pattern NUMBERING = Pattern.compile("^[0-9][0-9.]*[a-z]?\\.?\\s+");

    /** Khóa tham số trong dấu backtick, vd `leave.annual_days`. Tên file (`leave.md`) bị loại ở {@link #keysIn}. */
    private static final Pattern KEY = Pattern.compile("`([a-z][a-z0-9_]*\\.[a-z][a-z0-9_.]*)`");
    private static final Pattern HEADING = Pattern.compile("^(#{1,3})\\s+(.+?)\\s*$");

    private final PolicyQaProperties properties;

    public PolicyDocumentLoader(PolicyQaProperties properties) {
        this.properties = properties;
    }

    public List<PolicyChunk> load() {
        List<PolicyChunk> chunks = new ArrayList<>();
        try {
            Resource[] resources = new PathMatchingResourcePatternResolver().getResources(LOCATION);
            Arrays.sort(resources, Comparator.comparing(r -> String.valueOf(r.getFilename())));
            for (Resource resource : resources) {
                String markdown = resource.getContentAsString(StandardCharsets.UTF_8);
                chunks.addAll(parse(resource.getFilename(), markdown, properties.maxChunkChars()));
            }
        } catch (IOException e) {
            log.warn("Cannot read the policy documents: {}", e.getMessage());
        }
        if (!chunks.isEmpty()) {
            chunks.add(catalog(chunks));
        }
        return chunks;
    }

    /**
     * Đoạn "Danh mục chính sách" dựng từ tên tài liệu và các mục cấp 2 đã nạp (đã bỏ mục chưa chốt), để trả lời câu
     * "tôi hỏi được gì" đầy đủ mà vẫn có nguồn hợp lệ. Không tham gia xếp hạng thường ({@link PolicyIndex}).
     */
    static PolicyChunk catalog(List<PolicyChunk> chunks) {
        Map<String, String> titles = new LinkedHashMap<>();
        Map<String, Set<String>> sections = new LinkedHashMap<>();
        for (PolicyChunk chunk : chunks) {
            String[] parts = chunk.section().split(" › ");
            titles.putIfAbsent(chunk.file(), parts[0]);
            Set<String> list = sections.computeIfAbsent(chunk.file(), f -> new LinkedHashSet<>());
            if (parts.length > 1) {
                list.add(NUMBERING.matcher(parts[1]).replaceFirst(""));
            }
        }
        StringBuilder text = new StringBuilder("Trợ lý hỏi đáp chính sách trả lời câu hỏi về các tài liệu chính sách "
                + "sau của công ty. Bạn có thể hỏi về các chủ đề:\n");
        titles.forEach((file, title) -> {
            text.append("\n- **").append(title).append("**");
            Set<String> list = sections.get(file);
            if (!list.isEmpty()) {
                text.append(": ").append(String.join("; ", list));
            }
        });
        return new PolicyChunk(CATALOG_FILE.replace(".md", "") + "#1", CATALOG_FILE, CATALOG_TITLE,
                text.toString(), List.of());
    }

    static List<PolicyChunk> parse(String file, String markdown, int maxChars) {
        String stem = file.endsWith(".md") ? file.substring(0, file.length() - 3) : file;
        List<String> lines = new ArrayList<>(Arrays.asList(markdown.replace("\r\n", "\n").split("\n", -1)));
        dropLeadingNotes(lines);

        List<PolicyChunk> chunks = new ArrayList<>();
        String h2 = "";
        String h3 = "";
        boolean skipping = false;
        StringBuilder body = new StringBuilder();
        String title = "";
        for (String line : lines) {
            Matcher heading = HEADING.matcher(line);
            if (heading.matches() && !insideFence(body)) {
                int level = heading.group(1).length();
                String text = heading.group(2);
                if (level == 1) {
                    title = text;
                    continue;
                }
                flush(chunks, stem, file, path(title, h2, h3), body, maxChars, skipping);
                if (level == 2) {
                    h2 = text;
                    h3 = "";
                    skipping = isUnsettled(text);
                } else {
                    h3 = text;
                }
                continue;
            }
            body.append(line).append('\n');
        }
        flush(chunks, stem, file, path(title, h2, h3), body, maxChars, skipping);
        return chunks;
    }

    /** Bỏ các dòng {@code >} (và dòng trống xen giữa) ngay sau tiêu đề # của file. */
    private static void dropLeadingNotes(List<String> lines) {
        int i = 0;
        while (i < lines.size() && !lines.get(i).startsWith("# ")) {
            i++;
        }
        int start = i + 1;
        int end = start;
        while (end < lines.size() && (lines.get(end).startsWith(">") || lines.get(end).isBlank())) {
            end++;
        }
        if (i < lines.size() && end > start) {
            lines.subList(start, end).clear();
        }
    }

    private static boolean insideFence(StringBuilder body) {
        int fences = 0;
        for (String line : body.toString().split("\n")) {
            if (line.startsWith("```")) {
                fences++;
            }
        }
        return fences % 2 == 1;
    }

    private static boolean isUnsettled(String h2) {
        String folded = TextNormalizer.fold(h2);
        return folded.contains("diem cho chot") || folded.contains("can doi chieu");
    }

    private static String path(String title, String h2, String h3) {
        StringBuilder path = new StringBuilder(title);
        if (!h2.isEmpty()) {
            path.append(" › ").append(h2);
        }
        if (!h3.isEmpty()) {
            path.append(" › ").append(h3);
        }
        return path.toString();
    }

    private static void flush(List<PolicyChunk> chunks, String stem, String file, String section, StringBuilder body,
                              int maxChars, boolean skipping) {
        String text = body.toString().strip();
        body.setLength(0);
        if (skipping || text.isEmpty()) {
            return;
        }
        for (String piece : split(text, maxChars)) {
            chunks.add(new PolicyChunk(stem + "#" + (chunks.size() + 1), file, section, piece, keysIn(piece)));
        }
    }

    /** Gom các khối cách nhau bởi dòng trống cho tới khi đủ dài; một bảng hay đoạn dài hơn giới hạn vẫn giữ nguyên. */
    static List<String> split(String text, int maxChars) {
        List<String> pieces = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String block : text.split("\n\\s*\n")) {
            String trimmed = block.strip();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (current.length() > 0 && current.length() + trimmed.length() + 2 > maxChars) {
                pieces.add(current.toString());
                current.setLength(0);
            }
            if (current.length() > 0) {
                current.append("\n\n");
            }
            current.append(trimmed);
        }
        if (current.length() > 0) {
            pieces.add(current.toString());
        }
        return pieces;
    }

    static List<String> keysIn(String text) {
        Set<String> keys = new LinkedHashSet<>();
        Matcher matcher = KEY.matcher(text);
        while (matcher.find()) {
            String key = matcher.group(1);
            // `leave.md`, `office.md`: tên file, không phải tham số
            if (!key.toLowerCase(Locale.ROOT).endsWith(".md")) {
                keys.add(key);
            }
        }
        return List.copyOf(keys);
    }
}
