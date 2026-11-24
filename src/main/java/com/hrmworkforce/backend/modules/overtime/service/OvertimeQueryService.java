package com.hrmworkforce.backend.modules.overtime.service;

import com.hrmworkforce.backend.modules.overtime.dto.OvertimeMinutes;
import com.hrmworkforce.backend.modules.overtime.entity.OvertimeRequest;
import com.hrmworkforce.backend.modules.overtime.enums.OvertimeStatus;
import com.hrmworkforce.backend.modules.overtime.repository.OvertimeRequestRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/*
 Service public của module overtime cho module khác (lương, worklog). Đọc theo lô, không lọc phạm vi dữ liệu: module gọi đã kiểm
 quyền. Chỉ phiếu SETTLED (đã tính giờ thật) có phút; tháng theo work_date của phiếu.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OvertimeQueryService {

    private static final int CHUNK = 1000;

    private final OvertimeRequestRepository repository;

    // Phút thường / đêm theo loại ngày của từng người trong tháng. Người không có phiếu không có trong map.
    public Map<UUID, OvertimeMinutes> minutesOf(Collection<UUID> employeeIds, YearMonth period) {
        Map<UUID, OvertimeMinutes> result = new HashMap<>();
        List<UUID> ids = new ArrayList<>(employeeIds);
        for (int i = 0; i < ids.size(); i += CHUNK) {
            for (OvertimeRequest r : repository.findInRange(ids.subList(i, Math.min(ids.size(), i + CHUNK)),
                    period.atDay(1), period.atEndOfMonth(), EnumSet.of(OvertimeStatus.SETTLED))) {
                if (r.getDayType() == null) {
                    continue;
                }
                result.merge(r.getEmployeeId(),
                        OvertimeMinutes.ZERO.plus(r.getDayType(), r.getPaidMinutesNormal(), r.getPaidMinutesNight()),
                        (a, b) -> a.plus(r.getDayType(), r.getPaidMinutesNormal(), r.getPaidMinutesNight()));
            }
        }
        return result;
    }

    /*
     Phút làm thêm đã chốt theo khung đăng ký (phiếu ACTIVE hoặc SETTLED) của một người theo từng ngày trong [from, to],
     cho trần log giờ (ot-kpi.md mục 1.5). Ngày không có phiếu không có trong map.
     */
    public Map<LocalDate, Integer> approvedMinutesByDay(UUID employeeId, LocalDate from, LocalDate to) {
        Map<LocalDate, Integer> result = new HashMap<>();
        for (OvertimeRequest r : repository.findInRange(List.of(employeeId), from, to, OvertimeStatus.COUNTED)) {
            result.merge(r.getWorkDate(), r.plannedMinutes(), Integer::sum);
        }
        return result;
    }
}
