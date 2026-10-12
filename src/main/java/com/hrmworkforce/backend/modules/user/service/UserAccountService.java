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
                userMapper.toRoleCodes(user.getRoles()),
                user.getTokenVersion());
    }
}
