package com.hrmworkforce.backend.modules.kpi.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/*
 PM chấm 1-5 cho một người ở một dự án trong tháng (ot-kpi.md mục 2.2 c). Một dòng mỗi (kỳ, người, dự án); chấm lại
 thì sửa dòng đó (optimistic lock). Không tự chấm mình (CHECK ở DB).
 */
@Getter
@Setter
@Entity
@Table(name = "kpi_project_ratings")
public class KpiProjectRating extends BaseEntity {

    @Column(name = "period_id", nullable = false)
    private UUID periodId;

    @Column(name = "employee_id", nullable = false)
    private UUID employeeId;

    @Column(name = "project_id", nullable = false)
    private UUID projectId;

    @Column(name = "rater_employee_id", nullable = false)
    private UUID raterEmployeeId;

    @Column(name = "rating", nullable = false)
    private short rating;

    @Column(name = "note", length = 500)
    private String note;

    @Column(name = "rated_at", nullable = false)
    private Instant ratedAt;
}
