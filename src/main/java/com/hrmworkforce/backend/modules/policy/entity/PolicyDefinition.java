package com.hrmworkforce.backend.modules.policy.entity;

import com.hrmworkforce.backend.modules.policy.enums.PolicyValueType;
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

import java.math.BigDecimal;

/**
 * Định nghĩa một khóa chính sách. Chỉ thêm bằng migration của module sở hữu khóa → @Immutable (không sửa qua code).
 */
@Getter
@Entity
@Immutable
@Table(name = "policy_definitions")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PolicyDefinition {

    /** Field không đặt tên "key": KEY là từ khóa của JPQL (hàm KEY()), dễ làm hỏng truy vấn sinh tự động. */
    @Id
    @Column(name = "key", length = 100)
    private String policyKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "value_type", nullable = false, length = 20)
    private PolicyValueType valueType;

    @Column(name = "description", nullable = false, length = 500)
    private String description;

    @Column(name = "owner_module", nullable = false, length = 50)
    private String ownerModule;

    @Column(name = "min_value")
    private BigDecimal minValue;

    @Column(name = "max_value")
    private BigDecimal maxValue;

    @Column(name = "office_overridable", nullable = false)
    private boolean officeOverridable;
}
