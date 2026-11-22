package com.hrmworkforce.backend.modules.project.dto;

import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.LoadSummary;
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
     * Đưa một hoặc nhiều người vào dự án trong cùng một khoảng ngày; mỗi người một yêu cầu duyệt riêng.
     *
     * @param percent không dùng nữa (workload bước 3: tải tính từ task); vẫn nhận để client cũ không lỗi, bị bỏ qua
     * @param toDate  null = không có ngày kết thúc, chỉ được khi dự án chưa có ngày kết thúc
     */
    public record ProposeAllocationRequest(
            @NotEmpty @Size(max = 50) List<@NotNull UUID> employeeIds,
            @Deprecated Integer percent,
            @NotNull LocalDate fromDate,
            LocalDate toDate,
            @Size(max = 500) String note
    ) {
    }

    /** @param lastDay ngày cuối còn ở dự án; null = rời ngay (hôm nay không còn quyền) */
    public record EndAllocationRequest(LocalDate lastDay) {
    }

    /**
     * @param percent           % của đề xuất cũ (trước workload bước 3); null với đề xuất mới
     * @param approvalRequestId id ở {@code /api/approvals}: xem tiến độ duyệt, rút đề xuất
     */
    public record AllocationRequestResponse(
            UUID id,
            UUID projectId,
            String projectCode,
            String projectName,
            Person employee,
            Integer percent,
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
     * Tải của một người trong khoảng định đề xuất (README mục 7.2), để người tạo đề xuất biết người đó đang bận tới đâu.
     *
     * @param to   ngày cuối đã dùng để tính (khoảng không có ngày kết thúc thì tính 4 tuần)
     * @param load vùng, tuần nặng nhất, từng tuần
     */
    public record AvailabilityResponse(Person employee, LocalDate from, LocalDate to, LoadSummary load) {
    }

    /**
     * Một dòng trong lịch phân bổ của một người.
     *
     * @param status    APPROVED cho phân bổ đã có hiệu lực, PENDING cho đề xuất đang chờ
     * @param requestId         id đề xuất đang chờ; null với phân bổ đã duyệt
     * @param approvalRequestId id đơn duyệt của đề xuất đang chờ (mở trang Phê duyệt); null với phân bổ đã duyệt
     */
    public record PersonAllocationItem(UUID projectId, String projectCode, String projectName, boolean projectClosed,
                                       ProjectRole role, LocalDate fromDate, LocalDate toDate,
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

    /** Lịch tham gia dự án của một người trong [from, to], kèm tải theo tuần tính từ task (README mục 7.2). */
    public record PersonAllocationsResponse(Person employee, LocalDate from, LocalDate to,
                                            List<PersonAllocationItem> items, LoadSummary load) {
    }
}
