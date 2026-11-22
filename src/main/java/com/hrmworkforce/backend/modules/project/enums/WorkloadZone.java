package com.hrmworkforce.backend.modules.project.enums;

/**
 * Vùng tải của một người (README module project mục 7.2). Thứ tự khai báo là thứ tự nặng dần: vùng chung lấy vùng nặng
 * nhất trong các luật.
 */
public enum WorkloadZone {
    /** Tuần nặng nhất ≤ 100% năng lực. */
    GREEN,
    /** Trên 100% tới mốc vàng (mặc định 125%): vẫn giao được, cần thỏa thuận (làm nhanh hơn hoặc OT). */
    YELLOW,
    /** Quá mốc vàng, có ngày quá trần giờ, hoặc giờ vượt trong tháng quá trần. */
    RED;

    public WorkloadZone max(WorkloadZone other) {
        return other.ordinal() > ordinal() ? other : this;
    }
}
