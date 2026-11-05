package com.hrmworkforce.backend.support;

import com.hrmworkforce.backend.common.util.EmailUtils;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Tạo user cho integration test. Dùng trong test có @Transactional để tự rollback.
 */
@Component
@RequiredArgsConstructor
public class TestUserFactory {

    public static final String DEFAULT_PASSWORD = "Password123";

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;

    public User create(String email, UserStatus status, String roleCode) {
        return create(email, DEFAULT_PASSWORD, status, roleCode);
    }

    /**
     * HR toàn công ty (HR + HR_COMPANY, phạm vi ALL), không có hồ sơ. Dùng cho test luật quản trị tài khoản không liên
     * quan phạm vi: từ 1.4 HR văn phòng chỉ thấy tài khoản gắn hồ sơ trong văn phòng mình.
     */
    public User createCompanyHr(String email) {
        User user = create(email, UserStatus.ACTIVE, "HR");
        user.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        return userRepository.saveAndFlush(user);
    }

    /** rawPassword = null → user chưa có mật khẩu (ví dụ chỉ đăng nhập Google). */
    public User create(String email, String rawPassword, UserStatus status, String roleCode) {
        User user = new User();
        user.setEmail(EmailUtils.normalize(email));
        user.setDisplayName("Test " + email);
        user.setStatus(status);
        user.setPasswordHash(rawPassword == null ? null : passwordEncoder.encode(rawPassword));
        user.addRole(roleRepository.findByCode(roleCode).orElseThrow());
        return userRepository.saveAndFlush(user);
    }
}
