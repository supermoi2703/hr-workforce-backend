package com.hrmworkforce.backend.modules.user.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Tài khoản đăng nhập. Tách khỏi hồ sơ nhân sự (employees), liên kết 1-1 tùy chọn qua employeeId.
 */
@Getter
@Setter
@Entity
@Table(name = "users")
public class User extends BaseEntity {

    /** citext: so sánh không phân biệt hoa thường; columnDefinition để ddl-auto=validate chấp nhận. */
    @Column(name = "email", nullable = false, unique = true, columnDefinition = "citext")
    private String email;

    /** Dạng {bcrypt}$2a$...; null khi chưa đặt mật khẩu. */
    @Column(name = "password_hash")
    private String passwordHash;

    @Column(name = "google_sub", unique = true)
    private String googleSub;

    @Column(name = "display_name", nullable = false, length = 150)
    private String displayName;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private UserStatus status = UserStatus.PENDING;

    @Column(name = "employee_id", unique = true)
    private UUID employeeId;

    /** Tăng lên để vô hiệu hóa ngay mọi access token đã phát (khóa tài khoản, đổi role...). */
    @Column(name = "token_version", nullable = false)
    private int tokenVersion;

    @Column(name = "failed_login_count", nullable = false)
    private int failedLoginCount;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "password_changed_at")
    private Instant passwordChangedAt;

    @Column(name = "email_verified_at")
    private Instant emailVerifiedAt;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(
            name = "user_roles",
            joinColumns = @JoinColumn(name = "user_id"),
            inverseJoinColumns = @JoinColumn(name = "role_id"))
    private Set<Role> roles = new HashSet<>();

    public void addRole(Role role) {
        roles.add(role);
    }
}
