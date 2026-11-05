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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Tạo nhân viên cho integration test (dùng chung cả nhóm). Dùng trong test @Transactional để tự rollback.
 * <p>
 * employees có khóa ngoại tới offices / departments / teams / positions (1.4). Để test cũ truyền id ngẫu nhiên vẫn
 * chạy, factory TỰ TẠO đơn vị chưa có (mã "T" + 8 ký tự đầu của id, tên "Test ..."); id đã có (vd tạo qua API của
 * module organization) thì giữ nguyên. Test cần trưởng đơn vị / Ban Giám đốc thì cập nhật dòng đó sau (upsert).
 */
@Component
@RequiredArgsConstructor
public class TestEmployeeFactory {

    private final EmployeeRepository employeeRepository;
    private final UserRepository userRepository;
    private final JdbcTemplate jdbcTemplate;

    public Employee create(String workEmail) {
        return create(workEmail, null, UUID.randomUUID());
    }

    public Employee create(String workEmail, UUID teamId, UUID officeId) {
        return create(workEmail, UUID.randomUUID(), teamId, officeId);
    }

    /** Nhân viên thuộc đúng phòng ban (dùng với bảng departments / teams thật, vd test phạm vi TEAM). */
    public Employee create(String workEmail, UUID departmentId, UUID teamId, UUID officeId) {
        UUID positionId = UUID.randomUUID();
        ensureOrgUnits(officeId, departmentId, teamId, positionId);
        Employee employee = new Employee();
        employee.setFullName("Test " + workEmail);
        employee.setWorkEmail(EmailUtils.normalize(workEmail));
        employee.setOfficeId(officeId);
        employee.setDepartmentId(departmentId);
        employee.setTeamId(teamId);
        employee.setPositionId(positionId);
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

    /** Tạo các đơn vị chưa có (team gắn vào departmentId). null → bỏ qua. */
    public void ensureOrgUnits(UUID officeId, UUID departmentId, UUID teamId, UUID positionId) {
        insertIfAbsent("offices", officeId, "Test office");
        insertIfAbsent("departments", departmentId, "Test department");
        insertIfAbsent("positions", positionId, "Test position");
        if (teamId != null) {
            jdbcTemplate.update("""
                    insert into teams (id, code, name, department_id) values (?, ?, 'Test team', ?)
                    on conflict (id) do nothing
                    """, teamId, code(teamId), departmentId);
        }
    }

    private void insertIfAbsent(String table, UUID id, String name) {
        if (id != null) {
            jdbcTemplate.update("insert into " + table + " (id, code, name) values (?, ?, ?) on conflict (id) do nothing",
                    id, code(id), name);
        }
    }

    private static String code(UUID id) {
        return "T" + id.toString().substring(0, 8).toUpperCase();
    }
}
