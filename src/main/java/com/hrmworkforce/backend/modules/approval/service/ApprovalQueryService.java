package com.hrmworkforce.backend.modules.approval.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApprovalDetail;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApprovalSummary;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.HistoryResponse;
import com.hrmworkforce.backend.modules.approval.entity.ApprovalHistory;
import com.hrmworkforce.backend.modules.approval.entity.ApprovalRequest;
import com.hrmworkforce.backend.modules.approval.entity.ApprovalWatcher;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.mapper.ApprovalMapper;
import com.hrmworkforce.backend.modules.approval.repository.ApprovalHistoryRepository;
import com.hrmworkforce.backend.modules.approval.repository.ApprovalRequestRepository;
import com.hrmworkforce.backend.modules.approval.repository.ApprovalSpecifications;
import com.hrmworkforce.backend.modules.approval.repository.ApprovalStepApproverRepository;
import com.hrmworkforce.backend.modules.approval.repository.ApprovalWatcherRepository;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Đọc yêu cầu duyệt cho API. Ai được xem một yêu cầu: người tạo, người duyệt ở bất kỳ bước nào, người theo dõi, người
 * có {@code approval:read-all} TRONG PHẠM VI DỮ LIỆU của mình (HR văn phòng: đơn của người cùng văn phòng; HR toàn công
 * ty / Admin: mọi đơn). Người khác nhận 404 (không lộ là yêu cầu có tồn tại).
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ApprovalQueryService {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final ApprovalRequestRepository requestRepository;
    private final ApprovalStepApproverRepository approverRepository;
    private final ApprovalWatcherRepository watcherRepository;
    private final ApprovalHistoryRepository historyRepository;
    private final ApprovalMapper mapper;
    private final CurrentUserProvider currentUser;
    private final DataScopeService dataScopeService;
    private final JsonMapper jsonMapper;

    /** Yêu cầu đang chờ người đang đăng nhập quyết định ở bước hiện tại. */
    public Page<ApprovalSummary> inbox(ApprovalType type, Pageable pageable) {
        UUID me = currentUser.userId();
        return search(pageable, ApprovalSpecifications.awaitingDecisionOf(me), ApprovalSpecifications.type(type));
    }

    public Page<ApprovalSummary> mine(ApprovalStatus status, ApprovalType type, Pageable pageable) {
        UUID me = currentUser.userId();
        return search(pageable, ApprovalSpecifications.requester(me), ApprovalSpecifications.status(status),
                ApprovalSpecifications.type(type));
    }

    /**
     * Mọi yêu cầu trong phạm vi dữ liệu của {@code approval:read-all} (controller kiểm tra quyền). Phạm vi tính theo
     * người TẠO yêu cầu; yêu cầu của tài khoản không có hồ sơ chỉ người có phạm vi ALL thấy.
     */
    public Page<ApprovalSummary> all(ApprovalType type, ApprovalStatus status, UUID officeId, Pageable pageable) {
        Optional<Set<UUID>> visible = dataScopeService.visibleEmployeeIds(PermissionCodes.APPROVAL_READ_ALL);
        if (visible.isPresent() && visible.get().isEmpty()) {
            return Page.empty(pageable);
        }
        return search(pageable, ApprovalSpecifications.type(type), ApprovalSpecifications.status(status),
                ApprovalSpecifications.officeId(officeId),
                visible.map(ApprovalSpecifications::requesterEmployeeIn).orElse(null));
    }

    public ApprovalDetail detail(UUID id) {
        AuthenticatedUser me = currentUser.require();
        ApprovalRequest request = requestRepository.findById(id)
                .filter(r -> canView(r, me))
                .orElseThrow(() -> new BusinessException(ErrorCode.APPROVAL_NOT_FOUND));
        return new ApprovalDetail(
                mapper.toSummary(request),
                request.getSteps().stream().map(mapper::toStep).toList(),
                watcherRepository.findByRequestId(id).stream().map(ApprovalWatcher::getUserId).toList(),
                historyRepository.findByRequestIdOrderByCreatedAtAsc(id).stream().map(this::toHistory).toList());
    }

    boolean canView(ApprovalRequest request, AuthenticatedUser user) {
        return request.getRequesterUserId().equals(user.userId())
                || canViewAll(request, user)
                || approverRepository.existsByStep_Request_IdAndApproverUserId(request.getId(), user.userId())
                || watcherRepository.existsByRequestIdAndUserId(request.getId(), user.userId());
    }

    /** approval:read-all chỉ có tác dụng trong phạm vi dữ liệu (theo người tạo yêu cầu). */
    private boolean canViewAll(ApprovalRequest request, AuthenticatedUser user) {
        if (!user.hasPermission(PermissionCodes.APPROVAL_READ_ALL)) {
            return false;
        }
        Optional<Set<UUID>> visible = dataScopeService.visibleEmployeeIds(PermissionCodes.APPROVAL_READ_ALL);
        return visible.isEmpty() || (request.getRequesterEmployeeId() != null
                && visible.get().contains(request.getRequesterEmployeeId()));
    }

    @SafeVarargs
    private Page<ApprovalSummary> search(Pageable pageable, Specification<ApprovalRequest>... specs) {
        Specification<ApprovalRequest> spec = Stream.of(specs)
                .filter(Objects::nonNull)
                .reduce((root, query, cb) -> cb.conjunction(), Specification::and);
        return requestRepository.findAll(spec, pageable).map(mapper::toSummary);
    }

    private HistoryResponse toHistory(ApprovalHistory history) {
        return new HistoryResponse(history.getAction(), history.getStepNo(), history.getActorUserId(),
                history.getComment(), parse(history.getMetadata()), history.getCreatedAt());
    }

    private Map<String, Object> parse(String json) {
        try {
            return json == null ? Map.of() : jsonMapper.readValue(json, MAP_TYPE);
        } catch (RuntimeException ex) {
            log.warn("Cannot parse approval history metadata: {}", ex.getMessage());
            return Map.of();
        }
    }
}
