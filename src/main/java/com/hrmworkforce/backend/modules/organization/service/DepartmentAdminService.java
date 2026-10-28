package com.hrmworkforce.backend.modules.organization.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.organization.dto.request.DepartmentRequest;
import com.hrmworkforce.backend.modules.organization.dto.response.DepartmentResponse;
import com.hrmworkforce.backend.modules.organization.entity.Department;
import com.hrmworkforce.backend.modules.organization.mapper.OrgMapper;
import com.hrmworkforce.backend.modules.organization.repository.DepartmentRepository;
import com.hrmworkforce.backend.modules.organization.repository.TeamRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Quản trị phòng ban: tạo, sửa, ngừng dùng / dùng lại. Không xóa.
 * Gán trưởng phòng làm sau (cần kiểm tra nhân viên thuộc phòng, đang làm việc → bảng employees).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DepartmentAdminService {

    private static final String KIND = "DEPARTMENT";

    private final DepartmentRepository departmentRepository;
    private final TeamRepository teamRepository;
    private final OrgMapper orgMapper;
    private final AuditService auditService;

    /** Mặc định chỉ đơn vị đang dùng (cho ô chọn); includeInactive = true → cả đơn vị đã ngừng dùng. Sắp theo mã. */
    @Transactional(readOnly = true)
    public List<DepartmentResponse> list(boolean includeInactive) {
        List<Department> departments = includeInactive
                ? departmentRepository.findAllByOrderByCodeAsc()
                : departmentRepository.findAllByActiveOrderByCodeAsc(true);
        return departments.stream().map(orgMapper::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public DepartmentResponse get(UUID id) {
        return orgMapper.toResponse(load(id));
    }

    @Transactional
    public DepartmentResponse create(DepartmentRequest request) {
        String code = OrgConstants.normalizeCode(request.code());
        if (departmentRepository.existsByCode(code)) {
            throw new BusinessException(ErrorCode.ORG_CODE_EXISTS, "Department code already exists: " + code);
        }
        Department department = new Department();
        department.setCode(code);
        department.setName(request.name().trim());
        Department saved = departmentRepository.save(department);
        log.info("Department {} created", saved.getCode());
        auditService.record(event(AuditAction.ORG_UNIT_CREATED, saved).meta("after", snapshot(saved)));
        return orgMapper.toResponse(saved);
    }

    @Transactional
    public DepartmentResponse update(UUID id, DepartmentRequest request) {
        String code = OrgConstants.normalizeCode(request.code());
        Department department = load(id);
        if (departmentRepository.existsByCodeAndIdNot(code, id)) {
            throw new BusinessException(ErrorCode.ORG_CODE_EXISTS, "Department code already exists: " + code);
        }
        Map<String, Object> before = snapshot(department);
        department.setCode(code);
        department.setName(request.name().trim());
        Department saved = departmentRepository.saveAndFlush(department);
        log.info("Department {} updated", saved.getCode());
        auditService.record(event(AuditAction.ORG_UNIT_UPDATED, saved)
                .meta("before", before).meta("after", snapshot(saved)));
        return orgMapper.toResponse(saved);
    }

    /**
     * Ngừng dùng hoặc dùng lại; gọi lại với trạng thái hiện tại thì không làm gì.
     * Chỉ ngừng dùng được khi phòng không còn team đang dùng (để teamExists không đúng trong khi departmentExists sai).
     * TODO(1.3): chặn thêm khi phòng còn nhân viên đang làm việc — cần EmployeeQueryService (nhánh shared-schema).
     */
    @Transactional
    public DepartmentResponse setActive(UUID id, boolean active) {
        Department department = load(id);
        if (department.isActive() == active) {
            return orgMapper.toResponse(department);
        }
        if (!active && teamRepository.existsByDepartment_IdAndActiveTrue(id)) {
            throw new BusinessException(ErrorCode.DEPARTMENT_HAS_ACTIVE_TEAMS);
        }
        department.setActive(active);
        Department saved = departmentRepository.saveAndFlush(department);
        log.info("Department {} {}", saved.getCode(), active ? "activated" : "deactivated");
        auditService.record(event(active ? AuditAction.ORG_UNIT_ACTIVATED : AuditAction.ORG_UNIT_DEACTIVATED, saved));
        return orgMapper.toResponse(saved);
    }

    private Department load(UUID id) {
        return departmentRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Department not found"));
    }

    private static AuditEvent event(AuditAction action, Department department) {
        return AuditEvent.of(action)
                .target(AuditTargetType.ORG_UNIT, department.getId().toString(), department.getCode())
                .meta("kind", KIND);
    }

    private static Map<String, Object> snapshot(Department department) {
        return Map.of("code", department.getCode(), "name", department.getName());
    }
}
