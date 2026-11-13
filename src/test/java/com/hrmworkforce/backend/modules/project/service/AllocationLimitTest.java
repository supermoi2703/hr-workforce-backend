package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.project.service.AllocationLimit.Segment;
import com.hrmworkforce.backend.modules.project.service.AllocationLimit.Slice;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Trần 100% của 3.4 (README module mục 8.3). Mốc: tháng 12/2026.
class AllocationLimitTest {

    private static final LocalDate DEC_1 = LocalDate.of(2026, 12, 1);
    private static final LocalDate DEC_31 = LocalDate.of(2026, 12, 31);
    private static final UUID HRM = UUID.randomUUID();
    private static final UUID CRM = UUID.randomUUID();

    private static Slice approved(UUID project, LocalDate from, LocalDate to, int percent) {
        return new Slice(project, from, to, percent, false);
    }

    private static Slice pending(UUID project, LocalDate from, LocalDate to, int percent) {
        return new Slice(project, from, to, percent, true);
    }

    @Test
    void nobodyElseMeansOneFreeSegment() {
        assertThat(AllocationLimit.segments(List.of(), DEC_1, DEC_31))
                .containsExactly(new Segment(DEC_1, DEC_31, 0, 0));
    }

    @Test
    void periodIsCutWhereOtherAllocationsStartAndEnd() {
        List<Segment> segments = AllocationLimit.segments(
                List.of(approved(HRM, DEC_1.minusDays(10), DEC_1.plusDays(9), 50),
                        approved(CRM, DEC_1.plusDays(5), null, 30)),
                DEC_1, DEC_31);

        assertThat(segments).containsExactly(
                new Segment(DEC_1, DEC_1.plusDays(4), 50, 50),
                new Segment(DEC_1.plusDays(5), DEC_1.plusDays(9), 80, 80),
                new Segment(DEC_1.plusDays(10), DEC_31, 30, 30));
        assertThat(AllocationLimit.minFree(segments, 100)).isEqualTo(20);
    }

    @Test
    void neighbouringSegmentsWithTheSameTotalAreMerged() {
        List<Segment> segments = AllocationLimit.segments(
                List.of(approved(HRM, DEC_1, DEC_1.plusDays(9), 50), approved(HRM, DEC_1.plusDays(10), null, 50)),
                DEC_1, DEC_31);

        assertThat(segments).containsExactly(new Segment(DEC_1, DEC_31, 50, 50));
    }

    @Test
    void pendingRequestHoldsTheLargerOfOldAndNewPercent() {
        // CRM đang 80%, có đề xuất giảm còn 30%: chưa duyệt thì vẫn giữ 80. HRM chưa có gì, đề xuất 40% đang chờ.
        List<Segment> segments = AllocationLimit.segments(
                List.of(approved(CRM, DEC_1, DEC_31, 80), pending(CRM, DEC_1, DEC_31, 30),
                        pending(HRM, DEC_1, DEC_31, 40)),
                DEC_1, DEC_31);

        assertThat(segments).containsExactly(new Segment(DEC_1, DEC_31, 80, 120));
        assertThat(AllocationLimit.minFree(segments, 100)).isZero();
    }

    @Test
    void secondPmAskingForSixtyPercentIsBlocked() {
        List<Segment> segments = AllocationLimit.segments(List.of(pending(HRM, DEC_1, DEC_31, 60)), DEC_1, DEC_31);

        assertThat(AllocationLimit.firstOverflow(segments, 60, 100)).contains(new Segment(DEC_1, DEC_31, 0, 60));
        assertThat(AllocationLimit.firstOverflow(segments, 40, 100)).isEmpty();
    }

    @Test
    void overflowReportsTheFirstDayOverTheLimit() {
        List<Segment> segments = AllocationLimit.segments(
                List.of(approved(HRM, DEC_1.plusDays(14), null, 70)), DEC_1, null);

        assertThat(segments).containsExactly(
                new Segment(DEC_1, DEC_1.plusDays(13), 0, 0),
                new Segment(DEC_1.plusDays(14), null, 70, 70));
        assertThat(AllocationLimit.firstOverflow(segments, 50, 100)).get()
                .extracting(Segment::from).isEqualTo(DEC_1.plusDays(14));
    }

    @Test
    void exactlyOneHundredIsAllowed() {
        List<Segment> segments = AllocationLimit.segments(List.of(approved(HRM, DEC_1, DEC_31, 50)), DEC_1, DEC_31);

        assertThat(AllocationLimit.firstOverflow(segments, 50, 100)).isEmpty();
        assertThat(AllocationLimit.firstOverflow(segments, 55, 100)).isPresent();
    }

    @Test
    void theLimitComesFromPolicy() {
        // Công ty cho phép vượt nhẹ (khóa project.allocation_max_percent = 110)
        List<Segment> segments = AllocationLimit.segments(List.of(approved(HRM, DEC_1, DEC_31, 60)), DEC_1, DEC_31);

        assertThat(AllocationLimit.firstOverflow(segments, 50, 110)).isEmpty();
        assertThat(AllocationLimit.minFree(segments, 110)).isEqualTo(50);
        assertThat(segments.getFirst().freePercent(110)).isEqualTo(50);
    }

    @Test
    void slicesOutsideThePeriodDoNotCount() {
        List<Segment> segments = AllocationLimit.segments(
                List.of(approved(HRM, DEC_1.minusDays(30), DEC_1.minusDays(1), 100),
                        approved(CRM, DEC_31.plusDays(1), null, 100)),
                DEC_1, DEC_31);

        assertThat(segments).containsExactly(new Segment(DEC_1, DEC_31, 0, 0));
    }

    @Test
    void anOpenRowCountsUntilTheProjectEnds() {
        assertThat(AllocationLimit.countedEnd(null, DEC_31)).isEqualTo(DEC_31);
        assertThat(AllocationLimit.countedEnd(DEC_1, DEC_31)).isEqualTo(DEC_1);
        assertThat(AllocationLimit.countedEnd(DEC_31.plusDays(5), DEC_31)).isEqualTo(DEC_31);
        assertThat(AllocationLimit.countedEnd(DEC_1, null)).isEqualTo(DEC_1);
        assertThat(AllocationLimit.countedEnd(null, null)).isNull();
    }
}
