package com.hrmworkforce.backend.modules.transfer.dto;

import com.hrmworkforce.backend.modules.transfer.enums.TransferStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** DTO của API điều chuyển (gom một file vì đều nhỏ). */
public final class TransferDtos {

    private TransferDtos() {
    }

    /**
     * Đề xuất điều chuyển. Gửi trạng thái đích ĐẦY ĐỦ: đơn vị nào không đổi thì gửi lại giá trị hiện tại; phải đổi ít nhất
     * một đơn vị.
     *
     * @param teamId        null = không thuộc team nào
     * @param effectiveDate từ hôm nay trở đi; hồ sơ chỉ đổi khi tới ngày này
     */
    public record CreateTransferRequest(
            @NotNull UUID employeeId,
            @NotNull UUID officeId,
            @NotNull UUID departmentId,
            UUID teamId,
            @NotNull UUID positionId,
            @NotNull LocalDate effectiveDate,
            @NotBlank @Size(max = 500) String reason
    ) {
    }

    /** Hủy điều chuyển đã duyệt nhưng chưa tới ngày hiệu lực. */
    public record CancelTransferRequest(@NotBlank @Size(max = 500) String reason) {
    }

    public record UnitSet(UUID officeId, UUID departmentId, UUID teamId, UUID positionId) {
    }

    /**
     * @param approvalRequestId yêu cầu duyệt tương ứng (link sang /approvals); null nếu không tìm thấy
     * @param appliedOn         ngày hồ sơ thực sự đổi
     */
    public record TransferResponse(
            UUID id,
            UUID employeeId,
            String employeeCode,
            String employeeName,
            UnitSet from,
            UnitSet to,
            LocalDate effectiveDate,
            String reason,
            TransferStatus status,
            LocalDate appliedOn,
            String cancelReason,
            UUID approvalRequestId,
            Instant createdAt
    ) {
    }

    /** @param warnings vd EMPLOYEE_IS_UNIT_HEAD: người này đang là trưởng phòng / trưởng team, HR nên gán trưởng mới */
    public record CreatedTransfer(TransferResponse transfer, List<String> warnings) {
    }
}
