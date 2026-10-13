package com.hrmworkforce.backend.modules.auth.security;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.config.CorsProperties;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OriginValidatorTest {

    private final OriginValidator validator =
            new OriginValidator(new CorsProperties(List.of("http://localhost:5173")));

    @Test
    void allowedOriginPasses() {
        assertThatCode(() -> validator.validate(request(HttpHeaders.ORIGIN, "http://localhost:5173")))
                .doesNotThrowAnyException();
    }

    @Test
    void unknownOriginIsRejected() {
        assertInvalid(request(HttpHeaders.ORIGIN, "http://evil.example.com"));
    }

    @Test
    void missingOriginAndRefererIsRejected() {
        assertInvalid(new MockHttpServletRequest());
    }

    @Test
    void refererIsUsedWhenOriginIsMissing() {
        assertThatCode(() -> validator.validate(request(HttpHeaders.REFERER, "http://localhost:5173/login?next=/")))
                .doesNotThrowAnyException();
    }

    @Test
    void refererFromAnotherSiteIsRejected() {
        assertInvalid(request(HttpHeaders.REFERER, "http://localhost:5173.evil.com/page"));
    }

    @Test
    void malformedRefererIsRejected() {
        assertInvalid(request(HttpHeaders.REFERER, "::not a url::"));
    }

    private void assertInvalid(MockHttpServletRequest request) {
        assertThatThrownBy(() -> validator.validate(request))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_ORIGIN);
    }

    private MockHttpServletRequest request(String header, String value) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(header, value);
        return request;
    }
}
