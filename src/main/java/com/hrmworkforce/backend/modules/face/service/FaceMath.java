package com.hrmworkforce.backend.modules.face.service;

import java.util.List;

/*
 Phép tính trên embedding. face-service đã chuẩn hóa độ dài 1 nên cosine = tích vô hướng.
 */
public final class FaceMath {

    private FaceMath() {
    }

    public static double cosine(float[] a, float[] b) {
        if (a.length != b.length) {
            throw new IllegalArgumentException("Embeddings have different sizes: " + a.length + " vs " + b.length);
        }
        double dot = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
        }
        return dot;
    }

    // Điểm của một người = điểm cao nhất giữa ảnh thử và các ảnh mẫu của người đó.
    public static double bestScore(float[] probe, List<float[]> templates) {
        double best = -1;
        for (float[] template : templates) {
            best = Math.max(best, cosine(probe, template));
        }
        return best;
    }
}
