package com.hrmworkforce.backend.modules.employee.service;

import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.employee.entity.Employee;
import com.hrmworkforce.backend.modules.employee.enums.EmploymentType;
import com.hrmworkforce.backend.modules.employee.repository.EmployeeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

/**
 * Service public cho module hợp đồng: hợp đồng có hiệu lực thì loại nhân viên ở hồ sơ đổi theo. KHÔNG kiểm tra quyền và
 * phạm vi: module gọi tới được tin cậy (có thể chạy từ job, không có người đăng nhập).
 */
@Service
@RequiredArgsConstructor
public class EmployeeEmploymentService {

    private final EmployeeRepository employeeRepository;
    private final EmployeeProfileSupport support;
    private final AuditService auditService;

    /** Không đổi gì nếu hồ sơ đã đúng loại. */
    @Transactional
    public void applyContractType(UUID employeeId, EmploymentType type) {
        Employee employee = support.load(employeeId);
        EmploymentType before = employee.getEmploymentType();
        if (before == type) {
            return;
        }
        employee.setEmploymentType(type);
        Employee saved = employeeRepository.saveAndFlush(employee);
        auditService.record(EmployeeProfileSupport.audit(AuditAction.EMPLOYEE_UPDATED, saved)
                .meta("changes", Map.of("employmentType", Map.of("before", before.name(), "after", type.name())))
                .meta("reason", "CONTRACT"));
    }
}
