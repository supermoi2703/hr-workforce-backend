package com.hrmworkforce.backend.modules.approval.entity;

import com.hrmworkforce.backend.modules.approval.enums.HistoryAction;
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

/** Một mốc trên dòng thời gian của yêu cầu. Chỉ thêm, không sửa (như AuditLog). */
@Getter
@Entity
@Immutable
@Table(name = "approval_history")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ApprovalHistory {

    @Id
    @GeneratedValue
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "request_id", nullable = false)
    private UUID requestId;

    @Column(name = "step_no")
    private Integer stepNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, length = 30)
    private HistoryAction action;

    @Column(name = "actor_user_id")
    private UUID actorUserId;

    @Column(name = "comment", length = 1000)
    private String comment;

    /** JSON (đã serialize). Cast ?::jsonb khi ghi. */
    @Column(name = "metadata", nullable = false, columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    private String metadata;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public ApprovalHistory(UUID requestId, Integer stepNo, HistoryAction action, UUID actorUserId, String comment,
                           String metadata, Instant createdAt) {
        this.requestId = requestId;
        this.stepNo = stepNo;
        this.action = action;
        this.actorUserId = actorUserId;
        this.comment = comment;
        this.metadata = metadata;
        this.createdAt = createdAt;
    }
}
