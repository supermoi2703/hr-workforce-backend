package com.hrmworkforce.backend.common.exception;

import lombok.Getter;

import java.time.Duration;

/**
 * Vượt giới hạn có thời gian chờ xác định → 429 kèm header {@code Retry-After}.
 */
@Getter
public class RateLimitExceededException extends BusinessException {

    private final Duration retryAfter;

    public RateLimitExceededException(Duration retryAfter) {
        super(ErrorCode.TOO_MANY_REQUESTS);
        this.retryAfter = retryAfter;
    }

    /** Số giây chờ, làm tròn lên, tối thiểu 1. */
    public long retryAfterSeconds() {
        if (retryAfter == null) {
            return 1;
        }
        long seconds = retryAfter.toSeconds() + (retryAfter.toNanosPart() > 0 ? 1 : 0);
        return Math.max(1, seconds);
    }
}
