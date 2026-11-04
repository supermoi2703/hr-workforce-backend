package com.hrmworkforce.backend.modules.skill.dto.request;

import jakarta.validation.constraints.Size;

/**
 * Body (không bắt buộc) khi xác nhận đúng mức nhân viên tự khai.
 *
 * @param note ghi chú cho nhân viên, ví dụ "Đúng mức, làm tốt phần JPA"; có thể trống
 */
public record ConfirmSkillRequest(
        @Size(max = 500) String note
) {
}
