package com.hrmworkforce.backend.modules.audit.entity;

import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditCategory;
import com.hrmworkforce.backend.modules.audit.enums.AuditOutcome;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.ColumnTransformer;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.UuidGenerator;

import java.time.Instant;
import java.util.UUID;

/**
 * Một dòng audit. Chỉ thêm, không bao giờ sửa (@Immutable); chỉ AuditCleanupJob được xóa.
 * Không kế thừa BaseEntity: không có updated_at / version / created_by.
 */
@Getter
@Entity
@Immutable
@Table(name = "audit_logs")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AuditLog {

    @Id
    @GeneratedValue
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, length = 64)
    private AuditAction action;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 32)
    private AuditCategory category;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, length = 16)
    private AuditOutcome outcome;

    @Column(name = "actor_id")
    private UUID actorId;

    @Column(name = "actor_email", length = 254)
    private String actorEmail;

    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", length = 32)
    private AuditTargetType targetType;

    @Column(name = "target_id", length = 64)
    private String targetId;

    @Column(name = "target_label", length = 254)
    private String targetLabel;

    /** Nhân viên mà dòng này nói về (tab Lịch sử trong hồ sơ). Không FK: dòng audit còn nguyên khi dữ liệu gốc đổi. */
    @Column(name = "subject_employee_id")
    private UUID subjectEmployeeId;

    @Column(name = "ip_address", length = 45)
    private String ipAddress;

    @Column(name = "user_agent", length = 512)
    private String userAgent;

    /** JSON (đã serialize). Cast ?::jsonb khi ghi; đọc jsonb ra String. */
    @Column(name = "metadata", nullable = false, columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    private String metadata;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public AuditLog(AuditAction action, AuditOutcome outcome, UUID actorId, String actorEmail,
                    AuditTargetType targetType, String targetId, String targetLabel, UUID subjectEmployeeId,
                    String ipAddress, String userAgent, String metadata, Instant createdAt) {
        this.action = action;
        this.category = action.getCategory();
        this.outcome = outcome;
        this.actorId = actorId;
        this.actorEmail = actorEmail;
        this.targetType = targetType;
        this.targetId = targetId;
        this.targetLabel = targetLabel;
        this.subjectEmployeeId = subjectEmployeeId;
        this.ipAddress = ipAddress;
        this.userAgent = userAgent;
        this.metadata = metadata;
        this.createdAt = createdAt;
    }
}
