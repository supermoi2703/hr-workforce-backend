package com.hrmworkforce.backend.modules.payroll.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.payroll.enums.FeedbackDecision;
import com.hrmworkforce.backend.modules.payroll.enums.FeedbackKind;
import com.hrmworkforce.backend.modules.payroll.enums.FeedbackStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/*
 Phản hồi của nhân viên với phiếu (bảng payslip_feedback, một phản hồi mỗi phiếu): "Đúng" (CONFIRM) hoặc "Thắc mắc"
 (DISPUTE, kèm ghi chú). HR xử lý thắc mắc: ACCEPTED (tạo ADJUST kỳ sau, adjust_input_id) hoặc REJECTED kèm lý do.
 */
@Getter
@Setter
@Entity
@Table(name = "payslip_feedback")
public class PayslipFeedback extends BaseEntity {

    @Column(name = "payslip_id", nullable = false, updatable = false)
    private UUID payslipId;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 10, updatable = false)
    private FeedbackKind kind;

    @Column(name = "note", length = 1000, updatable = false)
    private String note;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private FeedbackStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision", length = 10)
    private FeedbackDecision decision;

    @Column(name = "decision_reason", length = 1000)
    private String decisionReason;

    @Column(name = "handled_by")
    private UUID handledBy;

    @Column(name = "handled_at")
    private Instant handledAt;

    @Column(name = "adjust_input_id")
    private UUID adjustInputId;
}
