package com.hrmworkforce.backend.modules.notification.realtime;

import com.hrmworkforce.backend.config.CorsProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/**
 * STOMP qua WebSocket thuần (không SockJS) ở {@code /ws}. Broker trong bộ nhớ: đủ cho một instance (Render). Chạy
 * nhiều instance thì tin chỉ tới người đang nối vào đúng instance đó → phải đổi sang broker relay / Redis
 * (notification/README mục 4).
 *
 * <p>Frontend nối thẳng tới backend (Vercel không chuyển tiếp WebSocket), nên chỉ nhận Origin trong
 * {@code app.cors.allowed-origins}. Heartbeat 25 giây hai chiều để proxy không cắt kết nối đang im.
 */
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    public static final String ENDPOINT = "/ws";
    private static final long HEARTBEAT_MS = 25_000;

    private final CorsProperties corsProperties;
    private final StompAuthInterceptor stompAuthInterceptor;
    private TaskScheduler heartbeatScheduler;

    public WebSocketConfig(CorsProperties corsProperties, StompAuthInterceptor stompAuthInterceptor) {
        this.corsProperties = corsProperties;
        this.stompAuthInterceptor = stompAuthInterceptor;
    }

    /** Scheduler sẵn có của broker (Spring tạo); @Lazy vì nó được tạo sau config này. */
    @Autowired
    void setHeartbeatScheduler(@Lazy @Qualifier("messageBrokerTaskScheduler") TaskScheduler scheduler) {
        this.heartbeatScheduler = scheduler;
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint(ENDPOINT).setAllowedOrigins(corsProperties.allowedOrigins().toArray(String[]::new));
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/queue", "/topic")
                .setHeartbeatValue(new long[]{HEARTBEAT_MS, HEARTBEAT_MS})
                .setTaskScheduler(heartbeatScheduler);
        registry.setUserDestinationPrefix("/user");
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(stompAuthInterceptor);
    }
}
