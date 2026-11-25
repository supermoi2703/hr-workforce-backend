package com.hrmworkforce.backend.modules.project.ai;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tìm theo từ khoá (BM25) trên một danh sách văn bản ngắn (tên + mô tả kỹ năng, nhóm công việc), không phân biệt dấu.
 * Chép theo {@code ai/policyqa/KeywordIndex}, thêm {@code nameCoverage}: tỷ lệ từ của <b>tên</b> mục có trong câu tìm,
 * vì tên kỹ năng rất ngắn ("React") còn câu tìm dài (mô tả việc).
 */
final class Bm25 {

    private static final double K1 = 1.5;
    private static final double B = 0.75;

    private final List<Map<String, Integer>> termCounts = new ArrayList<>();
    private final List<Set<String>> nameTerms = new ArrayList<>();
    private final List<Integer> lengths = new ArrayList<>();
    private final Map<String, Integer> documentFrequency = new HashMap<>();
    private final double averageLength;

    /** Mỗi mục: tên (để tính {@code nameCoverage}) và toàn bộ chữ để tìm. */
    record Doc(String name, String text) {
    }

    /**
     * @param index        vị trí mục
     * @param score        điểm BM25
     * @param nameCoverage tỷ lệ từ của tên mục xuất hiện trong câu tìm (1 = tên có đủ trong câu)
     */
    record Hit(int index, double score, double nameCoverage) {
    }

    Bm25(List<Doc> docs) {
        long total = 0;
        for (Doc doc : docs) {
            List<String> tokens = CatalogText.tokens(doc.text());
            Map<String, Integer> counts = new HashMap<>();
            for (String token : tokens) {
                counts.merge(token, 1, Integer::sum);
            }
            termCounts.add(counts);
            nameTerms.add(new HashSet<>(CatalogText.tokens(doc.name())));
            lengths.add(tokens.size());
            total += tokens.size();
            for (String term : counts.keySet()) {
                documentFrequency.merge(term, 1, Integer::sum);
            }
        }
        averageLength = docs.isEmpty() ? 1 : Math.max(1, (double) total / docs.size());
    }

    /** Các mục có ít nhất một từ trùng, điểm cao trước. */
    List<Hit> search(String query) {
        Set<String> terms = new HashSet<>(CatalogText.tokens(query));
        if (terms.isEmpty()) {
            return List.of();
        }
        int documents = termCounts.size();
        List<Hit> hits = new ArrayList<>();
        for (int i = 0; i < documents; i++) {
            Map<String, Integer> counts = termCounts.get(i);
            double score = 0;
            boolean matched = false;
            for (String term : terms) {
                Integer frequency = counts.get(term);
                if (frequency == null) {
                    continue;
                }
                matched = true;
                int df = documentFrequency.getOrDefault(term, 0);
                double idf = Math.log(1 + (documents - df + 0.5) / (df + 0.5));
                double norm = frequency + K1 * (1 - B + B * lengths.get(i) / averageLength);
                score += idf * frequency * (K1 + 1) / norm;
            }
            if (matched) {
                Set<String> name = nameTerms.get(i);
                long inQuery = name.stream().filter(terms::contains).count();
                hits.add(new Hit(i, score, name.isEmpty() ? 0 : (double) inQuery / name.size()));
            }
        }
        hits.sort(Comparator.comparingDouble(Hit::score).reversed());
        return hits;
    }
}
