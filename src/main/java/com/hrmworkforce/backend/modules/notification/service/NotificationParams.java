package com.hrmworkforce.backend.modules.notification.service;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Ghép tham số thông báo: {@code NotificationParams.of("title", t, "note", null)}. Khác Map.of: nhận giá trị null. */
public final class NotificationParams {

    private NotificationParams() {
    }

    public static Map<String, Object> of(Object... keyValues) {
        if (keyValues.length % 2 != 0) {
            throw new IllegalArgumentException("Expected key/value pairs");
        }
        Map<String, Object> params = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            Object value = keyValues[i + 1];
            params.put((String) keyValues[i], value == null || value instanceof Number || value instanceof Boolean
                    ? value : value.toString());
        }
        return Collections.unmodifiableMap(params);
    }
}
