package com.hrmworkforce.backend.modules.approval.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.approval.enums.ApproverAssignment;
import com.hrmworkforce.backend.modules.approval.enums.ApproverDecision;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** Một người duyệt của một bước (snapshot lúc bước bắt đầu). */
@Getter
@Setter
@Entity
@Table(name = "approval_step_approvers")
public class ApprovalStepApprover extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "step_id", nullable = false)
    private ApprovalStep step;

    @Column(name = "approver_user_id", nullable = false)
    private UUID approverUserId;

    @Column(name = "approver_employee_id")
    private UUID approverEmployeeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision", nullable = false, length = 20)
    private ApproverDecision decision = ApproverDecision.PENDING;

    @Enumerated(EnumType.STRING)
    @Column(name = "assignment", nullable = false, length = 40)
    private ApproverAssignment assignment;

    @Column(name = "comment", length = 1000)
    private String comment;

    @Column(name = "decided_at")
    private Instant decidedAt;

    public void decide(ApproverDecision decision, String comment, Instant at) {
        this.decision = decision;
        this.comment = comment;
        this.decidedAt = at;
    }
}
