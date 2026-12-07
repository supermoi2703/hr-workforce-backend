package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.WorkCategoryRef;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.WorkCategoryRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.WorkCategoryResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.WorkCategorySkillInput;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.WorkCategorySkillRef;
import com.hrmworkforce.backend.modules.project.entity.WorkCategory;
import com.hrmworkforce.backend.modules.project.entity.WorkCategorySkill;
import com.hrmworkforce.backend.modules.project.repository.TaskRepository;
import com.hrmworkforce.backend.modules.project.repository.WorkCategoryRepository;
import com.hrmworkforce.backend.modules.project.repository.WorkCategorySkillRepository;
import com.hrmworkforce.backend.modules.skill.service.SkillQueryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Danh mục nhóm công việc (workload bước 1): xem cho mọi người dùng chức năng dự án, sửa cần
 * {@code work-category:manage} (ADMIN, MANAGER). Nhóm đã có việc dùng thì chỉ ngừng dùng (việc cũ còn trỏ tới); nhóm
 * chưa việc nào dùng (tạo nhầm) thì xoá được. Server không tự điền giờ, kỹ năng vào việc theo nhóm: giao diện điền sẵn,
 * PM sửa được.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class WorkCategoryService {

    private final WorkCategoryRepository categoryRepository;
    private final WorkCategorySkillRepository skillRepository;
    private final TaskRepository taskRepository;
    private final SkillQueryService skillQueryService;
    private final AuditService auditService;

    /** Sắp theo thứ tự hiển thị (đã theo giai đoạn); mặc định chỉ nhóm đang dùng. */
    public List<WorkCategoryResponse> list(boolean includeInactive) {
        List<WorkCategory> categories = categoryRepository.findAllByOrderBySortOrderAscNameAsc().stream()
                .filter(c -> includeInactive || c.isActive()).toList();
        Map<UUID, List<WorkCategorySkillRef>> skills = skillsOf(categories.stream().map(WorkCategory::getId).toList());
        Map<UUID, Long> counts = taskRepository.countByWorkCategory().stream()
                .collect(Collectors.toMap(TaskRepository.CategoryTaskCount::getWorkCategoryId,
                        TaskRepository.CategoryTaskCount::getCount));
        return categories.stream()
                .map(c -> response(c, skills.getOrDefault(c.getId(), List.of()), counts.getOrDefault(c.getId(), 0L)))
                .toList();
    }

    public WorkCategoryResponse get(UUID id) {
        return response(load(id));
    }

    @Transactional
    public WorkCategoryResponse create(WorkCategoryRequest request) {
        String code = normalizeCode(request.code());
        if (categoryRepository.existsByCode(code)) {
            throw new BusinessException(ErrorCode.WORK_CATEGORY_CODE_EXISTS, "Work category code already exists: " + code);
        }
        WorkCategory category = new WorkCategory();
        apply(category, code, request);
        WorkCategory saved = categoryRepository.saveAndFlush(category);
        replaceSkills(saved.getId(), request.skills());
        WorkCategoryResponse response = response(saved);
        log.info("Work category {} created", saved.getCode());
        auditService.record(event(AuditAction.WORK_CATEGORY_CREATED, saved).meta("after", snapshot(response)));
        return response;
    }

    /** Thay toàn bộ: mã, tên, mô tả, giai đoạn, giờ, thứ tự và danh sách kỹ năng. Việc đã tạo không đổi theo. */
    @Transactional
    public WorkCategoryResponse update(UUID id, WorkCategoryRequest request) {
        WorkCategory category = load(id);
        String code = normalizeCode(request.code());
        if (categoryRepository.existsByCodeAndIdNot(code, id)) {
            throw new BusinessException(ErrorCode.WORK_CATEGORY_CODE_EXISTS, "Work category code already exists: " + code);
        }
        Map<String, Object> before = snapshot(response(category));
        apply(category, code, request);
        categoryRepository.saveAndFlush(category);
        replaceSkills(id, request.skills());
        WorkCategoryResponse response = response(category);
        log.info("Work category {} updated", category.getCode());
        auditService.record(event(AuditAction.WORK_CATEGORY_UPDATED, category)
                .meta("before", before).meta("after", snapshot(response)));
        return response;
    }

    /** Ngừng dùng hoặc dùng lại; gọi lại với trạng thái hiện tại thì không làm gì. Việc đang trỏ tới vẫn giữ nhóm. */
    @Transactional
    public WorkCategoryResponse setActive(UUID id, boolean active) {
        WorkCategory category = load(id);
        if (category.isActive() == active) {
            return response(category);
        }
        Map<String, Object> before = snapshot(response(category));
        category.setActive(active);
        categoryRepository.saveAndFlush(category);
        WorkCategoryResponse response = response(category);
        log.info("Work category {} {}", category.getCode(), active ? "activated" : "deactivated");
        auditService.record(event(AuditAction.WORK_CATEGORY_UPDATED, category)
                .meta("before", before).meta("after", snapshot(response)));
        return response;
    }

    /** Xoá hẳn nhóm chưa việc nào dùng (kể cả việc đã xong / huỷ); nhóm đang dùng thì phải ngừng dùng. */
    @Transactional
    public void delete(UUID id) {
        WorkCategory category = load(id);
        long tasks = taskRepository.countByWorkCategoryId(id);
        if (tasks > 0) {
            throw new BusinessException(ErrorCode.WORK_CATEGORY_IN_USE,
                    "Work category " + category.getCode() + " is used by " + tasks + " task(s)");
        }
        Map<String, Object> before = snapshot(response(category));
        skillRepository.deleteByWorkCategoryId(id);
        skillRepository.flush();
        categoryRepository.delete(category);
        categoryRepository.flush();
        log.info("Work category {} deleted", category.getCode());
        auditService.record(event(AuditAction.WORK_CATEGORY_DELETED, category).meta("before", before));
    }

    /**
     * Kiểm nhóm khi lưu việc: phải tồn tại và còn dùng. Riêng khi sửa việc mà giữ nguyên nhóm cũ thì được, kể cả nhóm
     * đã ngừng dùng, để sửa việc cũ không bị chặn.
     */
    void requireUsable(UUID categoryId, UUID currentCategoryId) {
        if (categoryId == null || categoryId.equals(currentCategoryId)) {
            return;
        }
        if (!load(categoryId).isActive()) {
            throw new BusinessException(ErrorCode.WORK_CATEGORY_INACTIVE);
        }
    }

    WorkCategoryRef ref(UUID categoryId) {
        if (categoryId == null) {
            return null;
        }
        return categoryRepository.findById(categoryId).map(c -> new WorkCategoryRef(c.getId(), c.getCode(), c.getName()))
                .orElse(null);
    }

    private WorkCategory load(UUID id) {
        return categoryRepository.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.WORK_CATEGORY_NOT_FOUND));
    }

    private void replaceSkills(UUID categoryId, List<WorkCategorySkillInput> skills) {
        skillRepository.deleteByWorkCategoryId(categoryId);
        skillRepository.flush();
        if (skills == null) {
            return;
        }
        Set<UUID> seen = new HashSet<>();
        for (WorkCategorySkillInput input : skills) {
            if (!seen.add(input.skillId())) {
                continue;
            }
            if (!skillQueryService.skillExists(input.skillId())) {
                throw new BusinessException(ErrorCode.SKILL_NOT_FOUND);
            }
            WorkCategorySkill row = new WorkCategorySkill();
            row.setWorkCategoryId(categoryId);
            row.setSkillId(input.skillId());
            row.setMinLevel(input.minLevel());
            skillRepository.save(row);
        }
        skillRepository.flush();
    }

    private Map<UUID, List<WorkCategorySkillRef>> skillsOf(Collection<UUID> categoryIds) {
        if (categoryIds.isEmpty()) {
            return Map.of();
        }
        return skillRepository.findByWorkCategoryIdIn(categoryIds).stream()
                .sorted(Comparator.comparing(WorkCategorySkill::getId)) // uuidv7: theo thứ tự thêm
                .collect(Collectors.groupingBy(WorkCategorySkill::getWorkCategoryId,
                        Collectors.mapping(s -> new WorkCategorySkillRef(s.getSkillId(), s.getMinLevel()),
                                Collectors.toList())));
    }

    private WorkCategoryResponse response(WorkCategory category) {
        return response(category, skillsOf(List.of(category.getId())).getOrDefault(category.getId(), List.of()),
                taskRepository.countByWorkCategoryId(category.getId()));
    }

    private static WorkCategoryResponse response(WorkCategory c, List<WorkCategorySkillRef> skills, long taskCount) {
        return new WorkCategoryResponse(c.getId(), c.getCode(), c.getName(), c.getDescription(), c.getPhase(),
                c.getDefaultMinutes(), c.getSortOrder(), c.isActive(), skills, taskCount);
    }

    private static void apply(WorkCategory category, String code, WorkCategoryRequest request) {
        category.setCode(code);
        category.setName(request.name().trim());
        category.setDescription(request.description() == null || request.description().isBlank()
                ? null : request.description().trim());
        category.setPhase(request.phase());
        category.setDefaultMinutes(request.defaultMinutes());
        category.setSortOrder(Objects.requireNonNullElse(request.sortOrder(), category.getSortOrder()));
    }

    private static String normalizeCode(String code) {
        return code.trim().toUpperCase(Locale.ROOT);
    }

    private static AuditEvent event(AuditAction action, WorkCategory category) {
        return AuditEvent.of(action).target(AuditTargetType.WORK_CATEGORY, category.getId().toString(), category.getCode());
    }

    private static Map<String, Object> snapshot(WorkCategoryResponse c) {
        // HashMap vì description có thể null (Map.of không nhận null)
        Map<String, Object> snapshot = new HashMap<>();
        snapshot.put("code", c.code());
        snapshot.put("name", c.name());
        snapshot.put("description", c.description());
        snapshot.put("phase", c.phase().name());
        snapshot.put("defaultMinutes", c.defaultMinutes());
        snapshot.put("active", c.active());
        snapshot.put("skills", c.skills().stream().map(s -> s.skillId() + ":" + s.minLevel()).toList());
        return snapshot;
    }
}
