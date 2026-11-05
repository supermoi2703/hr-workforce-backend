package com.hrmworkforce.backend.modules.employee.service;

import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.employee.dto.request.MyProfileRequest;
import com.hrmworkforce.backend.modules.employee.dto.response.EmployeeDetailResponse;
import com.hrmworkforce.backend.modules.employee.entity.Employee;
import com.hrmworkforce.backend.modules.employee.repository.EmployeeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Nhân viên xem hồ sơ của mình và tự sửa thông tin cá nhân (điện thoại, email cá nhân, ngày sinh, giới tính, địa chỉ).
 * Tài khoản chưa gắn hồ sơ → 403 EMPLOYEE_PROFILE_REQUIRED.
 */
@Service
@RequiredArgsConstructor
public class EmployeeSelfService {

    private final EmployeeRepository employeeRepository;
    private final EmployeeProfileSupport support;
    private final CurrentUserProvider currentUser;
    private final AuditService auditService;

    @Transactional(readOnly = true)
    public EmployeeDetailResponse me() {
        return support.toDetail(support.load(currentUser.requireEmployeeId()));
    }

    @Transactional
    public EmployeeDetailResponse updateMe(MyProfileRequest request) {
        Employee employee = support.load(currentUser.requireEmployeeId());
        EmployeeProfileSupport.requireVersion(employee, request.version());
        List<String> changed = support.applyPersonal(employee, request.personal());
        if (changed.isEmpty()) {
            return support.toDetail(employee);
        }
        Employee saved = employeeRepository.saveAndFlush(employee);
        auditService.record(EmployeeProfileSupport.audit(AuditAction.EMPLOYEE_UPDATED, saved)
                .meta("personalFields", changed).meta("self", true));
        return support.toDetail(saved);
    }
}
