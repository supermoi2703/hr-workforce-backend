package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.calendar.service.OfficeCalendarService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveDay;
import com.hrmworkforce.backend.modules.leave.service.LeaveQueryService;
import com.hrmworkforce.backend.modules.project.service.CapacityCalculator.PersonDays;
import com.hrmworkforce.backend.modules.project.spi.CapacityExtraSource;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Năng lực theo ngày của nhiều người: lịch văn phòng (ngày làm việc, lễ) trừ đơn nghỉ đã duyệt, cộng phút OT đã duyệt
 * ({@link CapacityExtraSource}, cả ngày nghỉ), đọc một lần cho cả tập người. Tách khỏi {@link CapacityService} để
 * {@link WorkloadService} và {@link CapacityService} cùng dùng mà không phụ thuộc vòng.
 */
@Component
@RequiredArgsConstructor
class AvailabilityReader {

    private final OfficeCalendarService calendarService;
    private final LeaveQueryService leaveQueryService;
    /** Rỗng khi không module nào cài (test lát cắt): năng lực chỉ gồm giờ chuẩn. */
    private final List<CapacityExtraSource> extraSources;

    /**
     * @param dayMinutes phút làm task một ngày đủ (nghỉ nửa ngày còn một nửa)
     */
    Map<UUID, PersonDays> availability(Collection<EmployeeSummary> employees, LocalDate from, LocalDate to,
                                       int dayMinutes) {
        if (employees.isEmpty()) {
            return Map.of();
        }
        List<UUID> ids = employees.stream().map(EmployeeSummary::id).toList();
        Map<UUID, Map<LocalDate, LeaveDay>> leave = leaveQueryService.approvedLeaveDays(ids, from, to);
        Map<UUID, Map<LocalDate, Integer>> extra = extraMinutes(ids, from, to);
        Map<UUID, Set<LocalDate>> workingByOffice = new HashMap<>();
        Map<UUID, PersonDays> result = new HashMap<>();
        for (EmployeeSummary employee : employees) {
            Set<LocalDate> working = workingByOffice.computeIfAbsent(employee.officeId(), office ->
                    calendarService.schedulesOf(office, from, to).entrySet().stream()
                            .filter(e -> e.getValue().isWorkingDay())
                            .map(Map.Entry::getKey).collect(Collectors.toSet()));
            // Nghỉ dài hạn không có đơn nghỉ từng ngày nên năng lực bằng 0 theo trạng thái hồ sơ.
            boolean available = ProjectPeople.isAvailable(employee);
            Set<LocalDate> days = available ? working : Set.of();
            result.put(employee.id(), CapacityCalculator.personDays(days, leave.getOrDefault(employee.id(), Map.of()),
                    dayMinutes, available ? extra.getOrDefault(employee.id(), Map.of()) : Map.of()));
        }
        return result;
    }

    private Map<UUID, Map<LocalDate, Integer>> extraMinutes(List<UUID> ids, LocalDate from, LocalDate to) {
        if (extraSources.size() == 1) {
            return extraSources.getFirst().extraMinutes(ids, from, to);
        }
        Map<UUID, Map<LocalDate, Integer>> merged = new HashMap<>();
        for (CapacityExtraSource source : extraSources) {
            source.extraMinutes(ids, from, to).forEach((id, byDay) -> byDay.forEach((day, minutes) ->
                    merged.computeIfAbsent(id, key -> new HashMap<>()).merge(day, minutes, Integer::sum)));
        }
        return merged;
    }
}
