package com.hrmworkforce.backend.modules.leave.spi;

import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;

import java.time.LocalDate;

/*
 Giờ làm áp dụng của một nhân viên trong một ngày (giờ riêng đã đăng ký, không thì giờ văn phòng). Module timesheet
 implement, vì timesheet đã phụ thuộc leave nên leave không gọi ngược trực tiếp.
 */
public interface EmployeeScheduleProvider {

    WorkSchedule scheduleOn(EmployeeSummary employee, LocalDate day);
}
