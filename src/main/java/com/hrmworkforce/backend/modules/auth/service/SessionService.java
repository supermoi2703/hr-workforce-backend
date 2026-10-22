package com.hrmworkforce.backend.modules.auth.service;

import com.hrmworkforce.backend.modules.auth.entity.UserSession;
import com.hrmworkforce.backend.modules.auth.enums.SessionRevokeReason;
import com.hrmworkforce.backend.modules.auth.repository.UserSessionRepository;
import com.hrmworkforce.backend.modules.auth.security.AuthProperties;
import com.hrmworkforce.backend.modules.auth.security.RefreshTokenCodec;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Quản lý phiên đăng nhập (refresh token): tạo, xoay vòng, thu hồi.
 * <p>
 * QUY TẮC: service này KHÔNG ném BusinessException. Nếu một method @Transactional bên trong ném exception,
 * Spring đánh dấu cả transaction rollback-only → thao tác thu hồi họ phiên sẽ bị mất.
 * Thay vào đó trả {@link RotationResult} để AuthService quyết định lỗi trả về.
 */
@Service
@RequiredArgsConstructor
public class SessionService {

    private static final int MAX_IP_LENGTH = 45;
    private static final int MAX_USER_AGENT_LENGTH = 512;

    private final UserSessionRepository sessionRepository;
    private final RefreshTokenCodec tokenCodec;
    private final AuthProperties authProperties;
    private final Clock clock;

    /**
     * Tạo phiên mới (một lần đăng nhập) với family mới. Nếu đã đủ số phiên tối đa,
     * thu hồi các phiên cũ nhất. Trả refresh token gốc.
     */
    @Transactional
    public String create(UUID userId, String ipAddress, String userAgent) {
        Instant now = clock.instant();
        enforceSessionLimit(userId, now);

        String rawToken = tokenCodec.generate();
        sessionRepository.save(newSession(userId, UUID.randomUUID(), rawToken, ipAddress, userAgent, now));
        return rawToken;
    }

    /**
     * Xoay vòng refresh token: thu hồi token cũ (ROTATED), cấp token mới cùng family, gia hạn trượt.
     * Dòng session bị khóa (SELECT ... FOR UPDATE) trong suốt quá trình.
     */
    @Transactional
    public RotationResult rotate(String rawToken, String ipAddress, String userAgent) {
        Instant now = clock.instant();
        Optional<UserSession> found = sessionRepository.findForUpdateByTokenHash(tokenCodec.hash(rawToken));
        if (found.isEmpty()) {
            return RotationResult.notFound();
        }

        UserSession session = found.get();
        if (session.getRevokedAt() != null) {
            return handleRevoked(session, now);
        }
        if (!session.getExpiresAt().isAfter(now)) {
            return RotationResult.of(RotationResult.Status.EXPIRED, session.getUserId(), session.getFamilyId());
        }

        revoke(session, now, SessionRevokeReason.ROTATED);
        session.setLastUsedAt(now);

        String newRawToken = tokenCodec.generate();
        sessionRepository.save(newSession(session.getUserId(), session.getFamilyId(), newRawToken,
                ipAddress, userAgent, now));
        return RotationResult.ok(session.getUserId(), session.getFamilyId(), newRawToken);
    }

    /** Thu hồi phiên ứng với token (nếu còn hiệu lực). @return userId của phiên bị thu hồi; rỗng nếu không có */
    @Transactional
    public Optional<UUID> revokeByToken(String rawToken, SessionRevokeReason reason) {
        Instant now = clock.instant();
        return sessionRepository.findForUpdateByTokenHash(tokenCodec.hash(rawToken))
                .filter(session -> session.isActive(now))
                .map(session -> {
                    revoke(session, now, reason);
                    return session.getUserId();
                });
    }

    /** Phiên đang hoạt động (mỗi họ phiên / thiết bị có đúng 1 dòng chưa thu hồi), mới dùng gần nhất trước. */
    @Transactional(readOnly = true)
    public List<UserSession> listActive(UUID userId) {
        List<UserSession> active = sessionRepository
                .findByUserIdAndRevokedAtIsNullAndExpiresAtAfterOrderByCreatedAtAsc(userId, clock.instant());
        return active.reversed();
    }

