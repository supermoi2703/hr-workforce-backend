package com.hrmworkforce.backend.modules.contract.service;

import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.event.EmployeeStatusChangedEvent;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Nhân viên nghỉ việc → hợp đồng kết thúc tại ngày nghỉ, để lương không tính tiếp. Chạy đồng bộ trong transaction đổi
 * trạng thái hồ sơ: cùng commit hoặc cùng quay lại.
 */
@Component
@RequiredArgsConstructor
public class ContractEmployeeListener {

    private final ContractAdminService contractAdminService;
    private final EmployeeQueryService employeeQueryService;

    @EventListener
    public void onStatusChanged(EmployeeStatusChangedEvent event) {
        if (event.to() != EmployeeStatus.TERMINATED) {
            return;
        }
        employeeQueryService.findById(event.employeeId()).map(EmployeeSummary::terminationDate)
                .ifPresent(date -> contractAdminService.closeForTermination(event.employeeId(), date));
    }
}
