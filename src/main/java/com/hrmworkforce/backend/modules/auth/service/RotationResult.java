package com.hrmworkforce.backend.modules.auth.service;

import java.util.UUID;

/**
 * Kết quả xoay vòng refresh token. SessionService trả kết quả thay vì ném exception để
 * các thay đổi (ví dụ thu hồi cả họ phiên khi phát hiện reuse) không bị rollback.
 */
public record RotationResult(Status status, UUID userId, UUID familyId, String newRawToken) {

    public enum Status {
        OK,
        NOT_FOUND,
        EXPIRED,
        /** Đã bị thu hồi vì lý do khác ROTATED (logout, giới hạn phiên...). */
        REVOKED,
        /** Vừa bị xoay vòng trong thời gian ân hạn (thường do nhiều tab cùng refresh). */
        ROTATED_WITHIN_GRACE,
        /** Token đã xoay vòng bị dùng lại sau thời gian ân hạn → đã thu hồi cả họ phiên. */
        REUSE_DETECTED
    }

    static RotationResult ok(UUID userId, UUID familyId, String newRawToken) {
        return new RotationResult(Status.OK, userId, familyId, newRawToken);
    }

    static RotationResult of(Status status, UUID userId, UUID familyId) {
        return new RotationResult(status, userId, familyId, null);
    }

    static RotationResult notFound() {
        return new RotationResult(Status.NOT_FOUND, null, null, null);
    }
}
