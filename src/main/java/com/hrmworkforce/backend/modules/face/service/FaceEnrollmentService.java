package com.hrmworkforce.backend.modules.face.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSearchCriteria;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.face.client.FaceEmbedding;
import com.hrmworkforce.backend.modules.face.client.FaceServiceClient;
import com.hrmworkforce.backend.modules.face.dto.FaceProfileDtos.EmployeeFaceStatus;
import com.hrmworkforce.backend.modules.face.dto.FaceProfileDtos.FaceProfileResponse;
import com.hrmworkforce.backend.modules.face.entity.FaceProfile;
import com.hrmworkforce.backend.modules.face.entity.FaceTemplate;
import com.hrmworkforce.backend.modules.face.enums.FaceConsentStatus;
import com.hrmworkforce.backend.modules.face.enums.FaceProfileStatus;
import com.hrmworkforce.backend.modules.face.event.FaceProfileChangedEvent;
import com.hrmworkforce.backend.modules.face.repository.FaceConsentRepository.Consent;
import com.hrmworkforce.backend.modules.face.repository.FaceProfileRepository;
import com.hrmworkforce.backend.modules.face.repository.FaceProfileRepository.RegistrationSummary;
import com.hrmworkforce.backend.modules.file.enums.FilePurpose;
import com.hrmworkforce.backend.modules.file.service.FileService;
import com.hrmworkforce.backend.modules.notification.enums.NotificationType;
import com.hrmworkforce.backend.modules.notification.service.NotificationService;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import com.hrmworkforce.backend.modules.user.dto.ActiveAccount;
import com.hrmworkforce.backend.modules.user.service.UserDirectoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/*
 HR đăng ký khuôn mặt cho nhân viên (ngày onboarding, nhân viên có mặt và đồng ý).
 Chụp 3–5 ảnh; mọi cặp ảnh phải giống nhau trên ngưỡng face.enroll_min_similarity thì mới lưu, tránh lưu nhầm
 ảnh mờ hoặc ảnh của người khác. Đăng ký lại = thay toàn bộ ảnh mẫu.
 */
@Service
@RequiredArgsConstructor
public class FaceEnrollmentService {

    public static final int MIN_PHOTOS = 3;
    public static final int MAX_PHOTOS = 5;
    private static final String PHOTO_TYPE = "image/webp";
    private static final String CONSENT_PAGE = "/attendance/face-consent";

    private final FaceProfileRepository profileRepository;
    private final FaceConsentService consents;
    private final DataScopeService scope;
    private final FaceServiceClient faceServiceClient;
    private final EmployeeQueryService employeeQueryService;
    private final UserDirectoryService userDirectoryService;
    private final FileService fileService;
    private final NotificationService notifications;
    private final CurrentUserProvider currentUser;
    private final PolicySettings policySettings;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    @Transactional(readOnly = true)
    public Page<EmployeeFaceStatus> list(String keyword, boolean withdrawalRequested, Pageable pageable) {
        Set<UUID> allowed = scope.visibleEmployeeIds(PermissionCodes.FACE_MANAGE).orElse(null);
        if (withdrawalRequested) {
            Set<UUID> pending = consents.pendingEmployeeIds();
            if (allowed != null) {
                pending.retainAll(allowed);
            }
            allowed = pending;
        }
        Page<EmployeeSummary> employees = employeeQueryService.search(
                new EmployeeSearchCriteria(null, null, null, null, keyword), allowed, pageable);
        Set<UUID> ids = employees.stream().map(EmployeeSummary::id).collect(Collectors.toSet());
        Map<UUID, RegistrationSummary> profiles = ids.isEmpty() ? Map.of()
                : profileRepository.summarizeByEmployeeIds(ids).stream()
                        .collect(Collectors.toMap(RegistrationSummary::getEmployeeId, Function.identity()));
        Map<UUID, FaceConsentStatus> statuses = consents.statusByEmployeeIds(ids);
        return employees.map(employee -> {
            RegistrationSummary profile = profiles.get(employee.id());
            return EmployeeFaceStatus.of(employee, profile == null ? null : profile.getStatus(),
                    profile == null ? null : profile.getEnrolledAt(),
                    profile == null ? 0 : Math.toIntExact(profile.getTemplateCount()), statuses.get(employee.id()));
        });
    }

