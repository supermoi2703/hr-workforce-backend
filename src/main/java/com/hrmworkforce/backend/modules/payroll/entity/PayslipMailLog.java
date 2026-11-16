package com.hrmworkforce.backend.modules.payroll.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.payroll.enums.PayslipMailStatus;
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
 Nhật ký gửi mail thông báo phiếu lương (bảng payslip_mail_logs, duy nhất (kỳ, nhân viên)). Chỉ lưu email đã che và mã
 lỗi ngắn; không có số tiền và không có địa chỉ đầy đủ.
 */
@Getter
@Setter
@Entity
@Table(name = "payslip_mail_logs")
public class PayslipMailLog extends BaseEntity {

    @Column(name = "period_id", nullable = false, updatable = false)
    private UUID periodId;

    @Column(name = "employee_id", nullable = false, updatable = false)
    private UUID employeeId;

    @Column(name = "masked_email", nullable = false, length = 255)
    private String maskedEmail;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private PayslipMailStatus status = PayslipMailStatus.PENDING;

    @Column(name = "last_error", length = 200)
    private String lastError;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "sent_at")
    private Instant sentAt;
}
