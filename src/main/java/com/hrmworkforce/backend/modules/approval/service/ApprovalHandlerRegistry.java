package com.hrmworkforce.backend.modules.approval.service;

import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.spi.ApprovalHandler;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Tìm ApprovalHandler theo loại. Hai handler cùng loại → app không khởi động. */
@Component
public class ApprovalHandlerRegistry {

    private final Map<ApprovalType, ApprovalHandler> handlers = new EnumMap<>(ApprovalType.class);

    public ApprovalHandlerRegistry(List<ApprovalHandler> handlers) {
        for (ApprovalHandler handler : handlers) {
            ApprovalHandler existing = this.handlers.putIfAbsent(handler.type(), handler);
            if (existing != null) {
                throw new IllegalStateException("Two ApprovalHandlers for " + handler.type() + ": "
                        + existing.getClass().getName() + " and " + handler.getClass().getName());
            }
        }
    }

    /** @throws IllegalStateException loại chưa có handler (lỗi lập trình, lộ ra ngay lúc gửi yêu cầu) */
    public ApprovalHandler require(ApprovalType type) {
        ApprovalHandler handler = handlers.get(type);
        if (handler == null) {
            throw new IllegalStateException("No ApprovalHandler registered for " + type);
        }
        return handler;
    }
}
