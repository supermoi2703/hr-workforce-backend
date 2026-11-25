package com.hrmworkforce.backend.modules.face.dto;

import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.face.entity.FaceProfile;
import com.hrmworkforce.backend.modules.face.entity.FaceTemplate;
import com.hrmworkforce.backend.modules.face.enums.FaceConsentStatus;
import com.hrmworkforce.backend.modules.face.enums.FaceProfileStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class FaceProfileDtos {

    private FaceProfileDtos() {
    }

    /*
     Một dòng trong danh sách nhân viên ở trang HR đăng ký khuôn mặt.
     @param status null = chưa từng đăng ký
     */
    public record EmployeeFaceStatus(UUID employeeId, String employeeCode, String fullName, UUID officeId,
                                     FaceProfileStatus status, Instant enrolledAt, int templateCount,
                                     FaceConsentStatus faceConsentStatus, boolean canEnroll) {

        public static EmployeeFaceStatus of(EmployeeSummary employee, FaceProfileStatus status, Instant enrolledAt,
                                            int templateCount, FaceConsentStatus consentStatus) {
            return new EmployeeFaceStatus(employee.id(), employee.employeeCode(), employee.fullName(), employee.officeId(),
                    status, enrolledAt, templateCount, consentStatus, consentStatus == FaceConsentStatus.CURRENT);
        }
    }

    public record TemplateResponse(UUID id, UUID photoFileId, BigDecimal detScore) {

        static TemplateResponse from(FaceTemplate template) {
            return new TemplateResponse(template.getId(), template.getPhotoFileId(), template.getDetScore());
        }
    }

    /*
     @param minPairSimilarity điểm thấp nhất giữa các cặp ảnh mẫu lúc đăng ký (chỉ có ngay sau khi đăng ký)
     */
    public record FaceProfileResponse(UUID employeeId, String employeeCode, String fullName, FaceProfileStatus status,
                                      String model, String consentVersion, Instant consentedAt, Instant enrolledAt,
                                      Instant revokedAt, List<TemplateResponse> templates, Double minPairSimilarity) {

        public static FaceProfileResponse of(EmployeeSummary employee, FaceProfile profile, Double minPairSimilarity) {
            return new FaceProfileResponse(employee.id(), employee.employeeCode(), employee.fullName(),
                    profile.getStatus(), profile.getModel(), profile.getConsentVersion(), profile.getConsentedAt(),
                    profile.getEnrolledAt(), profile.getRevokedAt(),
                    profile.getTemplates().stream().map(TemplateResponse::from).toList(), minPairSimilarity);
        }
    }
}
