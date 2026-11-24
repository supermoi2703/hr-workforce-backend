package com.hrmworkforce.backend.modules.overtime.service;

import com.hrmworkforce.backend.modules.overtime.entity.OvertimeRequest;
import com.hrmworkforce.backend.modules.overtime.enums.OvertimeStatus;
import com.hrmworkforce.backend.modules.overtime.repository.OvertimeRequestRepository;
import com.hrmworkforce.backend.modules.project.spi.CapacityExtraSource;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/*
 Cộng giờ OT đã duyệt vào năng lực tính tải của module project (ot-kpi.md mục 1.6). Phiếu ACTIVE lấy khung đăng ký, phiếu
 SETTLED lấy giờ thật ({@link OvertimeRequest#countedMinutes()}, cùng cách tính trần tháng). Ngày theo work_date của phiếu.
 */
@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
class OvertimeCapacitySource implements CapacityExtraSource {

    private static final int CHUNK = 1000;

    private final OvertimeRequestRepository repository;

    @Override
    public Map<UUID, Map<LocalDate, Integer>> extraMinutes(Collection<UUID> employeeIds, LocalDate from, LocalDate to) {
        Map<UUID, Map<LocalDate, Integer>> result = new HashMap<>();
        if (employeeIds.isEmpty() || to.isBefore(from)) {
            return result;
        }
        List<UUID> ids = new ArrayList<>(employeeIds);
        for (int i = 0; i < ids.size(); i += CHUNK) {
            for (OvertimeRequest r : repository.findInRange(ids.subList(i, Math.min(ids.size(), i + CHUNK)), from, to,
                    OvertimeStatus.COUNTED)) {
                int minutes = r.countedMinutes();
                if (minutes > 0) {
                    result.computeIfAbsent(r.getEmployeeId(), id -> new HashMap<>())
                            .merge(r.getWorkDate(), minutes, Integer::sum);
                }
            }
        }
        return result;
    }
}
