package com.hrmworkforce.backend.common.util;

import java.util.Locale;

/**
 * Email luôn được lưu và tra cứu ở dạng chữ thường.
 * <p>
 * Lưu ý: cột citext chỉ đảm bảo UNIQUE không phân biệt hoa thường. Khi Hibernate truyền tham số kiểu varchar,
 * Postgres so sánh citext với text bằng toán tử của text → PHÂN BIỆT hoa thường. Vì vậy phải chuẩn hóa ở code.
 */
public final class EmailUtils {

    private EmailUtils() {
    }

    public static String normalize(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }
}
