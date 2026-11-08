package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.enums.AllocationRequestStatus;
import com.hrmworkforce.backend.modules.project.repository.AllocationRequestRepository;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.project.repository.ProjectRepository;
import com.hrmworkforce.backend.modules.project.service.AllocationLimit.Segment;
import com.hrmworkforce.backend.modules.project.service.AllocationLimit.Slice;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Đọc phân bổ đã duyệt và đề xuất đang chờ của một người rồi gọi {@link AllocationLimit}. Dùng ở mọi chỗ làm tăng phân
 * bổ: tạo đề xuất, duyệt đề xuất, gán PM, đổi % của PM.
 * <p>
 * Chỉ xét từ hôm nay trở đi: quá khứ không còn lên kế hoạch được, và dữ liệu cũ (dự án nhập lùi ngày) không được chặn việc
 * hôm nay.
 */
@Component
@RequiredArgsConstructor
class AllocationLimitChecker {

    /** Trần tổng % của một người trong một ngày, toàn công ty (mặc định 100, docs/06 C5). */
    static final String MAX_PERCENT_KEY = "project.allocation_max_percent";
    private static final LocalDate OPEN_END = LocalDate.of(9999, 12, 31);

    private final ProjectRepository projectRepository;
    private final ProjectMemberRepository memberRepository;
    private final AllocationRequestRepository requestRepository;
    private final PolicySettings policySettings;
    private final JdbcTemplate jdbcTemplate;

    /** Trần đang áp dụng hôm nay. */
    int limit() {
        return policySettings.getInt(MAX_PERCENT_KEY);
    }

    /** % còn trống ít nhất trong các đoạn, theo trần đang áp dụng. */
    int minFree(List<Segment> segments) {
        return AllocationLimit.minFree(segments, limit());
    }

    /**
     * Khóa theo người tới hết transaction: hai đề xuất, hoặc đề xuất và đổi PM, cho cùng một người chạy lần lượt nên
     * không cùng lọt qua kiểm tra. Thứ tự khóa trong module: đơn duyệt (bộ máy duyệt khóa khi duyệt, module khóa khi rút)
     * → dòng dự án → người. Giữ đúng thứ tự này để hai thao tác không chờ nhau vòng tròn.
     */
    void lock(UUID employeeId) {
        jdbcTemplate.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> null,
                "allocation:" + employeeId);
    }

    /**
     * Các đoạn ngày của một người trong [from, to], không tính dự án {@code replacedProjectId}: phần của dự án đó trong
     * khoảng này là phần đang được thay.
     *
     * @param to          null = không có ngày kết thúc
     * @param withPending true: tính cả đề xuất đang chờ (lúc tạo); false: chỉ phân bổ đã duyệt (lúc duyệt)
     */
    List<Segment> segments(UUID employeeId, LocalDate from, LocalDate to, UUID replacedProjectId,
                           boolean withPending) {
        LocalDate until = to == null ? OPEN_END : to;
        List<ProjectMember> rows = memberRepository.findOverlapping(employeeId, from, until).stream()
                .filter(row -> row.getAllocationPercent() != null)
                .filter(row -> !row.getProjectId().equals(replacedProjectId))
                .toList();
        // Dự án đã đóng không còn là kế hoạch. Dòng PM không có ngày kết thúc: chỉ tính tới ngày kết thúc dự kiến.
        Map<UUID, Project> running = projectRepository
                .findAllById(rows.stream().map(ProjectMember::getProjectId).distinct().toList()).stream()
                .filter(project -> !project.isClosed())
                .collect(Collectors.toMap(Project::getId, Function.identity()));
        List<Slice> slices = new ArrayList<>();
        rows.stream()
                .filter(row -> running.containsKey(row.getProjectId()))
                .forEach(row -> {
                    LocalDate end = earlierOf(row.getToDate(), running.get(row.getProjectId()).getEndDate());
                    if (end == null || !end.isBefore(row.getFromDate())) {
                        slices.add(new Slice(row.getProjectId(), row.getFromDate(), end, row.getAllocationPercent(),
                                false));
                    }
                });
        if (withPending) {
            requestRepository.findOverlapping(employeeId, AllocationRequestStatus.PENDING, from, until).stream()
                    .filter(request -> !request.getProjectId().equals(replacedProjectId))
                    .forEach(request -> slices.add(new Slice(request.getProjectId(), request.getFromDate(),
                            request.getToDate(), request.getPercent(), true)));
        }
        return AllocationLimit.segments(slices, from, to);
    }

    /**
     * Chặn nếu dành {@code percent}% cho dự án {@code projectId} trong [from, to] làm tổng của người đó vượt trần ở một
     * ngày nào đó từ hôm nay trở đi.
     *
     * @param projectId null khi dự án chưa được lưu (tạo dự án kèm PM)
     * @throws BusinessException ALLOCATION_OVER_LIMIT, message nêu mã nhân viên, ngày và tổng
     */
    void require(UUID employeeId, String employeeCode, UUID projectId, LocalDate from, LocalDate to, int percent,
                 boolean withPending, LocalDate today) {
        Objects.requireNonNull(today, "today");
        LocalDate start = from.isBefore(today) ? today : from;
        if (to != null && to.isBefore(start)) {
            return;
        }
        AllocationLimit.firstOverflow(segments(employeeId, start, to, projectId, withPending), percent, limit())
                .ifPresent(segment -> {
                    throw new BusinessException(ErrorCode.ALLOCATION_OVER_LIMIT,
                            "Employee %s would be allocated %d%% from %s".formatted(employeeCode,
                                    segment.heldPercent() + percent, segment.from()));
                });
    }

    /** Ngày sớm hơn; null nghĩa là không có ngày kết thúc. */
    private static LocalDate earlierOf(LocalDate left, LocalDate right) {
        if (left == null) {
            return right;
        }
        return right == null || left.isBefore(right) ? left : right;
    }
}
