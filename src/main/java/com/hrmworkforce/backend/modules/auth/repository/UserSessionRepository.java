package com.hrmworkforce.backend.modules.auth.repository;

import com.hrmworkforce.backend.modules.auth.entity.UserSession;
import com.hrmworkforce.backend.modules.auth.enums.SessionRevokeReason;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserSessionRepository extends JpaRepository<UserSession, UUID> {

    Optional<UserSession> findByTokenHash(String tokenHash);

    /**
     * SELECT ... FOR UPDATE: hai request refresh cùng lúc với cùng token sẽ chạy tuần tự,
     * tránh tạo ra hai token con.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from UserSession s where s.tokenHash = :tokenHash")
    Optional<UserSession> findForUpdateByTokenHash(@Param("tokenHash") String tokenHash);

    /** Phiên đang hoạt động của user, cũ nhất trước (dùng để áp giới hạn số phiên). */
    List<UserSession> findByUserIdAndRevokedAtIsNullAndExpiresAtAfterOrderByCreatedAtAsc(UUID userId, Instant now);

    List<UserSession> findByFamilyId(UUID familyId);

    List<UserSession> findByUserId(UUID userId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update UserSession s set s.revokedAt = :now, s.revokedReason = :reason
            where s.familyId = :familyId and s.revokedAt is null
            """)
    int revokeFamily(@Param("familyId") UUID familyId, @Param("now") Instant now,
                     @Param("reason") SessionRevokeReason reason);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update UserSession s set s.revokedAt = :now, s.revokedReason = :reason
            where s.userId = :userId and s.revokedAt is null
            """)
    int revokeAllActiveByUserId(@Param("userId") UUID userId, @Param("now") Instant now,
                                @Param("reason") SessionRevokeReason reason);

    /** Thu hồi mọi phiên còn hiệu lực của user TRỪ một họ phiên (phiên hiện tại khi đổi mật khẩu). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update UserSession s set s.revokedAt = :now, s.revokedReason = :reason
            where s.userId = :userId and s.familyId <> :keepFamilyId and s.revokedAt is null
            """)
    int revokeAllActiveByUserIdExceptFamily(@Param("userId") UUID userId, @Param("keepFamilyId") UUID keepFamilyId,
                                            @Param("now") Instant now, @Param("reason") SessionRevokeReason reason);

    /** Job dọn dẹp: xóa phiên đã hết hạn hoặc bị thu hồi trước mốc cutoff. */
    @Modifying(clearAutomatically = true)
    @Query("delete from UserSession s where s.expiresAt < :cutoff or s.revokedAt < :cutoff")
    int deleteExpiredOrRevokedBefore(@Param("cutoff") Instant cutoff);
}
