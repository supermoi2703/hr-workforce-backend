package com.hrmworkforce.backend.modules.payroll.entity;

import com.hrmworkforce.backend.modules.payroll.enums.PayslipLineGroup;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.UuidGenerator;

import java.math.BigDecimal;
import java.util.UUID;

/*
 Một dòng của phiếu lương (bảng payslip_lines, duy nhất (phiếu, mã dòng)). Số tiền đã làm tròn một lần; cơ sở và tỷ lệ
 không làm tròn; explanation là chuỗi "cách tính" để phiếu hiện mà không tính lại. Không có audit: dòng thuộc phiếu,
 bị xóa cùng phiếu khi tính lại.
 */
@Getter
@Setter
@Entity
@Table(name = "payslip_lines")
public class PayslipLine {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "payslip_id", nullable = false, updatable = false)
    private UUID payslipId;

    @Column(name = "line_code", nullable = false, length = 30)
    private String lineCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "line_group", nullable = false, length = 10)
    private PayslipLineGroup lineGroup;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "base_amount", precision = 18, scale = 4)
    private BigDecimal baseAmount;

    @Column(name = "rate", precision = 14, scale = 10)
    private BigDecimal rate;

    @Column(name = "amount", nullable = false, precision = 15, scale = 0)
    private BigDecimal amount;

    @Column(name = "explanation", length = 500)
    private String explanation;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;
}
