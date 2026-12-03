package com.hrmworkforce.backend.modules.notification.realtime;

import org.springframework.security.core.Authentication;

/*
 Điểm mở rộng cho kênh STOMP: module khác cài guard cho đích SUBSCRIBE của mình (vd bảng việc của dự án) mà không
 phải sửa interceptor. Đích nào không guard nào nhận (supports) thì bị từ chối.
 */
public interface StompSubscriptionGuard {

    // Guard này chịu trách nhiệm cho đích đó (kể cả đích sai định dạng, để allowed từ chối thay vì rơi vào "lạ").
    boolean supports(String destination);

    // Người này được subscribe đích đó không. Không ném lỗi: không chắc thì trả false.
    boolean allowed(Authentication user, String destination);
}
