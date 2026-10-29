package com.hrmworkforce.backend.modules.organization.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSearchCriteria;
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
 * Quản trị phòng ban: tạo, sửa, đánh dấu Ban Giám đốc, ngừng dùng / dùng lại. Không xóa.
 * Gán trưởng phòng: {@link OrgUnitHeadService}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DepartmentAdminService {

    private static final String KIND = "DEPARTMENT";

    private final DepartmentRepository departmentRepository;
    private final TeamRepository teamRepository;
    private final WorkingEmployees workingEmployees;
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
        boolean executive = Boolean.TRUE.equals(request.executive());
        if (executive) {
            requireNoOtherExecutive(null);
        }
        Department department = new Department();
        department.setCode(code);
        department.setName(request.name().trim());
        department.setExecutive(executive);
        Department saved = departmentRepository.save(department);
        log.info("Department {} created", saved.getCode());
        auditService.record(event(AuditAction.ORG_UNIT_CREATED, saved).meta("after", snapshot(saved)));
        return orgMapper.toResponse(saved);
    }

    /** Sửa mã, tên; {@code request.executive()} = null thì giữ nguyên dấu Ban Giám đốc. */
    @Transactional
    public DepartmentResponse update(UUID id, DepartmentRequest request) {
        String code = OrgConstants.normalizeCode(request.code());
        Department department = load(id);
        if (departmentRepository.existsByCodeAndIdNot(code, id)) {
            throw new BusinessException(ErrorCode.ORG_CODE_EXISTS, "Department code already exists: " + code);
        }
        Boolean executive = request.executive();
        if (Boolean.TRUE.equals(executive) && !department.isExecutive()) {
            if (!department.isActive()) {
                throw new BusinessException(ErrorCode.DEPARTMENT_INACTIVE,
                        "Department " + department.getCode() + " is no longer in use");
            }
            requireNoOtherExecutive(id);
        }
        Map<String, Object> before = snapshot(department);
        department.setCode(code);
        department.setName(request.name().trim());
        if (executive != null) {
            department.setExecutive(executive);
        }
        Department saved = departmentRepository.saveAndFlush(department);
        log.info("Department {} updated", saved.getCode());
        auditService.record(event(AuditAction.ORG_UNIT_UPDATED, saved)
                .meta("before", before).meta("after", snapshot(saved)));
        return orgMapper.toResponse(saved);
    }

    /**
     * Ngừng dùng hoặc dùng lại; gọi lại với trạng thái hiện tại thì không làm gì. Chỉ ngừng dùng được khi:
     * không phải Ban Giám đốc (bỏ đánh dấu trước), không còn team đang dùng, không còn nhân viên đang làm việc
     * (HR điều chuyển hết trước, để không có người thuộc một đơn vị "không tồn tại").
     */
    @Transactional
    public DepartmentResponse setActive(UUID id, boolean active) {
        Department department = load(id);
        if (department.isActive() == active) {
            return orgMapper.toResponse(department);
        }
        if (!active) {
            if (department.isExecutive()) {
                throw new BusinessException(ErrorCode.EXECUTIVE_DEPARTMENT_IN_USE);
            }
            if (teamRepository.existsByDepartment_IdAndActiveTrue(id)) {
                throw new BusinessException(ErrorCode.DEPARTMENT_HAS_ACTIVE_TEAMS);
            }
            long working = workingEmployees.count(new EmployeeSearchCriteria(null, id, null, null, null));
            if (working > 0) {
                throw new BusinessException(ErrorCode.ORG_UNIT_HAS_EMPLOYEES, "Department " + department.getCode()
                        + " still has " + working + " working employee(s); transfer them first");
            }
        }
        department.setActive(active);
        Department saved = departmentRepository.saveAndFlush(department);
        log.info("Department {} {}", saved.getCode(), active ? "activated" : "deactivated");
        auditService.record(event(active ? AuditAction.ORG_UNIT_ACTIVATED : AuditAction.ORG_UNIT_DEACTIVATED, saved));
        return orgMapper.toResponse(saved);
    }

    /** Công ty chỉ có một Ban Giám đốc; selfId = phòng đang sửa (null khi tạo mới). */
    private void requireNoOtherExecutive(UUID selfId) {
        departmentRepository.findByExecutiveTrue()
                .filter(existing -> !existing.getId().equals(selfId))
                .ifPresent(existing -> {
                    throw new BusinessException(ErrorCode.EXECUTIVE_DEPARTMENT_EXISTS,
                            "Department " + existing.getCode() + " is already the executive board");
                });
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
        return Map.of("code", department.getCode(), "name", department.getName(),
                "executive", department.isExecutive());
    }
}
