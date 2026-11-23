package com.hrmworkforce.backend.modules.overtime.calc;

import com.hrmworkforce.backend.modules.overtime.enums.PunchIssue;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/*
 Tính giờ làm thêm thật từ lần chấm (ot-kpi.md mục 1.3). Hàm thuần, không đọc DB.
  1. lần chấm xếp theo giờ, ghép 1-2, 3-4, ... thành khoảng có mặt; số lần chấm lẻ thì trả 0 và ODD_PUNCHES
     (chờ HR), không có lần chấm thì 0 và NO_PUNCHES;
  2. giao khoảng có mặt với khung phiếu, bỏ phần trùng giờ làm thường trong lịch (workStart..workEnd, null = không
     phải làm);
  3. tách phần nằm trong khung đêm (nightStart..nightEnd, qua nửa đêm nếu nightStart > nightEnd);
  4. mỗi phần làm tròn xuống theo bước roundingMinutes.
 */
public final class OvertimePairing {

    private OvertimePairing() {
    }

    public record Input(List<Instant> punches, Instant otStart, Instant otEnd, Instant workStart, Instant workEnd,
                        LocalDate workDate, ZoneId zone, LocalTime nightStart, LocalTime nightEnd,
                        int roundingMinutes) {

        public Input {
            punches = punches == null ? List.of() : punches.stream().sorted().toList();
        }
    }

    public record Interval(Instant from, Instant to) {

        long seconds() {
            return to.getEpochSecond() - from.getEpochSecond();
        }
    }

    public record Result(int normalMinutes, int nightMinutes, PunchIssue issue, List<Interval> presence) {

        public int totalMinutes() {
            return normalMinutes + nightMinutes;
        }
    }

    public static Result compute(Input in) {
        List<Instant> punches = in.punches();
        if (punches.isEmpty()) {
            return new Result(0, 0, PunchIssue.NO_PUNCHES, List.of());
        }
        List<Interval> presence = presence(punches);
        if (punches.size() % 2 != 0) {
            return new Result(0, 0, PunchIssue.ODD_PUNCHES, presence);
        }
        List<Interval> paid = new ArrayList<>();
        for (Interval p : presence) {
            Interval inWindow = intersect(p, new Interval(in.otStart(), in.otEnd()));
            if (inWindow == null) {
                continue;
            }
            paid.addAll(in.workStart() == null || in.workEnd() == null ? List.of(inWindow)
                    : subtract(inWindow, new Interval(in.workStart(), in.workEnd())));
        }
        long nightSeconds = 0;
        long totalSeconds = 0;
        List<Interval> nights = nightWindows(in);
        for (Interval segment : paid) {
            totalSeconds += segment.seconds();
            for (Interval night : nights) {
                Interval part = intersect(segment, night);
                if (part != null) {
                    nightSeconds += part.seconds();
                }
            }
        }
        int step = Math.max(1, in.roundingMinutes());
        return new Result(roundDown((totalSeconds - nightSeconds) / 60, step), roundDown(nightSeconds / 60, step),
                null, presence);
    }

    // Khoảng có mặt từ các cặp lần chấm; lần chấm cuối lẻ bị bỏ.
    public static List<Interval> presence(List<Instant> sortedPunches) {
        List<Interval> result = new ArrayList<>();
        for (int i = 0; i + 1 < sortedPunches.size(); i += 2) {
            result.add(new Interval(sortedPunches.get(i), sortedPunches.get(i + 1)));
        }
        return result;
    }

    // Khung đêm của ngày trước, ngày làm thêm và ngày sau (phiếu qua nửa đêm).
    static List<Interval> nightWindows(Input in) {
        List<Interval> result = new ArrayList<>();
        boolean crossesMidnight = in.nightStart().isAfter(in.nightEnd());
        for (int offset = -1; offset <= 1; offset++) {
            LocalDate day = in.workDate().plusDays(offset);
            Instant from = day.atTime(in.nightStart()).atZone(in.zone()).toInstant();
            Instant to = (crossesMidnight ? day.plusDays(1) : day).atTime(in.nightEnd()).atZone(in.zone()).toInstant();
            if (from.isBefore(to)) {
                result.add(new Interval(from, to));
            }
        }
        return result;
    }

    private static Interval intersect(Interval a, Interval b) {
        Instant from = a.from().isAfter(b.from()) ? a.from() : b.from();
        Instant to = a.to().isBefore(b.to()) ? a.to() : b.to();
        return from.isBefore(to) ? new Interval(from, to) : null;
    }

    private static List<Interval> subtract(Interval a, Interval cut) {
        if (intersect(a, cut) == null) {
            return List.of(a);
        }
        List<Interval> result = new ArrayList<>();
        if (a.from().isBefore(cut.from())) {
            result.add(new Interval(a.from(), cut.from()));
        }
        if (cut.to().isBefore(a.to())) {
            result.add(new Interval(cut.to(), a.to()));
        }
        return result;
    }

    private static int roundDown(long minutes, int step) {
        return (int) (minutes / step * step);
    }
}
