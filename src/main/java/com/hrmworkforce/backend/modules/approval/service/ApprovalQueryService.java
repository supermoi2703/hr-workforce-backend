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
import com.hrmworkforce.backend.modules.approval.entity.ApprovalStepApprover;
import com.hrmworkforce.backend.modules.approval.entity.ApprovalWatcher;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.mapper.ApprovalMapper;
import com.hrmworkforce.backend.modules.approval.mapper.ApprovalNames;
import com.hrmworkforce.backend.modules.approval.repository.ApprovalHistoryRepository;
import com.hrmworkforce.backend.modules.approval.repository.ApprovalRequestRepository;
import com.hrmworkforce.backend.modules.approval.repository.ApprovalSpecifications;
import com.hrmworkforce.backend.modules.approval.repository.ApprovalStepApproverRepository;
import com.hrmworkforce.backend.modules.approval.repository.ApprovalWatcherRepository;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import com.hrmworkforce.backend.modules.user.service.UserDirectoryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Đọc yêu cầu duyệt cho API. Ai được xem một yêu cầu: người tạo, người duyệt ở bất kỳ bước nào, người theo dõi, người
 * có {@code approval:read-all} TRONG PHẠM VI DỮ LIỆU của mình (HR văn phòng: đơn do người cùng văn phòng tạo hoặc về
 * người cùng văn phòng; HR toàn công ty / Admin: mọi đơn). Người được đề xuất KHÔNG tự động xem được (module muốn thì
 * thêm họ làm người theo dõi). Người khác nhận 404 (không lộ là yêu cầu có tồn tại).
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
    private final UserDirectoryService userDirectory;
    private final EmployeeQueryService employeeQueryService;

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
     * người TẠO hoặc người ĐƯỢC ĐỀ XUẤT; yêu cầu của tài khoản không có hồ sơ chỉ người có phạm vi ALL thấy.
     */
    public Page<ApprovalSummary> all(ApprovalType type, ApprovalStatus status, UUID officeId, Pageable pageable) {
        Optional<Set<UUID>> visible = dataScopeService.visibleEmployeeIds(PermissionCodes.APPROVAL_READ_ALL);
        if (visible.isPresent() && visible.get().isEmpty()) {
            return Page.empty(pageable);
        }
        return search(pageable, ApprovalSpecifications.type(type), ApprovalSpecifications.status(status),
                ApprovalSpecifications.officeId(officeId),
                visible.map(ApprovalSpecifications::requesterOrSubjectIn).orElse(null));
    }

    public ApprovalDetail detail(UUID id) {
        AuthenticatedUser me = currentUser.require();
        ApprovalRequest request = requestRepository.findById(id)
                .filter(r -> canView(r, me))
                .orElseThrow(() -> new BusinessException(ErrorCode.APPROVAL_NOT_FOUND));
        List<ApprovalHistory> history = historyRepository.findByRequestIdOrderByCreatedAtAsc(id);
        // Tên của người tạo, mọi người duyệt và mọi người trên dòng thời gian: một truy vấn
        ApprovalNames names = names(List.of(request), Stream.of(
                        Stream.of(request.getRequesterUserId()),
                        request.getSteps().stream().flatMap(step -> step.getApprovers().stream())
                                .map(ApprovalStepApprover::getApproverUserId),
                        history.stream().map(ApprovalHistory::getActorUserId))
                .flatMap(ids -> ids)
                .toList());
        return new ApprovalDetail(
                mapper.toSummary(request, names),
                request.getSteps().stream().map(step -> mapper.toStep(step, names)).toList(),
                watcherRepository.findByRequestId(id).stream().map(ApprovalWatcher::getUserId).toList(),
                history.stream().map(h -> toHistory(h, names)).toList());
    }

    /** Một yêu cầu kèm tên người tạo / người được đề xuất (kết quả duyệt / từ chối / rút, trạng thái trả cho module gốc). */
    ApprovalSummary summary(ApprovalRequest request) {
        return mapper.toSummary(request, names(List.of(request), List.of(request.getRequesterUserId())));
    }

    boolean canView(ApprovalRequest request, AuthenticatedUser user) {
        return request.getRequesterUserId().equals(user.userId())
                || canViewAll(request, user)
                || approverRepository.existsByStep_Request_IdAndApproverUserId(request.getId(), user.userId())
                || watcherRepository.existsByRequestIdAndUserId(request.getId(), user.userId());
    }

    /** approval:read-all chỉ có tác dụng trong phạm vi dữ liệu (theo người tạo hoặc người được đề xuất). */
    private boolean canViewAll(ApprovalRequest request, AuthenticatedUser user) {
        if (!user.hasPermission(PermissionCodes.APPROVAL_READ_ALL)) {
            return false;
        }
        Optional<Set<UUID>> visible = dataScopeService.visibleEmployeeIds(PermissionCodes.APPROVAL_READ_ALL);
        return visible.isEmpty() || Stream.of(request.getRequesterEmployeeId(), request.getSubjectEmployeeId())
                .anyMatch(id -> id != null && visible.get().contains(id));
    }

    @SafeVarargs
    private Page<ApprovalSummary> search(Pageable pageable, Specification<ApprovalRequest>... specs) {
        Specification<ApprovalRequest> spec = Stream.of(specs)
                .filter(Objects::nonNull)
                .reduce((root, query, cb) -> cb.conjunction(), Specification::and);
        Page<ApprovalRequest> page = requestRepository.findAll(spec, pageable);
        // Tên người tạo (và người được đề xuất) của cả trang: một truy vấn mỗi loại
        ApprovalNames names = names(page.getContent(),
                page.getContent().stream().map(ApprovalRequest::getRequesterUserId).toList());
        return page.map(request -> mapper.toSummary(request, names));
    }

    /**
     * Tên tài khoản theo {@code userIds} và họ tên người được đề xuất của các đơn về người khác (đơn của chính người
     * tạo không cần: giao diện đã có tên người tạo). Không có đơn nào về người khác thì không truy vấn nhân viên.
     */
    private ApprovalNames names(Collection<ApprovalRequest> requests, Collection<UUID> userIds) {
        Set<UUID> subjects = requests.stream()
                .filter(ApprovalQueryService::isAboutSomeoneElse)
                .map(ApprovalRequest::getSubjectEmployeeId)
                .collect(Collectors.toSet());
        Map<UUID, String> employees = subjects.isEmpty() ? Map.of() : employeeQueryService.findByIds(subjects).stream()
                .filter(employee -> employee.fullName() != null)
                .collect(Collectors.toMap(EmployeeSummary::id, EmployeeSummary::fullName));
        return new ApprovalNames(userDirectory.displayNames(userIds), employees);
    }

    private static boolean isAboutSomeoneElse(ApprovalRequest request) {
        return request.getSubjectEmployeeId() != null
                && !request.getSubjectEmployeeId().equals(request.getRequesterEmployeeId());
    }

    private HistoryResponse toHistory(ApprovalHistory history, ApprovalNames names) {
        UUID actor = history.getActorUserId();
        return new HistoryResponse(history.getAction(), history.getStepNo(), actor, names.user(actor),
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
