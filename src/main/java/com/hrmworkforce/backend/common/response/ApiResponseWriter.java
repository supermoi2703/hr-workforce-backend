package com.hrmworkforce.backend.common.response;

import com.hrmworkforce.backend.common.exception.ErrorCode;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Ghi ApiResponse lỗi trực tiếp ra HttpServletResponse.
 * Dùng ở tầng filter (Spring Security), nơi @RestControllerAdvice không bắt được exception.
 */
@Component
@RequiredArgsConstructor
public class ApiResponseWriter {

    private final JsonMapper jsonMapper;

    public void writeError(HttpServletResponse response, ErrorCode errorCode) throws IOException {
        response.setStatus(errorCode.getHttpStatus().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        jsonMapper.writeValue(response.getOutputStream(), ApiResponse.error(errorCode));
    }
}
