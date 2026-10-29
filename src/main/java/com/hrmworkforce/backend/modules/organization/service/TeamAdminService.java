package com.hrmworkforce.backend.modules.organization.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSearchCriteria;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.organization.dto.request.TeamRequest;
import com.hrmworkforce.backend.modules.organization.dto.response.TeamResponse;
import com.hrmworkforce.backend.modules.organization.entity.Department;
import com.hrmworkforce.backend.modules.organization.entity.Team;
import com.hrmworkforce.backend.modules.organization.mapper.OrgMapper;
import com.hrmworkforce.backend.modules.organization.repository.DepartmentRepository;
import com.hrmworkforce.backend.modules.organization.repository.TeamRepository;
import com.hrmworkforce.backend.modules.organization.repository.TeamSpecifications;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Quản trị team: tạo, sửa, ngừng dùng / dùng lại. Không xóa.
 * Team chỉ tạo / dùng lại được trong phòng ban đang dùng. Gán trưởng team làm sau (cần bảng employees).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TeamAdminService {

    private static final String KIND = "TEAM";

    private final TeamRepository teamRepository;
    private final DepartmentRepository departmentRepository;
    private final WorkingEmployees workingEmployees;
    private final OrgMapper orgMapper;
    private final AuditService auditService;

    /**
     * Mặc định chỉ team đang dùng (cho ô chọn); includeInactive = true → cả team đã ngừng dùng.
     * departmentId = null → mọi phòng. Sắp theo mã.
     */
    @Transactional(readOnly = true)
    public List<TeamResponse> list(UUID departmentId, boolean includeInactive) {
        Specification<Team> spec = Stream.of(
                        TeamSpecifications.departmentId(departmentId),
                        includeInactive ? null : TeamSpecifications.activeOnly())
                .filter(Objects::nonNull)
                .reduce((root, query, cb) -> cb.conjunction(), Specification::and);
        return teamRepository.findAll(spec, Sort.by("code")).stream().map(orgMapper::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public TeamResponse get(UUID id) {
        return orgMapper.toResponse(load(id));
    }

    @Transactional
    public TeamResponse create(TeamRequest request) {
        String code = OrgConstants.normalizeCode(request.code());
        if (teamRepository.existsByCode(code)) {
            throw new BusinessException(ErrorCode.ORG_CODE_EXISTS, "Team code already exists: " + code);
        }
        Department department = departmentRepository.findById(request.departmentId())
                .orElseThrow(() -> new BusinessException(ErrorCode.DEPARTMENT_NOT_FOUND));
        requireActive(department);

        Team team = new Team();
        team.setCode(code);
        team.setName(request.name().trim());
        team.setDepartment(department);
        Team saved = teamRepository.save(team);
        log.info("Team {} created in department {}", saved.getCode(), department.getCode());
        auditService.record(event(AuditAction.ORG_UNIT_CREATED, saved).meta("after", snapshot(saved)));
        return orgMapper.toResponse(saved);
    }

    /**
     * Chưa hỗ trợ chuyển team sang phòng khác: thành viên team phải cùng phòng với team
     * (teams.department_id = employees.department_id), nên chuyển team kéo theo điều chuyển cả thành viên (A7).
     */
    @Transactional
    public TeamResponse update(UUID id, TeamRequest request) {
        String code = OrgConstants.normalizeCode(request.code());
        Team team = load(id);
        if (!team.getDepartment().getId().equals(request.departmentId())) {
            throw new BusinessException(ErrorCode.TEAM_DEPARTMENT_IMMUTABLE);
        }
        if (teamRepository.existsByCodeAndIdNot(code, id)) {
            throw new BusinessException(ErrorCode.ORG_CODE_EXISTS, "Team code already exists: " + code);
        }
        Map<String, Object> before = snapshot(team);
        team.setCode(code);
        team.setName(request.name().trim());
        Team saved = teamRepository.saveAndFlush(team);
        log.info("Team {} updated", saved.getCode());
        auditService.record(event(AuditAction.ORG_UNIT_UPDATED, saved)
                .meta("before", before).meta("after", snapshot(saved)));
        return orgMapper.toResponse(saved);
    }

    /**
     * Ngừng dùng hoặc dùng lại; gọi lại với trạng thái hiện tại thì không làm gì. Dùng lại cần phòng ban đang dùng.
     * Chỉ ngừng dùng được khi team không còn thành viên đang làm việc (HR điều chuyển hết trước).
     */
    @Transactional
    public TeamResponse setActive(UUID id, boolean active) {
        Team team = load(id);
        if (team.isActive() == active) {
            return orgMapper.toResponse(team);
        }
        if (active) {
            requireActive(team.getDepartment());
        } else {
            long working = workingEmployees.count(new EmployeeSearchCriteria(null, null, id, null, null));
            if (working > 0) {
                throw new BusinessException(ErrorCode.ORG_UNIT_HAS_EMPLOYEES, "Team " + team.getCode()
                        + " still has " + working + " working member(s); transfer them first");
            }
        }
        team.setActive(active);
        Team saved = teamRepository.saveAndFlush(team);
        log.info("Team {} {}", saved.getCode(), active ? "activated" : "deactivated");
        auditService.record(event(active ? AuditAction.ORG_UNIT_ACTIVATED : AuditAction.ORG_UNIT_DEACTIVATED, saved));
        return orgMapper.toResponse(saved);
    }

    private Team load(UUID id) {
        return teamRepository.findWithDepartmentById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Team not found"));
    }

    private static void requireActive(Department department) {
        if (!department.isActive()) {
            throw new BusinessException(ErrorCode.DEPARTMENT_INACTIVE,
                    "Department " + department.getCode() + " is no longer in use");
        }
    }

    private static AuditEvent event(AuditAction action, Team team) {
        return AuditEvent.of(action)
                .target(AuditTargetType.ORG_UNIT, team.getId().toString(), team.getCode())
                .meta("kind", KIND);
    }

    private static Map<String, Object> snapshot(Team team) {
        return Map.of("code", team.getCode(), "name", team.getName(), "departmentId", team.getDepartment().getId());
    }
}
