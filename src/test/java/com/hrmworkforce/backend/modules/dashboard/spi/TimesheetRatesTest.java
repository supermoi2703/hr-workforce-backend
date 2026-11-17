package com.hrmworkforce.backend.modules.dashboard.spi;

import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.MissingOutPending;
import java.time.YearMonth;
import com.hrmworkforce.backend.modules.calendar.enums.DayType;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.AttendanceToday;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.TeamLateness;
import com.hrmworkforce.backend.modules.leave.enums.LeavePart;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDayView;
import com.hrmworkforce.backend.modules.timesheet.enums.TimesheetStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Số chấm công của dashboard (README module dashboard mục 4).
class TimesheetRatesTest {

    private static final LocalDate FIRST = LocalDate.of(2026, 11, 2);
    private static final LocalDate MON = LocalDate.of(2026, 11, 9);
    private static final Instant IN = Instant.parse("2026-11-09T01:00:00Z");
    private static final Instant NOW = Instant.parse("2026-11-09T02:00:00Z");

    private static TimesheetDayView day(LocalDate date, DayType type, TimesheetStatus status, Instant firstIn,
                                        int lateMinutes, LeavePart remote) {
        return new TimesheetDayView(date, type, status, LocalTime.of(8, 0), LocalTime.of(17, 0), firstIn, null,
                lateMinutes, 0, 0, BigDecimal.ONE, null, null, remote, false);
    }

    private static TimesheetDayView work(LocalDate date) {
        return day(date, DayType.WORKING_DAY, TimesheetStatus.WORK, IN, 0, null);
    }

    private static TimesheetDayView late(LocalDate date, TimesheetStatus status, int minutes) {
        return day(date, DayType.WORKING_DAY, status, IN, minutes, null);
    }

    private static TimesheetDayView missingOut(LocalDate date, BigDecimal paidUnits) {
        return new TimesheetDayView(date, DayType.WORKING_DAY, TimesheetStatus.MISSING_OUT, LocalTime.of(8, 0),
                LocalTime.of(17, 0), IN, null, 0, 0, 0, paidUnits, null, null, null, false);
    }

    @Test
    void missingOutCountsUndecidedDaysByMonth() {
        UUID an = UUID.randomUUID();
        UUID binh = UUID.randomUUID();
        var days = Map.of(
                an, Map.of(
                        MON, missingOut(MON, null),                                  // tháng này, chờ quyết
                        FIRST, missingOut(FIRST, new BigDecimal("0.5")),              // đã quyết: bỏ
                        LocalDate.of(2026, 10, 30), missingOut(LocalDate.of(2026, 10, 30), null)), // tháng trước
                binh, Map.of(
                        MON, work(MON),                                              // không thiếu giờ ra
                        LocalDate.of(2026, 10, 29), missingOut(LocalDate.of(2026, 10, 29), null)));

        assertThat(TimesheetRates.missingOut(YearMonth.of(2026, 11), days)).isEqualTo(new MissingOutPending(1, 2));
        assertThat(TimesheetRates.missingOut(YearMonth.of(2026, 11), Map.of())).isEqualTo(new MissingOutPending(0, 0));
    }

    @Test
    void latenessIsEmptyWithoutAnyDayPresent() {
        assertThat(TimesheetRates.lateness(FIRST, Map.of())).isEmpty();
        assertThat(TimesheetRates.lateness(FIRST, Map.of(UUID.randomUUID(), Map.of()))).isEmpty();
        // Vắng, hay chấm vào ngày nghỉ tuần đều không phải ngày đi làm
        assertThat(TimesheetRates.lateness(FIRST, Map.of(UUID.randomUUID(), Map.of(
                MON, day(MON, DayType.WORKING_DAY, TimesheetStatus.ABSENT, null, 0, null),
                MON.plusDays(5), day(MON.plusDays(5), DayType.WEEKLY_OFF, TimesheetStatus.OFF, IN, 0, null)))))
                .isEmpty();
    }

    @Test
    void latenessCountsLateDaysByMinutesOrStatusAndThePeopleConcerned() {
        Map<LocalDate, TimesheetDayView> an = Map.of(
                MON, late(MON, TimesheetStatus.LATE, 12),
                MON.plusDays(1), work(MON.plusDays(1)),
                MON.plusDays(2), late(MON.plusDays(2), TimesheetStatus.LATE_EARLY, 0));
        Map<LocalDate, TimesheetDayView> binh = Map.of(
                MON, work(MON),
                MON.plusDays(1), work(MON.plusDays(1)),
                MON.plusDays(2), day(MON.plusDays(2), DayType.WORKING_DAY, TimesheetStatus.ABSENT, null, 0, null));
        // 2 lượt muộn / 5 ngày đi làm, chỉ An muộn
        assertThat(TimesheetRates.lateness(FIRST, Map.of(UUID.randomUUID(), an, UUID.randomUUID(), binh)))
                .contains(new TeamLateness(FIRST, 40, 2, 1));
        // 1 / 3 → làm tròn 33
        assertThat(TimesheetRates.lateness(FIRST, Map.of(UUID.randomUUID(), Map.of(
                MON, late(MON, TimesheetStatus.LATE, 5),
                MON.plusDays(1), work(MON.plusDays(1)),
                MON.plusDays(2), work(MON.plusDays(2))))).orElseThrow().ratePercent()).isEqualTo(33);
    }

    @Test
    void attendanceSplitsExpectedPeopleIntoPresentRemoteAndNotCheckedIn() {
        UUID an = UUID.randomUUID();
        UUID binh = UUID.randomUUID();
        UUID chi = UUID.randomUUID();
        UUID dung = UUID.randomUUID();
        UUID em = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        Map<UUID, Map<LocalDate, TimesheetDayView>> days = Map.of(
                an, Map.of(MON, late(MON, TimesheetStatus.LATE, 10)),
                // WFH đã duyệt, đã chấm vào
                binh, Map.of(MON, day(MON, DayType.WORKING_DAY, TimesheetStatus.REMOTE, IN, 0, LeavePart.FULL_DAY)),
                // WFH không cần chấm: bảng công đã cho REMOTE
                chi, Map.of(MON, day(MON, DayType.WORKING_DAY, TimesheetStatus.REMOTE, null, 0, LeavePart.FULL_DAY)),
                // Có dòng mà chưa chấm vào
                dung, Map.of(MON, day(MON, DayType.WORKING_DAY, TimesheetStatus.ABSENT, null, 0, null)),
                // Người không phải làm hôm nay không được cộng vào
                other, Map.of(MON, work(MON)));
        // Em không có dòng nào: chưa chấm
        assertThat(TimesheetRates.attendance(NOW, Set.of(an, binh, chi, dung, em), 2, days, MON))
                .isEqualTo(new AttendanceToday(NOW, 5, 1, 2, 1, 2, 2));
        assertThat(TimesheetRates.attendance(NOW, Set.of(an), 0, days, MON.plusDays(1)))
                .isEqualTo(new AttendanceToday(NOW, 1, 0, 0, 0, 0, 1));
    }
}
