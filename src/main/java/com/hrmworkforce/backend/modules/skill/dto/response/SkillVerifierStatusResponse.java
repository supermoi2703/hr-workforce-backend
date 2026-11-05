package com.hrmworkforce.backend.modules.skill.dto.response;

/**
 * Người đang đăng nhập có xác nhận kỹ năng cho ai được không. Frontend dùng để hiện tab "Chờ xác nhận": trưởng team
 * role Employee không có permission {@code skill:verify} nhưng vẫn có cấp dưới.
 *
 * @param canVerify xác nhận được cho ít nhất một người (không tính chính mình)
 * @param reach     phạm vi rộng nhất
 */
public record SkillVerifierStatusResponse(boolean canVerify, VerifierReach reach) {

    public enum VerifierReach {
        /** Mọi nhân viên (Admin, HR toàn công ty). */
        ALL,
        /** Nhân viên cùng văn phòng, cộng cấp dưới nếu có (HR văn phòng). */
        OFFICE,
        /** Cấp dưới mọi tầng trên sơ đồ tổ chức. */
        SUBORDINATES,
        /** Không ai. */
        NONE
    }

    public static SkillVerifierStatusResponse of(VerifierReach reach) {
        return new SkillVerifierStatusResponse(reach != VerifierReach.NONE, reach);
    }
}
