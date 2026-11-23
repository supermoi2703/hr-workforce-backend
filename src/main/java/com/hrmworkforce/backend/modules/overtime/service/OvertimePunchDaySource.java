package com.hrmworkforce.backend.modules.overtime.service;

import com.hrmworkforce.backend.modules.attendance.spi.OvertimeWindowSource;
import com.hrmworkforce.backend.modules.overtime.enums.OvertimeStatus;
import com.hrmworkforce.backend.modules.overtime.repository.OvertimeRequestRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/*
 Luật gán ngày cho lần chấm sau nửa đêm (ot-kpi.md mục 1.3): lần chấm trước end_at + overtime.punch_grace_minutes của
 một phiếu ACTIVE / SETTLED ngày hôm trước thì thuộc ngày hôm trước. Ngoài khoảng đó giữ ngày lịch (vd quên chấm ra,
 sáng hôm sau 9:00 mới chấm thì 9:00 vẫn thuộc hôm sau).
 */
@Component
@RequiredArgsConstructor
public class OvertimePunchDaySource implements OvertimeWindowSource {

    private final OvertimeRequestRepository repository;
    private final OvertimePolicy policy;

    @Override
    public Optional<LocalDate> carryOverDay(UUID employeeId, Instant punchedAt, LocalDate calendarDay) {
        LocalDate previous = calendarDay.minusDays(1);
        Duration grace = Duration.ofMinutes(policy.punchGraceMinutes(previous));
        boolean carried = repository.findInRange(List.of(employeeId), previous, previous, OvertimeStatus.COUNTED)
                .stream().anyMatch(r -> punchedAt.isBefore(r.getEndAt().plus(grace)));
        return carried ? Optional.of(previous) : Optional.empty();
    }
}
