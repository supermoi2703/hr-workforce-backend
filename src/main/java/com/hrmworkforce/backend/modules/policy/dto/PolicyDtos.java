package com.hrmworkforce.backend.modules.policy.dto;

import com.hrmworkforce.backend.modules.policy.enums.PolicyValueType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** DTO của API chính sách (gom một file vì đều nhỏ). */
public final class PolicyDtos {

    private PolicyDtos() {
    }

    /**
     * @param officeId null = giá trị toàn công ty
     * @param value    dạng chuỗi theo kiểu của khóa: "3", "1.5", "true", "PT2M"...
     */
    public record AddPolicyValueRequest(
            UUID officeId,
            @NotBlank @Size(max = 500) String value,
            @NotNull LocalDate validFrom
    ) {
    }

    /** Một khóa trong danh sách: giá trị toàn công ty đang hiệu lực hôm nay. */
    public record PolicySummaryResponse(
            String key,
            PolicyValueType valueType,
            String description,
            String ownerModule,
            BigDecimal minValue,
            BigDecimal maxValue,
            boolean officeOverridable,
            String currentValue,
            long officeOverrideCount
    ) {
    }

    public record PolicyValueResponse(
            UUID id,
            UUID officeId,
            String value,
            LocalDate validFrom,
            boolean inEffect
    ) {
    }

    /**
     * Phạm vi người đang xem được thêm / xóa giá trị.
     *
     * @param companyWide true = mọi phạm vi (toàn công ty và mọi văn phòng)
     * @param officeId    khi không toàn công ty: văn phòng duy nhất được sửa; null = không được sửa phạm vi nào
     */
    public record ManageScope(boolean companyWide, UUID officeId) {
    }

    /** Định nghĩa + toàn bộ lịch sử giá trị (mới nhất trước). */
    public record PolicyDetailResponse(
            String key,
            PolicyValueType valueType,
            String description,
            String ownerModule,
            BigDecimal minValue,
            BigDecimal maxValue,
            boolean officeOverridable,
            List<PolicyValueResponse> values,
            ManageScope manageScope
    ) {
    }
}
