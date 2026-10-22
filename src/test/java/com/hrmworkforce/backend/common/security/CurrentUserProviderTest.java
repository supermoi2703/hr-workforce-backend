package com.hrmworkforce.backend.common.security;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CurrentUserProviderTest {

    private final CurrentUserProvider provider = new CurrentUserProvider();

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void noAuthenticationMeansNoCurrentUser() {
        assertThat(provider.current()).isEmpty();
        assertThat(provider.employeeId()).isEmpty();
        assertThat(provider.hasPermission("user:read")).isFalse();
        assertError(provider::require, ErrorCode.UNAUTHORIZED);
    }

    @Test
    void linkedAccountExposesEmployeeId() {
        UUID employeeId = UUID.randomUUID();
        authenticate(new AuthenticatedUser(UUID.randomUUID(), "e@test.com", Set.of("EMPLOYEE"),
                Set.of("leave:create"), employeeId));

        assertThat(provider.employeeId()).contains(employeeId);
        assertThat(provider.requireEmployeeId()).isEqualTo(employeeId);
        assertThat(provider.hasPermission("leave:create")).isTrue();
        assertThat(provider.hasRole("EMPLOYEE")).isTrue();
    }

    @Test
    void accountWithoutProfileCannotUseEmployeeFeatures() {
        authenticate(new AuthenticatedUser(UUID.randomUUID(), "admin@test.com", Set.of("ADMIN"), Set.of()));

        assertThat(provider.require().email()).isEqualTo("admin@test.com");
        assertThat(provider.employeeId()).isEmpty();
        assertError(provider::requireEmployeeId, ErrorCode.EMPLOYEE_PROFILE_REQUIRED);
    }

    @Test
    void nonApplicationPrincipalIsIgnored() {
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("someone", null));

        assertThat(provider.current()).isEmpty();
    }

    private static void authenticate(AuthenticatedUser user) {
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(user, null));
    }

    private static void assertError(Runnable action, ErrorCode expected) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(expected);
    }
}
