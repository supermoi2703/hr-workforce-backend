package com.hrmworkforce.backend.modules.audit.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.common.web.ClientIpResolver;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.dto.response.AuditLogResponse;
import com.hrmworkforce.backend.modules.audit.dto.response.MyActivityResponse;
import com.hrmworkforce.backend.modules.audit.entity.AuditLog;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditOutcome;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.repository.AuditLogRepository;
import com.hrmworkforce.backend.modules.audit.repository.AuditLogSpecifications;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Ghi và đọc audit log. Hai cách ghi:
 * <ul>
 *     <li>{@link #record}: CHUNG transaction với nghiệp vụ — nghiệp vụ rollback thì audit cũng không có.
 *     Dùng cho sự kiện thành công và hành động quản trị.</li>
 *     <li>{@link #recordIndependent}: transaction RIÊNG (REQUIRES_NEW) — vẫn lưu dù nơi gọi ném lỗi và rollback.
 *     Dùng cho sự kiện thất bại (đăng nhập sai...). Ghi lỗi chỉ log cảnh báo, không làm hỏng request.</li>
 * </ul>
 * IP / User-Agent lấy từ request hiện tại (ngoài request → null). Sự kiện không chỉ định người thực hiện →
 * lấy người dùng đang đăng nhập (SecurityContext).
 */
@Slf4j
@Service
public class AuditService {

    private static final int MAX_USER_AGENT = 512;
    private static final int MAX_LABEL = 254;
    private static final int MAX_IP = 45;
    private static final int MAX_HISTORY_PAGE_SIZE = 100;
    private static final String SORT_PROPERTY = "createdAt";
    private static final TypeReference<Map<String, Object>> METADATA_TYPE = new TypeReference<>() {
    };
    private static final List<AuditAction> SELF_VISIBLE_ACTIONS =
            Arrays.stream(AuditAction.values()).filter(AuditAction::isSelfVisible).toList();

    private final AuditLogRepository repository;
    private final ClientIpResolver clientIpResolver;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final TransactionTemplate independentTransaction;

    public AuditService(AuditLogRepository repository, ClientIpResolver clientIpResolver, JsonMapper jsonMapper,
                        Clock clock, PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.clientIpResolver = clientIpResolver;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
        this.independentTransaction = new TransactionTemplate(transactionManager);
        this.independentTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Transactional
    public void record(AuditEvent event) {
        repository.save(toEntity(event));
    }

    /**
     * TransactionTemplate thay cho @Transactional(REQUIRES_NEW): lỗi xảy ra cả lúc commit cũng bắt được ở đây,
     * không lan ra nơi gọi.
     */
    public void recordIndependent(AuditEvent event) {
        try {
            AuditLog entity = toEntity(event);
            independentTransaction.executeWithoutResult(status -> repository.save(entity));
        } catch (RuntimeException ex) {
            log.warn("Cannot write audit log {}: {}", event.getAction(), ex.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public Page<AuditLogResponse> search(AuditSearchCriteria criteria, Pageable pageable) {
        Specification<AuditLog> spec = allOf(
                AuditLogSpecifications.action(criteria.action()),
                AuditLogSpecifications.outcome(criteria.outcome()),
                AuditLogSpecifications.actorId(criteria.actorId()),
                AuditLogSpecifications.targetType(criteria.targetType()),
                AuditLogSpecifications.targetId(criteria.targetId()),
                AuditLogSpecifications.from(criteria.from()),
                AuditLogSpecifications.to(criteria.to()));
        return repository.findAll(spec, sortedByCreatedAt(pageable)).map(this::toResponse);
    }

    /** Hoạt động liên quan tới tài khoản của chính mình (chỉ các action selfVisible), mới nhất trước. */
    @Transactional(readOnly = true)
    public Page<MyActivityResponse> myActivity(UUID userId, Pageable pageable) {
        Specification<AuditLog> spec = allOf(
                AuditLogSpecifications.targetType(AuditTargetType.USER),
                AuditLogSpecifications.targetId(userId.toString()),
                AuditLogSpecifications.actionIn(SELF_VISIBLE_ACTIONS));
        Pageable newestFirst = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Direction.DESC, SORT_PROPERTY));
        return repository.findAll(spec, newestFirst).map(entry -> new MyActivityResponse(
                entry.getAction(), entry.getOutcome(), entry.getIpAddress(), entry.getUserAgent(),
                entry.getCreatedAt()));
    }

    /**
     * Các dòng nói về một nhân viên, mới nhất trước. Không kiểm tra quyền và chứa cả IP, metadata đầy đủ: module gọi tới
     * (tab Lịch sử của module employee) tự lọc nhóm được xem và phần được trả ra.
     */
    @Transactional(readOnly = true)
    public Page<AuditLogResponse> employeeHistory(UUID employeeId, Collection<AuditAction> actions, Pageable pageable) {
        Specification<AuditLog> spec = allOf(
                AuditLogSpecifications.subjectEmployeeId(employeeId),
                AuditLogSpecifications.actionIn(actions));
        Pageable newestFirst = PageRequest.of(pageable.getPageNumber(),
                Math.min(pageable.getPageSize(), MAX_HISTORY_PAGE_SIZE),
                Sort.by(Sort.Direction.DESC, SORT_PROPERTY, "id"));
        return repository.findAll(spec, newestFirst).map(this::toResponse);
    }

    /** Search criteria cho Admin. Null → không lọc. */
    public record AuditSearchCriteria(AuditAction action, AuditOutcome outcome, UUID actorId,
                                      AuditTargetType targetType, String targetId, Instant from, Instant to) {
    }

    private AuditLog toEntity(AuditEvent event) {
        HttpServletRequest request = currentRequest();
        String ip = request == null ? null : truncate(clientIpResolver.resolve(request), MAX_IP);
        String userAgent = request == null ? null : clean(request.getHeader(HttpHeaders.USER_AGENT), MAX_USER_AGENT);
        // Không chỉ định người thực hiện → lấy người dùng đang đăng nhập của request (nếu có)
        UUID actorId = event.getActorId();
        String actorEmail = event.getActorEmail();
        if (actorId == null && actorEmail == null && currentUser() instanceof AuthenticatedUser user) {
            actorId = user.userId();
            actorEmail = user.email();
        }
        return new AuditLog(
                event.getAction(),
                event.getOutcome(),
                actorId,
                clean(actorEmail, MAX_LABEL),
                event.getTargetType(),
                event.getTargetId(),
                clean(event.getTargetLabel(), MAX_LABEL),
                event.getSubjectEmployeeId(),
                ip,
                userAgent,
                toJson(event.getMetadata()),
                clock.instant());
    }

    private AuditLogResponse toResponse(AuditLog entry) {
        AuditLogResponse.Actor actor = entry.getActorId() == null && entry.getActorEmail() == null
                ? null : new AuditLogResponse.Actor(entry.getActorId(), entry.getActorEmail());
        AuditLogResponse.Target target = entry.getTargetType() == null
                ? null : new AuditLogResponse.Target(entry.getTargetType(), entry.getTargetId(), entry.getTargetLabel());
        return new AuditLogResponse(entry.getId(), entry.getAction(), entry.getCategory(), entry.getOutcome(),
                actor, target, entry.getIpAddress(), entry.getUserAgent(), fromJson(entry.getMetadata()),
                entry.getCreatedAt());
    }

    /** Chỉ cho sắp xếp theo createdAt (mặc định mới nhất trước) — sort theo cột khác không có index. */
    private static Pageable sortedByCreatedAt(Pageable pageable) {
        Sort sort = pageable.getSort();
        for (Sort.Order order : sort) {
            if (!SORT_PROPERTY.equals(order.getProperty())) {
                throw new BusinessException(ErrorCode.INVALID_SORT_PROPERTY,
                        ErrorCode.INVALID_SORT_PROPERTY.getDefaultMessage() + ": " + order.getProperty());
            }
        }
        Sort effective = sort.isSorted() ? sort : Sort.by(Sort.Direction.DESC, SORT_PROPERTY);
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), effective);
    }

    @SafeVarargs
    private static Specification<AuditLog> allOf(Specification<AuditLog>... specs) {
        return Stream.of(specs)
                .filter(Objects::nonNull)
                .reduce((root, query, cb) -> cb.conjunction(), Specification::and);
    }

    private String toJson(Map<String, Object> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return "{}";
        }
        try {
            return jsonMapper.writeValueAsString(metadata);
        } catch (JacksonException ex) {
            log.warn("Cannot serialize audit metadata: {}", ex.getMessage());
            return "{}";
        }
    }

    private Map<String, Object> fromJson(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return jsonMapper.readValue(json, METADATA_TYPE);
        } catch (JacksonException ex) {
            log.warn("Cannot parse audit metadata: {}", ex.getMessage());
            return Map.of();
        }
    }

    private static Object currentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication == null ? null : authentication.getPrincipal();
    }

    private static HttpServletRequest currentRequest() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                ? attributes.getRequest() : null;
    }

    /** Bỏ ký tự điều khiển (CR, LF, tab... — chống giả dòng log) rồi cắt độ dài. */
    private static String clean(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return truncate(value.replaceAll("\\p{Cntrl}", " ").strip(), maxLength);
    }

    private static String truncate(String value, int maxLength) {
        return value == null || value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
