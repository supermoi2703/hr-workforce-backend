package com.hrmworkforce.backend.modules.policy.enums;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Kiểu giá trị của một khóa chính sách. Giá trị lưu dạng chuỗi; {@link #parse} kiểm tra và đổi sang kiểu Java,
 * {@link #normalize} trả dạng chuỗi chuẩn để lưu (vd " TRUE " → "true", "1.50" → "1.5").
 */
public enum PolicyValueType {

    /** int */
    INTEGER {
        @Override
        public Object parse(String raw) {
            return Integer.parseInt(raw.trim());
        }
    },
    /** BigDecimal */
    DECIMAL {
        @Override
        public Object parse(String raw) {
            return new BigDecimal(raw.trim());
        }

        @Override
        public String normalize(String raw) {
            return ((BigDecimal) parse(raw)).stripTrailingZeros().toPlainString();
        }
    },
    /** boolean — chỉ nhận "true" / "false" (không phân biệt hoa thường), không coi chuỗi lạ là false */
    BOOLEAN {
        @Override
        public Object parse(String raw) {
            String value = raw.trim().toLowerCase(Locale.ROOT);
            if (!value.equals("true") && !value.equals("false")) {
                throw new IllegalArgumentException("Expected true or false");
            }
            return Boolean.parseBoolean(value);
        }
    },
    /** String */
    STRING {
        @Override
        public Object parse(String raw) {
            return raw;
        }

        @Override
        public String normalize(String raw) {
            return raw;
        }
    },
    /** Duration theo ISO-8601: PT2M (2 phút), PT8H, P1D */
    DURATION {
        @Override
        public Object parse(String raw) {
            return Duration.parse(raw.trim().toUpperCase(Locale.ROOT));
        }
    },
    /** LocalTime, đúng dạng HH:mm (24 giờ): nhận "08:30"; không nhận "8:30", "8h30", "08:30:00" */
    TIME {
        @Override
        public Object parse(String raw) {
            return LocalTime.parse(raw.trim(), HH_MM);
        }

        @Override
        public String normalize(String raw) {
            return ((LocalTime) parse(raw)).format(HH_MM);
        }
    };

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    /** @throws IllegalArgumentException (gồm cả NumberFormatException) hoặc DateTimeParseException nếu sai định dạng */
    public abstract Object parse(String raw);

    public String normalize(String raw) {
        return String.valueOf(parse(raw));
    }

    public boolean isNumeric() {
        return this == INTEGER || this == DECIMAL;
    }
}
