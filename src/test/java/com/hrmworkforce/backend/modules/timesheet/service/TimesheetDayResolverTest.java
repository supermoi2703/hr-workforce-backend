package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;
import com.hrmworkforce.backend.modules.calendar.enums.DayType;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveDay;
import com.hrmworkforce.backend.modules.leave.enums.LeavePart;
import com.hrmworkforce.backend.modules.timesheet.enums.PaidUnitsSource;
import com.hrmworkforce.backend.modules.timesheet.enums.TimesheetStatus;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetCalculator.Input;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetCalculator.Result;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetDayResolver.DayOverride;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetDayResolver.Resolved;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/*
 Kịch bản rút từ đặc tả: TS-12, 13, 14, 23, 25, 28b, 28d, 28i, 36, 39, 40, 41, 61, 64; Q2, Q9, Q13; KG-22, 60, 61.
 Ngày thường 8:00–17:00 (nghỉ trưa 12:00–13:00, H = 8 giờ), "hôm nay" sau ngày xét.
 */
class TimesheetDayResolverTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final LocalDate DAY = LocalDate.of(2026, 11, 2);
    private static final LocalDate TODAY = DAY.plusDays(3);
    private static final WorkSchedule EIGHT_TO_FIVE = WorkSchedule.ofStart(DayType.WORKING_DAY, LocalTime.of(8, 0));
    private static final WorkSchedule HOLIDAY = WorkSchedule.ofStart(DayType.HOLIDAY, LocalTime.of(8, 0));
    private static final WorkSchedule WEEKLY_OFF = WorkSchedule.ofStart(DayType.WEEKLY_OFF, LocalTime.of(8, 0));
    private static final UUID REF = UUID.randomUUID();

    // ---------- Hạng 1, 2: lễ, nghỉ tuần thắng mọi thứ (TS-12, 13, 14) ----------

    @Test
    void holidayBeatsDecisionAndKeepsItFlagged() {
        Resolved r = resolve(HOLIDAY, null, null, 0, null, null, decision("1"));
        assertThat(r.result().status()).isEqualTo(TimesheetStatus.HOLIDAY);
        assertThat(r.result().paidUnits()).isEqualByComparingTo("0");
        assertThat(r.source()).isEqualTo(PaidUnitsSource.SCAN);
        assertThat(r.decisionId()).isNull();
        assertThat(r.needsReview()).isTrue();
    }

    @Test
    void weeklyOffBeatsAdjustAndExplanation() {
        Resolved r = resolve(WEEKLY_OFF, null, null, 0, null, null,
                adjust(null, null, "1", null), explanation("08:00:00", "17:00:00"));
        assertThat(r.result().status()).isEqualTo(TimesheetStatus.OFF);
        assertThat(r.result().paidUnits()).isEqualByComparingTo("0");
        assertThat(r.source()).isEqualTo(PaidUnitsSource.SCAN);
        assertThat(r.needsReview()).isTrue();
    }

    @Test
    void holidayWithoutOverridesIsNotFlagged() {
        Resolved r = resolve(HOLIDAY, null, null, 0, null, null);
        assertThat(r.result().paidUnits()).isEqualByComparingTo("0");
        assertThat(r.needsReview()).isFalse();
    }

    // ---------- Hạng 3, 4: quyết định HR / sửa công thắng đơn duyệt sau (Q9, KG-60, 61) ----------

    @Test
    void hrDecisionFullBeatsFullDayUnpaidLeaveApprovedLater() {
        // KG-60: HR quyết ĐỦ, sau đó đơn nghỉ không lương cả ngày được duyệt.
        Resolved r = resolve(EIGHT_TO_FIVE, null, null, 0, leave(true, true, "0"), null, decision("1"));
        assertThat(r.result().paidUnits()).isEqualByComparingTo("1");
        assertThat(r.source()).isEqualTo(PaidUnitsSource.HR_DECISION);
        assertThat(r.decisionId()).isEqualTo(REF);
        assertThat(r.needsReview()).isTrue();
    }

    @Test
    void hrDecisionBeatsApprovedWfhAndStatusIsNotChangedAutomatically() {
        // KG-61: WFH cả ngày duyệt sau; status không bị đổi sang REMOTE, có cờ xem lại.
        Resolved r = resolve(EIGHT_TO_FIVE, "08:00:00", "17:00:00", 2, null, LeavePart.FULL_DAY, decision("1"));
        assertThat(r.result().status()).isEqualTo(TimesheetStatus.MISSING_OUT);
        assertThat(r.result().paidUnits()).isEqualByComparingTo("1");
        assertThat(r.needsReview()).isTrue();
    }

    @Test
    void hrDecisionKeepsLateMinutesAndMissingOutStatus() {
        // TS-36: đủ công do HR quyết vẫn giữ late_minutes; Q2 + chốt: status giữ MISSING_OUT kèm decision_id.
        Resolved r = resolve(EIGHT_TO_FIVE, "08:10:00", null, 1, null, null, decision("1"));
        assertThat(r.result().status()).isEqualTo(TimesheetStatus.MISSING_OUT);
        assertThat(r.result().lateMinutes()).isEqualTo(10);
        assertThat(r.result().paidUnits()).isEqualByComparingTo("1");
        assertThat(r.source()).isEqualTo(PaidUnitsSource.HR_DECISION);
        assertThat(r.decisionId()).isEqualTo(REF);
        assertThat(r.needsReview()).isFalse();
    }

    @Test
    void hrDecisionHalfAndZeroSetUnitsWithoutProportion() {
        // TS-25, 61: quyết định đặt công, không áp tỷ lệ giờ.
        assertThat(resolve(EIGHT_TO_FIVE, "08:00:00", null, 1, null, null, decision("0.5")).result().paidUnits())
                .isEqualByComparingTo("0.5");
        Resolved zero = resolve(EIGHT_TO_FIVE, "08:00:00", null, 1, null, null, decision("0"));
        assertThat(zero.result().paidUnits()).isNotNull().isEqualByComparingTo("0");
        assertThat(zero.source()).isEqualTo(PaidUnitsSource.HR_DECISION);
    }

    @Test
    void hrDecisionOnHalfDayLeaveUsesUnitsGivenBySource() {
        // G5: bean nguồn đã cộng phần nghỉ có lương (0,5 + 0,5); resolver dùng nguyên.
        Resolved r = resolve(EIGHT_TO_FIVE, "13:05:00", null, 1, leave(true, false, "0.5"), null, decision("1"));
        assertThat(r.result().paidUnits()).isEqualByComparingTo("1");
        assertThat(r.needsReview()).isFalse();
    }

    @Test
    void decisionWithoutUnitsIsRejected() {
        assertThatThrownBy(() -> resolve(EIGHT_TO_FIVE, "08:00:00", null, 1, null, null,
                Map.entry(PaidUnitsSource.HR_DECISION, new DayOverride(null, null, null, null, REF))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void hrAdjustBeatsFullDayLeaveAndFlagsIt() {
        // G2 + Q9: sửa công thắng cả nghỉ cả ngày duyệt sau.
        Resolved r = resolve(EIGHT_TO_FIVE, null, null, 0, leave(true, true, "1"), null,
                adjust(null, null, "0.5", null));
        assertThat(r.result().paidUnits()).isEqualByComparingTo("0.5");
        assertThat(r.source()).isEqualTo(PaidUnitsSource.HR_ADJUST);
        assertThat(r.needsReview()).isTrue();
    }

    @Test
    void hrAdjustBeatsHrDecision() {
        Resolved r = resolve(EIGHT_TO_FIVE, "08:00:00", null, 1, null, null,
                decision("1"), adjust(null, null, "0", null));
        assertThat(r.source()).isEqualTo(PaidUnitsSource.HR_ADJUST);
        assertThat(r.result().paidUnits()).isEqualByComparingTo("0");
        assertThat(r.decisionId()).isNull();
    }

    @Test
    void hrAdjustWithTimesRecomputesAndCanSetStatus() {
        // TS-41: sửa giờ vào / ra, tính lại như lần chấm thường (8:30–17:00 = 7,5/8 = 0,9).
        Resolved r = resolve(EIGHT_TO_FIVE, null, null, 0, null, null, adjust("08:30:00", "17:00:00", null, null));
        assertThat(r.result().status()).isEqualTo(TimesheetStatus.LATE);
        assertThat(r.result().paidUnits()).isEqualByComparingTo("0.9");
        assertThat(r.source()).isEqualTo(PaidUnitsSource.HR_ADJUST);
        assertThat(r.needsReview()).isFalse();
    }

    @Test
    void hrDecisionBeatsIncidentAndFlagsIt() {
        Resolved r = resolve(EIGHT_TO_FIVE, "08:00:00", null, 1, null, null, decision("0.5"), incident(null));
        assertThat(r.source()).isEqualTo(PaidUnitsSource.HR_DECISION);
        assertThat(r.result().paidUnits()).isEqualByComparingTo("0.5");
        assertThat(r.incidentId()).isNull();
        assertThat(r.needsReview()).isTrue();
    }

    // ---------- Hạng 5, 6: nghỉ cả ngày, WFH thắng giải trình và sự cố ----------

    @Test
    void fullDayLeaveBeatsExplanationAndIncident() {
        // TS-12, 28b: nghỉ cả ngày không lương, giải trình khai 8:00–17:00 không được áp.
        Resolved r = resolve(EIGHT_TO_FIVE, null, null, 0, leave(true, true, "0"), null,
                explanation("08:00:00", "17:00:00"), incident(null));
        assertThat(r.result().status()).isEqualTo(TimesheetStatus.LEAVE_UNPAID);
        assertThat(r.result().paidUnits()).isEqualByComparingTo("0");
        assertThat(r.source()).isEqualTo(PaidUnitsSource.SCAN);
        assertThat(r.needsReview()).isFalse();
    }

    @Test
    void approvedWfhWithPunchesBeatsExplanation() {
        // TS-12, 28d, 63: WFH đủ lần chấm đủ công, giải trình khai muộn không đổi kết quả.
        Resolved r = resolve(EIGHT_TO_FIVE, "08:00:00", "17:00:00", 2, null, LeavePart.FULL_DAY,
                explanation("10:00:00", "12:00:00"));
        assertThat(r.result().status()).isEqualTo(TimesheetStatus.REMOTE);
        assertThat(r.result().paidUnits()).isEqualByComparingTo("1");
        assertThat(r.source()).isEqualTo(PaidUnitsSource.SCAN);
    }

    // ---------- Hạng 7: giải trình duyệt, tính lại theo giờ khai (TS-39, 64) ----------

    @Test
    void explanationOnAbsentDayRecomputesWithRatio() {
        // KG-22: khai vào 8:30, ra 17:00: LATE 30 phút, E = 7,5 giờ, 7,5/8 = 0,9375, ra 0,9.
        Resolved r = resolve(EIGHT_TO_FIVE, null, null, 0, null, null, explanation("08:30:00", "17:00:00"));
        assertThat(r.result().status()).isEqualTo(TimesheetStatus.LATE);
        assertThat(r.result().lateMinutes()).isEqualTo(30);
        assertThat(r.result().paidUnits()).isEqualByComparingTo("0.9");
        assertThat(r.source()).isEqualTo(PaidUnitsSource.EXPLANATION);
    }

    @Test
    void explanationFillsMissingOutOfPunchedDay() {
        Resolved r = resolve(EIGHT_TO_FIVE, "08:00:00", null, 1, null, null, explanation(null, "17:00:00"));
        assertThat(r.result().status()).isEqualTo(TimesheetStatus.WORK);
        assertThat(r.result().paidUnits()).isEqualByComparingTo("1");
        assertThat(r.source()).isEqualTo(PaidUnitsSource.EXPLANATION);
    }

    @Test
    void explanationBeatsScanTimes() {
        // Hạng 7 trên hạng 9: giờ khai thay giờ quét 8:00–17:00.
        Resolved r = resolve(EIGHT_TO_FIVE, "08:00:00", "17:00:00", 2, null, null, explanation("09:00:00", "17:00:00"));
        assertThat(r.result().status()).isEqualTo(TimesheetStatus.LATE);
        assertThat(r.result().paidUnits()).isEqualByComparingTo("0.9");
        assertThat(r.source()).isEqualTo(PaidUnitsSource.EXPLANATION);
    }

    @Test
    void explanationWithoutTimesIsIgnored() {
        Resolved r = resolve(EIGHT_TO_FIVE, "08:00:00", "17:00:00", 2, null, null,
                Map.entry(PaidUnitsSource.EXPLANATION, new DayOverride(null, null, null, null, REF)));
        assertThat(r.source()).isEqualTo(PaidUnitsSource.SCAN);
        assertThat(r.result().paidUnits()).isEqualByComparingTo("1");
    }

    // ---------- Hạng 8: sự cố chỉ khi ABSENT / MISSING_OUT (TS-28i, 40) ----------

    @Test
    void incidentOnAbsentDayGivesIncidentStatusOneUnitAndFlag() {
        UUID incidentId = UUID.randomUUID();
        Resolved r = resolve(EIGHT_TO_FIVE, null, null, 0, null, null,
                Map.entry(PaidUnitsSource.INCIDENT, new DayOverride(null, null, null, null, incidentId)));
        assertThat(r.result().status()).isEqualTo(TimesheetStatus.INCIDENT);
        assertThat(r.result().paidUnits()).isEqualByComparingTo("1");
        assertThat(r.source()).isEqualTo(PaidUnitsSource.INCIDENT);
        assertThat(r.incidentId()).isEqualTo(incidentId);
        assertThat(r.needsReview()).isTrue();
    }

    @Test
    void incidentOnMissingOutDay() {
        Resolved r = resolve(EIGHT_TO_FIVE, "08:00:00", null, 1, null, null, incident(null));
        assertThat(r.result().status()).isEqualTo(TimesheetStatus.INCIDENT);
        assertThat(r.result().paidUnits()).isEqualByComparingTo("1");
    }

    @Test
    void incidentDoesNotApplyWhenScanHasBothPunches() {
        Resolved late = resolve(EIGHT_TO_FIVE, "08:30:00", "17:00:00", 2, null, null, incident(null));
        assertThat(late.result().status()).isEqualTo(TimesheetStatus.LATE);
        assertThat(late.source()).isEqualTo(PaidUnitsSource.SCAN);
        assertThat(late.incidentId()).isNull();
        assertThat(late.needsReview()).isFalse();
    }

    @Test
    void explanationBeatsIncidentWhenItFixesTheDay() {
        Resolved r = resolve(EIGHT_TO_FIVE, null, null, 0, null, null,
                explanation("08:00:00", "17:00:00"), incident(null));
        assertThat(r.source()).isEqualTo(PaidUnitsSource.EXPLANATION);
        assertThat(r.result().status()).isEqualTo(TimesheetStatus.WORK);
        assertThat(r.incidentId()).isNull();
    }

    @Test
    void incidentOnHalfDayLeaveAddsPaidLeavePart() {
        // Nghỉ sáng có lương 0,5 + phần làm buổi chiều theo sự cố 0,5.
        Resolved r = resolve(EIGHT_TO_FIVE, null, null, 0, leave(true, false, "0.5"), null, incident(null));
        assertThat(r.result().paidUnits()).isEqualByComparingTo("1");
    }

    // ---------- Hạng 9, 10: không có nguồn ghi đè ----------

    @Test
    void noOverridesReturnsScanUnchanged() {
        Input in = input(EIGHT_TO_FIVE, "08:00:00", "17:00:00", 2, null, null);
        Result scan = TimesheetCalculator.compute(in);
        Resolved r = TimesheetDayResolver.resolve(in, scan, Map.of());
        assertThat(r.result()).isEqualTo(scan);
        assertThat(r.source()).isEqualTo(PaidUnitsSource.SCAN);
        assertThat(r.decisionId()).isNull();
        assertThat(r.incidentId()).isNull();
        assertThat(r.needsReview()).isFalse();
    }

    @Test
    void missingOutWithoutDecisionStaysPendingWithNullUnits() {
        // Q2: chờ HR quyết = công null, không phải 0.
        Resolved r = resolve(EIGHT_TO_FIVE, "08:00:00", null, 1, null, null);
        assertThat(r.result().status()).isEqualTo(TimesheetStatus.MISSING_OUT);
        assertThat(r.result().paidUnits()).isNull();
        assertThat(r.source()).isEqualTo(PaidUnitsSource.SCAN);
    }

    @Test
    void absentWithoutOverridesIsZero() {
        Resolved r = resolve(EIGHT_TO_FIVE, null, null, 0, null, null);
        assertThat(r.result().status()).isEqualTo(TimesheetStatus.ABSENT);
        assertThat(r.result().paidUnits()).isEqualByComparingTo("0");
    }

    @Test
    void nullMapIsTreatedAsEmpty() {
        Input in = input(EIGHT_TO_FIVE, "08:00:00", "17:00:00", 2, null, null);
        Resolved r = TimesheetDayResolver.resolve(in, TimesheetCalculator.compute(in), null);
        assertThat(r.source()).isEqualTo(PaidUnitsSource.SCAN);
    }

    // ---------- Enum: hạng cố định ----------

    @Test
    void sourceRanksFollowTs12() {
        assertThat(PaidUnitsSource.HR_ADJUST.rank()).isLessThan(PaidUnitsSource.HR_DECISION.rank());
        assertThat(PaidUnitsSource.HR_DECISION.rank()).isLessThan(PaidUnitsSource.EXPLANATION.rank());
        assertThat(PaidUnitsSource.EXPLANATION.rank()).isLessThan(PaidUnitsSource.INCIDENT.rank());
        assertThat(PaidUnitsSource.INCIDENT.rank()).isLessThan(PaidUnitsSource.SCAN.rank());
        assertThat(PaidUnitsSource.HR_ADJUST.beatsApprovedLeave()).isTrue();
        assertThat(PaidUnitsSource.HR_DECISION.beatsApprovedLeave()).isTrue();
        assertThat(PaidUnitsSource.EXPLANATION.beatsApprovedLeave()).isFalse();
        assertThat(PaidUnitsSource.INCIDENT.beatsApprovedLeave()).isFalse();
        assertThat(PaidUnitsSource.SCAN.beatsApprovedLeave()).isFalse();
    }

    // ---------- Hàm hỗ trợ ----------

    @SafeVarargs
    private static Resolved resolve(WorkSchedule schedule, String in, String out, long count, LeaveDay leave,
                                    LeavePart remote, Map.Entry<PaidUnitsSource, DayOverride>... overrides) {
        Input input = input(schedule, in, out, count, leave, remote);
        Map<PaidUnitsSource, DayOverride> found = new EnumMap<>(PaidUnitsSource.class);
        for (Map.Entry<PaidUnitsSource, DayOverride> o : overrides) {
            found.put(o.getKey(), o.getValue());
        }
        return TimesheetDayResolver.resolve(input, TimesheetCalculator.compute(input), found);
    }

    private static Map.Entry<PaidUnitsSource, DayOverride> decision(String units) {
        return Map.entry(PaidUnitsSource.HR_DECISION, new DayOverride(null, null, new BigDecimal(units), null, REF));
    }

    private static Map.Entry<PaidUnitsSource, DayOverride> adjust(String in, String out, String units,
                                                                  TimesheetStatus status) {
        return Map.entry(PaidUnitsSource.HR_ADJUST, new DayOverride(at(in), at(out),
                units == null ? null : new BigDecimal(units), status, UUID.randomUUID()));
    }

    private static Map.Entry<PaidUnitsSource, DayOverride> explanation(String in, String out) {
        return Map.entry(PaidUnitsSource.EXPLANATION, new DayOverride(at(in), at(out), null, null, UUID.randomUUID()));
    }

    private static Map.Entry<PaidUnitsSource, DayOverride> incident(String units) {
        return Map.entry(PaidUnitsSource.INCIDENT, new DayOverride(null, null,
                units == null ? null : new BigDecimal(units), null, UUID.randomUUID()));
    }

    private static Input input(WorkSchedule schedule, String in, String out, long count, LeaveDay leave,
                               LeavePart remote) {
        return new Input(DAY, TODAY, schedule, at(in), at(out), count, ZONE, leave, remote, true, 50);
    }

    private static LeaveDay leave(boolean morning, boolean afternoon, String paid) {
        return new LeaveDay(DAY, morning, afternoon, new BigDecimal(paid), "TEST");
    }

    private static Instant at(String time) {
        return time == null ? null : DAY.atTime(LocalTime.parse(time)).atZone(ZONE).toInstant();
    }
}
