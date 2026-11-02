package com.hrmworkforce.backend.modules.face.client;

import java.util.Map;

/*
 Kết quả face-service trả về cho một ảnh có đúng một khuôn mặt.

 @param embedding     512 số thực đã chuẩn hóa độ dài 1 (cosine = tích vô hướng)
 @param thumbnailWebp ảnh vuông quanh mặt, WebP khoảng 320px, để lưu làm ảnh chấm công / ảnh mẫu
 @param timingMs      thời gian từng bước ở face-service (decode, detect, embed, total)
 */
public record FaceEmbedding(String model, float[] embedding, double detScore, byte[] thumbnailWebp,
                            Map<String, Double> timingMs) {
}
