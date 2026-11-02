package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;
import com.hrmworkforce.backend.modules.calendar.service.OfficeCalendarService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.timesheet.entity.EmployeeWorkSchedule;
import com.hrmworkforce.backend.modules.timesheet.enums.ScheduleSource;
import com.hrmworkforce.backend.modules.timesheet.repository.EmployeeWorkScheduleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/*
 Giờ làm áp dụng của một nhân viên theo ngày = giờ riêng đã duyệt (nếu có và cùng văn phòng) đè lên lịch văn phòng.
 Loại ngày (làm việc / nghỉ tuần / lễ) luôn theo lịch văn phòng. Mọi chỗ tính muộn / sớm chỉ hỏi service này.
 */
@Service
@RequiredArgsConstructor
public class WorkScheduleService {

    static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final OfficeCalendarService officeCalendarService;
    private final EmployeeWorkScheduleRepository scheduleRepository;
    private final Clock clock;

    public record AppliedSchedule(WorkSchedule schedule, ScheduleSource source) {
    }

    @Transactional(readOnly = true)
    public Map<LocalDate, AppliedSchedule> schedulesOf(EmployeeSummary employee, LocalDate from, LocalDate to) {
        return schedulesOf(List.of(employee), from, to).get(employee.id());
    }

    // Theo lô (bảng công cả đội): lịch văn phòng lấy một lần cho mỗi văn phòng, giờ riêng lấy một truy vấn.
    @Transactional(readOnly = true)
    public Map<UUID, Map<LocalDate, AppliedSchedule>> schedulesOf(List<EmployeeSummary> employees, LocalDate from,
                                                                 LocalDate to) {
        Map<UUID, Map<LocalDate, WorkSchedule>> byOffice = new HashMap<>();
        Map<UUID, List<EmployeeWorkSchedule>> personalByEmployee = scheduleRepository
                .findOverlapping(employees.stream().map(EmployeeSummary::id).toList(), from, to).stream()
                .collect(Collectors.groupingBy(EmployeeWorkSchedule::getEmployeeId));
        Map<UUID, Map<LocalDate, AppliedSchedule>> result = new HashMap<>();
        for (EmployeeSummary employee : employees) {
            Map<LocalDate, WorkSchedule> office = byOffice.computeIfAbsent(employee.officeId(),
                    officeId -> officeCalendarService.schedulesOf(officeId, from, to));
            // Chuyển văn phòng thì giờ riêng đăng ký ở văn phòng cũ không còn áp dụng (flexible-hours.md mục 5).
            List<EmployeeWorkSchedule> personal = personalByEmployee.getOrDefault(employee.id(), List.of()).stream()
                    .filter(row -> Objects.equals(row.getOfficeId(), employee.officeId()))
                    .toList();
            Map<LocalDate, AppliedSchedule> days = new LinkedHashMap<>();
            office.forEach((day, schedule) -> days.put(day, personal.stream()
                    .filter(row -> row.covers(day))
                    .findFirst()
                    .map(row -> new AppliedSchedule(schedule.withStart(row.getStartTime()), ScheduleSource.PERSONAL))
                    .orElse(new AppliedSchedule(schedule, ScheduleSource.OFFICE))));
            result.put(employee.id(), days);
        }
        return result;
    }

    @Transactional(readOnly = true)
    public AppliedSchedule scheduleOn(EmployeeSummary employee, LocalDate day) {
        return schedulesOf(employee, day, day).get(day);
    }

    // Giờ riêng đang áp dụng hoặc sẽ áp dụng từ ngày day (cùng văn phòng hiện tại).
    @Transactional(readOnly = true)
    public Optional<EmployeeWorkSchedule> personalOn(EmployeeSummary employee, LocalDate day) {
        return personalRows(employee, day, day).stream().filter(row -> row.covers(day)).findFirst();
    }

    @Transactional(readOnly = true)
    public List<EmployeeWorkSchedule> history(UUID employeeId) {
        return scheduleRepository.findTop20ByEmployeeIdOrderByEffectiveFromDesc(employeeId);
    }

    public ZoneId zoneOf(EmployeeSummary employee) {
        return employee.officeId() == null ? DEFAULT_ZONE
                : officeCalendarService.zoneOf(employee.officeId()).orElse(DEFAULT_ZONE);
    }

    public LocalDate today(EmployeeSummary employee) {
        return LocalDate.now(clock.withZone(zoneOf(employee)));
    }

    private List<EmployeeWorkSchedule> personalRows(EmployeeSummary employee, LocalDate from, LocalDate to) {
        return scheduleRepository.findOverlapping(List.of(employee.id()), from, to).stream()
                .filter(row -> Objects.equals(row.getOfficeId(), employee.officeId()))
                .toList();
    }
}
