package com.hrmworkforce.backend.modules.user.repository;

import com.hrmworkforce.backend.modules.user.dto.ActiveAccount;
import com.hrmworkforce.backend.modules.user.dto.UserName;
import com.hrmworkforce.backend.modules.user.entity.User;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID>, JpaSpecificationExecutor<User> {

    /** Số user đang giữ role (dùng để chặn xóa role đang được dùng). */
    long countByRoles_Code(String roleCode);

    /** Số user theo từng role: mỗi phần tử là [roleCode, count]. */
    @Query("select r.code, count(u) from User u join u.roles r group by r.code")
    List<Object[]> countUsersGroupByRoleCode();

    /**
     * Tham số email PHẢI được chuẩn hóa chữ thường trước (EmailUtils.normalize): citext so với tham số varchar
     * vẫn phân biệt hoa thường. citext chỉ đảm bảo UNIQUE không phân biệt hoa thường.
     */
    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    Optional<User> findByEmployeeId(UUID employeeId);

    /** Mọi trạng thái: hồ sơ hiện "đã có tài khoản" kể cả khi tài khoản đang khóa. */
    List<User> findByEmployeeIdIn(Collection<UUID> employeeIds);

    Optional<User> findByGoogleSub(String googleSub);

    @Query("""
            select new com.hrmworkforce.backend.modules.user.dto.ActiveAccount(u.id, u.employeeId) from User u
            where u.employeeId in :employeeIds and u.status = com.hrmworkforce.backend.modules.user.enums.UserStatus.ACTIVE
            """)
    List<ActiveAccount> findActiveAccountsByEmployeeIds(@Param("employeeIds") Collection<UUID> employeeIds);

    @Query("""
            select new com.hrmworkforce.backend.modules.user.dto.ActiveAccount(u.id, u.employeeId)
            from User u join u.roles r
            where r.code = :roleCode and u.status = com.hrmworkforce.backend.modules.user.enums.UserStatus.ACTIVE
            order by u.id
            """)
    List<ActiveAccount> findActiveAccountsByRole(@Param("roleCode") String roleCode);

    /** Mọi trạng thái (kể cả đã khóa): tên người cũ trong lịch sử vẫn phải hiện được. */
    @Query("select new com.hrmworkforce.backend.modules.user.dto.UserName(u.id, u.displayName) from User u where u.id in :ids")
    List<UserName> findNamesByIds(@Param("ids") Collection<UUID> ids);

    /** Load user kèm roles và permissions trong một query (tránh N+1) để dựng authorities. */
    @EntityGraph(attributePaths = {"roles", "roles.permissions"})
    Optional<User> findWithAuthoritiesByEmail(String email);

    @EntityGraph(attributePaths = {"roles", "roles.permissions"})
    Optional<User> findWithAuthoritiesById(UUID id);

    @EntityGraph(attributePaths = "roles")
    Optional<User> findWithRolesByEmail(String email);

    @EntityGraph(attributePaths = "roles")
    Optional<User> findWithRolesById(UUID id);

    /**
     * Cập nhật trường kỹ thuật bằng câu UPDATE riêng: không tăng @Version của user,
     * tránh OptimisticLockException khi Admin đang sửa tài khoản cùng lúc.
     */
    @Modifying(flushAutomatically = true)
    @Query("update User u set u.lastLoginAt = :lastLoginAt where u.id = :id")
    int updateLastLoginAt(@Param("id") UUID id, @Param("lastLoginAt") Instant lastLoginAt);

    /**
     * PENDING → ACTIVE kèm mật khẩu. Điều kiện status = PENDING trong câu UPDATE: hai request kích hoạt
     * song song thì chỉ một request cập nhật được (trả 1), request kia trả 0.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update User u set u.status = com.hrmworkforce.backend.modules.user.enums.UserStatus.ACTIVE,
                u.passwordHash = :passwordHash, u.emailVerifiedAt = :now, u.passwordChangedAt = :now,
                u.updatedAt = :now, u.version = u.version + 1
            where u.id = :id and u.status = com.hrmworkforce.backend.modules.user.enums.UserStatus.PENDING
            """)
    int activatePending(@Param("id") UUID id, @Param("passwordHash") String passwordHash, @Param("now") Instant now);

    @EntityGraph(attributePaths = "roles")
    Optional<User> findWithRolesByGoogleSub(String googleSub);

    /** Liên kết Google cho tài khoản chưa liên kết (điều kiện google_sub IS NULL chống ghi đè). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update User u set u.googleSub = :googleSub, u.version = u.version + 1
            where u.id = :id and u.googleSub is null
            """)
    int linkGoogleSub(@Param("id") UUID id, @Param("googleSub") String googleSub);

    /** PENDING → ACTIVE qua Google: email đã được Google xác minh, liên kết google_sub, chưa có mật khẩu. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update User u set u.status = com.hrmworkforce.backend.modules.user.enums.UserStatus.ACTIVE,
                u.googleSub = :googleSub, u.emailVerifiedAt = :now, u.updatedAt = :now, u.version = u.version + 1
            where u.id = :id and u.status = com.hrmworkforce.backend.modules.user.enums.UserStatus.PENDING
            """)
    int activatePendingWithGoogle(@Param("id") UUID id, @Param("googleSub") String googleSub,
                                  @Param("now") Instant now);

    /** Đổi / đặt lại mật khẩu (khác updatePasswordHash: cập nhật password_changed_at). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update User u set u.passwordHash = :passwordHash, u.passwordChangedAt = :now,
                u.updatedAt = :now, u.version = u.version + 1
            where u.id = :id
            """)
    int updatePassword(@Param("id") UUID id, @Param("passwordHash") String passwordHash, @Param("now") Instant now);

    /** Chỉ dùng khi nâng cấp thuật toán băm lúc đăng nhập (không phải đổi mật khẩu). */
    @Modifying(flushAutomatically = true)
    @Query("update User u set u.passwordHash = :passwordHash where u.id = :id")
    int updatePasswordHash(@Param("id") UUID id, @Param("passwordHash") String passwordHash);
}
