package com.hrmworkforce.backend.modules.user.service;

import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.event.EmployeeStatusChangedEvent;
import com.hrmworkforce.backend.modules.employee.event.EmployeeWorkEmailChangedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Tài khoản đi theo hồ sơ: nghỉ việc → khóa tài khoản (06 A1); đổi email công việc → đổi email tài khoản. Chạy đồng bộ
 * trong transaction của thao tác trên hồ sơ: lỗi ở đây (vd email đã thuộc tài khoản khác) làm cả thao tác quay lại.
 */
@Component
@RequiredArgsConstructor
public class EmployeeAccountListener {

    private final UserAdminService userAdminService;

    @EventListener
    public void onStatusChanged(EmployeeStatusChangedEvent event) {
        if (event.to() == EmployeeStatus.TERMINATED) {
            userAdminService.lockForTermination(event.employeeId());
        }
    }

    @EventListener
    public void onWorkEmailChanged(EmployeeWorkEmailChangedEvent event) {
        userAdminService.syncEmployeeEmail(event.employeeId(), event.newEmail());
    }
}
