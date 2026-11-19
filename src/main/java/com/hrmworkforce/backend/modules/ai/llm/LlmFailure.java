package com.hrmworkforce.backend.modules.ai.llm;

/**
 * Lỗi của một lần gọi tới một mô hình cụ thể. Chỉ dùng bên trong tầng llm: {@link FailoverChatGateway} bắt lại để thử
 * lại hoặc chuyển mô hình, hết đường mới đổi thành AI_SERVICE_UNAVAILABLE.
 */
public class LlmFailure extends RuntimeException {

    private final boolean transientFailure;

    /** @param transientFailure true nếu thử lại cùng mô hình có thể thành công (quá tải 503, hết giờ, mất kết nối) */
    public LlmFailure(String message, boolean transientFailure, Throwable cause) {
        super(message, cause);
        this.transientFailure = transientFailure;
    }

    public boolean isTransient() {
        return transientFailure;
    }

    /** 503, hết giờ, mất kết nối là tạm thời; 4xx (hết hạn mức, sai tên mô hình, sai khóa) thì không. */
    static boolean looksTransient(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t.getClass().getName().endsWith("ServerException")
                    || t instanceof java.io.InterruptedIOException
                    || t instanceof java.net.ConnectException
                    || String.valueOf(t.getMessage()).contains("high demand")) {
                return true;
            }
        }
        return false;
    }
}
