package com.hrmworkforce.backend.modules.project.ai;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Đọc JSON mà LLM trả về (theo {@code PolicyQaService.parse}). */
final class AiJson {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private AiJson() {
    }

    /**
     * Một đối tượng JSON; bỏ khối ``` bao ngoài nếu có.
     *
     * @throws IllegalArgumentException khi không phải một đối tượng JSON hợp lệ
     */
    static JsonNode object(String raw) {
        JsonNode node;
        try {
            node = JSON.readTree(stripFence(raw == null ? "" : raw));
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("not JSON", e);
        }
        if (node == null || !node.isObject()) {
            throw new IllegalArgumentException("not a JSON object");
        }
        return node;
    }

    /** Chuỗi của trường, rỗng thì null. */
    static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.isString()) {
            return null;
        }
        String text = value.stringValue("").strip();
        return text.isEmpty() ? null : text;
    }

    /** Số nguyên của trường (chấp nhận số viết dạng chuỗi), không có thì null. */
    static Integer integer(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (value.isNumber()) {
            return value.asInt();
        }
        if (value.isString()) {
            try {
                return Integer.parseInt(value.stringValue("").strip());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    /** Một số mô hình bọc JSON trong ```json ... ```. */
    static String stripFence(String raw) {
        String text = raw.strip();
        if (text.startsWith("```")) {
            int firstNewline = text.indexOf('\n');
            int lastFence = text.lastIndexOf("```");
            if (firstNewline > 0 && lastFence > firstNewline) {
                return text.substring(firstNewline + 1, lastFence).strip();
            }
        }
        return text;
    }
}
