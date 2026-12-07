package com.hrmworkforce.backend.modules.ai.policyqa;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Tìm theo từ khóa (BM25) trên các đoạn, không phân biệt dấu. Nhỏ (vài trăm đoạn) nên giữ hết trong bộ nhớ. */
final class KeywordIndex {

    private static final double K1 = 1.5;
    private static final double B = 0.75;

    private final List<Map<String, Integer>> termCounts = new ArrayList<>();
    private final List<Integer> lengths = new ArrayList<>();
    private final Map<String, Integer> documentFrequency = new HashMap<>();
    private final double averageLength;

    KeywordIndex(List<PolicyChunk> chunks) {
        long total = 0;
        for (PolicyChunk chunk : chunks) {
            List<String> tokens = TextNormalizer.tokens(chunk.keywordText());
            Map<String, Integer> counts = new HashMap<>();
            for (String token : tokens) {
                counts.merge(token, 1, Integer::sum);
            }
            termCounts.add(counts);
            lengths.add(tokens.size());
            total += tokens.size();
            for (String term : counts.keySet()) {
                documentFrequency.merge(term, 1, Integer::sum);
            }
        }
        averageLength = chunks.isEmpty() ? 1 : Math.max(1, (double) total / chunks.size());
    }

    /** Một kết quả: vị trí đoạn, điểm BM25 và tỷ lệ từ của câu hỏi có trong đoạn. */
    record Hit(int index, double score, double coverage) {
    }

    /** Các đoạn có ít nhất một từ trùng, điểm cao trước. */
    List<Hit> search(String query) {
        return search(new HashSet<>(TextNormalizer.queryTokens(query)));
    }

    /** Như {@link #search(String)} với bộ từ đã tách sẵn. */
    List<Hit> search(Set<String> terms) {
        if (terms.isEmpty()) {
            return List.of();
        }
        int documents = termCounts.size();
        List<Hit> hits = new ArrayList<>();
        for (int i = 0; i < documents; i++) {
            Map<String, Integer> counts = termCounts.get(i);
            double score = 0;
            int matched = 0;
            for (String term : terms) {
                Integer frequency = counts.get(term);
                if (frequency == null) {
                    continue;
                }
                matched++;
                int df = documentFrequency.getOrDefault(term, 0);
                double idf = Math.log(1 + (documents - df + 0.5) / (df + 0.5));
                double norm = frequency + K1 * (1 - B + B * lengths.get(i) / averageLength);
                score += idf * frequency * (K1 + 1) / norm;
            }
            if (matched > 0) {
                hits.add(new Hit(i, score, (double) matched / terms.size()));
            }
        }
        hits.sort(Comparator.comparingDouble(Hit::score).reversed());
        return hits;
    }
}
