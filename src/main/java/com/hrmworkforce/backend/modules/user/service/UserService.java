package com.hrmworkforce.backend.modules.user.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.user.dto.response.UserResponse;
import com.hrmworkforce.backend.modules.user.mapper.UserMapper;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;
    private final UserMapper userMapper;

    @Transactional(readOnly = true)
    public UserResponse getById(UUID id) {
        return userRepository.findWithAuthoritiesById(id)
                // Chỉ dùng cho /api/auth/me, không trả ảnh: frontend lấy ảnh của mình qua /api/employees/me/avatar
                .map(user -> userMapper.toResponse(user, null))
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "User not found"));
    }
}
