package com.hrmworkforce.backend.modules.worklog.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.worklog.enums.WorklogOtState;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "worklogs")
public class Worklog extends BaseEntity {

    @Column(name = "work_item_id", nullable = false, updatable = false)
    private UUID taskId;

    @Column(name = "project_id", nullable = false, updatable = false)
    private UUID projectId;

    @Column(name = "employee_id", nullable = false, updatable = false)
    private UUID employeeId;

    @Column(name = "work_date", nullable = false)
    private LocalDate workDate;

    @Column(name = "minutes", nullable = false)
    private int minutes;

    @Column(name = "note", length = 500)
    private String note;

    // Chừa cho nộp tuần (3.15). Hiện luôn là DRAFT.
    @Column(name = "status", nullable = false, length = 10)
    private String status = "DRAFT";

    // Tính lại theo cả ngày của người đó (WorklogService.recomputeDay), không nhập từ client.
    @Enumerated(EnumType.STRING)
    @Column(name = "ot_state", nullable = false, length = 5)
    private WorklogOtState otState = WorklogOtState.NONE;

    @Column(name = "over_cap_minutes", nullable = false)
    private int overCapMinutes;
}
