package com.hrmworkforce.backend.modules.project.dto;

import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Person;
import com.hrmworkforce.backend.modules.project.dto.response.ProjectPersonOptionResponse;
import com.hrmworkforce.backend.modules.project.enums.AllocationRequestStatus;
import com.hrmworkforce.backend.modules.project.enums.AllocationViewerReach;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

// DTO của đề xuất phân bổ (3.4). Luật: README module project mục 8.
public final class AllocationDtos {

    private AllocationDtos() {
    }

    /**
     * Đề xuất cùng một mức cho một hoặc nhiều người; mỗi người một yêu cầu duyệt riêng.
     *
     * @param toDate null = không có ngày kết thúc, chỉ được khi dự án chưa có ngày kết thúc
     */
    public record ProposeAllocationRequest(
            @NotEmpty @Size(max = 50) List<@NotNull UUID> employeeIds,
            @NotNull Integer percent,
            @NotNull LocalDate fromDate,
            LocalDate toDate,
            @Size(max = 500) String note
    ) {
    }

    /** @param lastDay ngày cuối còn ở dự án; null = rời ngay (hôm nay không còn quyền) */
    public record EndAllocationRequest(LocalDate lastDay) {
    }

    /**
     * @param approvalRequestId id ở {@code /api/approvals}: xem tiến độ duyệt, rút đề xuất
     */
    public record AllocationRequestResponse(
            UUID id,
            UUID projectId,
            String projectCode,
            String projectName,
            Person employee,
            int percent,
            LocalDate fromDate,
            LocalDate toDate,
            String note,
            AllocationRequestStatus status,
            Person requestedBy,
            UUID approvalRequestId,
            Instant createdAt,
            Instant decidedAt
    ) {
    }

    /**
     * Một đoạn ngày có cùng tổng % của một người.
     *
     * @param to              null = không có ngày kết thúc
     * @param approvedPercent tổng đã duyệt
     * @param heldPercent     tổng đã duyệt cộng phần tạm giữ của đề xuất đang chờ
     * @param freePercent     100 trừ heldPercent, không âm
     */
    public record AllocationSegment(LocalDate from, LocalDate to, int approvedPercent, int heldPercent,
                                    int freePercent) {
    }

    /**
     * Còn trống bao nhiêu % trong khoảng hỏi, không tính dự án đang đề xuất (phần đó sẽ được thay).
     *
     * @param freePercent % còn trống ít nhất trong cả khoảng: mức tối đa đề xuất được
     */
    public record AvailabilityResponse(Person employee, LocalDate from, LocalDate to, int freePercent,
                                       List<AllocationSegment> segments) {
    }

    /**
     * Một dòng trong lịch phân bổ của một người.
     *
     * @param status    APPROVED cho phân bổ đã có hiệu lực, PENDING cho đề xuất đang chờ
     * @param requestId         id đề xuất đang chờ; null với phân bổ đã duyệt
     * @param approvalRequestId id đơn duyệt của đề xuất đang chờ (mở trang Phê duyệt); null với phân bổ đã duyệt
     */
    public record PersonAllocationItem(UUID projectId, String projectCode, String projectName, boolean projectClosed,
                                       ProjectRole role, int percent, LocalDate fromDate, LocalDate toDate,
                                       AllocationRequestStatus status, UUID requestId, UUID approvalRequestId) {
    }

    /**
     * Ô chọn người của trang lịch phân bổ: những người mình xem được lịch, không gồm chính mình.
     *
     * @param reach  SELF: {@code people} rỗng; SCOPED: danh sách có hạn, lọc theo từ khóa nếu có; ALL: chỉ trả người khớp
     *               từ khóa (từ 2 ký tự)
     */
    public record AllocationPeopleResponse(AllocationViewerReach reach, List<ProjectPersonOptionResponse> people) {
    }

    /** Lịch phân bổ của một người trong [from, to], kèm tổng theo đoạn ngày. */
    public record PersonAllocationsResponse(Person employee, LocalDate from, LocalDate to,
                                            List<PersonAllocationItem> items, List<AllocationSegment> segments) {
    }
}
