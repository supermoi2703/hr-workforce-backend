package com.hrmworkforce.backend.modules.employee.service;

import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.employee.entity.Employee;
import com.hrmworkforce.backend.modules.employee.enums.EmploymentType;
import com.hrmworkforce.backend.modules.employee.event.EmployeeTransferredEvent;
import com.hrmworkforce.backend.modules.employee.repository.EmployeeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Service public cho module hợp đồng và điều chuyển: thay đổi hồ sơ do một quy trình khác quyết định (hợp đồng có hiệu
 * lực, điều chuyển có hiệu lực). KHÔNG kiểm tra quyền và phạm vi: module gọi tới được tin cậy (có thể chạy từ job, không
 * có người đăng nhập).
 */
@Service
@RequiredArgsConstructor
public class EmployeeEmploymentService {

    private final EmployeeRepository employeeRepository;
    private final EmployeeProfileSupport support;
    private final EmployeeOrgRules orgRules;
    private final AuditService auditService;
    private final ApplicationEventPublisher eventPublisher;
    private final JdbcTemplate jdbcTemplate;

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

    /**
     * Điều chuyển có hiệu lực: đổi văn phòng / phòng ban / team / chức vụ. Một bản ghi audit EMPLOYEE_UPDATED có
     * {@code changes} trước / sau và {@code reason: TRANSFER}; phát {@link EmployeeTransferredEvent} (cùng transaction).
     * Không đổi gì nếu hồ sơ đã đúng. Không kiểm tra đơn vị còn dùng: nơi gọi kiểm tra trước ({@link #requireValidUnits}).
     */
    @Transactional
    public void applyTransfer(UUID employeeId, UUID officeId, UUID departmentId, UUID teamId, UUID positionId) {
        Employee employee = support.load(employeeId);
        UUID fromOffice = employee.getOfficeId();
        UUID fromDepartment = employee.getDepartmentId();
        UUID fromTeam = employee.getTeamId();

        Map<String, Object> changes = new LinkedHashMap<>();
        change(changes, "officeId", fromOffice, officeId);
        change(changes, "departmentId", fromDepartment, departmentId);
        change(changes, "teamId", fromTeam, teamId);
        change(changes, "positionId", employee.getPositionId(), positionId);
        if (changes.isEmpty()) {
            return;
        }
        employee.setOfficeId(officeId);
        employee.setDepartmentId(departmentId);
        employee.setTeamId(teamId);
        employee.setPositionId(positionId);
        Employee saved = employeeRepository.saveAndFlush(employee);
        auditService.record(EmployeeProfileSupport.audit(AuditAction.EMPLOYEE_UPDATED, saved)
                .meta("changes", changes).meta("reason", "TRANSFER"));
        eventPublisher.publishEvent(new EmployeeTransferredEvent(employeeId, fromOffice, fromDepartment, fromTeam,
                officeId, departmentId, teamId));
    }

    /** Đơn vị tồn tại, đang dùng, và team thuộc đúng phòng. @throws com.hrmworkforce.backend.common.exception.BusinessException EMPLOYEE_ORG_UNIT_INVALID */
    public void requireValidUnits(UUID officeId, UUID departmentId, UUID teamId, UUID positionId) {
        orgRules.requireValidUnits(officeId, departmentId, teamId, positionId);
    }

    /** Đang là trưởng phòng hoặc trưởng team. */
    @Transactional(readOnly = true)
    public boolean isUnitHead(UUID employeeId) {
        return orgRules.isUnitHead(employeeId);
    }

    /** Tên team để hiển thị, kể cả team đã ngừng dùng; null nếu không có. */
    @Transactional(readOnly = true)
    public String teamName(UUID teamId) {
        return teamId == null ? null : nameOf("teams", teamId);
    }

    /** Tên chức vụ để hiển thị, kể cả chức vụ đã ngừng dùng; null nếu không có. */
    @Transactional(readOnly = true)
    public String positionName(UUID positionId) {
        return positionId == null ? null : nameOf("positions", positionId);
    }

    private String nameOf(String table, UUID id) {
        return jdbcTemplate.query("select name from " + table + " where id = ?", rs -> rs.next() ? rs.getString(1) : null,
                id);
    }

    private static void change(Map<String, Object> changes, String field, UUID before, UUID after) {
        if (!Objects.equals(before, after)) {
            Map<String, Object> change = new LinkedHashMap<>();
            change.put("before", Objects.toString(before, null));
            change.put("after", Objects.toString(after, null));
            changes.put(field, change);
        }
    }
}
