package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.event.EmployeeStatusChangedEvent;
import com.hrmworkforce.backend.modules.project.event.ProjectManagerChangedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/*
 Người không còn làm thì việc không được treo tên họ. Chạy đồng bộ trong transaction của thao tác gốc.
 Nghỉ việc: rời mọi dự án, trừ dòng PM (dự án phải luôn có PM, cảnh báo ASSIGNEE_UNAVAILABLE nhắc người có quyền đổi PM),
 đề xuất phân bổ đang chờ về họ bị rút.
 Nghỉ dài hạn (ON_LEAVE): giữ thành viên, việc vẫn gắn tên nhưng hiện cảnh báo để giao lại.
 */
@Component
@RequiredArgsConstructor
public class ProjectStaffListener {

    private final ProjectStaffingService staffingService;
    private final AllocationRequestService allocationRequestService;

    @EventListener
    public void onEmployeeStatusChanged(EmployeeStatusChangedEvent event) {
        if (event.to() == EmployeeStatus.TERMINATED) {
            staffingService.employeeLeftCompany(event.employeeId());
            allocationRequestService.withdrawPendingOfEmployee(event.employeeId(), "Nhân viên đã nghỉ việc");
        }
    }

    @EventListener
    public void onManagerChanged(ProjectManagerChangedEvent event) {
        staffingService.unassignOpenTasks(event.projectId(), event.previousEmployeeId());
    }
}
