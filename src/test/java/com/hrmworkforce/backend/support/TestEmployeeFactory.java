package com.hrmworkforce.backend.support;

import com.hrmworkforce.backend.common.util.EmailUtils;
import com.hrmworkforce.backend.modules.employee.entity.Employee;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeLevel;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.enums.EmploymentType;
import com.hrmworkforce.backend.modules.employee.repository.EmployeeRepository;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Tạo nhân viên cho integration test (dùng chung cả nhóm). Cột tổ chức là uuid ngẫu nhiên — chưa có bảng tổ chức.
 * Dùng trong test @Transactional để tự rollback.
 */
@Component
@RequiredArgsConstructor
public class TestEmployeeFactory {

    private final EmployeeRepository employeeRepository;
    private final UserRepository userRepository;

    public Employee create(String workEmail) {
        return create(workEmail, null, UUID.randomUUID());
    }

    public Employee create(String workEmail, UUID teamId, UUID officeId) {
        return create(workEmail, UUID.randomUUID(), teamId, officeId);
    }

    /** Nhân viên thuộc đúng phòng ban (dùng với bảng departments / teams thật, vd test phạm vi TEAM). */
    public Employee create(String workEmail, UUID departmentId, UUID teamId, UUID officeId) {
        Employee employee = new Employee();
        employee.setFullName("Test " + workEmail);
        employee.setWorkEmail(EmailUtils.normalize(workEmail));
        employee.setOfficeId(officeId);
        employee.setDepartmentId(departmentId);
        employee.setTeamId(teamId);
        employee.setPositionId(UUID.randomUUID());
        employee.setLevel(EmployeeLevel.JUNIOR);
        employee.setEmploymentType(EmploymentType.FULL_TIME);
        employee.setStatus(EmployeeStatus.ACTIVE);
        employee.setHireDate(LocalDate.of(2026, 1, 5));
        return employeeRepository.saveAndFlush(employee);
    }

    /** Gắn tài khoản với hồ sơ (users.employee_id). Token phát SAU lời gọi này mới có employeeId. */
    public User link(User user, Employee employee) {
        user.setEmployeeId(employee.getId());
        return userRepository.saveAndFlush(user);
    }
}
