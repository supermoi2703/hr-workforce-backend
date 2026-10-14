package com.hrmworkforce.backend.modules.auth.oauth2;

import lombok.Getter;
import org.springframework.security.oauth2.core.oidc.IdTokenClaimNames;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

import java.io.Serial;
import java.util.UUID;

/** OidcUser của Google kèm id tài khoản trong hệ thống (đã khớp bởi {@link GoogleAccountService}). */
@Getter
public class LinkedOidcUser extends DefaultOidcUser {

    @Serial
    private static final long serialVersionUID = 1L;

    private final UUID userId;

    public LinkedOidcUser(OidcUser delegate, UUID userId) {
        super(delegate.getAuthorities(), delegate.getIdToken(), delegate.getUserInfo(), IdTokenClaimNames.SUB);
        this.userId = userId;
    }
}
