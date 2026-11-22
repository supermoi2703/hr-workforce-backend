package com.hrmworkforce.backend.modules.dashboard.service;

import com.hrmworkforce.backend.modules.project.enums.WorkloadZone;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.LoadAssessment;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.WorkloadWeek;

import java.time.LocalDate;
import java.util.List;

/**
 * Cảnh báo quá tải theo ba vùng của tải tính từ task (README module project mục 7.2, module dashboard mục 3), thuần:
 * <ul>
 *     <li><b>quá tải</b> = vùng đỏ (tuần trên mốc vàng, ngày quá trần giờ, tháng vượt quá trần, hoặc còn việc mà không còn
 *     năng lực);</li>
 *     <li><b>cần thỏa thuận</b> = vùng vàng (tuần 100–125%): vẫn làm được nếu làm nhanh hơn hoặc OT.</li>
 * </ul>
 */
final class OverloadRule {

    private OverloadRule() {
    }

    static boolean overloaded(LoadAssessment assessment) {
        return assessment.zone() == WorkloadZone.RED;
    }

    static boolean needsAgreement(LoadAssessment assessment) {
        return assessment.zone() == WorkloadZone.YELLOW;
    }

    /** Các tuần không xanh. */
    static List<WorkloadWeek> overWeeks(LoadAssessment assessment) {
        return assessment.weeks().stream().filter(week -> week.zone() != WorkloadZone.GREEN).toList();
    }

    /** Ngày đầu tiên quá trần giờ một ngày, không có thì thứ Hai của tuần đầu tiên không xanh; null = không có. */
    static LocalDate firstOverDay(LoadAssessment assessment) {
        if (assessment.firstDayOverMax() != null) {
            return assessment.firstDayOverMax();
        }
        return overWeeks(assessment).stream().map(WorkloadWeek::weekStart).findFirst().orElse(null);
    }
}
