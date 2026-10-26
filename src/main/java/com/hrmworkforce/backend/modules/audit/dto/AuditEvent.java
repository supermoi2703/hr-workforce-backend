package com.hrmworkforce.backend.modules.audit.dto;

import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditOutcome;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import lombok.Getter;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Một sự kiện cần audit, dựng bằng builder:
 * <pre>
 * AuditEvent.of(AuditAction.USER_LOCKED).actor(actor).targetUser(id, email).meta("from", "ACTIVE")
 * </pre>
 * TUYỆT ĐỐI không đưa mật khẩu, OTP, token, hash vào {@link #meta}: bảng audit được Admin xem và giữ tới 1 năm.
 * IP / User-Agent do AuditService tự lấy từ request hiện tại.
 */
@Getter
public final class AuditEvent {

    private final AuditAction action;
    private AuditOutcome outcome = AuditOutcome.SUCCESS;
    private UUID actorId;
    private String actorEmail;
    private AuditTargetType targetType;
    private String targetId;
    private String targetLabel;
    private final Map<String, Object> metadata = new LinkedHashMap<>();

    private AuditEvent(AuditAction action) {
        this.action = action;
    }

    public static AuditEvent of(AuditAction action) {
        return new AuditEvent(action);
    }

    public AuditEvent failure() {
        this.outcome = AuditOutcome.FAILURE;
        return this;
    }

    public AuditEvent actor(AuthenticatedUser actor) {
        return actor == null ? this : actor(actor.userId(), actor.email());
    }

    public AuditEvent actor(UUID id, String email) {
        this.actorId = id;
        this.actorEmail = email;
        return this;
    }

    public AuditEvent targetUser(UUID id, String email) {
        this.targetType = AuditTargetType.USER;
        this.targetId = id == null ? null : id.toString();
        this.targetLabel = email;
        return this;
    }

    public AuditEvent targetRole(String code) {
        this.targetType = AuditTargetType.ROLE;
        this.targetId = code;
        this.targetLabel = code;
        return this;
    }

    /** Đối tượng bất kỳ (module mới thêm loại vào AuditTargetType). */
    public AuditEvent target(AuditTargetType type, String id, String label) {
        this.targetType = type;
        this.targetId = id;
        this.targetLabel = label;
        return this;
    }

    /** Người dùng tự thao tác trên tài khoản của mình (đăng nhập, đổi mật khẩu...): actor = target. */
    public AuditEvent self(UUID userId, String email) {
        return actor(userId, email).targetUser(userId, email);
    }

    /** Giá trị null bị bỏ qua. */
    public AuditEvent meta(String key, Object value) {
        if (value != null) {
            metadata.put(key, value);
        }
        return this;
    }

    public Map<String, Object> getMetadata() {
        return Collections.unmodifiableMap(metadata);
    }
}
