package com.hrmworkforce.backend.modules.project.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "work_team_members")
public class WorkTeamMember extends BaseEntity {

    @Column(name = "work_team_id", nullable = false, updatable = false)
    private UUID workTeamId;

    @Column(name = "employee_id", nullable = false, updatable = false)
    private UUID employeeId;
}
