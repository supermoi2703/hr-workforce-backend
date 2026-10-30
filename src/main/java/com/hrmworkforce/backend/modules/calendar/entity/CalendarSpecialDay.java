package com.hrmworkforce.backend.modules.calendar.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.calendar.enums.SpecialDayKind;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.util.UUID;

/*
 Ngày lễ / nghỉ bù / làm bù. officeId null = áp dụng mọi văn phòng; dòng của một văn phòng đè dòng chung cùng ngày.
 */
@Getter
@Setter
@Entity
@Table(name = "calendar_special_days")
public class CalendarSpecialDay extends BaseEntity {

    @Column(name = "office_id")
    private UUID officeId;

    @Column(name = "day", nullable = false)
    private LocalDate day;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 20)
    private SpecialDayKind kind;

    @Column(name = "name", nullable = false, length = 100)
    private String name;
}
