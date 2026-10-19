package com.hrmworkforce.backend.modules.user.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.common.util.EmailUtils;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.dto.request.AssignRolesRequest;
import com.hrmworkforce.backend.modules.user.dto.request.CreateUserRequest;
import com.hrmworkforce.backend.modules.user.dto.request.UpdateUserRequest;
import com.hrmworkforce.backend.modules.user.dto.response.UserDetailResponse;
import com.hrmworkforce.backend.modules.user.dto.response.UserResponse;
import com.hrmworkforce.backend.modules.user.entity.Role;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.modules.user.event.UserAccessRevokedEvent;
import com.hrmworkforce.backend.modules.user.event.UserInvitedEvent;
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
import java.util.Map;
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
    private final AuditService auditService;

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

    /**
     * Tạo tài khoản PENDING (chưa có mật khẩu). Sau khi commit, module auth sinh OTP và gửi email kích hoạt.
     * Role mặc định EMPLOYEE; role khác cần quyền role:assign; role ADMIN chỉ ADMIN mới gán được.
     */
    @Transactional
    public UserDetailResponse createUser(AuthenticatedUser actor, CreateUserRequest request) {
        String email = EmailUtils.normalize(request.email());
        userRepository.findByEmail(email).ifPresent(existing -> {
            String hint = existing.getStatus() == UserStatus.PENDING
                    ? "Email is already in use by a pending account, resend the activation code instead"
                    : ErrorCode.EMAIL_ALREADY_EXISTS.getDefaultMessage();
            throw new BusinessException(ErrorCode.EMAIL_ALREADY_EXISTS, hint);
        });

        Set<String> roleCodes = request.roleCodes() == null || request.roleCodes().isEmpty()
                ? Set.of(RoleCodes.EMPLOYEE)
                : request.roleCodes().stream().map(String::trim).collect(Collectors.toSet());
        boolean onlyDefaultRole = roleCodes.equals(Set.of(RoleCodes.EMPLOYEE));
        if (!onlyDefaultRole && !actor.hasPermission(PermissionCodes.ROLE_ASSIGN)) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "Assigning roles other than " + RoleCodes.EMPLOYEE + " requires the role:assign permission");
        }
        if (roleCodes.contains(RoleCodes.ADMIN) && !actor.hasRole(RoleCodes.ADMIN)) {
            throw new BusinessException(ErrorCode.ADMIN_ACCOUNT_PROTECTED);
        }

        User user = new User();
        user.setEmail(email);
        user.setDisplayName(request.displayName().trim());
        user.setStatus(UserStatus.PENDING);
        user.setRoles(new HashSet<>(resolveRoles(roleCodes)));
        User saved = userRepository.save(user);

        // Không log email (dữ liệu cá nhân, log giữ lâu hơn audit); email đã có trong audit USER_CREATED
        log.info("User {} created account {} with roles {}", actor.userId(), saved.getId(), new TreeSet<>(roleCodes));
        auditService.record(AuditEvent.of(AuditAction.USER_CREATED)
                .actor(actor).targetUser(saved.getId(), email).meta("roles", new TreeSet<>(roleCodes)));
        eventPublisher.publishEvent(new UserInvitedEvent(saved.getId()));
        return userMapper.toDetail(saved);
    }

    @Transactional
    public UserDetailResponse updateProfile(AuthenticatedUser actor, UUID userId, UpdateUserRequest request) {
        User user = loadUser(userId);
        ensureCanManageAdmin(actor, user);
        String previous = user.getDisplayName();
        user.setDisplayName(request.displayName().trim());
        UserDetailResponse response = userMapper.toDetail(userRepository.save(user));
        if (!previous.equals(user.getDisplayName())) {
            auditService.record(AuditEvent.of(AuditAction.USER_UPDATED).actor(actor)
                    .targetUser(userId, user.getEmail())
                    .meta("displayName", Map.of("from", previous, "to", user.getDisplayName())));
        }
        return response;
    }

    @Transactional
    public UserDetailResponse lock(AuthenticatedUser actor, UUID userId) {
        return changeStatus(actor, userId, Set.of(UserStatus.ACTIVE), UserStatus.LOCKED, true, AuditAction.USER_LOCKED);
    }

    @Transactional
    public UserDetailResponse unlock(AuthenticatedUser actor, UUID userId) {
        return changeStatus(actor, userId, Set.of(UserStatus.LOCKED), UserStatus.ACTIVE, false,
                AuditAction.USER_UNLOCKED);
    }

    @Transactional
    public UserDetailResponse disable(AuthenticatedUser actor, UUID userId) {
        return changeStatus(actor, userId, DISABLEABLE, UserStatus.DISABLED, true, AuditAction.USER_DISABLED);
    }

    /** Chỉ ADMIN được gọi (kiểm tra ở controller bằng @PreAuthorize). */
    @Transactional
    public UserDetailResponse enable(AuthenticatedUser actor, UUID userId) {
        return changeStatus(actor, userId, Set.of(UserStatus.DISABLED), UserStatus.ACTIVE, false,
                AuditAction.USER_ENABLED);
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

        Set<String> previous = userMapper.toRoleCodes(user.getRoles());
        user.setRoles(new HashSet<>(resolveRoles(requested)));
        log.info("User {} changed roles of user {} to {}", actor.userId(), userId, new TreeSet<>(requested));
        UserDetailResponse response = userMapper.toDetail(userRepository.save(user));
        auditService.record(AuditEvent.of(AuditAction.USER_ROLES_CHANGED).actor(actor)
                .targetUser(userId, user.getEmail())
                .meta("from", previous).meta("to", new TreeSet<>(requested)));
        return response;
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
                                            UserStatus target, boolean revokeAccess, AuditAction auditAction) {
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
        auditService.record(AuditEvent.of(auditAction).actor(actor).targetUser(userId, user.getEmail())
                .meta("from", previous.name()).meta("to", target.name()));

        if (revokeAccess) {
            // Module auth thu hồi mọi refresh token (đồng bộ, cùng transaction)
            eventPublisher.publishEvent(new UserAccessRevokedEvent(userId));
        }
        return response;
    }

    /** Mã role → entity; có mã không tồn tại → ROLE_NOT_FOUND kèm danh sách mã sai. */
    private List<Role> resolveRoles(Set<String> roleCodes) {
        List<Role> roles = roleRepository.findAllByCodeIn(roleCodes);
        if (roles.size() != roleCodes.size()) {
            Set<String> missing = new TreeSet<>(roleCodes);
            roles.forEach(role -> missing.remove(role.getCode()));
            throw new BusinessException(ErrorCode.ROLE_NOT_FOUND, "Role does not exist: " + String.join(", ", missing));
        }
        return roles;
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