    /**
     * Thu hồi một phiên (cả họ phiên) của chính user. Trả false nếu phiên không thuộc user hoặc đã hết hiệu lực.
     */
    @Transactional
    public boolean revokeOwnSession(UUID userId, UUID sessionId, SessionRevokeReason reason) {
        Instant now = clock.instant();
        return sessionRepository.findById(sessionId)
                .filter(session -> session.getUserId().equals(userId) && session.isActive(now))
                .map(session -> {
                    sessionRepository.revokeFamily(session.getFamilyId(), now, reason);
                    return true;
                })
                .orElse(false);
    }

    /**
     * Họ phiên (family) của phiên ứng với refresh token, chỉ khi phiên đó thuộc user và còn hiệu lực.
     * Dùng để giữ lại phiên hiện tại khi đổi mật khẩu.
     */
    @Transactional(readOnly = true)
    public Optional<UUID> findActiveFamilyId(UUID userId, String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        return sessionRepository.findByTokenHash(tokenCodec.hash(rawToken))
                .filter(session -> session.getUserId().equals(userId) && session.isActive(now))
                .map(UserSession::getFamilyId);
    }

    /** Thu hồi mọi phiên của user trừ một họ phiên. */
    @Transactional
    public int revokeAllExceptFamily(UUID userId, UUID keepFamilyId, SessionRevokeReason reason) {
        return sessionRepository.revokeAllActiveByUserIdExceptFamily(userId, keepFamilyId, clock.instant(), reason);
    }

    /** Hash của refresh token (để so phiên "current"). */
    public String hashToken(String rawToken) {
        return tokenCodec.hash(rawToken);
    }

    @Transactional
    public int revokeFamily(UUID familyId, SessionRevokeReason reason) {
        return sessionRepository.revokeFamily(familyId, clock.instant(), reason);
    }

    @Transactional
    public int revokeAllForUser(UUID userId, SessionRevokeReason reason) {
        return sessionRepository.revokeAllActiveByUserId(userId, clock.instant(), reason);
    }

    private RotationResult handleRevoked(UserSession session, Instant now) {
        if (session.getRevokedReason() != SessionRevokeReason.ROTATED) {
            return RotationResult.of(RotationResult.Status.REVOKED, session.getUserId(), session.getFamilyId());
        }
        Instant graceDeadline = session.getRevokedAt().plus(authProperties.refreshReuseGrace());
        if (!now.isAfter(graceDeadline)) {
            return RotationResult.of(RotationResult.Status.ROTATED_WITHIN_GRACE,
                    session.getUserId(), session.getFamilyId());
        }
        sessionRepository.revokeFamily(session.getFamilyId(), now, SessionRevokeReason.REUSE_DETECTED);
        return RotationResult.of(RotationResult.Status.REUSE_DETECTED, session.getUserId(), session.getFamilyId());
    }

    /** Giữ tối đa (max - 1) phiên cũ để còn chỗ cho phiên sắp tạo. */
    private void enforceSessionLimit(UUID userId, Instant now) {
        List<UserSession> active = sessionRepository
                .findByUserIdAndRevokedAtIsNullAndExpiresAtAfterOrderByCreatedAtAsc(userId, now);
        int excess = active.size() - (authProperties.maxSessionsPerUser() - 1);
        for (int i = 0; i < excess; i++) {
            revoke(active.get(i), now, SessionRevokeReason.SESSION_LIMIT);
        }
    }

    private void revoke(UserSession session, Instant now, SessionRevokeReason reason) {
        session.setRevokedAt(now);
        session.setRevokedReason(reason);
    }

    private UserSession newSession(UUID userId, UUID familyId, String rawToken,
                                   String ipAddress, String userAgent, Instant now) {
        UserSession session = new UserSession();
        session.setUserId(userId);
        session.setFamilyId(familyId);
        session.setTokenHash(tokenCodec.hash(rawToken));
        session.setIpAddress(truncate(ipAddress, MAX_IP_LENGTH));
        session.setUserAgent(truncate(userAgent, MAX_USER_AGENT_LENGTH));
        session.setExpiresAt(now.plus(authProperties.refreshTokenTtl()));
        session.setLastUsedAt(now);
        return session;
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
