package com.hrmworkforce.backend.modules.organization.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.organization.dto.request.PositionRequest;
import com.hrmworkforce.backend.modules.organization.dto.response.PositionResponse;
import com.hrmworkforce.backend.modules.organization.entity.Position;
import com.hrmworkforce.backend.modules.organization.mapper.OrgMapper;
import com.hrmworkforce.backend.modules.organization.repository.PositionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Quản trị chức vụ: tạo, sửa, ngừng dùng / dùng lại. Không xóa.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PositionAdminService {

    private static final String KIND = "POSITION";

    private final PositionRepository positionRepository;
    private final OrgMapper orgMapper;
    private final AuditService auditService;

    /** Mặc định chỉ đơn vị đang dùng (cho ô chọn); includeInactive = true → cả đơn vị đã ngừng dùng. Sắp theo mã. */
    @Transactional(readOnly = true)
    public List<PositionResponse> list(boolean includeInactive) {
        List<Position> positions = includeInactive
                ? positionRepository.findAllByOrderByCodeAsc()
                : positionRepository.findAllByActiveOrderByCodeAsc(true);
        return positions.stream().map(orgMapper::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public PositionResponse get(UUID id) {
        return orgMapper.toResponse(load(id));
    }

    @Transactional
    public PositionResponse create(PositionRequest request) {
        String code = OrgConstants.normalizeCode(request.code());
        if (positionRepository.existsByCode(code)) {
            throw new BusinessException(ErrorCode.ORG_CODE_EXISTS, "Position code already exists: " + code);
        }
        Position position = new Position();
        position.setCode(code);
        position.setName(request.name().trim());
        Position saved = positionRepository.save(position);
        log.info("Position {} created", saved.getCode());
        auditService.record(event(AuditAction.ORG_UNIT_CREATED, saved).meta("after", snapshot(saved)));
        return orgMapper.toResponse(saved);
    }

    @Transactional
    public PositionResponse update(UUID id, PositionRequest request) {
        String code = OrgConstants.normalizeCode(request.code());
        Position position = load(id);
        if (positionRepository.existsByCodeAndIdNot(code, id)) {
            throw new BusinessException(ErrorCode.ORG_CODE_EXISTS, "Position code already exists: " + code);
        }
        Map<String, Object> before = snapshot(position);
        position.setCode(code);
        position.setName(request.name().trim());
        Position saved = positionRepository.saveAndFlush(position);
        log.info("Position {} updated", saved.getCode());
        auditService.record(event(AuditAction.ORG_UNIT_UPDATED, saved)
                .meta("before", before).meta("after", snapshot(saved)));
        return orgMapper.toResponse(saved);
    }

    /**
     * Ngừng dùng hoặc dùng lại; gọi lại với trạng thái hiện tại thì không làm gì.
     * Nhân viên đang giữ chức vụ vẫn giữ nguyên; chức vụ đã ngừng dùng chỉ không chọn được cho hồ sơ mới
     * (positionExists = false). TODO(1.3): nếu nhóm muốn chặn khi còn người giữ chức vụ thì cần EmployeeQueryService.
     */
    @Transactional
    public PositionResponse setActive(UUID id, boolean active) {
        Position position = load(id);
        if (position.isActive() == active) {
            return orgMapper.toResponse(position);
        }
        position.setActive(active);
        Position saved = positionRepository.saveAndFlush(position);
        log.info("Position {} {}", saved.getCode(), active ? "activated" : "deactivated");
        auditService.record(event(active ? AuditAction.ORG_UNIT_ACTIVATED : AuditAction.ORG_UNIT_DEACTIVATED, saved));
        return orgMapper.toResponse(saved);
    }

    private Position load(UUID id) {
        return positionRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Position not found"));
    }

    private static AuditEvent event(AuditAction action, Position position) {
        return AuditEvent.of(action)
                .target(AuditTargetType.ORG_UNIT, position.getId().toString(), position.getCode())
                .meta("kind", KIND);
    }

    private static Map<String, Object> snapshot(Position position) {
        return Map.of("code", position.getCode(), "name", position.getName());
    }
}
