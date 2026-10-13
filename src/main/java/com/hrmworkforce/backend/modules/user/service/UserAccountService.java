package com.hrmworkforce.backend.modules.user.service;

import com.hrmworkforce.backend.common.util.EmailUtils;
import com.hrmworkforce.backend.modules.user.dto.UserAccount;
import com.hrmworkforce.backend.modules.user.entity.User;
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
        return userRepository.findWithRolesByEmail(EmailUtils.normalize(email)).map(this::toAccount);
    }

    @Transactional(readOnly = true)
    public Optional<UserAccount> findById(UUID id) {
        return userRepository.findWithRolesById(id).map(this::toAccount);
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

    private UserAccount toAccount(User user) {
        return new UserAccount(
                user.getId(),
                user.getEmail(),
                user.getDisplayName(),
                user.getPasswordHash(),
                user.getStatus(),
                userMapper.toRoleCodes(user.getRoles()));
    }
}
