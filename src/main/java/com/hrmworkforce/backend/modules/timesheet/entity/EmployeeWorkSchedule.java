package com.hrmworkforce.backend.modules.timesheet.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcType;
import org.hibernate.type.descriptor.jdbc.LocalTimeJdbcType;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

/*
 Giờ làm riêng đã duyệt của một nhân viên, áp dụng trong [effectiveFrom, effectiveTo). Đổi giờ thì không sửa dòng cũ
 mà đóng nó (effectiveTo) rồi thêm dòng mới, để bảng công tháng cũ vẫn tính theo giờ cũ.
 */
@Getter
@Setter
@Entity
@Table(name = "employee_work_schedules")
public class EmployeeWorkSchedule extends BaseEntity {

    @Column(name = "employee_id", nullable = false)
    private UUID employeeId;

    // Văn phòng lúc duyệt. Nhân viên chuyển văn phòng thì dòng này không còn áp dụng.
    @Column(name = "office_id")
    private UUID officeId;

    // Giờ trong ngày đọc/ghi thẳng, không đổi múi giờ (hibernate.jdbc.time_zone = UTC sẽ làm lệch 7 tiếng).
    @JdbcType(LocalTimeJdbcType.class)
    @Column(name = "start_time", nullable = false)
    private LocalTime startTime;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Column(name = "request_id")
    private UUID requestId;

    public boolean covers(LocalDate day) {
        return !day.isBefore(effectiveFrom) && (effectiveTo == null || day.isBefore(effectiveTo));
    }
}
