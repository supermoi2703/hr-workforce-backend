package com.hrmworkforce.backend.modules.announcement.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.DataScope;
import com.hrmworkforce.backend.modules.announcement.dto.AnnouncementDtos.CategoryDetail;
import com.hrmworkforce.backend.modules.announcement.dto.AnnouncementDtos.CategoryRef;
import com.hrmworkforce.backend.modules.announcement.dto.AnnouncementDtos.CreateCategoryRequest;
import com.hrmworkforce.backend.modules.announcement.dto.AnnouncementDtos.UpdateCategoryRequest;
import com.hrmworkforce.backend.modules.announcement.entity.AnnouncementCategory;
import com.hrmworkforce.backend.modules.announcement.repository.AnnouncementCategoryRepository;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Loại bài bảng tin. Mọi người đọc bài thấy danh sách loại đang dùng (để lọc); tạo, sửa, ngừng dùng chỉ HR_COMPANY và
 * Admin (phạm vi ALL của announcement:manage), vì loại dùng chung cả công ty. Không xóa loại: bài cũ vẫn giữ loại cũ.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AnnouncementCategoryService {

    private final AnnouncementCategoryRepository repository;
    private final DataScopeService dataScopeService;
    private final AuditService auditService;

    // ===== Đọc =====

    /** Loại đang dùng, theo thứ tự hiển thị: cho bộ lọc và form. */
    public List<CategoryDetail> listActive() {
        return repository.findByActiveTrueOrderBySortOrderAscNameAsc().stream().map(AnnouncementCategoryService::toDetail)
                .toList();
    }

    /** Cả loại ngừng dùng: cho trang quản lý loại. */
    public List<CategoryDetail> listAll() {
        return repository.findAllByOrderBySortOrderAscNameAsc().stream().map(AnnouncementCategoryService::toDetail)
                .toList();
    }

    /** Tên và màu của các loại (kể cả đã ngừng dùng) để hiện trong bài. Id không tồn tại bị bỏ qua. */
    Map<UUID, CategoryRef> refs(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<UUID, CategoryRef> refs = new HashMap<>();
        repository.findAllById(new HashSet<>(ids))
                .forEach(c -> refs.put(c.getId(), new CategoryRef(c.getId(), c.getName(), c.getNameEn(), c.getColor())));
        return refs;
    }

    /**
     * Loại có dùng được cho bài không: tồn tại và đang dùng. Bài đang mang đúng loại đó thì không kiểm tra (sửa bài
     * cũ mang loại đã ngừng dùng không bị chặn): nơi gọi tự bỏ qua khi loại không đổi.
     */
    void requireUsable(UUID categoryId) {
        boolean usable = repository.findById(categoryId).map(AnnouncementCategory::isActive).orElse(false);
        if (!usable) {
            throw new BusinessException(ErrorCode.ANNOUNCEMENT_CATEGORY_INVALID);
        }
    }

    // ===== Ghi =====

    @Transactional
    public CategoryDetail create(CreateCategoryRequest request) {
        requireCompanyWide();
        String name = request.name().trim();
        if (name.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        if (repository.existsByNameIgnoreCase(name)) {
            throw new BusinessException(ErrorCode.ANNOUNCEMENT_CATEGORY_NAME_EXISTS);
        }
        String nameEn = normalizeNameEn(request.nameEn());
        if (nameEn != null && repository.existsByNameEnIgnoreCase(nameEn)) {
            throw new BusinessException(ErrorCode.ANNOUNCEMENT_CATEGORY_NAME_EN_EXISTS);
        }
        AnnouncementCategory category = new AnnouncementCategory();
        category.setName(name);
        category.setNameEn(nameEn);
        category.setColor(request.color());
        category.setSortOrder(request.sortOrder());
        repository.saveAndFlush(category);

        log.info("Announcement category {} created", category.getId());
        auditService.record(audit(AuditAction.ANNOUNCEMENT_CATEGORY_CREATED, category));
        return toDetail(category);
    }

    @Transactional
    public CategoryDetail update(UUID id, UpdateCategoryRequest request) {
        requireCompanyWide();
        AnnouncementCategory category = load(id);
        if (!Objects.equals(category.getVersion(), request.version())) {
            throw new BusinessException(ErrorCode.ANNOUNCEMENT_VERSION_CONFLICT);
        }
        String name = request.name().trim();
        if (name.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        if (repository.existsByNameIgnoreCaseAndIdNot(name, id)) {
            throw new BusinessException(ErrorCode.ANNOUNCEMENT_CATEGORY_NAME_EXISTS);
        }
        String nameEn = normalizeNameEn(request.nameEn());
        if (nameEn != null && repository.existsByNameEnIgnoreCaseAndIdNot(nameEn, id)) {
            throw new BusinessException(ErrorCode.ANNOUNCEMENT_CATEGORY_NAME_EN_EXISTS);
        }

        List<String> changes = new ArrayList<>();
        if (!name.equals(category.getName())) {
            changes.add("name");
            category.setName(name);
        }
        if (!Objects.equals(nameEn, category.getNameEn())) {
            changes.add("nameEn");
            category.setNameEn(nameEn);
        }
        if (request.color() != category.getColor()) {
            changes.add("color");
            category.setColor(request.color());
        }
        if (request.sortOrder() != category.getSortOrder()) {
            changes.add("sortOrder");
            category.setSortOrder(request.sortOrder());
        }
        if (changes.isEmpty()) {
            return toDetail(category);
        }
        repository.saveAndFlush(category);

        log.info("Announcement category {} updated: {}", id, changes);
        auditService.record(audit(AuditAction.ANNOUNCEMENT_CATEGORY_UPDATED, category).meta("changes", changes));
        return toDetail(category);
    }

    /** Ngừng dùng: bài cũ giữ loại, nhưng không chọn được cho bài mới. Làm lại khi đã ngừng dùng thì không đổi gì. */
    @Transactional
    public CategoryDetail setActive(UUID id, boolean active) {
        requireCompanyWide();
        AnnouncementCategory category = load(id);
        if (category.isActive() == active) {
            return toDetail(category);
        }
        category.setActive(active);
        repository.saveAndFlush(category);

        log.info("Announcement category {} {}", id, active ? "activated" : "deactivated");
        auditService.record(audit(AuditAction.ANNOUNCEMENT_CATEGORY_UPDATED, category).meta("changes", List.of("active")));
        return toDetail(category);
    }

    // ===== Hỗ trợ =====

    /** Tên tiếng Anh không bắt buộc: cắt khoảng trắng, rỗng hoặc toàn khoảng trắng coi như không có (null). */
    private static String normalizeNameEn(String nameEn) {
        if (nameEn == null) {
            return null;
        }
        String trimmed = nameEn.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** Loại dùng chung cả công ty: chỉ phạm vi ALL (HR_COMPANY, Admin), HR văn phòng chỉ chọn loại khi đăng bài. */
    private void requireCompanyWide() {
        boolean companyWide = dataScopeService.scopeOf(PermissionCodes.ANNOUNCEMENT_MANAGE)
                .filter(scope -> scope == DataScope.ALL).isPresent();
        if (!companyWide) {
            throw new BusinessException(ErrorCode.ANNOUNCEMENT_CATEGORY_FORBIDDEN);
        }
    }

    private AnnouncementCategory load(UUID id) {
        return repository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.ANNOUNCEMENT_CATEGORY_NOT_FOUND));
    }

    private static AuditEvent audit(AuditAction action, AnnouncementCategory category) {
        return AuditEvent.of(action).target(AuditTargetType.ANNOUNCEMENT_CATEGORY, category.getId().toString(),
                category.getName());
    }

    private static CategoryDetail toDetail(AnnouncementCategory c) {
        return new CategoryDetail(c.getId(), c.getName(), c.getNameEn(), c.getColor(), c.getSortOrder(), c.isActive(),
                c.getVersion());
    }
}
