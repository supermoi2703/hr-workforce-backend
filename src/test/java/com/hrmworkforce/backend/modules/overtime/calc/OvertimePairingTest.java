package com.hrmworkforce.backend.modules.overtime.calc;

import com.hrmworkforce.backend.modules.overtime.enums.PunchIssue;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/*
 Bảng ví dụ ở ot-kpi.md mục 1.3 và kịch bản T4, T4b, T4d, T6, T7 (mục 6). Giờ làm thường 8:30-17:30, khung đêm
 22:00-06:00, làm tròn xuống bước 15 phút. Ngày làm việc 10/12/2026 (thứ Năm), thứ Bảy 12/12/2026.
 */
class OvertimePairingTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final LocalDate THURSDAY = LocalDate.of(2026, 12, 10);
    private static final LocalDate SATURDAY = LocalDate.of(2026, 12, 12);

    private static Instant at(LocalDate day, String time) {
        return day.atTime(LocalTime.parse(time)).atZone(ZONE).toInstant();
    }

    private static List<Instant> punches(LocalDate day, String... times) {
        return Arrays.stream(times).map(t -> at(day, t)).toList();
    }

    private static OvertimePairing.Result workingDay(List<Instant> punches, String from, String to) {
        return OvertimePairing.compute(new OvertimePairing.Input(punches, at(THURSDAY, from), at(THURSDAY, to),
                at(THURSDAY, "08:30"), at(THURSDAY, "17:30"), THURSDAY, ZONE, LocalTime.of(22, 0),
                LocalTime.of(6, 0), 15));
    }

    @Test
    void t4_stayOnUntil2045Pays165NormalMinutes() {
        OvertimePairing.Result r = workingDay(punches(THURSDAY, "08:58", "20:45"), "18:00", "21:00");
        assertThat(r.normalMinutes()).isEqualTo(165);
        assertThat(r.nightMinutes()).isZero();
        assertThat(r.issue()).isNull();
    }

    @Test
    void t4b_oddMinutesAreRoundedDownTo15() {
        OvertimePairing.Result r = workingDay(punches(THURSDAY, "08:58", "20:40"), "18:00", "21:00");
        assertThat(r.normalMinutes()).isEqualTo(150);
    }

    @Test
    void t6_leaveAndComeBackPays60NormalAnd60Night() {
        OvertimePairing.Result r = workingDay(punches(THURSDAY, "08:58", "18:01", "20:55", "23:10"), "21:00", "23:00");
        assertThat(r.normalMinutes()).isEqualTo(60);
        assertThat(r.nightMinutes()).isEqualTo(60);
        assertThat(r.presence()).hasSize(2);
    }

    @Test
    void t7_oddPunchCountPaysNothingAndWaitsForHr() {
        OvertimePairing.Result r = workingDay(punches(THURSDAY, "08:58", "18:01", "20:55"), "21:00", "23:00");
        assertThat(r.totalMinutes()).isZero();
        assertThat(r.issue()).isEqualTo(PunchIssue.ODD_PUNCHES);
    }

    @Test
    void stayingPastTheWindowIsNotPaid() {
        OvertimePairing.Result r = workingDay(punches(THURSDAY, "08:58", "22:00"), "18:00", "20:00");
        assertThat(r.normalMinutes()).isEqualTo(120);
        assertThat(r.nightMinutes()).isZero();
    }

    @Test
    void windowOverlappingWorkingHoursOnlyPaysTheTimeAfterTheSchedule() {
        OvertimePairing.Result r = workingDay(punches(THURSDAY, "08:58", "19:00"), "17:00", "19:00");
        assertThat(r.normalMinutes()).isEqualTo(90);
    }

    @Test
    void noPunchesPaysNothing() {
        OvertimePairing.Result r = workingDay(List.of(), "18:00", "21:00");
        assertThat(r.totalMinutes()).isZero();
        assertThat(r.issue()).isEqualTo(PunchIssue.NO_PUNCHES);
    }

    @Test
    void t4d_saturdayPastMidnightPays60DayAnd210Night() {
        List<Instant> punches = List.of(at(SATURDAY, "20:58"), at(SATURDAY.plusDays(1), "01:32"));
        OvertimePairing.Result r = OvertimePairing.compute(new OvertimePairing.Input(punches, at(SATURDAY, "21:00"),
                at(SATURDAY.plusDays(1), "01:30"), null, null, SATURDAY, ZONE, LocalTime.of(22, 0),
                LocalTime.of(6, 0), 15));
        assertThat(r.normalMinutes()).isEqualTo(60);
        assertThat(r.nightMinutes()).isEqualTo(210);
    }

    @Test
    void dayAndNightPartsAreRoundedSeparately() {
        // 21:01-22:59: 59 phút thường, 59 phút đêm, mỗi phần xuống 45
        OvertimePairing.Result r = workingDay(punches(THURSDAY, "21:01", "22:59"), "21:00", "23:00");
        assertThat(r.normalMinutes()).isEqualTo(45);
        assertThat(r.nightMinutes()).isEqualTo(45);
    }

    @Test
    void earlyMorningBeforeSixIsNightOnAnOffDay() {
        List<Instant> punches = punches(SATURDAY, "04:00", "08:00");
        OvertimePairing.Result r = OvertimePairing.compute(new OvertimePairing.Input(punches, at(SATURDAY, "04:00"),
                at(SATURDAY, "08:00"), null, null, SATURDAY, ZONE, LocalTime.of(22, 0), LocalTime.of(6, 0), 15));
        assertThat(r.nightMinutes()).isEqualTo(120);
        assertThat(r.normalMinutes()).isEqualTo(120);
    }
}
