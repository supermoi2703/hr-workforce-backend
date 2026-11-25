package com.hrmworkforce.backend.modules.face.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.face.enums.FaceProfileStatus;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/*
 Hồ sơ khuôn mặt của một nhân viên (tối đa một hồ sơ / nhân viên). HR đăng ký, có ghi nhận đồng ý.
 Đăng ký lại = thay toàn bộ ảnh mẫu của hồ sơ này.
 */
@Getter
@Setter
@Entity
@Table(name = "face_profiles")
public class FaceProfile extends BaseEntity {

    @Column(name = "employee_id", nullable = false, unique = true)
    private UUID employeeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private FaceProfileStatus status;

    // Embedding của model khác không so được với nhau: đổi model thì phải tính lại từ ảnh mẫu.
    @Column(name = "model", nullable = false, length = 50)
    private String model;

    @Column(name = "consent_version", nullable = false, length = 20)
    private String consentVersion;

    @Column(name = "consented_at", nullable = false)
    private Instant consentedAt;

    @Column(name = "consent_record_id")
    private UUID consentRecordId;

    // Tài khoản nhân viên đã xác nhận. Hồ sơ cũ giữ tài khoản HR từng ghi nhận.
    @Column(name = "consent_recorded_by", nullable = false)
    private UUID consentRecordedBy;

    @Column(name = "enrolled_at", nullable = false)
    private Instant enrolledAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @OneToMany(mappedBy = "profile", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("createdAt")
    private List<FaceTemplate> templates = new ArrayList<>();

    public void replaceTemplates(List<FaceTemplate> newTemplates) {
        templates.clear();
        newTemplates.forEach(template -> {
            template.setProfile(this);
            templates.add(template);
        });
    }
}
