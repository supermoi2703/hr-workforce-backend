package com.hrmworkforce.backend.modules.attendance.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.attendance.enums.PunchSource;
import com.hrmworkforce.backend.modules.face.enums.MatchLevel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/*
 Một lần chấm công (quét mặt). Chỉ ghi thêm, không sửa. Không có cột vào/ra: check-in là lần đầu trong ngày,
 check-out là lần cuối (docs/06 B1). Sửa công sai làm bằng đơn giải trình / HR sửa công (2.6), không sửa dòng này.
 */
@Getter
@Setter
@Entity
@Table(name = "attendance_punches")
public class AttendancePunch extends BaseEntity {

    @Column(name = "employee_id", nullable = false)
    private UUID employeeId;

    @Column(name = "office_id")
    private UUID officeId;

    // Ngày theo giờ địa phương của văn phòng (không phải ngày UTC).
    @Column(name = "work_date", nullable = false)
    private LocalDate workDate;

    @Column(name = "punched_at", nullable = false)
    private Instant punchedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 20)
    private PunchSource source;

    @Column(name = "match_score", precision = 5, scale = 4)
    private BigDecimal matchScore;

    @Enumerated(EnumType.STRING)
    @Column(name = "match_level", length = 10)
    private MatchLevel matchLevel;

    // Khớp vừa, người chấm đã bấm "Đúng là tôi" trên kiosk.
    @Column(name = "user_confirmed", nullable = false)
    private boolean userConfirmed;

    @Column(name = "photo_file_id")
    private UUID photoFileId;

    @Column(name = "client_ip", length = 45)
    private String clientIp;

    @Column(name = "kiosk_device_id")
    private UUID kioskDeviceId;

    @Column(name = "outside_network", nullable = false)
    private boolean outsideNetwork;

    // Tài khoản chấm cá nhân; kiosk thiết bị ghi kiosk_device_id.
    @Column(name = "recorded_by")
    private UUID recordedBy;
}
