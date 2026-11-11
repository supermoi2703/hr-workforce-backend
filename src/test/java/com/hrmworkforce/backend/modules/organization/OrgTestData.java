package com.hrmworkforce.backend.modules.organization;

import com.hrmworkforce.backend.common.util.EmailUtils;
import com.hrmworkforce.backend.modules.employee.entity.Employee;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeLevel;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.enums.EmploymentType;
import com.hrmworkforce.backend.modules.employee.repository.EmployeeRepository;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.organization.entity.Department;
import com.hrmworkforce.backend.modules.organization.entity.Office;
import com.hrmworkforce.backend.modules.organization.entity.Team;
import com.hrmworkforce.backend.modules.organization.repository.DepartmentRepository;
import com.hrmworkforce.backend.modules.organization.repository.OfficeRepository;
import com.hrmworkforce.backend.modules.organization.repository.TeamRepository;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import com.hrmworkforce.backend.support.TestUserFactory;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Dựng công ty thật trong DB cho test của module tổ chức: văn phòng, phòng ban, team, nhân viên đúng đơn vị, tài khoản
 * HR. Ghi thẳng qua repository (nhanh, không đi qua API). Dùng trong test {@code @Transactional} để tự rollback.
 */
@Component
@RequiredArgsConstructor
public class OrgTestData {

    private final OfficeRepository officeRepository;
    private final DepartmentRepository departmentRepository;
    private final TeamRepository teamRepository;
    private final EmployeeRepository employeeRepository;
    private final TestUserFactory users;
    private final TestEmployeeFactory employeeFactory;

    public UUID office(String code) {
        Office office = new Office();
        office.setCode(code);
        office.setName("Office " + code);
        office.setTimezone(OrgConstants.DEFAULT_TIMEZONE);
        return officeRepository.saveAndFlush(office).getId();
    }

    public UUID department(String code, boolean executive) {
        Department department = new Department();
        department.setCode(code);
        department.setName("Department " + code);
        department.setExecutive(executive);
        return departmentRepository.saveAndFlush(department).getId();
    }

    public UUID team(String code, UUID departmentId) {
        Team team = new Team();
        team.setCode(code);
        team.setName("Team " + code);
        team.setDepartment(departmentRepository.getReferenceById(departmentId));
        return teamRepository.saveAndFlush(team).getId();
    }

    /** Nhân viên ACTIVE; teamId có thể null. */
    public UUID employee(String name, UUID officeId, UUID departmentId, UUID teamId) {
        return employee(name, officeId, departmentId, teamId, EmployeeStatus.ACTIVE);
    }

    public UUID employee(String name, UUID officeId, UUID departmentId, UUID teamId, EmployeeStatus status) {
        Employee employee = new Employee();
        employee.setFullName(name);
        employee.setWorkEmail(EmailUtils.normalize(name.toLowerCase().replace(' ', '.') + "@org.test"));
        employee.setOfficeId(officeId);
        employee.setDepartmentId(departmentId);
        employee.setTeamId(teamId);
        employee.setPositionId(UUID.randomUUID());
        employee.setLevel(EmployeeLevel.MIDDLE);
        employee.setEmploymentType(EmploymentType.FULL_TIME);
        employee.setStatus(status);
        employee.setHireDate(LocalDate.of(2025, 1, 6));
        if (status == EmployeeStatus.TERMINATED) {
            employee.setTerminationDate(LocalDate.of(2026, 9, 30));
        }
        return employeeRepository.saveAndFlush(employee).getId();
    }

    public void status(UUID employeeId, EmployeeStatus status) {
        Employee employee = employeeRepository.findById(employeeId).orElseThrow();
        employee.setStatus(status);
        employeeRepository.saveAndFlush(employee);
    }

    public void position(UUID employeeId, UUID positionId) {
        Employee employee = employeeRepository.findById(employeeId).orElseThrow();
        employee.setPositionId(positionId);
        employeeRepository.saveAndFlush(employee);
    }

    public void moveToTeam(UUID employeeId, UUID teamId) {
        Employee employee = employeeRepository.findById(employeeId).orElseThrow();
        employee.setTeamId(teamId);
        employeeRepository.saveAndFlush(employee);
    }

    /** Ghi thẳng trưởng phòng (không qua API, không có lịch sử). null = bỏ trống. */
    public void head(UUID departmentId, UUID employeeId) {
        Department department = departmentRepository.findById(departmentId).orElseThrow();
        department.setHeadEmployeeId(employeeId);
        departmentRepository.saveAndFlush(department);
    }

    /** Ghi thẳng trưởng team (không qua API, không có lịch sử). null = bỏ trống. */
    public void lead(UUID teamId, UUID employeeId) {
        Team team = teamRepository.findById(teamId).orElseThrow();
        team.setLeadEmployeeId(employeeId);
        teamRepository.saveAndFlush(team);
    }

    public void executive(UUID departmentId, boolean executive) {
        Department department = departmentRepository.findById(departmentId).orElseThrow();
        department.setExecutive(executive);
        departmentRepository.saveAndFlush(department);
    }

    /** Tài khoản ACTIVE role HR gắn với hồ sơ nhân viên. */
    public User hrAccount(String email, UUID employeeId) {
        return account(email, RoleCodes.HR, employeeId);
    }

    /** Tài khoản ACTIVE với role cho trước, gắn với hồ sơ nhân viên. */
    public User account(String email, String roleCode, UUID employeeId) {
        User user = users.create(email, UserStatus.ACTIVE, roleCode);
        return employeeFactory.link(user, employeeRepository.findById(employeeId).orElseThrow());
    }
}
