package com.hrmworkforce.backend.modules.approval.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApprovalSummary;
import com.hrmworkforce.backend.modules.approval.dto.StepSpec;
import com.hrmworkforce.backend.modules.approval.dto.SubmitApproval;
import com.hrmworkforce.backend.modules.approval.entity.ApprovalHistory;
import com.hrmworkforce.backend.modules.approval.entity.ApprovalRequest;
import com.hrmworkforce.backend.modules.approval.entity.ApprovalStep;
import com.hrmworkforce.backend.modules.approval.entity.ApprovalStepApprover;
import com.hrmworkforce.backend.modules.approval.entity.ApprovalWatcher;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.enums.ApproverAssignment;
import com.hrmworkforce.backend.modules.approval.enums.ApproverDecision;
import com.hrmworkforce.backend.modules.approval.enums.ApproverRule;
import com.hrmworkforce.backend.modules.approval.enums.HistoryAction;
import com.hrmworkforce.backend.modules.approval.enums.ReassignReason;
import com.hrmworkforce.backend.modules.approval.enums.StepStatus;
import com.hrmworkforce.backend.modules.approval.event.ApprovalCompletedEvent;
import com.hrmworkforce.backend.modules.approval.event.ApprovalReassignedEvent;
import com.hrmworkforce.backend.modules.approval.event.ApprovalStepStartedEvent;
import com.hrmworkforce.backend.modules.approval.mapper.ApprovalMapper;
import com.hrmworkforce.backend.modules.approval.repository.ApprovalHistoryRepository;
import com.hrmworkforce.backend.modules.approval.repository.ApprovalRequestRepository;
import com.hrmworkforce.backend.modules.approval.repository.ApprovalStepApproverRepository;
import com.hrmworkforce.backend.modules.approval.repository.ApprovalWatcherRepository;
import com.hrmworkforce.backend.modules.approval.service.ApproverResolver.Assigned;
import com.hrmworkforce.backend.modules.approval.service.ApproverResolver.Parties;
import com.hrmworkforce.backend.modules.approval.spi.ApprovalHandler;
import com.hrmworkforce.backend.modules.approval.spi.ApprovalOutcome;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.user.dto.ActiveAccount;
import com.hrmworkforce.backend.modules.user.service.UserDirectoryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Bộ máy phê duyệt dùng chung (06 A3). Module nghiệp vụ:
 * <ol>
 *     <li>lưu bản ghi của mình (vd đơn nghỉ) rồi gọi {@link #submit} TRONG CÙNG transaction;</li>
 *     <li>implement {@code ApprovalHandler} để áp kết quả (chạy trong transaction của lần duyệt cuối);</li>
 *     <li>người duyệt dùng API chung {@code /api/approvals} (inbox, duyệt, từ chối); người tạo rút đơn ở đó.</li>
 * </ol>
 * Máy trạng thái: các bước chạy tuần tự; người duyệt của bước được tìm lúc bước bắt đầu ({@link ApproverResolver});
 * một người từ chối → cả yêu cầu REJECTED. Mọi quyết định khóa dòng yêu cầu ({@code SELECT ... FOR UPDATE}) nên hai
 * người duyệt cùng lúc không ghi đè nhau và yêu cầu chỉ kết thúc một lần.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ApprovalService {

    private final ApprovalRequestRepository requestRepository;
    private final ApprovalStepApproverRepository approverRepository;
    private final ApprovalWatcherRepository watcherRepository;
    private final ApprovalHistoryRepository historyRepository;
    private final ApproverResolver approverResolver;
    private final ApprovalHandlerRegistry handlerRegistry;
    private final ApprovalQueryService queryService;
    private final ApprovalMapper mapper;
    private final CurrentUserProvider currentUser;
    private final EmployeeQueryService employeeQueryService;
    private final UserDirectoryService userDirectory;
    private final AuditService auditService;
    private final ApplicationEventPublisher eventPublisher;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    // ===== Dành cho module nghiệp vụ =====

    /**
     * Gửi yêu cầu duyệt; người tạo = người đang đăng nhập. Bắt buộc gọi trong transaction của module gốc (MANDATORY):
     * bản ghi gốc và yêu cầu duyệt cùng được lưu hoặc cùng quay lại.
     *
     * @throws BusinessException     APPROVAL_ALREADY_ACTIVE nếu bản ghi đã có yêu cầu đang chờ
     * @throws IllegalArgumentException lệnh không hợp lệ (lỗi lập trình)
     * @throws IllegalStateException loại chưa có ApprovalHandler
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public ApprovalSummary submit(SubmitApproval command) {
        validate(command);
        handlerRegistry.require(command.type());
        AuthenticatedUser me = currentUser.require();
        if (requestRepository.existsByTypeAndRefIdAndStatus(command.type(), command.refId(), ApprovalStatus.PENDING)) {
            throw new BusinessException(ErrorCode.APPROVAL_ALREADY_ACTIVE);
        }
        UUID subjectId = command.subjectEmployeeId() != null ? command.subjectEmployeeId() : me.employeeId();
        Optional<EmployeeSummary> subject = Optional.ofNullable(subjectId).flatMap(employeeQueryService::findById);
        if (command.subjectEmployeeId() != null && subject.isEmpty()) {
            throw new IllegalArgumentException("Subject employee " + command.subjectEmployeeId() + " does not exist");
        }
        Instant now = now();

        ApprovalRequest request = new ApprovalRequest();
        request.setType(command.type());
        request.setRefId(command.refId());
        request.setRequesterUserId(me.userId());
        request.setRequesterEmployeeId(me.employeeId());
        request.setSubjectEmployeeId(subjectId);
        request.setOfficeId(subject.map(EmployeeSummary::officeId).orElse(null));
        request.setTitle(command.title().trim());
        request.setSummary(command.summary());
        request.setSubmittedAt(now);
        for (int i = 0; i < command.steps().size(); i++) {
            request.addStep(toStep(i + 1, command.steps().get(i)));
        }
        requestRepository.saveAndFlush(request);

        userDirectory.activeAccountsOfEmployees(command.watcherEmployeeIds()).stream()
                .map(ActiveAccount::userId)
                .filter(userId -> !userId.equals(me.userId()))
                .distinct()
                .forEach(userId -> watcherRepository.save(new ApprovalWatcher(request.getId(), userId)));

        Timeline timeline = new Timeline(request.getId(), now);
        timeline.add(HistoryAction.SUBMITTED, null, me.userId(), command.summary(),
                Map.of("steps", command.steps().size()));
        moveTo(request, 1, timeline, me.userId(), null);

        auditService.record(audit(AuditAction.APPROVAL_SUBMITTED, request));
        return mapper.toSummary(request);
    }

    /** Yêu cầu đang chờ của bản ghi, không có thì yêu cầu gần nhất. */
    @Transactional(readOnly = true)
    public Optional<ApprovalSummary> findActiveOrLatest(ApprovalType type, UUID refId) {
        return requestRepository.findFirstByTypeAndRefIdOrderBySubmittedAtDesc(type, refId).map(queryService::summary);
    }

    /**
     * Module gốc tự rút yêu cầu đang chờ (vd bản ghi gốc bị hủy). Không kiểm tra quyền: module gọi tới được tin cậy.
     * Gọi trong transaction của module gốc. ApprovalHandler.onWithdrawn vẫn được gọi.
     *
     * @return false nếu bản ghi không có yêu cầu đang chờ
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean withdrawByModule(ApprovalType type, UUID refId, String reason) {
        Optional<ApprovalRequest> pending =
                requestRepository.findForUpdateByTypeAndRefIdAndStatus(type, refId, ApprovalStatus.PENDING);
        pending.ifPresent(request -> withdraw(request, currentUser.current().map(AuthenticatedUser::userId)
                .orElse(null), reason));
        return pending.isPresent();
    }

    // ===== Dành cho API /api/approvals =====

    @Transactional
    public ApprovalSummary approve(UUID requestId, String comment) {
        return decide(requestId, ApproverDecision.APPROVED, comment);
    }

    /** Lý do bắt buộc (controller kiểm tra). */
    @Transactional
    public ApprovalSummary reject(UUID requestId, String comment) {
        return decide(requestId, ApproverDecision.REJECTED, comment);
    }

    /** Chỉ người tạo, chỉ khi đang chờ. */
    @Transactional
    public ApprovalSummary withdraw(UUID requestId, String reason) {
        AuthenticatedUser me = currentUser.require();
        ApprovalRequest request = lockVisible(requestId, me);
        if (!request.getRequesterUserId().equals(me.userId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only the requester can withdraw this request");
        }
        if (!request.isPending()) {
            throw new BusinessException(ErrorCode.APPROVAL_NOT_PENDING);
        }
        withdraw(request, me.userId(), reason);
        return queryService.summary(request);
    }

    // ===== Giao lại bước đang chờ (C12, ApprovalReassignListener gọi) =====

    /**
     * Tài khoản này không còn duyệt được (bị khóa / vô hiệu hóa): giao lại mọi bước đang chờ họ, ở mọi quy tắc.
     *
     * @return số yêu cầu đã giao lại
     */
    @Transactional
    public int reassignFromUser(UUID approverUserId, ReassignReason reason) {
        return (int) approverRepository.findPendingRequestIdsOfUser(approverUserId).stream()
                .filter(id -> reassign(id, a -> approverUserId.equals(a.getApproverUserId()), reason))
                .count();
    }

    /**
     * Nhân viên này vừa thôi làm trưởng phòng / trưởng team: tính lại các bước đang chờ họ theo quy tắc tổ chức
     * (không đụng bước SPECIFIC). Họ vẫn hợp lệ ở bước nào (vd còn làm trưởng đơn vị khác) thì giữ.
     *
     * @return số yêu cầu đã giao lại
     */
    @Transactional
    public int reassignFromFormerHead(UUID employeeId) {
        return reassignRuleSteps(employeeId, ReassignReason.UNIT_HEAD_CHANGED);
    }

    /**
     * Hồ sơ chuyển sang vắng dài (ON_LEAVE): tính lại các bước đang chờ người này theo quy tắc tổ chức (bộ máy bỏ qua
     * người vắng dài khi tìm người duyệt). Bước SPECIFIC giữ nguyên, như khi đổi trưởng đơn vị.
     *
     * @return số yêu cầu đã giao lại
     */
    @Transactional
    public int reassignFromAbsentEmployee(UUID employeeId) {
        return reassignRuleSteps(employeeId, ReassignReason.EMPLOYEE_UNAVAILABLE);
    }

    /**
     * Người được đề xuất vừa đổi đơn vị (điều chuyển có hiệu lực): các yêu cầu đang chờ về họ lấy văn phòng mới và tính lại
     * người duyệt của bước đang chờ theo tổ chức mới (vd đơn nghỉ đang chờ trưởng team cũ). Bước SPECIFIC giữ nguyên
     * người đã chỉ định. Các bước sau tự tìm theo tổ chức mới khi bắt đầu.
     *
     * @return số yêu cầu đã giao lại
     */
    @Transactional
    public int reassignForMovedSubject(UUID employeeId, UUID newOfficeId) {
        return (int) requestRepository.findPendingIdsBySubject(employeeId).stream()
                .filter(id -> {
                    ApprovalRequest request = requestRepository.findByIdForUpdate(id).orElse(null);
                    if (request == null || !request.isPending()) {
                        return false;
                    }
                    request.setOfficeId(newOfficeId);
                    requestRepository.saveAndFlush(request);
                    return reassign(id, a -> true, ReassignReason.SUBJECT_MOVED);
                })
                .count();
    }

    private int reassignRuleSteps(UUID employeeId, ReassignReason reason) {
        return (int) approverRepository.findPendingRuleRequestIdsOfEmployee(employeeId).stream()
                .filter(id -> reassign(id, a -> employeeId.equals(a.getApproverEmployeeId()), reason))
                .count();
    }

    // ===== Máy trạng thái =====

    private ApprovalSummary decide(UUID requestId, ApproverDecision decision, String comment) {
        AuthenticatedUser me = currentUser.require();
        ApprovalRequest request = lockVisible(requestId, me);
        if (!request.isPending()) {
            throw new BusinessException(ErrorCode.APPROVAL_NOT_PENDING);
        }
        ApprovalStep step = request.currentStep()
                .orElseThrow(() -> new IllegalStateException("Pending approval " + requestId + " has no current step"));
        ApprovalStepApprover approver = step.approverOf(me.userId())
                .filter(a -> a.getDecision() == ApproverDecision.PENDING)
                .orElseThrow(() -> notAllowed(request, me.userId()));

        // Lấy giờ SAU khi đã khóa: lần duyệt chạy sau luôn có mốc thời gian muộn hơn
        Timeline timeline = new Timeline(request.getId(), now());
        approver.decide(decision, comment, timeline.at());
        timeline.add(decision == ApproverDecision.APPROVED ? HistoryAction.APPROVED : HistoryAction.REJECTED,
                step.getStepNo(), me.userId(), comment, Map.of("assignment", approver.getAssignment()));

        if (decision == ApproverDecision.REJECTED) {
            step.setStatus(StepStatus.REJECTED);
            step.setCompletedAt(timeline.at());
            finish(request, ApprovalStatus.REJECTED, timeline, me.userId(), comment);
        } else {
            if (approver.getAssignment().isEscalated()) {
                // Nhóm cấp trên thay chỗ tính là MỘT chỗ: một người duyệt là đủ
                step.getApprovers().stream()
                        .filter(a -> a.getAssignment().isEscalated() && a.getDecision() == ApproverDecision.PENDING)
                        .forEach(a -> a.setDecision(ApproverDecision.NOT_REQUIRED));
            }
            if (step.isSatisfied()) {
                completeStep(step, timeline);
                moveTo(request, step.getStepNo() + 1, timeline, me.userId(), comment);
            }
        }
        return queryService.summary(request);
    }

    /**
     * Bắt đầu bước stepNo; bước nào đã đủ ngay khi bắt đầu (vd chỉ có người tạo coi như đồng ý) thì đi tiếp.
     * Hết bước → yêu cầu APPROVED.
     */
    private void moveTo(ApprovalRequest request, int stepNo, Timeline timeline, UUID actorUserId, String comment) {
        Parties parties = Parties.of(request);
        int next = stepNo;
        while (true) {
            Optional<ApprovalStep> maybeStep = request.step(next);
            if (maybeStep.isEmpty()) {
                finish(request, ApprovalStatus.APPROVED, timeline, actorUserId, comment);
                return;
            }
            ApprovalStep step = maybeStep.get();
            request.setCurrentStepNo(next);
            step.setStatus(StepStatus.IN_PROGRESS);
            step.setStartedAt(timeline.at());
            List<Assigned> assigned = approverResolver.resolve(step, parties);
            timeline.add(HistoryAction.STEP_STARTED, next, null, null,
                    Map.of("name", step.getName(), "rule", step.getRule(), "mode", step.getMode()));
            assign(step, assigned, timeline);

            if (step.isSatisfied()) {
                completeStep(step, timeline);
                next++;
                continue;
            }
            List<UUID> waitingFor = step.getApprovers().stream()
                    .filter(a -> a.getDecision() == ApproverDecision.PENDING)
                    .map(ApprovalStepApprover::getApproverUserId)
                    .toList();
            eventPublisher.publishEvent(new ApprovalStepStartedEvent(request.getId(), request.getType(),
                    request.getRefId(), request.getTitle(), next, waitingFor));
            return;
        }
    }

    private void assign(ApprovalStep step, List<Assigned> assigned, Timeline timeline) {
        for (Assigned a : assigned) {
            ApprovalStepApprover approver = new ApprovalStepApprover();
            approver.setApproverUserId(a.userId());
            approver.setApproverEmployeeId(a.employeeId());
            approver.setAssignment(a.assignment());
            if (a.assignment() == ApproverAssignment.REQUESTER_PRE_APPROVED) {
                approver.decide(ApproverDecision.APPROVED, null, timeline.at());
                // seats > 1: người tạo giữ nhiều ghế (vd trưởng phòng kiêm PM) và đồng ý cho cả các ghế đó
                timeline.add(HistoryAction.APPROVED, step.getStepNo(), a.userId(), null, a.seats() > 1
                        ? Map.of("assignment", a.assignment(), "seats", a.seats())
                        : Map.of("assignment", a.assignment()));
            }
            step.addApprover(approver);
        }
        assigned.stream()
                .filter(a -> a.assignment().isEscalated())
                .map(Assigned::assignment)
                .findFirst()
                .ifPresent(reason -> timeline.add(HistoryAction.ESCALATED, step.getStepNo(), null, null, Map.of(
                        "reason", reason,
                        "approverUserIds", assigned.stream().filter(a -> a.assignment() == reason)
                                .map(a -> a.userId().toString()).toList())));
    }

    /**
     * Giao lại bước hiện tại của một yêu cầu: người cũ (khớp {@code stale}, còn PENDING) mà không còn trong danh sách
     * tính lại theo tổ chức hiện tại thì chuyển NOT_REQUIRED; người mới chưa có trong bước được thêm. Bước không còn ai
     * phải quyết định thì đẩy lên (luôn còn người chờ); bước đã đủ thì đi tiếp.
     *
     * @return false nếu không có gì thay đổi
     */
    private boolean reassign(UUID requestId, Predicate<ApprovalStepApprover> stale, ReassignReason reason) {
        ApprovalRequest request = requestRepository.findByIdForUpdate(requestId).orElse(null);
        if (request == null || !request.isPending()) {
            return false;
        }
        ApprovalStep step = request.currentStep().orElse(null);
        if (step == null || step.getStatus() != StepStatus.IN_PROGRESS) {
            return false;
        }
        Parties parties = Parties.of(request);
        List<Assigned> expected = approverResolver.resolve(step, parties);
        Set<UUID> expectedUserIds = expected.stream().map(Assigned::userId).collect(Collectors.toSet());
        // Kiểm tra lại sau khi khóa: người đó có thể vừa quyết định xong
        List<ApprovalStepApprover> removed = step.getApprovers().stream()
                .filter(a -> a.getDecision() == ApproverDecision.PENDING && stale.test(a))
                .filter(a -> !expectedUserIds.contains(a.getApproverUserId()))
                .toList();
        if (removed.isEmpty()) {
            return false;
        }
        removed.forEach(a -> a.setDecision(ApproverDecision.NOT_REQUIRED));

        List<Assigned> added = new ArrayList<>(expected.stream()
                .filter(a -> a.assignment() != ApproverAssignment.REQUESTER_PRE_APPROVED)
                .filter(a -> step.approverOf(a.userId()).isEmpty())
                .toList());
        if (added.isEmpty() && !step.hasPendingApprover() && !step.isSatisfied()) {
            added.addAll(approverResolver.escalate(parties, step.getApprovers().stream()
                    .map(ApprovalStepApprover::getApproverUserId).toList(), ApproverAssignment.ESCALATED_NO_APPROVER));
        }

        Timeline timeline = new Timeline(request.getId(), now());
        timeline.add(HistoryAction.REASSIGNED, step.getStepNo(), null, null, Map.of(
                "reason", reason,
                "fromUserIds", removed.stream().map(a -> a.getApproverUserId().toString()).toList(),
                "toUserIds", added.stream().map(a -> a.userId().toString()).toList()));
        assign(step, added, timeline);

        if (step.isSatisfied()) {
            completeStep(step, timeline);
            moveTo(request, step.getStepNo() + 1, timeline, null, null);
        } else if (!added.isEmpty()) {
            eventPublisher.publishEvent(new ApprovalReassignedEvent(request.getId(), request.getType(),
                    request.getRefId(), request.getTitle(), step.getStepNo(), reason,
                    added.stream().map(Assigned::userId).toList()));
        }
        log.info("Approval {} step {} reassigned ({}): {} -> {}", request.getId(), step.getStepNo(), reason,
                removed.stream().map(ApprovalStepApprover::getApproverUserId).toList(),
                added.stream().map(Assigned::userId).toList());
        return true;
    }

    private void completeStep(ApprovalStep step, Timeline timeline) {
        step.setStatus(StepStatus.APPROVED);
        step.setCompletedAt(timeline.at());
        step.releasePendingApprovers();
        timeline.add(HistoryAction.STEP_COMPLETED, step.getStepNo(), null, null, Map.of());
    }

    private void withdraw(ApprovalRequest request, UUID actorUserId, String reason) {
        Timeline timeline = new Timeline(request.getId(), now());
        timeline.add(HistoryAction.WITHDRAWN, request.getCurrentStepNo(), actorUserId, reason, Map.of());
        finish(request, ApprovalStatus.WITHDRAWN, timeline, actorUserId, reason);
    }

    /** Kết thúc yêu cầu: dọn các bước còn lại, gọi handler (cùng transaction), audit, event sau commit. */
    private void finish(ApprovalRequest request, ApprovalStatus status, Timeline timeline, UUID actorUserId,
                        String comment) {
        request.setStatus(status);
        request.setCompletedAt(timeline.at());
        for (ApprovalStep step : request.getSteps()) {
            step.releasePendingApprovers();
            if (step.getStatus() == StepStatus.WAITING || step.getStatus() == StepStatus.IN_PROGRESS) {
                step.setStatus(StepStatus.CANCELLED);
            }
        }
        timeline.add(HistoryAction.COMPLETED, null, actorUserId, null, Map.of("status", status));

        ApprovalOutcome outcome = new ApprovalOutcome(request.getId(), request.getType(), request.getRefId(), status,
                request.getRequesterUserId(), request.getRequesterEmployeeId(), request.getSubjectEmployeeId(),
                actorUserId, comment);
        ApprovalHandler handler = handlerRegistry.require(request.getType());
        switch (status) {
            case APPROVED -> handler.onApproved(outcome);
            case REJECTED -> handler.onRejected(outcome);
            case WITHDRAWN -> handler.onWithdrawn(outcome);
            case PENDING -> throw new IllegalStateException("Cannot finish an approval as PENDING");
        }

        AuditAction action = switch (status) {
            case APPROVED -> AuditAction.APPROVAL_APPROVED;
            case REJECTED -> AuditAction.APPROVAL_REJECTED;
            default -> AuditAction.APPROVAL_WITHDRAWN;
        };
        AuditEvent event = audit(action, request);
        if (request.getType() != ApprovalType.PAYROLL_APPROVAL) {
            event.meta("comment", comment);
        }
        auditService.record(event);
        eventPublisher.publishEvent(new ApprovalCompletedEvent(request.getId(), request.getType(),
                request.getRefId(), request.getTitle(), status, request.getRequesterUserId(),
                watcherRepository.findByRequestId(request.getId()).stream().map(ApprovalWatcher::getUserId).toList(),
                actorUserId, comment));
        log.info("Approval {} ({} {}) {}", request.getId(), request.getType(), request.getRefId(), status);
    }

    // ===== Tiện ích =====

    /** Khóa dòng yêu cầu; người không được xem nhận 404 như yêu cầu không tồn tại. */
    private ApprovalRequest lockVisible(UUID requestId, AuthenticatedUser me) {
        return requestRepository.findByIdForUpdate(requestId)
                .filter(r -> queryService.canView(r, me))
                .orElseThrow(() -> new BusinessException(ErrorCode.APPROVAL_NOT_FOUND));
    }

    /** Đã quyết định ở bước này / bước trước → 409 (bấm 2 lần); không phải người duyệt bước hiện tại → 403. */
    private static BusinessException notAllowed(ApprovalRequest request, UUID userId) {
        boolean alreadyDecided = request.getSteps().stream()
                .flatMap(s -> s.getApprovers().stream())
                .anyMatch(a -> a.getApproverUserId().equals(userId)
                        && (a.getDecision() == ApproverDecision.APPROVED
                        || a.getDecision() == ApproverDecision.REJECTED));
        return new BusinessException(alreadyDecided ? ErrorCode.APPROVAL_ALREADY_DECIDED
                : ErrorCode.NOT_CURRENT_APPROVER);
    }

    private static ApprovalStep toStep(int stepNo, StepSpec spec) {
        ApprovalStep step = new ApprovalStep();
        step.setStepNo(stepNo);
        step.setName(spec.name().trim());
        step.setRule(spec.rule());
        step.setMode(spec.mode());
        step.setRequesterCountsAsApproval(spec.requesterCountsAsApproval());
        if (spec.rule() == ApproverRule.SPECIFIC) {
            step.setSpecificEmployeeIds(spec.specificEmployeeIds().toArray(UUID[]::new));
        }
        return step;
    }

    private static void validate(SubmitApproval command) {
        if (command.type() == null || command.refId() == null) {
            throw new IllegalArgumentException("Approval type and refId are required");
        }
        if (command.title() == null || command.title().isBlank() || command.title().length() > 200) {
            throw new IllegalArgumentException("Approval title is required (max 200 characters)");
        }
        if (command.summary() != null && command.summary().length() > 1000) {
            throw new IllegalArgumentException("Approval summary is limited to 1000 characters");
        }
        if (command.steps().isEmpty()) {
            throw new IllegalArgumentException("An approval request needs at least one step");
        }
        for (StepSpec step : command.steps()) {
            if (step.name() == null || step.name().isBlank() || step.rule() == null || step.mode() == null) {
                throw new IllegalArgumentException("Each step needs a name, a rule and a mode");
            }
            if (step.rule() == ApproverRule.SPECIFIC && step.specificEmployeeIds().isEmpty()) {
                throw new IllegalArgumentException("A SPECIFIC step needs at least one employee");
            }
        }
    }

    private AuditEvent audit(AuditAction action, ApprovalRequest request) {
        return AuditEvent.of(action)
                .target(AuditTargetType.APPROVAL_REQUEST, request.getId().toString(), request.getTitle())
                .subjectEmployee(request.getSubjectEmployeeId() != null ? request.getSubjectEmployeeId()
                        : request.getRequesterEmployeeId())
                .meta("type", request.getType())
                .meta("refId", request.getRefId());
    }

    private Instant now() {
        // Postgres lưu tới micro giây: cắt trước để thứ tự các mốc cộng thêm (Timeline) không bị lệch khi làm tròn
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    /**
     * Ghi dòng thời gian của một thao tác. Các mốc trong cùng thao tác cách nhau 1 micro giây để sắp xếp đúng thứ tự
     * (cùng now() sẽ không phân biệt được SUBMITTED với STEP_STARTED).
     */
    private final class Timeline {

        private final UUID requestId;
        private final Instant base;
        private int sequence;

        private Timeline(UUID requestId, Instant base) {
            this.requestId = requestId;
            this.base = base;
        }

        Instant at() {
            return base;
        }

        void add(HistoryAction action, Integer stepNo, UUID actorUserId, String comment, Map<String, ?> metadata) {
            Instant at = base.plus(sequence++, ChronoUnit.MICROS);
            historyRepository.save(new ApprovalHistory(requestId, stepNo, action, actorUserId, comment,
                    jsonMapper.writeValueAsString(new LinkedHashMap<>(metadata)), at));
        }
    }
}
