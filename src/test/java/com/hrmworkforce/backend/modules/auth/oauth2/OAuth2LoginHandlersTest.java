package com.hrmworkforce.backend.modules.auth.oauth2;

import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.config.AppProperties;
import com.hrmworkforce.backend.modules.auth.repository.UserSessionRepository;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestUserFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@Transactional
class OAuth2LoginHandlersTest extends AbstractIntegrationTest {

    @Autowired
    private AppProperties appProperties;
    @Autowired
    private OAuth2LoginSuccessHandler successHandler;
    @Autowired
    private OAuth2LoginFailureHandler failureHandler;
    @Autowired
    private TestUserFactory userFactory;
    @Autowired
    private UserSessionRepository sessionRepository;

    @Test
    void successCreatesSessionSetsRefreshCookieAndRedirectsToCallback() throws Exception {
        User user = userFactory.create("g.success@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/login/oauth2/code/google");
        request.addHeader(HttpHeaders.USER_AGENT, "JUnit");
        MockHttpServletResponse response = new MockHttpServletResponse();

        successHandler.onAuthenticationSuccess(request, response,
                new TestingAuthenticationToken(linkedUser(user), null));

        assertThat(response.getRedirectedUrl()).isEqualTo(frontend() +"/auth/callback");
        String cookie = response.getHeader(HttpHeaders.SET_COOKIE);
        assertThat(cookie).startsWith("refresh_token=").contains("HttpOnly").contains("Path=/api/auth")
                .contains("SameSite=Strict");
        assertThat(response.getRedirectedUrl()).doesNotContain("token");
        assertThat(sessionRepository.findByUserId(user.getId())).hasSize(1);
    }

    @Test
    void successWithUnexpectedPrincipalRedirectsToLoginFailed() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        successHandler.onAuthenticationSuccess(new MockHttpServletRequest(), response,
                new TestingAuthenticationToken("someone", null));

        assertThat(response.getRedirectedUrl()).isEqualTo(frontend() +"/login?error=GOOGLE_LOGIN_FAILED");
        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).isNull();
    }

    @ParameterizedTest
    @EnumSource(value = ErrorCode.class, names = {"ACCOUNT_NOT_FOUND", "ACCOUNT_NOT_ACTIVATED", "ACCOUNT_LOCKED",
            "ACCOUNT_DISABLED", "GOOGLE_EMAIL_NOT_VERIFIED", "GOOGLE_ACCOUNT_CONFLICT"})
    void businessErrorsAreExposedAsErrorCode(ErrorCode errorCode) throws Exception {
        String url = fail(new OAuth2AuthenticationException(
                new OAuth2Error(errorCode.getCode()), "secret detail for " + errorCode));

        assertThat(url).isEqualTo(frontend() +"/login?error=" + errorCode.getCode());
    }

    @Test
    void userCancelMapsToCancelled() throws Exception {
        assertThat(fail(new OAuth2AuthenticationException(new OAuth2Error("access_denied"))))
                .isEqualTo(frontend() +"/login?error=GOOGLE_LOGIN_CANCELLED");
    }

    @Test
    void otherErrorsMapToGenericFailureWithoutLeakingMessage() throws Exception {
        String url = fail(new OAuth2AuthenticationException(
                new OAuth2Error("invalid_id_token", "nonce mismatch", null), "nonce mismatch"));

        assertThat(url).isEqualTo(frontend() +"/login?error=GOOGLE_LOGIN_FAILED").doesNotContain("nonce");
        assertThat(fail(new BadCredentialsException("boom")))
                .isEqualTo(frontend() +"/login?error=GOOGLE_LOGIN_FAILED");
    }

    /** Đọc từ cấu hình (app.frontend-url) thay vì viết cứng cổng. */
    private String frontend() {
        return appProperties.frontendUrl();
    }

    private String fail(org.springframework.security.core.AuthenticationException exception) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        failureHandler.onAuthenticationFailure(new MockHttpServletRequest(), response, exception);
        return response.getRedirectedUrl();
    }

    private static LinkedOidcUser linkedUser(User user) {
        Instant now = Instant.now();
        OidcIdToken idToken = new OidcIdToken("id-token", now, now.plusSeconds(60),
                Map.of("sub", "google-sub-success", "email", user.getEmail()));
        return new LinkedOidcUser(new DefaultOidcUser(Set.of(), idToken), user.getId(), user.getEmail());
    }
}
