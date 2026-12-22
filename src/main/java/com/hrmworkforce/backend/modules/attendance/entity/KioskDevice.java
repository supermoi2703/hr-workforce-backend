package com.hrmworkforce.backend.modules.attendance.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "kiosk_devices")
public class KioskDevice extends BaseEntity {

    public enum Status {
        UNPAIRED, ACTIVE, REVOKED
    }

    @Column(name = "office_id", nullable = false, updatable = false)
    private UUID officeId;

    @Column(nullable = false, length = 100)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status;

    @Column(name = "pairing_code_hash", length = 64)
    private String pairingCodeHash;

    @Column(name = "pairing_code_expires_at")
    private Instant pairingCodeExpiresAt;

    @Column(name = "token_hash", length = 64)
    private String tokenHash;

    // Có giá trị = đã xóa khỏi danh sách quản lý (chỉ thiết bị đã thu hồi); dòng giữ lại vì lượt chấm công cũ tham chiếu.
    @Column(name = "deleted_at")
    private Instant deletedAt;
}
