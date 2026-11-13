package com.hrmworkforce.backend.modules.project.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Trần phân bổ của 3.4: cộng % phân bổ của một người theo từng đoạn ngày. Thuần, không đọc DB ({@code AllocationLimitTest}).
 * Ngưỡng truyền vào từ khóa chính sách {@code project.allocation_max_percent} (mặc định 100).
 * <p>
 * Trong một ngày, mỗi dự án góp {@code max(% đã duyệt, % của đề xuất đang chờ)}: đề xuất đang chờ "tạm giữ" chỗ như phép
 * tạm giữ, vì có thể được duyệt hoặc không. Hai PM cùng xin 60% của An thì người xin sau bị chặn ngay lúc tạo.
 */
final class AllocationLimit {

    private AllocationLimit() {
    }

    /**
     * Một khoảng có % của một dự án.
     *
     * @param to      ngày cuối; null = không có ngày kết thúc
     * @param pending true = đề xuất đang chờ, false = phân bổ đã duyệt (dòng PM hoặc thành viên)
     */
    record Slice(UUID projectId, LocalDate from, LocalDate to, int percent, boolean pending) {

        boolean covers(LocalDate day) {
            return !from.isAfter(day) && (to == null || !to.isBefore(day));
        }
    }

    /**
     * Một đoạn ngày liên tục có cùng tổng.
     *
     * @param to              ngày cuối; null = không có ngày kết thúc
     * @param approvedPercent tổng đã duyệt
     * @param heldPercent     tổng đã duyệt cộng phần tạm giữ của đề xuất đang chờ, luôn ≥ approvedPercent
     */
    record Segment(LocalDate from, LocalDate to, int approvedPercent, int heldPercent) {

        int freePercent(int limit) {
            return Math.max(0, limit - heldPercent);
        }
    }

    /**
     * Chia [from, to] thành các đoạn có tổng không đổi, gộp đoạn liền nhau cùng tổng. {@code to} null = tới vô hạn.
     * Chỉ truyền slice của các dự án cần cộng: dự án đang được thay (đề xuất mới) phải bỏ ra trước.
     */
    static List<Segment> segments(Collection<Slice> slices, LocalDate from, LocalDate to) {
        TreeSet<LocalDate> starts = new TreeSet<>();
        starts.add(from);
        for (Slice slice : slices) {
            addIfInside(starts, slice.from(), from, to);
            if (slice.to() != null) {
                addIfInside(starts, slice.to().plusDays(1), from, to);
            }
        }
        List<LocalDate> points = new ArrayList<>(starts);
        List<Segment> result = new ArrayList<>();
        for (int i = 0; i < points.size(); i++) {
            LocalDate day = points.get(i);
            LocalDate end = i + 1 < points.size() ? points.get(i + 1).minusDays(1) : to;
            Segment segment = totalsOn(slices, day, end);
            Segment previous = result.isEmpty() ? null : result.getLast();
            if (previous != null && previous.approvedPercent() == segment.approvedPercent()
                    && previous.heldPercent() == segment.heldPercent()) {
                result.set(result.size() - 1, new Segment(previous.from(), end, previous.approvedPercent(),
                        previous.heldPercent()));
            } else {
                result.add(segment);
            }
        }
        return result;
    }

    /** Đoạn đầu tiên mà thêm {@code percent} làm tổng (kể cả phần tạm giữ) vượt {@code limit}; rỗng nếu không vượt. */
    static Optional<Segment> firstOverflow(List<Segment> segments, int percent, int limit) {
        return segments.stream().filter(segment -> segment.heldPercent() + percent > limit).findFirst();
    }

    /**
     * Ngày cuối được tính của một dòng phân bổ: dòng không có ngày kết thúc (thường là dòng PM) chỉ tính tới ngày kết thúc
     * dự kiến của dự án. Null = không có ngày kết thúc. Dùng chung cho kiểm tra trần và {@code AllocationQueryService}.
     */
    static LocalDate countedEnd(LocalDate rowTo, LocalDate projectEnd) {
        if (rowTo == null) {
            return projectEnd;
        }
        return projectEnd == null || rowTo.isBefore(projectEnd) ? rowTo : projectEnd;
    }

    /** % còn trống ít nhất trong các đoạn. */
    static int minFree(List<Segment> segments, int limit) {
        return segments.stream().mapToInt(segment -> segment.freePercent(limit)).min().orElse(limit);
    }

    private static Segment totalsOn(Collection<Slice> slices, LocalDate day, LocalDate end) {
        Map<UUID, int[]> byProject = new HashMap<>();
        for (Slice slice : slices) {
            if (slice.covers(day)) {
                int[] sums = byProject.computeIfAbsent(slice.projectId(), id -> new int[2]);
                sums[slice.pending() ? 1 : 0] += slice.percent();
            }
        }
        int approved = 0;
        int held = 0;
        for (int[] sums : byProject.values()) {
            approved += sums[0];
            held += Math.max(sums[0], sums[1]);
        }
        return new Segment(day, end, approved, held);
    }

    private static void addIfInside(TreeSet<LocalDate> starts, LocalDate day, LocalDate from, LocalDate to) {
        if (day.isAfter(from) && (to == null || !day.isAfter(to))) {
            starts.add(day);
        }
    }
}
