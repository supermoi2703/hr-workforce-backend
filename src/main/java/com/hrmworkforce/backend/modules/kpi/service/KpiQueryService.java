package com.hrmworkforce.backend.modules.kpi.service;

import com.hrmworkforce.backend.modules.kpi.dto.KpiCoefficient;
import com.hrmworkforce.backend.modules.kpi.entity.KpiPeriod;
import com.hrmworkforce.backend.modules.kpi.entity.KpiReview;
import com.hrmworkforce.backend.modules.kpi.enums.KpiReviewStatus;
import com.hrmworkforce.backend.modules.kpi.enums.KpiStatus;
import com.hrmworkforce.backend.modules.kpi.repository.KpiPeriodRepository;
import com.hrmworkforce.backend.modules.kpi.repository.KpiReviewRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/*
 Service public của module kpi cho module khác (lương ở bước K4). Hợp đồng luong-kpi-cong-giao-tiep.md mục 2:
  - Mọi id đều có key; người chưa có dòng KPI của tháng trả NOT_STARTED. Đọc theo lô.
  - LOCKED: hệ số cuối (số sếp sửa nếu có, không thì số máy). IN_REVIEW: số máy (ot-kpi.md mục 2.4: quá hạn mà chưa
    khóa thì lương dùng số máy và cảnh báo, không chặn).
  - Không kiểm quyền: module gọi tới đã kiểm. Không ghi.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class KpiQueryService {

    private static final int CHUNK = 1000;

    private final KpiPeriodRepository periodRepository;
    private final KpiReviewRepository reviewRepository;

    public Map<UUID, KpiCoefficient> coefficientsOf(Collection<UUID> employeeIds, YearMonth month) {
        List<UUID> ids = new ArrayList<>(new LinkedHashSet<>(employeeIds));
        Map<UUID, KpiCoefficient> result = new HashMap<>();
        KpiCoefficient notStarted = new KpiCoefficient(null, KpiStatus.NOT_STARTED,
                KpiCoefficient.REASON_NOT_COMPUTED);
        ids.forEach(id -> result.put(id, notStarted));
        Optional<KpiPeriod> period = periodRepository.findByPeriodMonth(month.atDay(1));
        if (period.isEmpty() || ids.isEmpty()) {
            return result;
        }
        for (int i = 0; i < ids.size(); i += CHUNK) {
            for (KpiReview review : reviewRepository.findByPeriodIdAndEmployeeIdIn(period.get().getId(),
                    ids.subList(i, Math.min(ids.size(), i + CHUNK)))) {
                result.put(review.getEmployeeId(), toCoefficient(review));
            }
        }
        return result;
    }

    private static KpiCoefficient toCoefficient(KpiReview review) {
        if (review.getStatus() == KpiReviewStatus.LOCKED) {
            String reason = review.getAdjustedCoefficient() != null ? KpiCoefficient.REASON_ADJUSTED
                    : review.getMachineCoefficient() == null ? KpiCoefficient.REASON_NO_DATA : null;
            return new KpiCoefficient(review.finalCoefficient(), KpiStatus.LOCKED, reason);
        }
        String reason = review.getMachineCoefficient() == null ? KpiCoefficient.REASON_NO_DATA
                : KpiCoefficient.REASON_NOT_LOCKED;
        return new KpiCoefficient(review.getMachineCoefficient(), KpiStatus.IN_REVIEW, reason);
    }
}
