package com.hrmworkforce.backend.modules.auth.security;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class PublicAuthEndpointsBearerTokenResolverTest {

    private final PublicAuthEndpointsBearerTokenResolver resolver = new PublicAuthEndpointsBearerTokenResolver();

    @ParameterizedTest(name = "{0} {1} → bỏ qua header")
    @CsvSource({
            "POST, /api/auth/login",
            "POST, /api/auth/refresh",
            "POST, /api/auth/logout"
    })
    void ignoresAuthorizationHeaderOnPublicAuthEndpoints(String method, String path) {
        assertThat(resolver.resolve(request(method, path))).isNull();
    }

    @ParameterizedTest(name = "{0} {1} → đọc token")
    @CsvSource({
            "GET, /api/auth/me",
            "POST, /api/auth/logout-all",
            "GET, /api/auth/sessions",
            "GET, /api/auth/login",
            "GET, /api/users"
    })
    void resolvesTokenOnOtherEndpoints(String method, String path) {
        assertThat(resolver.resolve(request(method, path))).isEqualTo("some.jwt.token");
    }

    private MockHttpServletRequest request(String method, String path) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.setServletPath(path);
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer some.jwt.token");
        return request;
    }
}
