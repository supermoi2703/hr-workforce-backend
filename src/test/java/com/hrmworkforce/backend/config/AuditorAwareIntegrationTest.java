package com.hrmworkforce.backend.config;

import com.hrmworkforce.backend.modules.auth.security.AuthenticatedUser;
import com.hrmworkforce.backend.modules.auth.security.UserAuthenticationToken;
import com.hrmworkforce.backend.modules.user.entity.Permission;
import com.hrmworkforce.backend.modules.user.repository.PermissionRepository;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Transactional
class AuditorAwareIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private PermissionRepository permissionRepository;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void createdByIsCurrentUserWhenAuthenticated() {
        UUID userId = UUID.randomUUID();
        AuthenticatedUser principal = new AuthenticatedUser(userId, "auditor@test.com", Set.of(), Set.of());
        SecurityContextHolder.getContext().setAuthentication(new UserAuthenticationToken(principal, null, List.of()));

        Permission saved = permissionRepository.saveAndFlush(permission("test:audited"));

        assertThat(saved.getCreatedBy()).isEqualTo(userId);
        assertThat(saved.getUpdatedBy()).isEqualTo(userId);
        assertThat(saved.getCreatedAt()).isNotNull();
    }

    @Test
    void createdByIsNullWhenNotAuthenticated() {
        Permission saved = permissionRepository.saveAndFlush(permission("test:system"));

        assertThat(saved.getCreatedBy()).isNull();
        assertThat(saved.getCreatedAt()).isNotNull();
    }

    private Permission permission(String code) {
        Permission permission = new Permission();
        permission.setCode(code);
        permission.setName(code);
        return permission;
    }
}
