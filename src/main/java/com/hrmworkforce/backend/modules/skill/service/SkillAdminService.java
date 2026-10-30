package com.hrmworkforce.backend.modules.skill.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.skill.constant.SkillConstants;
import com.hrmworkforce.backend.modules.skill.dto.request.SkillRequest;
import com.hrmworkforce.backend.modules.skill.dto.response.SkillResponse;
import com.hrmworkforce.backend.modules.skill.entity.Skill;
import com.hrmworkforce.backend.modules.skill.enums.SkillCategory;
import com.hrmworkforce.backend.modules.skill.mapper.SkillMapper;
import com.hrmworkforce.backend.modules.skill.repository.SkillRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Quản trị danh mục kỹ năng: tạo, sửa, ngừng dùng / dùng lại. Không xóa (dữ liệu nhân viên đã khai trỏ tới kỹ năng).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SkillAdminService {

    private final SkillRepository skillRepository;
    private final SkillMapper skillMapper;
    private final AuditService auditService;

    /**
     * Mặc định chỉ kỹ năng đang dùng (cho ô chọn khi tự khai); includeInactive = true → cả kỹ năng đã ngừng dùng.
     * Sắp theo nhóm rồi tên.
     */
    @Transactional(readOnly = true)
    public List<SkillResponse> list(boolean includeInactive, SkillCategory category, String keyword) {
        String pattern = keyword == null || keyword.isBlank()
                ? null : "%" + escapeLike(keyword.trim().toLowerCase(Locale.ROOT)) + "%";
        return skillRepository.search(includeInactive, category, pattern).stream()
                .map(skillMapper::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public SkillResponse get(UUID id) {
        return skillMapper.toResponse(load(id));
    }

    @Transactional
    public SkillResponse create(SkillRequest request) {
        String code = SkillConstants.normalizeCode(request.code());
        String name = request.name().trim();
        if (skillRepository.existsByCode(code)) {
            throw new BusinessException(ErrorCode.SKILL_CODE_EXISTS, "Skill code already exists: " + code);
        }
        if (skillRepository.existsByNameIgnoreCase(name)) {
            throw new BusinessException(ErrorCode.SKILL_NAME_EXISTS, "Skill name already exists: " + name);
        }
        Skill skill = new Skill();
        apply(skill, code, name, request);
        Skill saved = skillRepository.save(skill);
        log.info("Skill {} created", saved.getCode());
        auditService.record(event(AuditAction.SKILL_CREATED, saved).meta("after", snapshot(saved)));
        return skillMapper.toResponse(saved);
    }

    /** Đổi mã thì AI-3 / seed đang dùng mã cũ sẽ không tìm thấy; chỉ nên sửa mã khi vừa tạo nhầm. */
    @Transactional
    public SkillResponse update(UUID id, SkillRequest request) {
        String code = SkillConstants.normalizeCode(request.code());
        String name = request.name().trim();
        Skill skill = load(id);
        if (skillRepository.existsByCodeAndIdNot(code, id)) {
            throw new BusinessException(ErrorCode.SKILL_CODE_EXISTS, "Skill code already exists: " + code);
        }
        if (skillRepository.existsByNameIgnoreCaseAndIdNot(name, id)) {
            throw new BusinessException(ErrorCode.SKILL_NAME_EXISTS, "Skill name already exists: " + name);
        }
        Map<String, Object> before = snapshot(skill);
        apply(skill, code, name, request);
        Skill saved = skillRepository.saveAndFlush(skill);
        log.info("Skill {} updated", saved.getCode());
        auditService.record(event(AuditAction.SKILL_UPDATED, saved)
                .meta("before", before).meta("after", snapshot(saved)));
        return skillMapper.toResponse(saved);
    }

    /**
     * Ngừng dùng hoặc dùng lại; gọi lại với trạng thái hiện tại thì không làm gì. Ngừng dùng không đụng tới dữ liệu
     * nhân viên đã khai: vẫn hiển thị (nhãn "ngừng dùng") và vẫn tìm được khi chọn đích danh.
     */
    @Transactional
    public SkillResponse setActive(UUID id, boolean active) {
        Skill skill = load(id);
        if (skill.isActive() == active) {
            return skillMapper.toResponse(skill);
        }
        skill.setActive(active);
        Skill saved = skillRepository.saveAndFlush(skill);
        log.info("Skill {} {}", saved.getCode(), active ? "activated" : "deactivated");
        auditService.record(event(active ? AuditAction.SKILL_ACTIVATED : AuditAction.SKILL_DEACTIVATED, saved));
        return skillMapper.toResponse(saved);
    }

    private Skill load(UUID id) {
        return skillRepository.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.SKILL_NOT_FOUND));
    }

    private static void apply(Skill skill, String code, String name, SkillRequest request) {
        skill.setCode(code);
        skill.setName(name);
        skill.setCategory(request.category());
        skill.setDescription(request.description() == null || request.description().isBlank()
                ? null : request.description().trim());
    }

    private static String escapeLike(String value) {
        return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    private static AuditEvent event(AuditAction action, Skill skill) {
        return AuditEvent.of(action).target(AuditTargetType.SKILL, skill.getId().toString(), skill.getCode());
    }

    private static Map<String, Object> snapshot(Skill skill) {
        // HashMap vì description có thể null (Map.of không nhận null)
        Map<String, Object> snapshot = new HashMap<>();
        snapshot.put("code", skill.getCode());
        snapshot.put("name", skill.getName());
        snapshot.put("category", skill.getCategory().name());
        snapshot.put("description", skill.getDescription());
        return snapshot;
    }
}