    @Transactional(readOnly = true)
    public FaceProfileResponse get(UUID employeeId) {
        scope.requireAccess(PermissionCodes.FACE_MANAGE, employeeId);
        EmployeeSummary employee = requireEmployee(employeeId);
        FaceProfile profile = profileRepository.findByEmployeeId(employeeId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FACE_NOT_ENROLLED));
        return FaceProfileResponse.of(employee, profile, null);
    }

    @Transactional
    public FaceProfileResponse enroll(UUID employeeId, List<byte[]> photos) {
        scope.requireAccess(PermissionCodes.FACE_MANAGE, employeeId);
        if (photos.size() < MIN_PHOTOS || photos.size() > MAX_PHOTOS) {
            throw new BusinessException(ErrorCode.FACE_ENROLL_PHOTO_COUNT,
                    "Send %d to %d photos".formatted(MIN_PHOTOS, MAX_PHOTOS));
        }
        EmployeeSummary employee = requireEmployee(employeeId);
        consents.lockEmployee(employeeId);
        Consent consent = consents.requireCurrent(employeeId);

        List<FaceEmbedding> faces = new ArrayList<>();
        for (int i = 0; i < photos.size(); i++) {
            try {
                faces.add(faceServiceClient.embed(photos.get(i)));
            } catch (BusinessException ex) {
                // Báo ảnh số mấy hỏng để HR chụp lại đúng ảnh đó (photo=<số thứ tự từ 1>).
                throw new BusinessException(ex.getErrorCode(), "photo=%d: %s".formatted(i + 1, ex.getMessage()));
            }
        }
        double minPair = checkSamePerson(faces);

        List<UUID> accountIds = userDirectoryService.activeAccountsOfEmployees(List.of(employeeId)).stream()
                .map(ActiveAccount::userId).toList();
        UUID ownerUserId = accountIds.stream().findFirst().orElse(null);
        List<FaceTemplate> templates = new ArrayList<>();
        for (FaceEmbedding face : faces) {
            FaceTemplate template = new FaceTemplate();
            template.setEmbedding(face.embedding());
            template.setDetScore(BigDecimal.valueOf(face.detScore()).setScale(4, RoundingMode.HALF_UP));
            if (face.thumbnailWebp() != null) {
                template.setPhotoFileId(fileService.store(FilePurpose.FACE_ENROLLMENT, face.thumbnailWebp(),
                        PHOTO_TYPE, ownerUserId).id());
            }
            templates.add(template);
        }

        Instant now = clock.instant();
        FaceProfile profile = profileRepository.findByEmployeeId(employeeId).orElseGet(FaceProfile::new);
        profile.setEmployeeId(employeeId);
        profile.setStatus(FaceProfileStatus.ACTIVE);
        profile.setModel(faces.getFirst().model());
        profile.setConsentRecordId(consent.id());
        profile.setConsentVersion(consent.version().toString());
        profile.setConsentedAt(consent.consentedAt());
        profile.setConsentRecordedBy(consent.userId());
        profile.setEnrolledAt(now);
        profile.setRevokedAt(null);
        profile.replaceTemplates(templates);
        FaceProfile saved = profileRepository.save(profile);
        events.publishEvent(new FaceProfileChangedEvent(employeeId));
        notifyEnrolled(saved, accountIds, templates.size());
        return FaceProfileResponse.of(employee, saved, round(minPair));
    }

    // Gỡ khuôn mặt: xóa embedding (dữ liệu sinh trắc học), giữ dòng hồ sơ để biết lịch sử.
    @Transactional
    public void revoke(UUID employeeId) {
        scope.requireAccess(PermissionCodes.FACE_MANAGE, employeeId);
        consents.lockEmployee(employeeId);
        Instant now = clock.instant();
        boolean completed = consents.completeRequestedWithdrawal(employeeId, now);
        FaceProfile profile = profileRepository.findByEmployeeId(employeeId).orElse(null);
        if (profile == null && !completed) {
            throw new BusinessException(ErrorCode.FACE_NOT_ENROLLED);
        }
        if (profile != null && profile.getStatus() == FaceProfileStatus.ACTIVE) {
            profile.setStatus(FaceProfileStatus.REVOKED);
            profile.setRevokedAt(now);
            profile.replaceTemplates(List.of());
            events.publishEvent(new FaceProfileChangedEvent(employeeId));
        }
    }

    // Báo nhân viên biết khuôn mặt vừa được lưu. Bỏ qua người đang thao tác (HR tự đăng ký cho mình);
    // khóa chống trùng có enrolledAt nên đăng ký lại vẫn được báo thêm một lần.
    private void notifyEnrolled(FaceProfile profile, List<UUID> accountIds, int photoCount) {
        UUID actor = currentUser.userId();
        List<UUID> recipients = accountIds.stream().filter(userId -> !userId.equals(actor)).toList();
        notifications.notifyUsers(NotificationType.FACE_ENROLLED, recipients, Map.of("photoCount", photoCount),
                CONSENT_PAGE, "face-enrolled:" + profile.getId() + ":" + profile.getEnrolledAt());
    }

    // Mọi cặp ảnh phải đủ giống nhau. Không đạt → báo ảnh lệch nhất (điểm trung bình với các ảnh còn lại thấp nhất).
    private double checkSamePerson(List<FaceEmbedding> faces) {
        double threshold = FaceThresholds.from(policySettings).enrollMinimum();
        double minPair = 1;
        double[] sums = new double[faces.size()];
        for (int i = 0; i < faces.size(); i++) {
            for (int j = i + 1; j < faces.size(); j++) {
                double score = FaceMath.cosine(faces.get(i).embedding(), faces.get(j).embedding());
                minPair = Math.min(minPair, score);
                sums[i] += score;
                sums[j] += score;
            }
        }
        if (minPair < threshold) {
            int outlier = 0;
            for (int i = 1; i < sums.length; i++) {
                if (sums[i] < sums[outlier]) {
                    outlier = i;
                }
            }
            throw new BusinessException(ErrorCode.FACE_ENROLL_INCONSISTENT,
                    "photo=%d: lowest pair similarity %.2f is below %.2f".formatted(outlier + 1, minPair, threshold));
        }
        return minPair;
    }

    private EmployeeSummary requireEmployee(UUID employeeId) {
        return employeeQueryService.findById(employeeId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Employee not found"));
    }

    private static double round(double value) {
        return Math.round(value * 10000) / 10000.0;
    }
}
