package com.hrmworkforce.backend.modules.transfer.service;

import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.event.EmployeeStatusChangedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Nhân viên nghỉ việc → đề xuất điều chuyển đang chờ bị rút, đề xuất đã duyệt chưa tới ngày bị hủy. Chạy đồng bộ trong
 * transaction đổi trạng thái hồ sơ: cùng commit hoặc cùng quay lại.
 */
@Component
@RequiredArgsConstructor
public class TransferEmployeeListener {

    private final TransferService transferService;

    @EventListener
    public void onStatusChanged(EmployeeStatusChangedEvent event) {
        if (event.to() == EmployeeStatus.TERMINATED) {
            transferService.closeForTermination(event.employeeId());
        }
    }
}
