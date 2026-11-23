package com.hrmworkforce.backend.modules.overtime.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveDay;
import com.hrmworkforce.backend.modules.leave.service.LeaveQueryService;
import com.hrmworkforce.backend.modules.overtime.entity.OvertimeRequest;
import com.hrmworkforce.backend.modules.overtime.enums.OvertimeStatus;
import com.hrmworkforce.backend.modules.overtime.repository.OvertimeRequestRepository;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/*
 Điều kiện khi tạo phiếu (ot-kpi.md mục 1.1, mục 3 đến 7; mục 1, 2 kiểm ở TaskQueryService.requireOvertimeTask):
  3. ngày làm việc: bắt đầu không sớm hơn giờ kết thúc riêng của người đó; ngày nghỉ tuần, lễ: khung nào cũng được;
  4. tổng phút làm thêm trong ngày: ngày làm việc <= tỷ lệ x giờ chuẩn, ngày nghỉ <= giờ tối đa một ngày;
  5. không trùng khung với phiếu còn giữ chỗ của cùng người;
  6. không rơi vào ngày nghỉ cả ngày đã duyệt;
  7. tổng tháng / năm không quá trần: chặn khi overtime.enforce_caps, không thì trả cảnh báo OT_MONTH_CAP / OT_YEAR_CAP.
 Phút của phiếu đã tính xong lấy giờ thật, phiếu khác lấy khung đăng ký.
 */
@Component
@RequiredArgsConstructor
public class OvertimeRules {

    public static final String WARN_MONTH_CAP = "OT_MONTH_CAP";
    public static final String WARN_YEAR_CAP = "OT_YEAR_CAP";

    private final OvertimeRequestRepository repository;
    private final TimesheetQueryService timesheetQueryService;
    private final LeaveQueryService leaveQueryService;
    private final OvertimePolicy policy;

    public record Window(Instant start, Instant end) {
    }

    /*
     Khung giờ từ giờ địa phương: endTime không sau startTime nghĩa là sang hôm sau, khi đó không muộn hơn
     overtime.latest_end_next_day.
     */
    public Window window(LocalDate workDate, LocalTime startTime, LocalTime endTime, ZoneId zone) {
        if (startTime == null || endTime == null) {
            throw new BusinessException(ErrorCode.OVERTIME_INVALID_WINDOW);
        }
        boolean nextDay = !endTime.isAfter(startTime);
        if (nextDay && endTime.isAfter(policy.on(workDate).latestEndNextDay())) {
            throw new BusinessException(ErrorCode.OVERTIME_END_TOO_LATE);
        }
        Instant start = workDate.atTime(startTime).atZone(zone).toInstant();
        Instant end = (nextDay ? workDate.plusDays(1) : workDate).atTime(endTime).atZone(zone).toInstant();
        return new Window(start, end);
    }

    // Kiểm mục 3 đến 7. Trả cảnh báo (chỉ khi không chặn trần). excludeId: phiếu đang xét lại, null khi tạo mới.
    public List<String> check(EmployeeSummary employee, LocalDate workDate, Window window, UUID excludeId) {
        OvertimePolicy.Values values = policy.on(workDate);
        ZoneId zone = timesheetQueryService.zoneOf(employee);
        WorkSchedule schedule = timesheetQueryService.scheduleOn(employee, workDate);
        int planned = (int) Duration.between(window.start(), window.end()).toMinutes();
        if (schedule.isWorkingDay()
                && window.start().isBefore(workDate.atTime(schedule.afternoonEnd()).atZone(zone).toInstant())) {
            throw new BusinessException(ErrorCode.OVERTIME_BEFORE_SCHEDULE_END);
        }
        List<OvertimeRequest> held = repository.findInRange(List.of(employee.id()), workDate.withDayOfYear(1),
                        workDate.withDayOfYear(workDate.lengthOfYear()), OvertimeStatus.HOLDING).stream()
                .filter(r -> !r.getId().equals(excludeId)).toList();
        int sameDay = held.stream().filter(r -> r.getWorkDate().equals(workDate))
                .mapToInt(OvertimeRequest::countedMinutes).sum();
        int dayCap = schedule.isWorkingDay() ? values.workingDayCapMinutes() : values.offDayCapMinutes();
        if (sameDay + planned > dayCap) {
            throw new BusinessException(ErrorCode.OVERTIME_DAILY_LIMIT);
        }
        boolean overlap = repository.findOverlapping(employee.id(), window.start(), window.end(),
                OvertimeStatus.HOLDING).stream().anyMatch(r -> !r.getId().equals(excludeId));
        if (overlap) {
            throw new BusinessException(ErrorCode.OVERTIME_OVERLAP);
        }
        Map<LocalDate, LeaveDay> leave = leaveQueryService.approvedLeaveDays(List.of(employee.id()), workDate,
                workDate).getOrDefault(employee.id(), Map.of());
        if (leave.containsKey(workDate) && leave.get(workDate).fullDay()) {
            throw new BusinessException(ErrorCode.OVERTIME_ON_LEAVE);
        }
        List<String> warnings = new ArrayList<>();
        int month = held.stream().filter(r -> r.getWorkDate().getMonth() == workDate.getMonth())
                .mapToInt(OvertimeRequest::countedMinutes).sum();
        int year = held.stream().mapToInt(OvertimeRequest::countedMinutes).sum();
        if (month + planned > values.monthCapMinutes()) {
            if (values.enforceCaps()) {
                throw new BusinessException(ErrorCode.OVERTIME_MONTH_CAP);
            }
            warnings.add(WARN_MONTH_CAP);
        }
        if (year + planned > values.yearCapMinutes()) {
            if (values.enforceCaps()) {
                throw new BusinessException(ErrorCode.OVERTIME_YEAR_CAP);
            }
            warnings.add(WARN_YEAR_CAP);
        }
        return warnings;
    }
}
