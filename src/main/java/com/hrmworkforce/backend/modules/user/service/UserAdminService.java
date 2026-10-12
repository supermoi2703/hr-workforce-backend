package com.hrmworkforce.backend.modules.user.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.dto.request.AssignRolesRequest;
import com.hrmworkforce.backend.modules.user.dto.request.UpdateUserRequest;
import com.hrmworkforce.backend.modules.user.dto.response.UserDetailResponse;
import com.hrmworkforce.backend.modules.user.dto.response.UserResponse;
import com.hrmworkforce.backend.modules.user.entity.Role;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.modules.user.event.UserAccessRevokedEvent;
import com.hrmworkforce.backend.modules.user.mapper.UserMapper;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import com.hrmworkforce.backend.modules.user.repository.UserSpecifications;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Quản trị tài khoản (Admin/HR). Quy tắc bảo vệ áp dụng cho mọi thao tác thay đổi:
 * <ol>
 *     <li>Không thao tác lên chính mình (khóa, vô hiệu hóa, đổi role) → CANNOT_MODIFY_SELF.</li>
 *     <li>Chỉ ADMIN mới thao tác được trên tài khoản có role ADMIN và gán/gỡ role ADMIN → ADMIN_ACCOUNT_PROTECTED.</li>
 * </ol>
 * Hai quy tắc này đảm bảo hệ thống luôn còn ít nhất 1 ADMIN ACTIVE: người thao tác luôn là ADMIN ACTIVE
 * và không thể tự khóa / tự hạ quyền.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserAdminService {

    private static final Set<UserStatus> DISABLEABLE =
            EnumSet.of(UserStatus.PENDING, UserStatus.ACTIVE, UserStatus.LOCKED);

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final UserMapper userMapper;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional(readOnly = true)
    public Page<UserResponse> search(String keyword, UserStatus status, String roleCode, Pageable pageable) {
        Specification<User> spec = Stream.of(
                        UserSpecifications.keyword(keyword),
                        UserSpecifications.status(status),
                        UserSpecifications.hasRole(roleCode))
                .filter(Objects::nonNull)
                .reduce((root, query, cb) -> cb.conjunction(), Specification::and);
        return userRepository.findAll(spec, pageable).map(userMapper::toResponse);
    }

    @Transactional(readOnly = true)
    public UserDetailResponse getDetail(UUID userId) {
        return userMapper.toDetail(loadUser(userId));
    }

    @Transactional
    public UserDetailResponse updateProfile(AuthenticatedUser actor, UUID userId, UpdateUserRequest request) {
        User user = loadUser(userId);
        ensureCanManageAdmin(actor, user);
        user.setDisplayName(request.displayName().trim());
        return userMapper.toDetail(userRepository.save(user));
    }

    @Transactional
    public UserDetailResponse lock(AuthenticatedUser actor, UUID userId) {
        return changeStatus(actor, userId, Set.of(UserStatus.ACTIVE), UserStatus.LOCKED, true);
    }

    @Transactional
    public UserDetailResponse unlock(AuthenticatedUser actor, UUID userId) {
        return changeStatus(actor, userId, Set.of(UserStatus.LOCKED), UserStatus.ACTIVE, false);
    }

    @Transactional
    public UserDetailResponse disable(AuthenticatedUser actor, UUID userId) {
        return changeStatus(actor, userId, DISABLEABLE, UserStatus.DISABLED, true);
    }

    /** Chỉ ADMIN được gọi (kiểm tra ở controller bằng @PreAuthorize). */
    @Transactional
    public UserDetailResponse enable(AuthenticatedUser actor, UUID userId) {
        return changeStatus(actor, userId, Set.of(UserStatus.DISABLED), UserStatus.ACTIVE, false);
    }

    /** Thay toàn bộ danh sách role của user. */
    @Transactional
    public UserDetailResponse assignRoles(AuthenticatedUser actor, UUID userId, AssignRolesRequest request) {
        User user = loadUser(userId);
        ensureNotSelf(actor, user);

        Set<String> requested = request.roleCodes().stream().map(String::trim).collect(Collectors.toSet());
        boolean touchesAdminRole = requested.contains(RoleCodes.ADMIN) || user.hasRole(RoleCodes.ADMIN);
        if (touchesAdminRole && !actor.hasRole(RoleCodes.ADMIN)) {
            throw new BusinessException(ErrorCode.ADMIN_ACCOUNT_PROTECTED);
        }

        List<Role> roles = roleRepository.findAllByCodeIn(requested);
        if (roles.size() != requested.size()) {
            Set<String> found = roles.stream().map(Role::getCode).collect(Collectors.toSet());
            Set<String> missing = new TreeSet<>(requested);
            missing.removeAll(found);
            throw new BusinessException(ErrorCode.ROLE_NOT_FOUND, "Role does not exist: " + String.join(", ", missing));
        }

        user.setRoles(new HashSet<>(roles));
        log.info("User {} changed roles of user {} to {}", actor.userId(), userId, new TreeSet<>(requested));
        return userMapper.toDetail(userRepository.save(user));
    }

    /**
     * Kiểm tra actor có được thao tác "mạnh" (khóa, buộc đăng xuất...) lên user không.
     * Dùng chung cho API quản trị phiên ở module auth.
     */
    @Transactional(readOnly = true)
    public void ensureCanManage(AuthenticatedUser actor, UUID userId) {
        User user = loadUser(userId);
        ensureNotSelf(actor, user);
        ensureCanManageAdmin(actor, user);
    }

    private UserDetailResponse changeStatus(AuthenticatedUser actor, UUID userId, Set<UserStatus> allowedFrom,
                                            UserStatus target, boolean revokeAccess) {
        User user = loadUser(userId);
        ensureNotSelf(actor, user);
        ensureCanManageAdmin(actor, user);
        if (!allowedFrom.contains(user.getStatus())) {
            throw new BusinessException(ErrorCode.INVALID_STATUS_TRANSITION,
                    "Cannot change account status from " + user.getStatus() + " to " + target);
        }

        UserStatus previous = user.getStatus();
        user.setStatus(target);
        UserDetailResponse response = userMapper.toDetail(userRepository.saveAndFlush(user));
        log.info("User {} changed status of user {}: {} -> {}", actor.userId(), userId, previous, target);

        if (revokeAccess) {
            // Module auth thu hồi mọi refresh token (đồng bộ, cùng transaction)
            eventPublisher.publishEvent(new UserAccessRevokedEvent(userId));
        }
        return response;
    }

    private User loadUser(UUID userId) {
        return userRepository.findWithRolesById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "User not found"));
    }

    private void ensureNotSelf(AuthenticatedUser actor, User user) {
        if (actor.userId().equals(user.getId())) {
            throw new BusinessException(ErrorCode.CANNOT_MODIFY_SELF);
        }
    }

    private void ensureCanManageAdmin(AuthenticatedUser actor, User user) {
        if (user.hasRole(RoleCodes.ADMIN) && !actor.hasRole(RoleCodes.ADMIN)) {
            throw new BusinessException(ErrorCode.ADMIN_ACCOUNT_PROTECTED);
        }
    }
}
