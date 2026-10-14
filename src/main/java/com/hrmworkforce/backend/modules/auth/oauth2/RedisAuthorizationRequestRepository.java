package com.hrmworkforce.backend.modules.auth.oauth2;

import com.hrmworkforce.backend.modules.auth.security.AuthProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Base64;

/**
 * Lưu OAuth2AuthorizationRequest (state, PKCE code_verifier, nonce) trên Redis thay cho HttpSession:
 * <pre>
 * oauth2:authreq:{state}   Base64(Java serialization)   TTL 5 phút, đọc-và-xóa (GETDEL) → dùng một lần
 * </pre>
 * Chống login CSRF: lúc bắt đầu luồng set cookie {@code oauth2_state} = state ({@code SameSite=Lax} để
 * trình duyệt gửi kèm khi Google redirect về). Callback chỉ được chấp nhận khi state trên URL khớp cookie,
 * nên kẻ tấn công không thể gửi link callback của họ để nạn nhân bị đăng nhập vào tài khoản của kẻ tấn công.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RedisAuthorizationRequestRepository implements AuthorizationRequestRepository<OAuth2AuthorizationRequest> {

    static final String KEY_PREFIX = "oauth2:authreq:";
    static final String STATE_COOKIE = "oauth2_state";
    static final String STATE_COOKIE_PATH = "/login/oauth2/code";
    static final Duration TTL = Duration.ofMinutes(5);

    /** Chỉ cho phép deserialize class của Spring Security và JDK; giới hạn kích thước/độ sâu. */
    private static final ObjectInputFilter DESERIALIZATION_FILTER = ObjectInputFilter.Config.createFilter(
            "maxbytes=65536;maxdepth=20;maxrefs=1000;org.springframework.security.**;java.**;!*");

    private final StringRedisTemplate redis;
    private final AuthProperties authProperties;

    @Override
    public OAuth2AuthorizationRequest loadAuthorizationRequest(HttpServletRequest request) {
        String state = boundState(request);
        if (state == null) {
            return null;
        }
        return deserialize(redis.opsForValue().get(KEY_PREFIX + state));
    }

    @Override
    public void saveAuthorizationRequest(OAuth2AuthorizationRequest authorizationRequest,
                                         HttpServletRequest request, HttpServletResponse response) {
        if (authorizationRequest == null) {
            removeAuthorizationRequest(request, response);
            return;
        }
        String state = authorizationRequest.getState();
        redis.opsForValue().set(KEY_PREFIX + state, serialize(authorizationRequest), TTL);
        response.addHeader(HttpHeaders.SET_COOKIE, stateCookie(state, TTL).toString());
    }

    @Override
    public OAuth2AuthorizationRequest removeAuthorizationRequest(HttpServletRequest request,
                                                                 HttpServletResponse response) {
        String state = boundState(request);
        response.addHeader(HttpHeaders.SET_COOKIE, stateCookie("", Duration.ZERO).toString());
        if (state == null) {
            return null;
        }
        return deserialize(redis.opsForValue().getAndDelete(KEY_PREFIX + state));
    }

    /** State trên URL, chỉ khi khớp cookie oauth2_state của chính trình duyệt này; ngược lại null. */
    private static String boundState(HttpServletRequest request) {
        String state = request.getParameter(OAuth2ParameterNames.STATE);
        if (state == null || state.isBlank()) {
            return null;
        }
        String cookieState = readCookie(request);
        if (cookieState == null || !MessageDigest.isEqual(
                state.getBytes(StandardCharsets.UTF_8), cookieState.getBytes(StandardCharsets.UTF_8))) {
            log.warn("OAuth2 callback state does not match the browser's state cookie");
            return null;
        }
        return state;
    }

    private static String readCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (STATE_COOKIE.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    private ResponseCookie stateCookie(String value, Duration maxAge) {
        return ResponseCookie.from(STATE_COOKIE, value)
                .httpOnly(true)
                .secure(authProperties.cookie().secure())
                .sameSite("Lax")
                .path(STATE_COOKIE_PATH)
                .maxAge(maxAge)
                .build();
    }

    private static String serialize(OAuth2AuthorizationRequest authorizationRequest) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(authorizationRequest);
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot serialize OAuth2 authorization request", ex);
        }
        return Base64.getEncoder().encodeToString(bytes.toByteArray());
    }

    private static OAuth2AuthorizationRequest deserialize(String value) {
        if (value == null) {
            return null;
        }
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(value)))) {
            in.setObjectInputFilter(DESERIALIZATION_FILTER);
            return (OAuth2AuthorizationRequest) in.readObject();
        } catch (IOException | ClassNotFoundException | ClassCastException | IllegalArgumentException ex) {
            log.warn("Cannot deserialize OAuth2 authorization request: {}", ex.getMessage());
            return null;
        }
    }
}
