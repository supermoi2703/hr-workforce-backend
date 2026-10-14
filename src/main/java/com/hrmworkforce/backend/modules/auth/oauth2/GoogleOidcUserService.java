package com.hrmworkforce.backend.modules.auth.oauth2;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.user.dto.UserAccount;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Component;

/**
 * Spring đã kiểm tra ID token (chữ ký JWKS, iss, aud, exp, nonce) trước khi gọi tới đây;
 * class này chỉ khớp tài khoản Google với tài khoản trong hệ thống.
 * Lỗi nghiệp vụ → OAuth2AuthenticationException mang mã ErrorCode để failure handler redirect.
 */
@Component
@RequiredArgsConstructor
public class GoogleOidcUserService extends OidcUserService {

    private final GoogleAccountService googleAccountService;
    private final AuditService auditService;

    @Override
    public OidcUser loadUser(OidcUserRequest userRequest) throws OAuth2AuthenticationException {
        OidcUser oidcUser = super.loadUser(userRequest);
        try {
            UserAccount account = googleAccountService.resolve(
                    oidcUser.getSubject(), oidcUser.getEmail(), Boolean.TRUE.equals(oidcUser.getEmailVerified()));
            return new LinkedOidcUser(oidcUser, account.id(), account.email());
        } catch (BusinessException ex) {
            // resolve() đã rollback → ghi audit bằng transaction riêng
            auditService.recordIndependent(AuditEvent.of(AuditAction.LOGIN_FAILED).failure()
                    .meta("method", "GOOGLE")
                    .meta("reason", ex.getErrorCode().getCode())
                    .meta("attemptedEmail", oidcUser.getEmail()));
            throw new OAuth2AuthenticationException(
                    new OAuth2Error(ex.getErrorCode().getCode()), ex.getMessage(), ex);
        }
    }
}
