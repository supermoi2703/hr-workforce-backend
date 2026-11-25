package com.hrmworkforce.backend.modules.face.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.face.dto.FaceConsentDtos.SelfConsentResponse;
import com.hrmworkforce.backend.modules.face.enums.FaceConsentStatus;
import com.hrmworkforce.backend.modules.face.repository.FaceConsentRepository;
import com.hrmworkforce.backend.modules.face.repository.FaceConsentRepository.Consent;
import com.hrmworkforce.backend.modules.face.repository.FaceConsentRepository.Terms;
import com.hrmworkforce.backend.modules.notification.enums.NotificationType;
import com.hrmworkforce.backend.modules.notification.service.NotificationService;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.user.dto.ActiveAccount;
import com.hrmworkforce.backend.modules.user.service.UserDirectoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class FaceConsentService {

    private static final String COMPANY_HR_ROLE = "HR_COMPANY";
    private static final String WITHDRAWAL_REVIEW = "/attendance/face-profiles?consent=withdrawal-requested";

    private final FaceConsentRepository repository;
    private final CurrentUserProvider currentUser;
    private final OrgQueryService organization;
    private final UserDirectoryService users;
    private final NotificationService notifications;
    private final Clock clock;

    @Transactional(readOnly = true)
    public SelfConsentResponse getMine() {
        UUID employeeId = currentUser.requireEmployeeId();
        return response(repository.currentTerms(), repository.latest(employeeId));
    }

    @Transactional
    public SelfConsentResponse acceptMine(int version) {
        AuthenticatedUser user = currentUser.require();
        UUID employeeId = user.employee().orElseThrow(() -> new BusinessException(ErrorCode.EMPLOYEE_PROFILE_REQUIRED));
        repository.lockEmployee(employeeId);

        Terms terms = repository.currentTerms();
        if (version != terms.version()) {
            throw new BusinessException(ErrorCode.CONSENT_VERSION_MISMATCH);
        }
        Consent latest = repository.latest(employeeId);
        FaceConsentStatus status = statusOf(terms.version(), latest);
        if (status == FaceConsentStatus.WITHDRAWAL_REQUESTED) {
            throw new BusinessException(ErrorCode.CONSENT_WITHDRAWAL_PENDING);
        }
        if (status != FaceConsentStatus.CURRENT) {
            repository.accept(employeeId, user.userId(), terms, clock.instant());
            latest = repository.latest(employeeId);
        }
        return response(terms, latest);
    }

    @Transactional
    public SelfConsentResponse requestMyWithdrawal() {
        UUID employeeId = currentUser.requireEmployeeId();
        repository.lockEmployee(employeeId);
        Terms terms = repository.currentTerms();
        Consent latest = repository.latest(employeeId);
        if (latest == null) {
            throw new BusinessException(ErrorCode.CONSENT_REQUIRED);
        }
        if (latest.withdrawalRequestedAt() == null && latest.withdrawnAt() == null) {
            repository.requestWithdrawal(latest.id(), clock.instant());
            notifyHr(employeeId, latest.id(), currentUser.userId());
            latest = repository.latest(employeeId);
        }
        return response(terms, latest);
    }

    // Chỉ gọi từ transaction ghi hồ sơ hoặc hoàn thành yêu cầu rút lại.
    void lockEmployee(UUID employeeId) {
        repository.lockEmployee(employeeId);
    }

    Consent requireCurrent(UUID employeeId) {
        Terms terms = repository.currentTerms();
        Consent latest = repository.latest(employeeId);
        if (statusOf(terms.version(), latest) != FaceConsentStatus.CURRENT) {
            throw new BusinessException(ErrorCode.CONSENT_REQUIRED);
        }
        return latest;
    }

    boolean completeRequestedWithdrawal(UUID employeeId, Instant now) {
        Consent latest = repository.latest(employeeId);
        if (latest == null || latest.withdrawalRequestedAt() == null) {
            return false;
        }
        if (latest.withdrawnAt() == null) {
            repository.completeWithdrawal(employeeId, now);
        }
        return true;
    }

    Set<UUID> pendingEmployeeIds() {
        return repository.pendingEmployeeIds();
    }

    Map<UUID, FaceConsentStatus> statusByEmployeeIds(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        int version = repository.currentTerms().version();
        Map<UUID, Consent> records = repository.latestByEmployeeIds(ids);
        return ids.stream().collect(Collectors.toMap(Function.identity(), id -> statusOf(version, records.get(id))));
    }

    private void notifyHr(UUID employeeId, UUID consentId, UUID requester) {
        Set<UUID> recipientIds = Stream.concat(
                        users.activeAccountsOfEmployees(organization.hrOf(employeeId)).stream(),
                        users.activeAccountsWithRole(COMPANY_HR_ROLE).stream())
                .map(ActiveAccount::userId)
                .filter(userId -> !requester.equals(userId))
                .collect(Collectors.toSet());
        notifications.notifyUsers(NotificationType.FACE_CONSENT_WITHDRAWAL_REQUESTED, recipientIds,
                Map.of(), WITHDRAWAL_REVIEW, "face-consent-withdrawal:" + consentId);
    }

    private static SelfConsentResponse response(Terms terms, Consent latest) {
        FaceConsentStatus status = statusOf(terms.version(), latest);
        boolean canRequestWithdrawal = status == FaceConsentStatus.CURRENT || status == FaceConsentStatus.LEGACY
                || status == FaceConsentStatus.PREVIOUS_VERSION;
        return new SelfConsentResponse(terms.version(), terms.contentVi(), terms.contentEn(), status,
                latest == null ? null : latest.version(), latest == null ? null : latest.consentedAt(),
                latest == null ? null : latest.withdrawalRequestedAt(), latest == null ? null : latest.withdrawnAt(),
                canRequestWithdrawal);
    }

    private static FaceConsentStatus statusOf(int currentVersion, Consent consent) {
        if (consent == null) {
            return FaceConsentStatus.NOT_CONSENTED;
        }
        if (consent.withdrawnAt() != null) {
            return FaceConsentStatus.WITHDRAWN;
        }
        if (consent.withdrawalRequestedAt() != null) {
            return FaceConsentStatus.WITHDRAWAL_REQUESTED;
        }
        if (consent.version() == null) {
            return FaceConsentStatus.LEGACY;
        }
        return consent.version() == currentVersion ? FaceConsentStatus.CURRENT : FaceConsentStatus.PREVIOUS_VERSION;
    }
}
