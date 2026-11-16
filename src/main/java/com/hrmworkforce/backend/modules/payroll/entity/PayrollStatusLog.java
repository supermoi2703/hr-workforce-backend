package com.hrmworkforce.backend.modules.payroll.entity;

import com.hrmworkforce.backend.modules.payroll.enums.PayrollPeriodStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.UuidGenerator;

import java.time.Instant;
import java.util.UUID;

/*
 Một dòng nhật ký chuyển trạng thái kỳ lương (bảng payroll_status_log). Chỉ thêm: @Immutable, không setter.
 from_status null = tạo kỳ. Không có số tiền.
 */
@Getter
@Entity
@Immutable
@Table(name = "payroll_status_log")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PayrollStatusLog {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "period_id", nullable = false, updatable = false)
    private UUID periodId;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 10, updatable = false)
    private PayrollPeriodStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 10, updatable = false)
    private PayrollPeriodStatus toStatus;

    @Column(name = "actor_user_id", nullable = false, updatable = false)
    private UUID actorUserId;

    @Column(name = "reason", length = 1000, updatable = false)
    private String reason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public PayrollStatusLog(UUID periodId, PayrollPeriodStatus fromStatus, PayrollPeriodStatus toStatus,
                            UUID actorUserId, String reason, Instant createdAt) {
        this.periodId = periodId;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.actorUserId = actorUserId;
        this.reason = reason;
        this.createdAt = createdAt;
    }
}
