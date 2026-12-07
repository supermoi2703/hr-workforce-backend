package com.hrmworkforce.backend.modules.announcement.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.common.security.DataScope;
import com.hrmworkforce.backend.modules.announcement.dto.AnnouncementDtos.AnnouncementBoard;
import com.hrmworkforce.backend.modules.announcement.dto.AnnouncementDtos.AnnouncementDetail;
import com.hrmworkforce.backend.modules.announcement.dto.AnnouncementDtos.AnnouncementItem;
import com.hrmworkforce.backend.modules.announcement.dto.AnnouncementDtos.BoardSection;
import com.hrmworkforce.backend.modules.announcement.dto.AnnouncementDtos.CategoryDetail;
import com.hrmworkforce.backend.modules.announcement.dto.AnnouncementDtos.CategoryRef;
import com.hrmworkforce.backend.modules.announcement.dto.AnnouncementDtos.CreateAnnouncementRequest;
import com.hrmworkforce.backend.modules.announcement.dto.AnnouncementDtos.SearchableAnnouncement;
import com.hrmworkforce.backend.modules.announcement.dto.AnnouncementDtos.UpdateAnnouncementRequest;
import com.hrmworkforce.backend.modules.announcement.entity.Announcement;
import com.hrmworkforce.backend.modules.announcement.enums.AnnouncementAudience;
import com.hrmworkforce.backend.modules.announcement.enums.AnnouncementStatus;
import com.hrmworkforce.backend.modules.announcement.event.AnnouncementPublishedEvent;
import com.hrmworkforce.backend.modules.announcement.repository.AnnouncementRepository;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.file.enums.FilePurpose;
import com.hrmworkforce.backend.modules.file.service.FileService;
import com.hrmworkforce.backend.modules.organization.dto.response.OrgUnitRefResponse;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import com.hrmworkforce.backend.modules.user.service.UserDirectoryService;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Bảng tin nội bộ. Người đọc chỉ thấy bài ĐÃ ĐĂNG thuộc đối tượng nhận của mình; bài ngoài đối tượng nhận, nháp và bài
 * đã gỡ đều trả 404 (không lộ là có bài). Người quản lý (announcement:manage) giới hạn theo roles.data_scope: HR chỉ
 * bài của văn phòng mình, HR_COMPANY và ADMIN mọi bài.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AnnouncementService {

    /** Mỗi trang tối đa bao nhiêu bài. */
    static final int MAX_PAGE_SIZE = 50;
    /** Trang chủ bảng tin: số bài tối đa mỗi khối loại và ở "tin nhanh". */
    static final int MAX_BOARD_PER_CATEGORY = 8;
    static final int MAX_BOARD_QUICK = 20;
    private static final int EXCERPT_LENGTH = 160;

    private static final Sort READ_ORDER = Sort.by(Sort.Order.desc("pinned"), Sort.Order.desc("publishedAt"),
            Sort.Order.desc("id"));
    private static final Sort MANAGE_ORDER = Sort.by(Sort.Order.desc("updatedAt"), Sort.Order.desc("id"));

    private final AnnouncementRepository repository;
    private final CurrentUserProvider currentUser;
    private final DataScopeService dataScopeService;
    private final EmployeeQueryService employeeQueryService;
    private final OrgQueryService orgQueryService;
    private final UserDirectoryService userDirectoryService;
    private final AuditService auditService;
    private final AnnouncementCategoryService categoryService;
    private final FileService fileService;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    /** Văn phòng và phòng ban của người xem; null khi tài khoản chưa gắn hồ sơ nhân viên (chỉ thấy bài COMPANY). */
    private record Viewer(UUID officeId, UUID departmentId) {
    }

    /** all = HR_COMPANY / ADMIN; ngược lại chỉ văn phòng officeId. */
    private record ManageScope(boolean all, UUID officeId) {
    }

    private record Audience(AnnouncementAudience type, UUID officeId, UUID departmentId) {
    }

    // ===== Đọc =====

    public Page<AnnouncementItem> list(UUID categoryId, String q, Pageable pageable) {
        Viewer viewer = viewer();
        Specification<Announcement> spec = visibleTo(viewer);
        if (categoryId != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("categoryId"), categoryId));
        }
        spec = spec.and(titleContains(q));
        return toItems(repository.findAll(spec, page(pageable, READ_ORDER)));
    }

    /**
     * Trang chủ bảng tin trong một lần gọi: "tin nhanh" (ghim trước, mới nhất, mọi loại) và mỗi loại đang dùng một khối.
     * Số truy vấn bài = 1 + số loại đang dùng (nhỏ); tra tên và ký link ảnh gom một lần cho mọi bài. Loại không có bài
     * nào người xem được xem thì không có khối. Tham số vượt giới hạn bị cắt, không báo lỗi.
     */
    public AnnouncementBoard board(int perCategory, int quick) {
        int perCategoryLimit = Math.max(1, Math.min(perCategory, MAX_BOARD_PER_CATEGORY));
        int quickLimit = Math.max(1, Math.min(quick, MAX_BOARD_QUICK));
        Specification<Announcement> visible = visibleTo(viewer());

        Page<Announcement> quickPage = repository.findAll(visible, PageRequest.of(0, quickLimit, READ_ORDER));
        Map<CategoryDetail, Page<Announcement>> pages = new LinkedHashMap<>();
        for (CategoryDetail category : categoryService.listActive()) {
            Page<Announcement> page = repository.findAll(
                    visible.and((root, query, cb) -> cb.equal(root.get("categoryId"), category.id())),
                    PageRequest.of(0, perCategoryLimit, READ_ORDER));
            if (page.getTotalElements() > 0) {
                pages.put(category, page);
            }
        }

        List<Announcement> all = new ArrayList<>(quickPage.getContent());
        pages.values().forEach(page -> all.addAll(page.getContent()));
        Names names = namesOf(all);

        List<BoardSection> sections = pages.entrySet().stream()
                .map(entry -> new BoardSection(
                        new CategoryRef(entry.getKey().id(), entry.getKey().name(), entry.getKey().nameEn(),
                                entry.getKey().color()),
                        entry.getValue().getTotalElements(),
                        entry.getValue().getContent().stream().map(a -> toItem(a, names)).toList()))
                .toList();
        return new AnnouncementBoard(quickPage.getContent().stream().map(a -> toItem(a, names)).toList(), sections);
    }

    public AnnouncementDetail get(UUID id) {
        Announcement announcement = repository.findById(id)
                .filter(a -> a.getStatus() == AnnouncementStatus.PUBLISHED && isVisible(a, viewer()))
                .orElseThrow(() -> new BusinessException(ErrorCode.ANNOUNCEMENT_NOT_FOUND));
        return toDetail(announcement);
    }

    /**
     * Nội dung các bài người đang đăng nhập được xem, đăng từ {@code since} (bài đang ghim thì không tính tuổi), tối đa
     * {@code limit} bài. Cùng luật quyền với danh sách bài; không có quyền announcement:read thì rỗng.
     */
    public List<SearchableAnnouncement> searchableForCurrentUser(Instant since, int limit) {
        if (!currentUser.hasPermission(PermissionCodes.ANNOUNCEMENT_READ)) {
            return List.of();
        }
        Specification<Announcement> spec = visibleTo(viewer()).and((root, query, cb) -> cb.or(
                cb.isTrue(root.get("pinned")),
                cb.greaterThanOrEqualTo(root.<Instant>get("publishedAt"), since)));
        List<Announcement> posts = repository.findAll(spec, PageRequest.of(0, limit, READ_ORDER)).getContent();
        Map<UUID, CategoryRef> categories = categoryService.refs(posts.stream()
                .map(Announcement::getCategoryId).collect(Collectors.toSet()));
        return posts.stream().map(a -> {
            CategoryRef category = categories.get(a.getCategoryId());
            return new SearchableAnnouncement(a.getId(), a.getTitle(), a.getContent(),
                    category == null ? null : category.name(), category == null ? null : category.nameEn(),
                    a.getPublishedAt());
        }).toList();
    }

    public Page<AnnouncementItem> listManage(AnnouncementStatus status, String q, Pageable pageable) {
        ManageScope scope = manageScope();
        Specification<Announcement> spec = inManageScope(scope);
        if (status != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("status"), status));
        }
        spec = spec.and(titleContains(q));
        return toItems(repository.findAll(spec, page(pageable, MANAGE_ORDER)));
    }

    public AnnouncementDetail getManage(UUID id) {
        return toDetail(loadManaged(id, manageScope()));
    }

    // ===== Ghi =====

    @Transactional
    public AnnouncementDetail create(CreateAnnouncementRequest request) {
        ManageScope scope = manageScope();
        Audience audience = resolveAudience(request.audienceType(), request.officeId(), request.departmentId(), scope);
        requireAudienceInUse(audience);
        categoryService.requireUsable(request.categoryId());
        if (request.coverFileId() != null) {
            requireOwnCover(request.coverFileId());
        }

        Announcement announcement = new Announcement();
        announcement.setTitle(request.title().trim());
        announcement.setContent(request.content().trim());
        announcement.setCategoryId(request.categoryId());
        announcement.setCoverFileId(request.coverFileId());
        announcement.setPinned(request.pinned());
        announcement.setStatus(AnnouncementStatus.DRAFT);
        applyAudience(announcement, audience);
        repository.saveAndFlush(announcement);

        log.info("User {} created announcement {}", currentUser.userId(), announcement.getId());
        auditService.record(audit(AuditAction.ANNOUNCEMENT_CREATED, announcement)
                .meta("audience", audience.type().name()));
        return toDetail(announcement);
    }

    @Transactional
    public AnnouncementDetail update(UUID id, UpdateAnnouncementRequest request) {
        ManageScope scope = manageScope();
        Announcement announcement = loadManaged(id, scope);
        if (announcement.getStatus() == AnnouncementStatus.REMOVED) {
            throw new BusinessException(ErrorCode.ANNOUNCEMENT_INVALID_STATE);
        }
        if (!Objects.equals(announcement.getVersion(), request.version())) {
            throw new BusinessException(ErrorCode.ANNOUNCEMENT_VERSION_CONFLICT);
        }

        Audience audience = resolveAudience(request.audienceType(), request.officeId(), request.departmentId(), scope);
        boolean audienceChanged = !audience.equals(audienceOf(announcement));
        if (announcement.getStatus() == AnnouncementStatus.PUBLISHED) {
            // Người đã thấy bài không được mất bài vì đổi đối tượng nhận
            if (audienceChanged) {
                throw new BusinessException(ErrorCode.ANNOUNCEMENT_AUDIENCE_LOCKED);
            }
        } else if (audienceChanged) {
            requireAudienceInUse(audience);
        }

        List<String> changes = new ArrayList<>();
        String title = request.title().trim();
        String content = request.content().trim();
        if (!title.equals(announcement.getTitle())) {
            changes.add("title");
            announcement.setTitle(title);
        }
        if (!content.equals(announcement.getContent())) {
            changes.add("content");
            announcement.setContent(content);
        }
        // Loại và ảnh gửi lại đúng giá trị cũ thì không kiểm tra lại: bài mang loại đã ngừng dùng, hoặc ảnh do HR khác
        // tải lên, vẫn sửa được
        if (!request.categoryId().equals(announcement.getCategoryId())) {
            categoryService.requireUsable(request.categoryId());
            changes.add("category");
            announcement.setCategoryId(request.categoryId());
        }
        if (!Objects.equals(request.coverFileId(), announcement.getCoverFileId())) {
            if (request.coverFileId() != null) {
                requireOwnCover(request.coverFileId());
            }
            changes.add("cover");
            announcement.setCoverFileId(request.coverFileId());
        }
        if (request.pinned() != announcement.isPinned()) {
            changes.add("pinned");
            announcement.setPinned(request.pinned());
        }
        if (audienceChanged) {
            changes.add("audience");
            applyAudience(announcement, audience);
        }
        if (changes.isEmpty()) {
            return toDetail(announcement);
        }
        repository.saveAndFlush(announcement);

        log.info("User {} updated announcement {}: {}", currentUser.userId(), id, changes);
        auditService.record(audit(AuditAction.ANNOUNCEMENT_UPDATED, announcement).meta("changes", changes));
        return toDetail(announcement);
    }

    @Transactional
    public AnnouncementDetail publish(UUID id) {
        Announcement announcement = loadManaged(id, manageScope());
        if (announcement.getStatus() != AnnouncementStatus.DRAFT) {
            throw new BusinessException(ErrorCode.ANNOUNCEMENT_INVALID_STATE);
        }
        // Từ lúc lưu nháp, văn phòng / phòng ban nhận có thể đã ngừng dùng
        requireAudienceInUse(audienceOf(announcement));

        announcement.setStatus(AnnouncementStatus.PUBLISHED);
        announcement.setPublishedAt(Instant.now(clock));
        announcement.setPublishedBy(currentUser.userId());
        repository.saveAndFlush(announcement);

        log.info("User {} published announcement {}", currentUser.userId(), id);
        auditService.record(audit(AuditAction.ANNOUNCEMENT_PUBLISHED, announcement)
                .meta("audience", announcement.getAudienceType().name()));
        eventPublisher.publishEvent(new AnnouncementPublishedEvent(announcement.getId(), announcement.getTitle(),
                announcement.getAudienceType(), announcement.getOfficeId(), announcement.getDepartmentId(),
                announcement.getPublishedBy()));
        return toDetail(announcement);
    }

    @Transactional
    public AnnouncementDetail remove(UUID id) {
        Announcement announcement = loadManaged(id, manageScope());
        if (announcement.getStatus() == AnnouncementStatus.REMOVED) {
            throw new BusinessException(ErrorCode.ANNOUNCEMENT_INVALID_STATE);
        }
        announcement.setStatus(AnnouncementStatus.REMOVED);
        announcement.setRemovedAt(Instant.now(clock));
        repository.saveAndFlush(announcement);

        log.info("User {} removed announcement {}", currentUser.userId(), id);
        auditService.record(audit(AuditAction.ANNOUNCEMENT_REMOVED, announcement));
        return toDetail(announcement);
    }

    // ===== Phạm vi =====

    private Viewer viewer() {
        return currentUser.employeeId().flatMap(employeeQueryService::findById)
                .map(e -> new Viewer(e.officeId(), e.departmentId()))
                .orElse(new Viewer(null, null));
    }

    private boolean isVisible(Announcement a, Viewer viewer) {
        return switch (a.getAudienceType()) {
            case COMPANY -> true;
            case OFFICE -> a.getOfficeId() != null && a.getOfficeId().equals(viewer.officeId());
            case DEPARTMENT -> a.getDepartmentId() != null && a.getDepartmentId().equals(viewer.departmentId());
        };
    }

    private Specification<Announcement> visibleTo(Viewer viewer) {
        return (root, query, cb) -> {
            List<Predicate> audience = new ArrayList<>();
            audience.add(cb.equal(root.get("audienceType"), AnnouncementAudience.COMPANY));
            if (viewer.officeId() != null) {
                audience.add(cb.and(cb.equal(root.get("audienceType"), AnnouncementAudience.OFFICE),
                        cb.equal(root.get("officeId"), viewer.officeId())));
            }
            if (viewer.departmentId() != null) {
                audience.add(cb.and(cb.equal(root.get("audienceType"), AnnouncementAudience.DEPARTMENT),
                        cb.equal(root.get("departmentId"), viewer.departmentId())));
            }
            return cb.and(cb.equal(root.get("status"), AnnouncementStatus.PUBLISHED),
                    cb.or(audience.toArray(Predicate[]::new)));
        };
    }

    private ManageScope manageScope() {
        DataScope scope = dataScopeService.scopeOf(PermissionCodes.ANNOUNCEMENT_MANAGE)
                .orElseThrow(() -> new BusinessException(ErrorCode.FORBIDDEN));
        if (scope == DataScope.ALL) {
            return new ManageScope(true, null);
        }
        // HR văn phòng: cần hồ sơ nhân viên để biết văn phòng của mình
        UUID officeId = employeeQueryService.findById(currentUser.requireEmployeeId())
                .map(EmployeeSummary::officeId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FORBIDDEN));
        return new ManageScope(false, officeId);
    }

    private Specification<Announcement> inManageScope(ManageScope scope) {
        if (scope.all()) {
            return Specification.unrestricted();
        }
        return (root, query, cb) -> cb.and(cb.equal(root.get("audienceType"), AnnouncementAudience.OFFICE),
                cb.equal(root.get("officeId"), scope.officeId()));
    }

    /** Bài ngoài phạm vi quản lý trả 404 như không tồn tại. */
    private Announcement loadManaged(UUID id, ManageScope scope) {
        return repository.findById(id)
                .filter(a -> scope.all() || (a.getAudienceType() == AnnouncementAudience.OFFICE
                        && scope.officeId().equals(a.getOfficeId())))
                .orElseThrow(() -> new BusinessException(ErrorCode.ANNOUNCEMENT_NOT_FOUND));
    }

    // ===== Đối tượng nhận =====

    /**
     * Chuẩn hóa đối tượng nhận theo phạm vi của người đăng. HR văn phòng chỉ nhắm văn phòng mình (bỏ trống officeId
     * thì lấy văn phòng mình); nhắm phòng ban, toàn công ty hoặc văn phòng khác là 403.
     */
    private Audience resolveAudience(AnnouncementAudience type, UUID officeId, UUID departmentId, ManageScope scope) {
        if (!scope.all()) {
            if (type != AnnouncementAudience.OFFICE
                    || (officeId != null && !officeId.equals(scope.officeId()))) {
                throw new BusinessException(ErrorCode.ANNOUNCEMENT_AUDIENCE_FORBIDDEN);
            }
            if (departmentId != null) {
                throw new BusinessException(ErrorCode.ANNOUNCEMENT_AUDIENCE_INVALID);
            }
            return new Audience(AnnouncementAudience.OFFICE, scope.officeId(), null);
        }
        boolean valid = switch (type) {
            case COMPANY -> officeId == null && departmentId == null;
            case OFFICE -> officeId != null && departmentId == null;
            case DEPARTMENT -> departmentId != null && officeId == null;
        };
        if (!valid) {
            throw new BusinessException(ErrorCode.ANNOUNCEMENT_AUDIENCE_INVALID);
        }
        return new Audience(type, officeId, departmentId);
    }

    private void requireAudienceInUse(Audience audience) {
        boolean inUse = switch (audience.type()) {
            case COMPANY -> true;
            case OFFICE -> orgQueryService.officeExists(audience.officeId());
            case DEPARTMENT -> orgQueryService.departmentExists(audience.departmentId());
        };
        if (!inUse) {
            throw new BusinessException(ErrorCode.ANNOUNCEMENT_AUDIENCE_INVALID);
        }
    }

    private static Audience audienceOf(Announcement a) {
        return new Audience(a.getAudienceType(), a.getOfficeId(), a.getDepartmentId());
    }

    private static void applyAudience(Announcement a, Audience audience) {
        a.setAudienceType(audience.type());
        a.setOfficeId(audience.officeId());
        a.setDepartmentId(audience.departmentId());
    }

    // ===== Truy vấn =====

    /** Tìm theo tiêu đề, không phân biệt hoa thường; %, _ và \ trong từ khóa được coi là chữ thường. */
    private static Specification<Announcement> titleContains(String q) {
        if (q == null || q.isBlank()) {
            return Specification.unrestricted();
        }
        String pattern = "%" + q.trim().toLowerCase()
                .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        return (root, query, cb) -> cb.like(cb.lower(root.get("title")), pattern, '\\');
    }

    /** Thứ tự do server quyết định (client không chọn được); cỡ trang tối đa {@value #MAX_PAGE_SIZE}. */
    private static Pageable page(Pageable pageable, Sort order) {
        return PageRequest.of(pageable.getPageNumber(), Math.min(pageable.getPageSize(), MAX_PAGE_SIZE), order);
    }

    // ===== Ảnh bìa =====

    /**
     * Ảnh bìa phải là file loại ANNOUNCEMENT_COVER đã tải xong và do chính người đang lưu tải lên. Không nhận file của
     * người khác: bài đăng không được dùng để lấy link xem file riêng tư (vd giấy khám bệnh) của người khác.
     */
    private void requireOwnCover(UUID fileId) {
        UUID userId = currentUser.userId();
        boolean valid = fileService.findActive(fileId, FilePurpose.ANNOUNCEMENT_COVER)
                .filter(file -> userId.equals(file.ownerUserId())).isPresent();
        if (!valid) {
            throw new BusinessException(ErrorCode.ANNOUNCEMENT_COVER_INVALID);
        }
    }

    // ===== Chuyển đổi =====

    private AuditEvent audit(AuditAction action, Announcement a) {
        return AuditEvent.of(action).target(AuditTargetType.ANNOUNCEMENT, a.getId().toString(), a.getTitle());
    }

    /** Một lần tra tên văn phòng, phòng ban và người đăng cho cả trang. */
    private Page<AnnouncementItem> toItems(Page<Announcement> page) {
        Names names = namesOf(page.getContent());
        List<AnnouncementItem> items = page.getContent().stream().map(a -> toItem(a, names)).toList();
        return new PageImpl<>(items, page.getPageable(), page.getTotalElements());
    }

    private static AnnouncementItem toItem(Announcement a, Names names) {
        return new AnnouncementItem(a.getId(), a.getTitle(), excerpt(a.getContent()), names.category(a),
                a.getStatus(), a.isPinned(), a.getAudienceType(), a.getOfficeId(), a.getDepartmentId(),
                names.audienceName(a), a.getCoverFileId(), names.coverUrl(a), a.getPublishedAt(),
                names.publisher(a), a.getUpdatedAt());
    }

    private AnnouncementDetail toDetail(Announcement a) {
        Names names = namesOf(List.of(a));
        return new AnnouncementDetail(a.getId(), a.getTitle(), a.getContent(), names.category(a), a.getStatus(),
                a.isPinned(), a.getAudienceType(), a.getOfficeId(), a.getDepartmentId(), names.audienceName(a),
                a.getCoverFileId(), names.coverUrl(a), a.getPublishedAt(), names.publisher(a), a.getCreatedAt(),
                a.getUpdatedAt(), a.getVersion());
    }

    private record Names(Map<UUID, OrgUnitRefResponse> offices, Map<UUID, OrgUnitRefResponse> departments,
                         Map<UUID, String> users, Map<UUID, CategoryRef> categories, Map<UUID, String> coverUrls) {

        CategoryRef category(Announcement a) {
            return categories.get(a.getCategoryId());
        }

        /** Null khi bài không có ảnh bìa, hoặc kho lỗi (bài vẫn hiện, chỉ thiếu ảnh). */
        String coverUrl(Announcement a) {
            return a.getCoverFileId() == null ? null : coverUrls.get(a.getCoverFileId());
        }

        String audienceName(Announcement a) {
            return switch (a.getAudienceType()) {
                case COMPANY -> null;
                case OFFICE -> offices.containsKey(a.getOfficeId()) ? offices.get(a.getOfficeId()).name() : null;
                case DEPARTMENT -> departments.containsKey(a.getDepartmentId())
                        ? departments.get(a.getDepartmentId()).name() : null;
            };
        }

        String publisher(Announcement a) {
            return a.getPublishedBy() == null ? null : users.get(a.getPublishedBy());
        }
    }

    private Names namesOf(List<Announcement> announcements) {
        Set<UUID> officeIds = new HashSet<>();
        Set<UUID> departmentIds = new HashSet<>();
        Set<UUID> userIds = new HashSet<>();
        Set<UUID> categoryIds = new HashSet<>();
        Set<UUID> coverIds = new HashSet<>();
        for (Announcement a : announcements) {
            categoryIds.add(a.getCategoryId());
            if (a.getCoverFileId() != null) {
                coverIds.add(a.getCoverFileId());
            }
            if (a.getOfficeId() != null) {
                officeIds.add(a.getOfficeId());
            }
            if (a.getDepartmentId() != null) {
                departmentIds.add(a.getDepartmentId());
            }
            if (a.getPublishedBy() != null) {
                userIds.add(a.getPublishedBy());
            }
        }
        // Link ảnh chỉ ký cho bài đã vào được danh sách / chi tiết của người xem (đã qua kiểm tra đối tượng nhận)
        return new Names(orgQueryService.officeRefs(officeIds), orgQueryService.departmentRefs(departmentIds),
                userDirectoryService.displayNames(userIds), categoryService.refs(categoryIds),
                fileService.downloadUrls(coverIds));
    }

    /** Đoạn đầu của nội dung, bỏ ký hiệu Markdown phổ biến để dòng danh sách đọc được. */
    static String excerpt(String content) {
        String plain = content.replaceAll("[#*_`>~\\[\\]()!|-]", " ").replaceAll("\\s+", " ").trim();
        return plain.length() <= EXCERPT_LENGTH ? plain : plain.substring(0, EXCERPT_LENGTH - 3).stripTrailing() + "...";
    }
}
