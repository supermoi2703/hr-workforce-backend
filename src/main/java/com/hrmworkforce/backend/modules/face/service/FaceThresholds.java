package com.hrmworkforce.backend.modules.face.service;

import com.hrmworkforce.backend.modules.face.enums.MatchLevel;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;

/*
 Ngưỡng so khớp đọc từ PolicySettings (giá trị hiện hành). Đổi ngưỡng = thêm giá trị policy mới, không sửa code.

 @param high          >= high: khớp cao
 @param low           < low: không nhận diện được
 @param margin        kiosk 1:N: người đứng đầu phải hơn người thứ hai ít nhất chừng này mới coi là khớp cao
 @param enrollMinimum đăng ký: mọi cặp ảnh mẫu phải giống nhau ít nhất chừng này
 */
public record FaceThresholds(double high, double low, double margin, double enrollMinimum) {

    public static final String MATCH_HIGH = "face.match_high";
    public static final String MATCH_LOW = "face.match_low";
    public static final String MATCH_MARGIN = "face.match_margin";
    public static final String ENROLL_MIN_SIMILARITY = "face.enroll_min_similarity";

    public static FaceThresholds from(PolicySettings policySettings) {
        return new FaceThresholds(
                policySettings.getDecimal(MATCH_HIGH).doubleValue(),
                policySettings.getDecimal(MATCH_LOW).doubleValue(),
                policySettings.getDecimal(MATCH_MARGIN).doubleValue(),
                policySettings.getDecimal(ENROLL_MIN_SIMILARITY).doubleValue());
    }

    // 1:1 (chấm công cá nhân): chỉ xét điểm.
    public MatchLevel levelOf(double score) {
        if (score >= high) {
            return MatchLevel.HIGH;
        }
        return score >= low ? MatchLevel.MEDIUM : MatchLevel.LOW;
    }

    // 1:N (kiosk): điểm cao nhưng sát người thứ hai thì hạ xuống MEDIUM để người chấm xác nhận.
    public MatchLevel levelOf(double best, double secondBest) {
        MatchLevel level = levelOf(best);
        if (level == MatchLevel.HIGH && best - secondBest < margin) {
            return MatchLevel.MEDIUM;
        }
        return level;
    }
}
