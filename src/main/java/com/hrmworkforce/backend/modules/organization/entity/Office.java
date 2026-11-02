package com.hrmworkforce.backend.modules.organization.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.organization.enums.MinWageRegion;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * Văn phòng: trục địa điểm, độc lập với phòng ban → team (một team có thể có người ở nhiều văn phòng).
 */
@Getter
@Setter
@Entity
@Table(name = "offices")
public class Office extends BaseEntity {

    @Column(name = "code", nullable = false, unique = true, length = 20)
    private String code;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Column(name = "city", length = 100)
    private String city;

    @Column(name = "address", length = 500)
    private String address;

    /** IANA id, ví dụ Asia/Ho_Chi_Minh. */
    @Column(name = "timezone", nullable = false, length = 50)
    private String timezone;

    @Enumerated(EnumType.STRING)
    @Column(name = "min_wage_region", length = 3)
    private MinWageRegion minWageRegion;

    /** false = ngừng dùng (không xóa). */
    @Column(name = "active", nullable = false)
    private boolean active = true;
}
