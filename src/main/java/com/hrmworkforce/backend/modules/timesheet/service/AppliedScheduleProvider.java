package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.leave.spi.EmployeeScheduleProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

// Cho module leave biết giờ làm áp dụng, dùng để xét hạn gửi đơn WFH trong ngày.
@Component
@RequiredArgsConstructor
public class AppliedScheduleProvider implements EmployeeScheduleProvider {

    private final WorkScheduleService workScheduleService;

    @Override
    public WorkSchedule scheduleOn(EmployeeSummary employee, LocalDate day) {
        return workScheduleService.scheduleOn(employee, day).schedule();
    }
}
