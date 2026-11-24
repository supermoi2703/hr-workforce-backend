package com.hrmworkforce.backend.modules.timesheet;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.time.BusinessTime;
import com.hrmworkforce.backend.modules.calendar.enums.DayType;
import com.hrmworkforce.backend.modules.leave.enums.LeavePart;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDayView;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.TimesheetSummary;
import com.hrmworkforce.backend.modules.timesheet.dto.MissingOutDecisionDtos.DecisionChoice;
import com.hrmworkforce.backend.modules.timesheet.dto.MissingOutDecisionDtos.DecisionRequest;
import com.hrmworkforce.backend.modules.timesheet.enums.TimesheetStatus;
import com.hrmworkforce.backend.modules.timesheet.repository.TimesheetDayRepository;
import com.hrmworkforce.backend.modules.timesheet.service.MissingOutDecisionService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetQueryService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetService;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/*
 TimesheetQueryService trên DB thật. Viết từ kịch bản kich-ban-timesheet-query.md (mã TQ-xx), không từ hành vi của code.
 Dữ liệu là các dòng timesheet_days đã nằm sẵn (Query chỉ đọc); tháng 10/2026, giờ làm 8:00-17:00, hôm nay 13/11/2026.
 */
@Transactional
class TimesheetQueryServiceIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId ZONE = BusinessTime.ZONE;

    @Autowired
    private TimesheetQueryService service;
    @Autowired
    private TimesheetDayRepository repository;
    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private MissingOutDecisionService decisionService;
    @Autowired
    private TimesheetService timesheetService;

    private UUID office;
    private User hr;
    private UUID a;
    private UUID b;
    private UUID c;
    private UUID d;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        office = UUID.randomUUID();
        hr = people.person("tq.hr@test.com", RoleCodes.HR, office);
        a = people.person("tq.a@test.com", RoleCodes.EMPLOYEE, office).getEmployeeId();
        b = people.person("tq.b@test.com", RoleCodes.EMPLOYEE, office).getEmployeeId();
        c = people.person("tq.c@test.com", RoleCodes.EMPLOYEE, office).getEmployeeId();
        d = people.person("tq.d@test.com", RoleCodes.EMPLOYEE, office).getEmployeeId();
    }

    @AfterEach
    void logout() {
        people.logout();
    }

    // ---- ca biên: id rỗng, id không có dòng, khoảng ngày

    @Test
    void tq01_daysOfEmptyIds() {
        assertThat(service.daysOf(List.of(), oct(1), oct(31))).isEmpty();
    }

    @Test
    void tq02_summaryOfEmptyIds() {
        assertThat(service.summaryOf(List.of(), oct(1), oct(31))).isEmpty();
    }

    @Test
    void tq03_missingCheckoutsNobody() {
        row(a, oct(15)).save();

        assertThat(atNov13().missingCheckouts(oct(15))).isEmpty();
    }

    @Test
    void tq04_daysOfIdWithoutRowsHasKeyWithEmptyMap() {
        var result = service.daysOf(List.of(a), oct(1), oct(31));

        assertThat(result).containsOnlyKeys(a);
        assertThat(result.get(a)).isEmpty();
    }

    @Test
    void tq05_summaryOfIdWithoutRowsIsAllZero() {
        var result = service.summaryOf(List.of(a), oct(1), oct(31));

        assertThat(result).containsOnlyKeys(a);
        assertAllZero(result.get(a));
    }

    @Test
    void tq06_summaryOfMixedIds() {
        row(a, oct(15)).save();

        var result = service.summaryOf(List.of(a, b), oct(1), oct(31));

        assertThat(result).containsOnlyKeys(a, b);
        assertThat(result.get(a).paidUnits()).isEqualByComparingTo("1");
        assertAllZero(result.get(b));
    }

    @Test
    void tq07_singleDayRange() {
        row(a, oct(14)).save();
        row(a, oct(15)).save();
        row(a, oct(16)).save();

        assertThat(service.daysOf(List.of(a), oct(15), oct(15)).get(a)).containsOnlyKeys(oct(15));
        assertThat(service.summaryOf(List.of(a), oct(15), oct(15)).get(a).paidUnits()).isEqualByComparingTo("1");
    }

    @Test
    void tq08_wholeMonth() {
        for (LocalDate day : weekdays()) {
            row(a, day).save();
        }

        assertThat(service.daysOf(List.of(a), oct(1), oct(31)).get(a)).hasSize(22);
        TimesheetSummary s = service.summaryOf(List.of(a), oct(1), oct(31)).get(a);
        assertThat(s.paidUnits()).isEqualByComparingTo("22");
        assertThat(s.lateCount()).isZero();
        assertThat(s.earlyCount()).isZero();
    }

    @Test
    void tq09_rangeIncludesBothEnds() {
        row(a, LocalDate.of(2026, 9, 30)).save();
        row(a, oct(1)).save();
        row(a, oct(31)).save();
        row(a, LocalDate.of(2026, 11, 1)).save();

        assertThat(service.daysOf(List.of(a), oct(1), oct(31)).get(a)).containsOnlyKeys(oct(1), oct(31));
        assertThat(service.summaryOf(List.of(a), oct(1), oct(31)).get(a).paidUnits()).isEqualByComparingTo("2");
    }

    // ---- T7, CN, lễ (Q5: Query chỉ trả dòng đã lưu)

    @Test
    void tq10_saturdayRowIsOff() {
        row(a, oct(10)).type(DayType.WEEKLY_OFF).status(TimesheetStatus.OFF).pu("0").save();

        TimesheetDayView v = view(a, oct(10));
        assertThat(v.status()).isEqualTo(TimesheetStatus.OFF);
        assertThat(v.paidUnits()).isEqualByComparingTo("0");
        assertThat(service.summaryOf(List.of(a), oct(10), oct(10)).get(a).absentCount()).isZero();
    }

    @Test
    void tq10b_saturdaySundayWithoutRowsAreNotInvented() {
        row(a, oct(9)).save();
        row(a, oct(12)).save();

        assertThat(service.daysOf(List.of(a), oct(9), oct(12)).get(a)).containsOnlyKeys(oct(9), oct(12));
        assertThat(service.summaryOf(List.of(a), oct(9), oct(12)).get(a).paidUnits()).isEqualByComparingTo("2");
    }

    @Test
    void tq11_sundayRowIsOff() {
        row(a, oct(11)).type(DayType.WEEKLY_OFF).status(TimesheetStatus.OFF).pu("0").save();

        TimesheetDayView v = view(a, oct(11));
        assertThat(v.status()).isEqualTo(TimesheetStatus.OFF);
        assertThat(v.paidUnits()).isEqualByComparingTo("0");
    }

    @Test
    void tq12_saturdayWithPunchStaysOffAndUnpaid() {
        row(a, oct(10)).type(DayType.WEEKLY_OFF).status(TimesheetStatus.OFF).pu("0").in("08:00:00").save();

        assertThat(view(a, oct(10)).status()).isEqualTo(TimesheetStatus.OFF);
        assertThat(service.summaryOf(List.of(a), oct(10), oct(10)).get(a).paidUnits()).isEqualByComparingTo("0");
    }

    @Test
    void tq13_holidayNotPaid() {
        row(a, oct(20)).type(DayType.HOLIDAY).status(TimesheetStatus.HOLIDAY).pu("0").in("08:00:00").out("17:00:00")
                .save();

        assertThat(view(a, oct(20)).status()).isEqualTo(TimesheetStatus.HOLIDAY);
        assertThat(service.summaryOf(List.of(a), oct(20), oct(20)).get(a).paidUnits()).isEqualByComparingTo("0");
    }

    @Test
    void tq13b_holidayWithoutRowIsNotInvented() {
        row(a, oct(19)).save();
        row(a, oct(21)).save();

        assertThat(service.daysOf(List.of(a), oct(19), oct(21)).get(a)).containsOnlyKeys(oct(19), oct(21));
        assertThat(service.summaryOf(List.of(a), oct(19), oct(21)).get(a).paidUnits()).isEqualByComparingTo("2");
    }

    @Test
    void tq14_makeUpSaturdayWorked() {
        row(a, oct(17)).in("08:00:00").out("17:00:00").save();

        TimesheetDayView v = view(a, oct(17));
        assertThat(v.status()).isEqualTo(TimesheetStatus.WORK);
        assertThat(v.paidUnits()).isEqualByComparingTo("1");
        assertThat(service.summaryOf(List.of(a), oct(17), oct(17)).get(a).paidUnits()).isEqualByComparingTo("1");
    }

    @Test
    void tq15_makeUpSaturdayAbsent() {
        row(a, oct(17)).status(TimesheetStatus.ABSENT).pu("0").save();

        TimesheetDayView v = view(a, oct(17));
        assertThat(v.status()).isEqualTo(TimesheetStatus.ABSENT);
        assertThat(v.paidUnits()).isEqualByComparingTo("0");
        assertThat(service.summaryOf(List.of(a), oct(17), oct(17)).get(a).absentCount()).isEqualTo(1);
    }

    // ---- giờ vào / ra (Query trả đúng số đã lưu)

    @Test
    void tq16_onTime() {
        row(a, oct(15)).in("08:00:00").out("17:00:00").worked(480).save();

        TimesheetDayView v = view(a, oct(15));
        assertThat(v.status()).isEqualTo(TimesheetStatus.WORK);
        assertThat(v.lateMinutes()).isZero();
        assertThat(v.earlyMinutes()).isZero();
        assertThat(v.paidUnits()).isEqualByComparingTo("1");
        assertThat(v.workedMinutes()).isEqualTo(480);
    }

    @Test
    void tq17_oneSecondLate() {
        row(a, oct(15)).status(TimesheetStatus.LATE).in("08:00:01").out("17:00:00").late(1).save();

        TimesheetDayView v = view(a, oct(15));
        assertThat(v.status()).isEqualTo(TimesheetStatus.LATE);
        assertThat(v.lateMinutes()).isEqualTo(1);
        assertThat(v.paidUnits()).isEqualByComparingTo("1");
    }

    @Test
    void tq18_fiftyNineSecondsLateRoundsUp() {
        row(a, oct(15)).status(TimesheetStatus.LATE).in("08:00:59").out("17:00:00").late(1).save();

        assertThat(view(a, oct(15)).lateMinutes()).isEqualTo(1);
        assertThat(service.summaryOf(List.of(a), oct(15), oct(15)).get(a).lateMinutes()).isEqualTo(1);
    }

    @Test
    void tq19_lateWithSeconds() {
        row(a, oct(15)).status(TimesheetStatus.LATE).in("08:05:30").out("17:00:00").late(6).save();

        assertThat(view(a, oct(15)).lateMinutes()).isEqualTo(6);
        assertThat(service.summaryOf(List.of(a), oct(15), oct(15)).get(a).lateMinutes()).isEqualTo(6);
    }

    @Test
    void tq20_earlyOneSecond() {
        row(a, oct(15)).status(TimesheetStatus.EARLY).in("07:59:59").out("16:59:59").early(1).save();

        TimesheetDayView v = view(a, oct(15));
        assertThat(v.status()).isEqualTo(TimesheetStatus.EARLY);
        assertThat(v.earlyMinutes()).isEqualTo(1);
        assertThat(v.lateMinutes()).isZero();
        assertThat(v.paidUnits()).isEqualByComparingTo("1");
    }

    @Test
    void tq21_lateLongStayLateNoCompensation() {
        row(a, oct(15)).status(TimesheetStatus.LATE).in("08:45:00").out("18:30:00").late(45).save();

        TimesheetDayView v = view(a, oct(15));
        assertThat(v.lateMinutes()).isEqualTo(45);
        assertThat(v.earlyMinutes()).isZero();
        assertThat(v.paidUnits()).isEqualByComparingTo("1");
    }

    @Test
    void tq22_workedMinutesExcludeLunch() {
        row(a, oct(15)).in("11:00:00").out("15:00:00").worked(180).save();

        assertThat(view(a, oct(15)).workedMinutes()).isEqualTo(180);
    }

    @Test
    void tq23_lateAndEarly() {
        row(a, oct(15)).status(TimesheetStatus.LATE_EARLY).in("08:10:00").out("16:50:00").late(10).early(10).save();

        TimesheetDayView v = view(a, oct(15));
        assertThat(v.status()).isEqualTo(TimesheetStatus.LATE_EARLY);
        assertThat(v.lateMinutes()).isEqualTo(10);
        assertThat(v.earlyMinutes()).isEqualTo(10);
        assertThat(v.paidUnits()).isEqualByComparingTo("1");
    }

    // ---- WFH, nghỉ, ngoài văn phòng

    @Test
    void tq24_outsideOfficeFlag() {
        row(a, oct(14)).in("08:00:00").out("17:00:00").outside().save();

        assertThat(view(a, oct(14)).status()).isEqualTo(TimesheetStatus.WORK);
        assertThat(view(a, oct(14)).outsideOffice()).isTrue();
        assertThat(service.summaryOf(List.of(a), oct(14), oct(14)).get(a).outsideOfficeCount()).isEqualTo(1);
    }

    @Test
    void tq25_remoteFullDay() {
        row(a, oct(14)).status(TimesheetStatus.REMOTE).remote(LeavePart.FULL_DAY).in("08:00:00").out("17:00:00").save();

        TimesheetDayView v = view(a, oct(14));
        assertThat(v.status()).isEqualTo(TimesheetStatus.REMOTE);
        assertThat(v.paidUnits()).isEqualByComparingTo("1");
        assertThat(v.remotePart()).isEqualTo(LeavePart.FULL_DAY);
        TimesheetSummary s = service.summaryOf(List.of(a), oct(14), oct(14)).get(a);
        assertThat(s.remoteDays()).isEqualByComparingTo("1");
        assertThat(s.paidUnits()).isEqualByComparingTo("1");
    }

    @Test
    void tq26_remoteMissingOutPaidUnitsIsNull() {
        row(a, oct(14)).status(TimesheetStatus.MISSING_OUT).remote(LeavePart.FULL_DAY).in("08:00:00").pu(null).save();

        TimesheetDayView v = view(a, oct(14));
        assertThat(v.status()).isEqualTo(TimesheetStatus.MISSING_OUT);
        assertThat(v.paidUnits()).isNull();
        assertThat(v.remotePart()).isEqualTo(LeavePart.FULL_DAY);
        TimesheetSummary s = service.summaryOf(List.of(a), oct(14), oct(14)).get(a);
        assertThat(s.paidUnits()).isEqualByComparingTo("0");
    }

    @Test
    void tq27_remoteHalfDay() {
        row(a, oct(14)).status(TimesheetStatus.REMOTE).remote(LeavePart.MORNING).in("08:00:00").out("17:00:00").save();

        TimesheetDayView v = view(a, oct(14));
        assertThat(v.status()).isEqualTo(TimesheetStatus.REMOTE);
        assertThat(v.paidUnits()).isEqualByComparingTo("1");
        assertThat(v.remotePart()).isEqualTo(LeavePart.MORNING);
        assertThat(service.summaryOf(List.of(a), oct(14), oct(14)).get(a).remoteDays()).isEqualByComparingTo("0.5");
    }

    @Test
    void tq28_fullDayLeavePaidAndUnpaid() {
        row(a, oct(14)).status(TimesheetStatus.LEAVE_PAID).leave(LeavePart.FULL_DAY, "ANNUAL").save();
        row(a, oct(15)).status(TimesheetStatus.LEAVE_UNPAID).leave(LeavePart.FULL_DAY, "UNPAID").pu("0").save();

        assertThat(view(a, oct(14)).paidUnits()).isEqualByComparingTo("1");
        assertThat(view(a, oct(15)).paidUnits()).isEqualByComparingTo("0");
        assertThat(view(a, oct(14)).leavePart()).isEqualTo(LeavePart.FULL_DAY);
        TimesheetSummary s = service.summaryOf(List.of(a), oct(14), oct(15)).get(a);
        assertThat(s.leaveDays()).isEqualByComparingTo("2");
        assertThat(s.paidUnits()).isEqualByComparingTo("1");
    }

    @Test
    void tq29_halfDayMorningLeaveThenLate() {
        row(a, oct(14)).status(TimesheetStatus.LATE).leave(LeavePart.MORNING, "ANNUAL").in("13:00:01").out("17:00:00")
                .late(1).save();

        TimesheetDayView v = view(a, oct(14));
        assertThat(v.status()).isEqualTo(TimesheetStatus.LATE);
        assertThat(v.lateMinutes()).isEqualTo(1);
        assertThat(v.paidUnits()).isEqualByComparingTo("1");
        assertThat(v.leavePart()).isEqualTo(LeavePart.MORNING);
        assertThat(service.summaryOf(List.of(a), oct(14), oct(14)).get(a).leaveDays()).isEqualByComparingTo("0.5");
    }

    @Test
    void tq30_halfDayUnpaidLeave() {
        row(a, oct(14)).leave(LeavePart.AFTERNOON, "UNPAID").in("08:00:00").out("12:00:00").pu("0.5").save();

        TimesheetDayView v = view(a, oct(14));
        assertThat(v.paidUnits()).isEqualByComparingTo("0.5");
        assertThat(v.lateMinutes()).isZero();
        assertThat(v.earlyMinutes()).isZero();
        assertThat(service.summaryOf(List.of(a), oct(14), oct(14)).get(a).leaveDays()).isEqualByComparingTo("0.5");
    }

    @Test
    void tq30b_remoteMorningAndLeaveAfternoon() {
        row(a, oct(14)).status(TimesheetStatus.REMOTE).remote(LeavePart.MORNING).leave(LeavePart.AFTERNOON, "ANNUAL")
                .in("08:00:00").save();

        TimesheetDayView v = view(a, oct(14));
        assertThat(v.paidUnits()).isEqualByComparingTo("1");
        assertThat(v.remotePart()).isEqualTo(LeavePart.MORNING);
        assertThat(v.leavePart()).isEqualTo(LeavePart.AFTERNOON);
        TimesheetSummary s = service.summaryOf(List.of(a), oct(14), oct(14)).get(a);
        assertThat(s.remoteDays()).isEqualByComparingTo("0.5");
        assertThat(s.leaveDays()).isEqualByComparingTo("0.5");
    }

    // ---- MISSING_OUT và quyết định HR

    @Test
    void tq31_missingOutPendingPaidUnitsNull() {
        row(a, oct(15)).status(TimesheetStatus.MISSING_OUT).in("08:02:00").late(2).pu(null).save();

        TimesheetDayView v = view(a, oct(15));
        assertThat(v.status()).isEqualTo(TimesheetStatus.MISSING_OUT);
        assertThat(v.lateMinutes()).isEqualTo(2);
        assertThat(v.earlyMinutes()).isZero();
        assertThat(v.paidUnits()).isNull();
        TimesheetSummary s = service.summaryOf(List.of(a), oct(15), oct(15)).get(a);
        assertThat(s.missingOutCount()).isEqualTo(1);
        assertThat(s.paidUnits()).isEqualByComparingTo("0");
        assertThat(s.lateCount()).isEqualTo(1);
        assertThat(s.lateMinutes()).isEqualTo(2);
    }

    @Test
    void tq32_afterHrDecisionFull() {
        missingOut(a, oct(15));
        decide(a, oct(15), DecisionChoice.FULL);

        TimesheetDayView v = view(a, oct(15));
        assertDecided(a, oct(15));
        assertThat(v.paidUnits()).isEqualByComparingTo("1");
        assertThat(v.lateMinutes()).isEqualTo(2);
        assertThat(atNov13().missingCheckouts(oct(15))).doesNotContain(a);
        assertThat(service.summaryOf(List.of(a), oct(15), oct(15)).get(a).paidUnits()).isEqualByComparingTo("1");
    }

    @Test
    void tq33_afterHrDecisionHalf() {
        missingOut(a, oct(15));
        decide(a, oct(15), DecisionChoice.HALF);

        TimesheetDayView v = view(a, oct(15));
        assertDecided(a, oct(15));
        assertThat(v.paidUnits()).isEqualByComparingTo("0.5");
        assertThat(atNov13().missingCheckouts(oct(15))).doesNotContain(a);
        assertThat(service.summaryOf(List.of(a), oct(15), oct(15)).get(a).paidUnits()).isEqualByComparingTo("0.5");
    }

    @Test
    void tq34_afterHrDecisionZero() {
        missingOut(a, oct(15));
        decide(a, oct(15), DecisionChoice.ZERO);

        TimesheetDayView v = view(a, oct(15));
        assertDecided(a, oct(15));
        assertThat(v.paidUnits()).isNotNull();
        assertThat(v.paidUnits()).isEqualByComparingTo("0");
        assertThat(v.lateMinutes()).isEqualTo(2);
        assertThat(atNov13().missingCheckouts(oct(15))).doesNotContain(a);
        assertThat(service.summaryOf(List.of(a), oct(15), oct(15)).get(a).paidUnits()).isEqualByComparingTo("0");
    }

    @Test
    void tq35_pendingAndDecidedDays() {
        missingOut(a, oct(15));
        missingOut(a, oct(16));
        decide(a, oct(16), DecisionChoice.HALF);

        TimesheetSummary s = service.summaryOf(List.of(a), oct(15), oct(16)).get(a);
        assertThat(view(a, oct(15)).paidUnits()).isNull();
        assertThat(view(a, oct(16)).paidUnits()).isEqualByComparingTo("0.5");
        assertThat(s.missingOutCount()).isEqualTo(1);
        assertThat(s.paidUnits()).isEqualByComparingTo("0.5");
    }

    @Test
    void tq35b_decidedDayLeavesMissingCheckouts() {
        missingOut(a, oct(15));
        missingOut(b, oct(15));
        decide(b, oct(15), DecisionChoice.FULL);

        assertThat(atNov13().missingCheckouts(oct(15))).containsExactly(a);
    }

    // ---- missingCheckouts

    @Test
    void tq36_inProgressYesterdayIsListed() {
        row(a, nov(12)).status(TimesheetStatus.IN_PROGRESS).in("08:00:00").pu(null).save();

        assertThat(atNov13().missingCheckouts(nov(12))).containsExactly(a);
    }

    @Test
    void tq36b_missingOutPastIsListed() {
        row(a, nov(12)).status(TimesheetStatus.MISSING_OUT).in("08:00:00").pu(null).save();

        assertThat(atNov13().missingCheckouts(nov(12))).containsExactly(a);
    }

    @Test
    void tq37_inProgressTodayNotListed() {
        row(a, nov(13)).status(TimesheetStatus.IN_PROGRESS).in("08:00:00").pu(null).save();

        assertThat(atNov13().missingCheckouts(nov(13))).isEmpty();
    }

    @Test
    void tq37b_todayAndFutureEmptyByOfficeTimezone() {
        row(a, nov(13)).status(TimesheetStatus.MISSING_OUT).in("08:00:00").pu(null).save();
        row(b, nov(14)).status(TimesheetStatus.IN_PROGRESS).in("08:00:00").pu(null).save();
        row(c, nov(12)).status(TimesheetStatus.MISSING_OUT).in("08:00:00").pu(null).save();
        // 13/11 00:30 giờ văn phòng = 12/11 17:30 UTC. Theo UTC thì hôm nay là 12/11 (12/11 sẽ bị coi là chưa qua),
        // theo văn phòng hôm nay là 13/11 nên 12/11 đã qua.
        TimesheetQueryService atMidnight = new TimesheetQueryService(repository, null, null, null,
                Clock.fixed(Instant.parse("2026-11-12T17:30:00Z"), ZONE));

        assertThat(atMidnight.missingCheckouts(nov(13))).isEmpty();
        assertThat(atMidnight.missingCheckouts(nov(14))).isEmpty();
        assertThat(atMidnight.missingCheckouts(nov(12))).containsExactly(c);
    }

    @Test
    void tq38_mixedStatusesList() {
        row(a, oct(15)).status(TimesheetStatus.MISSING_OUT).in("08:00:00").pu(null).save();
        row(b, oct(15)).in("08:00:00").out("17:00:00").save();
        row(c, oct(15)).status(TimesheetStatus.ABSENT).pu("0").save();
        row(d, oct(15)).status(TimesheetStatus.IN_PROGRESS).in("08:00:00").pu(null).save();

        assertThat(atNov13().missingCheckouts(oct(15))).containsExactlyInAnyOrder(a, d);
    }

    @Test
    void tq39_incidentNotMissingCheckout() {
        // Công của INCIDENT hoãn (điểm mở 3): chỉ kiểm không vào danh sách thiếu giờ ra, không đếm vắng / thiếu giờ ra.
        row(a, oct(15)).status(TimesheetStatus.INCIDENT).save();

        assertThat(atNov13().missingCheckouts(oct(15))).isEmpty();
        TimesheetSummary s = service.summaryOf(List.of(a), oct(15), oct(15)).get(a);
        assertThat(s.absentCount()).isZero();
        assertThat(s.missingOutCount()).isZero();
    }

    // ---- tổng hợp

    @Test
    void tq40_holidayNotAddedToPaidDays() {
        for (LocalDate day : weekdays()) {
            if (day.equals(oct(20))) {
                row(a, day).type(DayType.HOLIDAY).status(TimesheetStatus.HOLIDAY).pu("0").save();
            } else {
                row(a, day).save();
            }
        }

        assertThat(service.summaryOf(List.of(a), oct(1), oct(31)).get(a).paidUnits()).isEqualByComparingTo("21");
    }

    @Test
    void tq41_mixedMonthSummary() {
        mixedMonth(a);

        TimesheetSummary s = service.summaryOf(List.of(a), oct(1), oct(31)).get(a);
        assertThat(s.paidUnits()).isEqualByComparingTo("19");
        assertThat(s.lateCount()).isEqualTo(2);
        assertThat(s.lateMinutes()).isEqualTo(7);
        assertThat(s.earlyCount()).isEqualTo(1);
        assertThat(s.earlyMinutes()).isEqualTo(3);
        assertThat(s.absentCount()).isEqualTo(1);
        assertThat(s.missingOutCount()).isEqualTo(1);
        assertThat(s.leaveDays()).isEqualByComparingTo("2");
        assertThat(s.remoteDays()).isEqualByComparingTo("1");
    }

    @Test
    void tq42_hrDecidedDaysAreAdded() {
        missingOut(a, oct(15));
        missingOut(a, oct(16));
        decide(a, oct(15), DecisionChoice.FULL);
        decide(a, oct(16), DecisionChoice.ZERO);

        TimesheetSummary s = service.summaryOf(List.of(a), oct(15), oct(16)).get(a);
        assertThat(s.paidUnits()).isEqualByComparingTo("1");
        assertThat(view(a, oct(15)).paidUnits()).isEqualByComparingTo("1");
        assertThat(view(a, oct(16)).paidUnits()).isEqualByComparingTo("0");
    }

    @Test
    void tq43_missingOutStillCountsLate() {
        row(a, oct(15)).status(TimesheetStatus.MISSING_OUT).in("08:02:00").late(2).pu(null).save();

        TimesheetSummary s = service.summaryOf(List.of(a), oct(15), oct(15)).get(a);
        assertThat(s.lateCount()).isEqualTo(1);
        assertThat(s.lateMinutes()).isEqualTo(2);
        assertThat(s.missingOutCount()).isEqualTo(1);
    }

    @Test
    void tq44_manyPeopleManyDaysNoMixing() {
        row(a, oct(14)).save();
        row(a, oct(15)).status(TimesheetStatus.LATE).late(5).save();
        row(a, oct(16)).status(TimesheetStatus.ABSENT).pu("0").save();
        row(b, oct(14)).status(TimesheetStatus.EARLY).early(3).save();
        row(b, oct(15)).leave(LeavePart.FULL_DAY, "ANNUAL").status(TimesheetStatus.LEAVE_PAID).save();
        row(b, oct(16)).save();
        row(c, oct(14)).status(TimesheetStatus.ABSENT).pu("0").save();
        row(c, oct(15)).status(TimesheetStatus.REMOTE).remote(LeavePart.FULL_DAY).save();
        row(c, oct(16)).status(TimesheetStatus.LATE).late(9).save();

        var days = service.daysOf(List.of(a, b, c), oct(14), oct(16));

        assertThat(days).containsOnlyKeys(a, b, c);
        days.values().forEach(m -> assertThat(m).hasSize(3));
        assertThat(days.get(a).get(oct(15)).lateMinutes()).isEqualTo(5);
        assertThat(days.get(b).get(oct(14)).earlyMinutes()).isEqualTo(3);
        assertThat(days.get(c).get(oct(14)).status()).isEqualTo(TimesheetStatus.ABSENT);
        var sums = service.summaryOf(List.of(a, b, c), oct(14), oct(16));
        assertThat(sums.get(a).paidUnits()).isEqualByComparingTo("2");
        assertThat(sums.get(a).absentCount()).isEqualTo(1);
        assertThat(sums.get(b).leaveDays()).isEqualByComparingTo("1");
        assertThat(sums.get(b).earlyMinutes()).isEqualTo(3);
        assertThat(sums.get(c).remoteDays()).isEqualByComparingTo("1");
        assertThat(sums.get(c).lateMinutes()).isEqualTo(9);
        assertThat(sums.get(c).absentCount()).isEqualTo(1);
    }

    @Test
    void tq45_daySummariesAddUpToMonth() {
        mixedMonth(a);
        BigDecimal paid = BigDecimal.ZERO;
        BigDecimal leave = BigDecimal.ZERO;
        BigDecimal remote = BigDecimal.ZERO;
        int lateCount = 0, lateMin = 0, earlyCount = 0, earlyMin = 0, absent = 0, missing = 0;
        for (int day = 1; day <= 31; day++) {
            TimesheetSummary s = service.summaryOf(List.of(a), oct(day), oct(day)).get(a);
            paid = paid.add(s.paidUnits());
            leave = leave.add(s.leaveDays());
            remote = remote.add(s.remoteDays());
            lateCount += s.lateCount();
            lateMin += s.lateMinutes();
            earlyCount += s.earlyCount();
            earlyMin += s.earlyMinutes();
            absent += s.absentCount();
            missing += s.missingOutCount();
        }

        TimesheetSummary month = service.summaryOf(List.of(a), oct(1), oct(31)).get(a);
        assertThat(paid).isEqualByComparingTo(month.paidUnits());
        assertThat(leave).isEqualByComparingTo(month.leaveDays());
        assertThat(remote).isEqualByComparingTo(month.remoteDays());
        assertThat(lateCount).isEqualTo(month.lateCount());
        assertThat(lateMin).isEqualTo(month.lateMinutes());
        assertThat(earlyCount).isEqualTo(month.earlyCount());
        assertThat(earlyMin).isEqualTo(month.earlyMinutes());
        assertThat(absent).isEqualTo(month.absentCount());
        assertThat(missing).isEqualTo(month.missingOutCount());
    }

    @Test
    void tq46_duplicateIdsNotDoubled() {
        row(a, oct(15)).save();
        row(b, oct(15)).save();

        assertThat(service.daysOf(List.of(a, a, b), oct(15), oct(15))).containsOnlyKeys(a, b);
        var sums = service.summaryOf(List.of(a, a, b), oct(15), oct(15));
        assertThat(sums).containsOnlyKeys(a, b);
        assertThat(sums.get(a).paidUnits()).isEqualByComparingTo("1");
    }

    @Test
    void tq47_noScopeFiltering() {
        // Query không biết người gọi là ai: người ngoài team vẫn trả đủ dữ liệu (module gọi tự kiểm tra quyền).
        row(b, oct(15)).status(TimesheetStatus.LATE).late(4).save();

        assertThat(service.daysOf(List.of(b), oct(15), oct(15)).get(b)).containsKey(oct(15));
        assertThat(service.summaryOf(List.of(b), oct(15), oct(15)).get(b).lateMinutes()).isEqualTo(4);
    }

    @Test
    void tq48_repeatedCallsEqual() {
        mixedMonth(a);
        TimesheetQueryService atNov = atNov13();

        assertThat(service.daysOf(List.of(a), oct(1), oct(31))).isEqualTo(service.daysOf(List.of(a), oct(1), oct(31)));
        assertThat(service.summaryOf(List.of(a), oct(1), oct(31)))
                .isEqualTo(service.summaryOf(List.of(a), oct(1), oct(31)));
        assertThat(atNov.missingCheckouts(oct(15))).isEqualTo(atNov.missingCheckouts(oct(15)));
    }

    @Test
    void tq49_callsDoNotWrite() {
        mixedMonth(a);
        row(b, nov(12)).status(TimesheetStatus.IN_PROGRESS).in("08:00:00").pu(null).save();
        List<Map<String, Object>> before = snapshot();

        service.daysOf(List.of(a, b), oct(1), nov(30));
        service.summaryOf(List.of(a, b), oct(1), nov(30));
        atNov13().missingCheckouts(nov(12));

        assertThat(snapshot()).isEqualTo(before);
        assertThat(jdbc.queryForObject("select status from timesheet_days where employee_id = ? and work_date = ?",
                String.class, b, nov(12))).isEqualTo("IN_PROGRESS");
    }

    @Test
    @Disabled("Cần dựng 1.000 nhân viên (FK employees) + 22.000 dòng; chưa có fixture. Chưa đo ngưỡng dưới 2 giây")
    void tq50_largeBatchUnderTwoSeconds() {
    }

    // ---- tham số sai (Q8)

    @Test
    void tq51_daysOfFromAfterTo() {
        assertThatThrownBy(() -> service.daysOf(List.of(a), oct(31), oct(1))).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
    }

    @Test
    void tq52_summaryOfFromAfterTo() {
        assertThatThrownBy(() -> service.summaryOf(List.of(a), oct(31), oct(1))).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
    }

    @Test
    void tq53_nullArguments() {
        assertThatThrownBy(() -> service.daysOf(null, oct(1), oct(31))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.daysOf(List.of(a), null, oct(31))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.daysOf(List.of(a), oct(1), null)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.summaryOf(null, oct(1), oct(31))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.summaryOf(List.of(a), null, oct(31))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.summaryOf(List.of(a), oct(1), null)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.missingCheckouts(null)).isInstanceOf(BusinessException.class);
    }

    // ---- hỗ trợ

    // Ngày MISSING_OUT thật (dựng bằng lần chấm + tính lại): vào 8:32 (giờ mặc định 8:30, muộn 2 phút), không có giờ ra.
    private void missingOut(UUID employee, LocalDate day) {
        jdbc.update("""
                insert into attendance_punches (employee_id, office_id, work_date, punched_at, source)
                values (?, ?, ?, ?, 'KIOSK')""", employee, office, day,
                Timestamp.from(day.atTime(LocalTime.of(8, 32)).atZone(ZONE).toInstant()));
        timesheetService.recompute(employee, day);
        assertThat(jdbc.queryForMap("select status, paid_units, late_minutes from timesheet_days "
                + "where employee_id = ? and work_date = ?", employee, day))
                .containsEntry("status", "MISSING_OUT").containsEntry("paid_units", null)
                .containsEntry("late_minutes", 2);
    }

    // HR quyết qua service mới (người quyết là HR cùng văn phòng, khác chủ ngày công).
    private void decide(UUID employee, LocalDate day, DecisionChoice choice) {
        people.login(hr);
        decisionService.decide(new DecisionRequest(employee, day, choice, "HR quyết", null));
    }

    // Đã quyết: công khác null, nguồn HR_DECISION, có decision_id; status giữ MISSING_OUT (hợp đồng chốt: kèm decision_id).
    private void assertDecided(UUID employee, LocalDate day) {
        Map<String, Object> row = jdbc.queryForMap("select status, paid_units, paid_units_source, decision_id "
                + "from timesheet_days where employee_id = ? and work_date = ?", employee, day);
        assertThat(row.get("paid_units")).isNotNull();
        assertThat(row.get("paid_units_source")).isEqualTo("HR_DECISION");
        assertThat(row.get("decision_id")).isNotNull();
        assertThat(row.get("status")).isEqualTo("MISSING_OUT");
    }

    private TimesheetDayView view(UUID employee, LocalDate day) {
        return service.daysOf(List.of(employee), day, day).get(employee).get(day);
    }

    private TimesheetQueryService atNov13() {
        return new TimesheetQueryService(repository, null, null, null,
                Clock.fixed(ZonedDateTime.of(2026, 11, 13, 10, 0, 0, 0, ZONE).toInstant(), ZONE));
    }

    private List<Map<String, Object>> snapshot() {
        return jdbc.queryForList("select id, status, version, updated_at, computed_at, paid_units from timesheet_days "
                + "order by id");
    }

    private static void assertAllZero(TimesheetSummary s) {
        assertThat(s.paidUnits()).isEqualByComparingTo("0");
        assertThat(s.lateCount()).isZero();
        assertThat(s.lateMinutes()).isZero();
        assertThat(s.earlyCount()).isZero();
        assertThat(s.earlyMinutes()).isZero();
        assertThat(s.absentCount()).isZero();
        assertThat(s.missingOutCount()).isZero();
        assertThat(s.leaveDays()).isEqualByComparingTo("0");
        assertThat(s.remoteDays()).isEqualByComparingTo("0");
    }

    // Dữ liệu TQ-41: 22 dòng T2-T6 tháng 10 (MISSING_OUT chờ quyết lưu null, Q2).
    private void mixedMonth(UUID employee) {
        List<LocalDate> days = weekdays();
        for (int i = 0; i < 14; i++) {
            row(employee, days.get(i)).save();
        }
        row(employee, days.get(14)).status(TimesheetStatus.LATE).late(1).save();
        row(employee, days.get(15)).status(TimesheetStatus.LATE).late(6).save();
        row(employee, days.get(16)).status(TimesheetStatus.EARLY).early(3).save();
        row(employee, days.get(17)).status(TimesheetStatus.REMOTE).remote(LeavePart.FULL_DAY).save();
        row(employee, days.get(18)).status(TimesheetStatus.LEAVE_PAID).leave(LeavePart.FULL_DAY, "ANNUAL").save();
        row(employee, days.get(19)).status(TimesheetStatus.LEAVE_UNPAID).leave(LeavePart.FULL_DAY, "UNPAID").pu("0")
                .save();
        row(employee, days.get(20)).status(TimesheetStatus.ABSENT).pu("0").save();
        row(employee, days.get(21)).status(TimesheetStatus.MISSING_OUT).in("08:00:00").pu(null).save();
    }

    private static List<LocalDate> weekdays() {
        List<LocalDate> days = new ArrayList<>();
        for (int day = 1; day <= 31; day++) {
            LocalDate date = oct(day);
            if (date.getDayOfWeek().getValue() <= 5) {
                days.add(date);
            }
        }
        return days;
    }

    private static LocalDate oct(int day) {
        return LocalDate.of(2026, 10, day);
    }

    private static LocalDate nov(int day) {
        return LocalDate.of(2026, 11, day);
    }

    private Row row(UUID employee, LocalDate day) {
        return new Row(employee, day);
    }

    // Một dòng timesheet_days, mặc định là ngày làm việc đủ công (WORK, 1 công).
    private final class Row {
        private final UUID employee;
        private final LocalDate day;
        private DayType type = DayType.WORKING_DAY;
        private TimesheetStatus status = TimesheetStatus.WORK;
        private String in;
        private String out;
        private int late;
        private int early;
        private int worked;
        private String pu = "1";
        private LeavePart leavePart;
        private String leaveCode;
        private LeavePart remotePart;
        private boolean outside;

        private Row(UUID employee, LocalDate day) {
            this.employee = employee;
            this.day = day;
        }

        Row type(DayType value) {
            type = value;
            return this;
        }

        Row status(TimesheetStatus value) {
            status = value;
            return this;
        }

        Row in(String time) {
            in = time;
            return this;
        }

        Row out(String time) {
            out = time;
            return this;
        }

        Row late(int minutes) {
            late = minutes;
            return this;
        }

        Row early(int minutes) {
            early = minutes;
            return this;
        }

        Row worked(int minutes) {
            worked = minutes;
            return this;
        }

        Row pu(String units) {
            pu = units;
            return this;
        }

        Row leave(LeavePart part, String code) {
            leavePart = part;
            leaveCode = code;
            return this;
        }

        Row remote(LeavePart part) {
            remotePart = part;
            return this;
        }

        Row outside() {
            outside = true;
            return this;
        }

        void save() {
            jdbc.update("""
                            insert into timesheet_days (employee_id, work_date, office_id, day_type, status,
                                scheduled_start, scheduled_end, first_in, last_out, late_minutes, early_minutes,
                                worked_minutes, paid_units, leave_part, leave_type_code, remote_part, outside_office,
                                computed_at)
                            values (?, ?, null, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now())
                            """,
                    employee, day, type.name(), status.name(), LocalTime.of(8, 0), LocalTime.of(17, 0), instant(in),
                    instant(out), late, early, worked, pu == null ? null : new BigDecimal(pu), name(leavePart), leaveCode,
                    name(remotePart), outside);
        }

        private Timestamp instant(String time) {
            return time == null ? null : Timestamp.from(day.atTime(LocalTime.parse(time)).atZone(ZONE).toInstant());
        }

        private static String name(LeavePart part) {
            return part == null ? null : part.name();
        }
    }
}
