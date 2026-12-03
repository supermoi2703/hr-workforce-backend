package com.hrmworkforce.backend.modules.notification.realtime;

import com.hrmworkforce.backend.modules.auth.security.JwtToUserAuthenticationConverter;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Component;

/**
 * Xác thực kênh STOMP. Trình duyệt không gửi được header khi bắt tay WebSocket, nên handshake {@code /ws} để mở
 * (SecurityConfig) và kiểm ở frame CONNECT: header {@code Authorization: Bearer <access token>}, kiểm y như REST
 * (chữ ký, hạn, issuer, audience). Principal của phiên = tài khoản (tên = userId).
 *
 * <p>Client chỉ được SUBSCRIBE kênh của chính mình ({@value #USER_QUEUE}) hoặc đích mà một {@link StompSubscriptionGuard}
 * cho phép, và không được SEND gì: đây là kênh một chiều server → client. Token chỉ kiểm lúc nối; hết hạn giữa chừng không cắt (kênh chỉ mang số đếm, dữ liệu vẫn qua
 * REST), lần nối lại phải có token mới.
 */
@Component
public class StompAuthInterceptor implements ChannelInterceptor {

    /** Đích client subscribe; server gửi tới {@code /queue/notifications} của user, Spring tự đổi đường. */
    public static final String USER_QUEUE = "/user/queue/notifications";
    private static final String BEARER = "Bearer ";

    private final JwtDecoder jwtDecoder;
    private final JwtToUserAuthenticationConverter converter;
    private final ObjectProvider<StompSubscriptionGuard> guards;

    // Guard lấy lười (lúc có người subscribe) để config WebSocket không kéo cả các module cài guard vào lúc khởi động
    public StompAuthInterceptor(JwtDecoder jwtDecoder, RolePermissionService rolePermissionService,
                                ObjectProvider<StompSubscriptionGuard> guards) {
        this.jwtDecoder = jwtDecoder;
        this.guards = guards;
        this.converter = new JwtToUserAuthenticationConverter(rolePermissionService);
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }
        StompCommand command = accessor.getCommand();
        switch (command) {
            case CONNECT, STOMP -> accessor.setUser(authenticate(accessor.getFirstNativeHeader("Authorization")));
            case SUBSCRIBE -> {
                if (!subscriptionAllowed(accessor)) {
                    throw new MessagingException("Subscription not allowed: " + accessor.getDestination());
                }
            }
            case SEND -> throw new MessagingException("Sending is not allowed");
            default -> {
            }
        }
        return message;
    }

    private boolean subscriptionAllowed(StompHeaderAccessor accessor) {
        if (!(accessor.getUser() instanceof Authentication user) || accessor.getDestination() == null) {
            return false;
        }
        String destination = accessor.getDestination();
        if (USER_QUEUE.equals(destination)) {
            return true;
        }
        return guards.orderedStream().anyMatch(guard -> guard.supports(destination) && guard.allowed(user, destination));
    }

    private Authentication authenticate(String header) {
        if (header == null || !header.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
            throw new MessagingException("Missing bearer token");
        }
        try {
            return converter.convert(jwtDecoder.decode(header.substring(BEARER.length()).trim()));
        } catch (JwtException | AuthenticationException e) {
            throw new MessagingException("Invalid token");
        }
    }
}
