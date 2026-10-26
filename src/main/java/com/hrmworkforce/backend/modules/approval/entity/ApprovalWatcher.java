package com.hrmworkforce.backend.modules.approval.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** Người theo dõi (vd PM): được thông báo và xem được yêu cầu, không duyệt. */
@Getter
@Entity
@Table(name = "approval_watchers")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ApprovalWatcher extends BaseEntity {

    @Column(name = "request_id", nullable = false, updatable = false)
    private UUID requestId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    public ApprovalWatcher(UUID requestId, UUID userId) {
        this.requestId = requestId;
        this.userId = userId;
    }
}
