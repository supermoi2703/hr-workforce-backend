package com.hrmworkforce.backend.modules.user.service;

import com.hrmworkforce.backend.common.util.EmailUtils;
import com.hrmworkforce.backend.modules.user.dto.UserAccount;
import com.hrmworkforce.backend.modules.user.mapper.UserMapper;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * API nội bộ của module user dành cho module auth (module khác không gọi UserRepository trực tiếp).
 */
@Service
@RequiredArgsConstructor
public class UserAccountService {

    private final UserRepository userRepository;
    private final UserMapper userMapper;

    @Transactional(readOnly = true)
    public Optional<UserAccount> findByEmail(String email) {
        return userRepository.findWithRolesByEmail(EmailUtils.normalize(email)).map(userMapper::toAccount);
    }

    @Transactional(readOnly = true)
    public Optional<UserAccount> findById(UUID id) {
        return userRepository.findWithRolesById(id).map(userMapper::toAccount);
    }

    /** Tìm theo "sub" của Google (định danh không đổi, khác với email có thể đổi). */
    @Transactional(readOnly = true)
    public Optional<UserAccount> findByGoogleSub(String googleSub) {
        return userRepository.findWithRolesByGoogleSub(googleSub).map(userMapper::toAccount);
    }

    /** Liên kết tài khoản ACTIVE với Google (chỉ khi chưa liên kết). @return true nếu cập nhật được. */
    @Transactional
    public boolean linkGoogle(UUID id, String googleSub) {
        return userRepository.linkGoogleSub(id, googleSub) == 1;
    }

    /**
     * Tài khoản PENDING đăng nhập Google → ACTIVE (Google đã xác minh chủ email), liên kết google_sub.
     * Chưa có mật khẩu; muốn có thì dùng "quên mật khẩu".
     *
     * @return true nếu kích hoạt được; false nếu tài khoản không còn PENDING
     */
    @Transactional
    public boolean activateWithGoogle(UUID id, String googleSub, Instant now) {
        return userRepository.activatePendingWithGoogle(id, googleSub, now) == 1;
    }

    @Transactional
    public void recordLogin(UUID id, Instant at) {
        userRepository.updateLastLoginAt(id, at);
    }

    /**
     * Kích hoạt tài khoản PENDING với mật khẩu (đã băm) do nhân viên tự đặt.
     *
     * @return true nếu kích hoạt thành công; false nếu tài khoản không còn PENDING (đã kích hoạt / bị khóa)
     */
    @Transactional
    public boolean activate(UUID id, String passwordHash, Instant now) {
        return userRepository.activatePending(id, passwordHash, now) == 1;
    }

    /** Đổi / đặt lại mật khẩu (hash đã băm), cập nhật password_changed_at. */
    @Transactional
    public void changePassword(UUID id, String passwordHash, Instant now) {
        userRepository.updatePassword(id, passwordHash, now);
    }

    /** Lưu hash mới khi thuật toán băm cũ cần nâng cấp (DelegatingPasswordEncoder.upgradeEncoding). */
    @Transactional
    public void upgradePasswordHash(UUID id, String newHash) {
        userRepository.updatePasswordHash(id, newHash);
    }
}
