package com.hrmworkforce.backend.modules.policy.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.util.UUID;

/** Giá trị của một khóa chính sách từ ngày validFrom. officeId null = toàn công ty. */
@Getter
@Setter
@Entity
@Table(name = "policy_values")
public class PolicyValue extends BaseEntity {

    @Column(name = "policy_key", nullable = false, length = 100)
    private String policyKey;

    @Column(name = "office_id")
    private UUID officeId;

    @Column(name = "value", nullable = false, length = 500)
    private String value;

    @Column(name = "valid_from", nullable = false)
    private LocalDate validFrom;
}
