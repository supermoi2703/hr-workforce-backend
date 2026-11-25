package com.hrmworkforce.backend.modules.project.ai;

import java.util.Locale;

/** Kiểu câu trợ lý phân bổ hiểu được (README module project mục 7.6). */
public enum AssistantIntent {
    /** Tìm người cho một việc có sẵn hoặc việc chưa tạo. */
    FIND_PEOPLE,
    /** Tải của người trong dự án trong một khoảng. */
    TEAM_AVAILABILITY,
    /** Việc có nguy cơ trễ. */
    PROJECT_RISK,
    /** Ngoài phạm vi (kể cả câu về một người cụ thể, lương, dữ liệu cá nhân). */
    UNSUPPORTED;

    /** Chữ lạ hoặc trống → {@link #UNSUPPORTED}. */
    static AssistantIntent from(String text) {
        if (text == null) {
            return UNSUPPORTED;
        }
        try {
            return valueOf(text.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return UNSUPPORTED;
        }
    }
}
