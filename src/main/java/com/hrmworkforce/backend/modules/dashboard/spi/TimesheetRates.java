package com.hrmworkforce.backend.modules.dashboard.spi;

import com.hrmworkforce.backend.modules.calendar.enums.DayType;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.AttendanceToday;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.MissingOutPending;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.TeamLateness;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDayView;
import com.hrmworkforce.backend.modules.timesheet.enums.TimesheetStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Phần đếm của {@link TimesheetQuerySource}, tách thành hàm thuần để unit test. */
final class TimesheetRates {

    private TimesheetRates() {
    }

    /**
     * Đi muộn trong các dòng đã cho. Ngày có đi làm: ngày làm việc có lần chấm vào. Đi muộn: có phút muộn hoặc trạng thái
     * LATE / LATE_EARLY. Không có ngày đi làm nào → rỗng.
     */
    static Optional<TeamLateness> lateness(LocalDate from, Map<UUID, Map<LocalDate, TimesheetDayView>> days) {
        int present = 0;
        int late = 0;
        int latePeople = 0;
        for (Map<LocalDate, TimesheetDayView> byDay : days.values()) {
            int own = 0;
            for (TimesheetDayView day : byDay.values()) {
                if (day.dayType() != DayType.WORKING_DAY || day.firstIn() == null) {
                    continue;
                }
                present++;
                if (isLate(day)) {
                    own++;
                }
            }
            late += own;
            latePeople += own > 0 ? 1 : 0;
        }
        return present == 0 ? Optional.empty()
                : Optional.of(new TeamLateness(from, percent(late, present), late, latePeople));
    }

    /**
     * Chấm công ngày {@code day} của những người phải làm. Ngày WFH đã duyệt tính là WFH khi đã chấm vào, hoặc khi bảng
     * công đã cho trạng thái REMOTE (chính sách không yêu cầu chấm). Người không có dòng là chưa chấm.
     */
    static AttendanceToday attendance(Instant asOf, Set<UUID> expected, int onLeave,
                                      Map<UUID, Map<LocalDate, TimesheetDayView>> days, LocalDate day) {
        int present = 0;
        int remote = 0;
        int late = 0;
        for (UUID id : expected) {
            TimesheetDayView row = days.getOrDefault(id, Map.of()).get(day);
            if (row == null) {
                continue;
            }
            boolean checkedIn = row.firstIn() != null;
            if (row.remotePart() != null && (checkedIn || row.status() == TimesheetStatus.REMOTE)) {
                remote++;
            } else if (checkedIn) {
                present++;
            }
            if (checkedIn && isLate(row)) {
                late++;
            }
        }
        return new AttendanceToday(asOf, expected.size(), present, remote, late, onLeave,
                expected.size() - present - remote);
    }

    /** Đếm ngày {@code MISSING_OUT} chưa có công (chờ HR quyết), chia theo tháng {@code thisMonth} và các tháng trước. */
    static MissingOutPending missingOut(YearMonth thisMonth, Map<UUID, Map<LocalDate, TimesheetDayView>> days) {
        int current = 0;
        int previous = 0;
        for (Map<LocalDate, TimesheetDayView> byDay : days.values()) {
            for (TimesheetDayView day : byDay.values()) {
                if (day.status() != TimesheetStatus.MISSING_OUT || day.paidUnits() != null) {
                    continue;
                }
                if (YearMonth.from(day.workDate()).equals(thisMonth)) {
                    current++;
                } else {
                    previous++;
                }
            }
        }
        return new MissingOutPending(current, previous);
    }

    private static boolean isLate(TimesheetDayView day) {
        return day.lateMinutes() > 0 || day.status() == TimesheetStatus.LATE
                || day.status() == TimesheetStatus.LATE_EARLY;
    }

    private static int percent(long part, long whole) {
        return (int) Math.round(part * 100.0 / whole);
    }
}
