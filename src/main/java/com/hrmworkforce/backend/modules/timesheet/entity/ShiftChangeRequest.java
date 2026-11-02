package com.hrmworkforce.backend.modules.timesheet.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.timesheet.enums.ShiftChangeStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcType;
import org.hibernate.type.descriptor.jdbc.LocalTimeJdbcType;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

/*
 Đơn đăng ký giờ làm riêng (yêu cầu duyệt SHIFT_CHANGE). startTime null = quay về giờ của văn phòng.
 Ngày hiệu lực chỉ biết khi duyệt: ngày hôm sau ngày duyệt (docs/policies/flexible-hours.md mục 3).
 */
@Getter
@Setter
@Entity
@Table(name = "shift_change_requests")
public class ShiftChangeRequest extends BaseEntity {

    @Column(name = "employee_id", nullable = false)
    private UUID employeeId;

    // Giờ trong ngày đọc/ghi thẳng, không đổi múi giờ (hibernate.jdbc.time_zone = UTC sẽ làm lệch 7 tiếng).
    @JdbcType(LocalTimeJdbcType.class)
    @Column(name = "start_time")
    private LocalTime startTime;

    @Column(name = "reason", length = 500)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ShiftChangeStatus status;

    @Column(name = "effective_from")
    private LocalDate effectiveFrom;

    @Column(name = "decided_at")
    private Instant decidedAt;
}
