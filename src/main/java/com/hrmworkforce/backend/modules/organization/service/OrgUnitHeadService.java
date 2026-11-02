package com.hrmworkforce.backend.modules.organization.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.organization.dto.response.DepartmentResponse;
import com.hrmworkforce.backend.modules.organization.dto.response.HeadHistoryResponse;
import com.hrmworkforce.backend.modules.organization.dto.response.TeamResponse;
import com.hrmworkforce.backend.modules.organization.entity.Department;
import com.hrmworkforce.backend.modules.organization.entity.OrgUnitHeadHistory;
import com.hrmworkforce.backend.modules.organization.entity.Team;
import com.hrmworkforce.backend.modules.organization.enums.OrgUnitType;
import com.hrmworkforce.backend.modules.organization.event.OrgUnitHeadChangedEvent;
import com.hrmworkforce.backend.modules.organization.mapper.OrgMapper;
import com.hrmworkforce.backend.modules.organization.repository.DepartmentRepository;
import com.hrmworkforce.backend.modules.organization.repository.OrgUnitHeadHistoryRepository;
import com.hrmworkforce.backend.modules.organization.repository.TeamRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Gán trưởng phòng / trưởng team và giữ lịch sử ai giữ từ ngày nào đến ngày nào.
 * <p>
 * Người được gán phải ACTIVE và thuộc đúng đơn vị đó (trưởng phòng thuộc phòng, trưởng team là thành viên team). Mỗi
 * lần đổi: ghi lịch sử, audit {@code ORG_UNIT_HEAD_CHANGED}, phát {@link OrgUnitHeadChangedEvent}.
 * Giao quyền tạm (ví dụ giám đốc nghỉ dài, phó giám đốc thay) cũng làm bằng API này: gán người thay, khi người cũ
 * quay lại thì gán lại.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrgUnitHeadService {

    private final DepartmentRepository departmentRepository;
    private final TeamRepository teamRepository;
    private final OrgUnitHeadHistoryRepository historyRepository;
    private final WorkingEmployees employees;
    private final OrgMapper orgMapper;
    private final AuditService auditService;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    /** Gán trưởng phòng; employeeId = null → bỏ trống. Gán lại đúng người đang giữ thì không làm gì. */
    @Transactional
    public DepartmentResponse assignDepartmentHead(UUID departmentId, UUID employeeId) {
        Department department = loadDepartment(departmentId);
        UUID previous = department.getHeadEmployeeId();
        if (Objects.equals(previous, employeeId)) {
            return orgMapper.toResponse(department);
        }
        if (employeeId != null) {
            if (!department.isActive()) {
                throw new BusinessException(ErrorCode.DEPARTMENT_INACTIVE,
                        "Department " + department.getCode() + " is no longer in use");
            }
            EmployeeSummary head = requireAssignable(employeeId);
            if (!departmentId.equals(head.departmentId())) {
                throw new BusinessException(ErrorCode.ORG_HEAD_NOT_MEMBER,
                        "Employee " + head.employeeCode() + " does not belong to department " + department.getCode());
            }
        }
        department.setHeadEmployeeId(employeeId);
        Department saved = departmentRepository.saveAndFlush(department);
        recordChange(OrgUnitType.DEPARTMENT, saved.getId(), saved.getCode(), previous, employeeId);
        return orgMapper.toResponse(saved);
    }

    /** Gán trưởng team; employeeId = null → bỏ trống. Gán lại đúng người đang giữ thì không làm gì. */
    @Transactional
    public TeamResponse assignTeamLead(UUID teamId, UUID employeeId) {
        Team team = loadTeam(teamId);
        UUID previous = team.getLeadEmployeeId();
        if (Objects.equals(previous, employeeId)) {
            return orgMapper.toResponse(team);
        }
        if (employeeId != null) {
            if (!team.isActive()) {
                throw new BusinessException(ErrorCode.TEAM_INACTIVE, "Team " + team.getCode() + " is no longer in use");
            }
            EmployeeSummary lead = requireAssignable(employeeId);
            if (!teamId.equals(lead.teamId())) {
                throw new BusinessException(ErrorCode.ORG_HEAD_NOT_MEMBER,
                        "Employee " + lead.employeeCode() + " is not a member of team " + team.getCode());
            }
        }
        team.setLeadEmployeeId(employeeId);
        Team saved = teamRepository.saveAndFlush(team);
        recordChange(OrgUnitType.TEAM, saved.getId(), saved.getCode(), previous, employeeId);
        return orgMapper.toResponse(saved);
    }

    /** Lịch sử trưởng phòng, mới nhất trước. */
    @Transactional(readOnly = true)
    public List<HeadHistoryResponse> departmentHeadHistory(UUID departmentId) {
        return history(OrgUnitType.DEPARTMENT, loadDepartment(departmentId).getId());
    }

    /** Lịch sử trưởng team, mới nhất trước. */
    @Transactional(readOnly = true)
    public List<HeadHistoryResponse> teamLeadHistory(UUID teamId) {
        return history(OrgUnitType.TEAM, loadTeam(teamId).getId());
    }

    private EmployeeSummary requireAssignable(UUID employeeId) {
        EmployeeSummary employee = employees.find(employeeId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORG_HEAD_NOT_FOUND));
        if (!WorkingEmployees.isPresent(employee)) {
            throw new BusinessException(ErrorCode.ORG_HEAD_NOT_ACTIVE,
                    "Employee " + employee.employeeCode() + " is " + employee.status());
        }
        return employee;
    }

    /**
     * Đóng khoảng đang mở (người cũ giữ tới hôm qua) rồi mở khoảng mới từ hôm nay. Đổi lại trong cùng ngày thì coi như
     * sửa nhầm: xóa khoảng mới mở hôm nay thay vì giữ một khoảng 0 ngày.
     */
    private void recordChange(OrgUnitType type, UUID unitId, String unitCode, UUID previous, UUID next) {
        LocalDate today = LocalDate.now(clock.withZone(OrgConstants.BUSINESS_ZONE));
        historyRepository.findByUnitTypeAndUnitIdAndValidToIsNull(type, unitId).ifPresent(open -> {
            if (open.getValidFrom().isBefore(today)) {
                open.setValidTo(today.minusDays(1));
                historyRepository.save(open);
            } else {
                historyRepository.delete(open);
            }
        });
        // Hibernate chạy INSERT trước UPDATE / DELETE khi flush: đóng khoảng cũ trước, không thì vướng index "đang giữ"
        historyRepository.flush();
        if (next != null) {
            OrgUnitHeadHistory entry = new OrgUnitHeadHistory();
            entry.setUnitType(type);
            entry.setUnitId(unitId);
            entry.setEmployeeId(next);
            entry.setValidFrom(today);
            historyRepository.save(entry);
        }
        log.info("{} {} head changed: {} -> {}", type, unitCode, previous, next);
        auditService.record(AuditEvent.of(AuditAction.ORG_UNIT_HEAD_CHANGED)
                .target(AuditTargetType.ORG_UNIT, unitId.toString(), unitCode)
                .meta("kind", type.name())
                .meta("before", previous == null ? null : previous.toString())
                .meta("after", next == null ? null : next.toString()));
        eventPublisher.publishEvent(new OrgUnitHeadChangedEvent(type, unitId, previous, next, today));
    }

    private List<HeadHistoryResponse> history(OrgUnitType type, UUID unitId) {
        List<OrgUnitHeadHistory> rows = historyRepository.findAllByUnitTypeAndUnitIdOrderByValidFromDesc(type, unitId);
        Map<UUID, EmployeeSummary> people = employees.findAll(
                        rows.stream().map(OrgUnitHeadHistory::getEmployeeId).distinct().toList()).stream()
                .collect(Collectors.toMap(EmployeeSummary::id, Function.identity()));
        return rows.stream()
                .map(row -> {
                    EmployeeSummary person = people.get(row.getEmployeeId());
                    return new HeadHistoryResponse(row.getEmployeeId(),
                            person == null ? null : person.employeeCode(),
                            person == null ? null : person.fullName(),
                            row.getValidFrom(), row.getValidTo());
                })
                .toList();
    }

    private Department loadDepartment(UUID id) {
        return departmentRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Department not found"));
    }

    private Team loadTeam(UUID id) {
        return teamRepository.findWithDepartmentById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Team not found"));
    }
}
