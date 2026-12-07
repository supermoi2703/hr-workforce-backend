package com.hrmworkforce.backend.modules.face.dto;

import com.hrmworkforce.backend.modules.face.enums.FaceConsentStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.Instant;

public final class FaceConsentDtos {

    private FaceConsentDtos() {
    }

    public record AcceptRequest(@NotNull @Positive Integer version) {
    }

    public record SelfConsentResponse(int currentVersion, String contentVi, String contentEn, FaceConsentStatus status,
                                      Integer consentedVersion, Instant consentedAt, Instant withdrawalRequestedAt,
                                      Instant withdrawnAt, boolean canRequestWithdrawal, Instant faceEnrolledAt,
                                      Integer facePhotoCount) {
    }
}
