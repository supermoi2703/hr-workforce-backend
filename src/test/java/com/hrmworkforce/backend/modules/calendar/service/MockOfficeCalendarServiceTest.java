package com.hrmworkforce.backend.modules.calendar.service;

import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;
import com.hrmworkforce.backend.modules.calendar.enums.DayType;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MockOfficeCalendarServiceTest {

    private static final UUID HN = UUID.randomUUID();
    private static final UUID DN = UUID.randomUUID();
    private static final LocalDate MONDAY = LocalDate.of(2026, 10, 26);
    private static final LocalDate SATURDAY = LocalDate.of(2026, 10, 24);
    private static final LocalDate NATIONAL_DAY = LocalDate.of(2026, 9, 2);

    private final OrgQueryService org = mock(OrgQueryService.class);
    private final OfficeCalendarService calendar = new MockOfficeCalendarService(org);

    @BeforeEach
    void knownOffices() {
        when(org.officeExists(HN)).thenReturn(true);
        when(org.officeExists(DN)).thenReturn(true);
    }

    @Test
    void weekdayIsAWorkingDayWithDefaultOfficeHours() {
        assertThat(MONDAY.getDayOfWeek()).isEqualTo(DayOfWeek.MONDAY);

        WorkSchedule schedule = calendar.scheduleOf(HN, MONDAY).orElseThrow();

        assertThat(schedule.dayType()).isEqualTo(DayType.WORKING_DAY);
        assertThat(schedule.isWorkingDay()).isTrue();
        assertThat(schedule.morningStart()).isEqualTo(LocalTime.of(8, 30));
        assertThat(schedule.morningEnd()).isEqualTo(LocalTime.of(12, 0));
        assertThat(schedule.afternoonStart()).isEqualTo(LocalTime.of(13, 30));
        assertThat(schedule.afternoonEnd()).isEqualTo(LocalTime.of(17, 30));
    }

    @Test
    void weekendIsWeeklyOffButStillCarriesOfficeHours() {
        assertThat(SATURDAY.getDayOfWeek()).isEqualTo(DayOfWeek.SATURDAY);

        WorkSchedule saturday = calendar.scheduleOf(HN, SATURDAY).orElseThrow();
        WorkSchedule sunday = calendar.scheduleOf(HN, SATURDAY.plusDays(1)).orElseThrow();

        assertThat(saturday.dayType()).isEqualTo(DayType.WEEKLY_OFF);
        assertThat(sunday.dayType()).isEqualTo(DayType.WEEKLY_OFF);
        assertThat(saturday.isWorkingDay()).isFalse();
        assertThat(saturday.morningStart()).isEqualTo(LocalTime.of(8, 30));
    }

    @Test
    void holidayIsReportedByBothMethods() {
        assertThat(calendar.isHoliday(HN, NATIONAL_DAY)).isTrue();
        assertThat(calendar.scheduleOf(HN, NATIONAL_DAY).orElseThrow().dayType()).isEqualTo(DayType.HOLIDAY);
        assertThat(calendar.isHoliday(HN, MONDAY)).isFalse();
    }

    @Test
    void everyKnownOfficeUsesVietnamTime() {
        assertThat(calendar.zoneOf(HN)).contains(ZoneId.of("Asia/Ho_Chi_Minh"));
        assertThat(calendar.zoneOf(DN)).contains(ZoneId.of("Asia/Ho_Chi_Minh"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"127.0.0.1", "::1", "192.168.1.20", "10.0.0.5", "172.16.3.4", " 192.168.1.20 "})
    void internalNetworkAddressesCountAsOfficeIp(String ip) {
        assertThat(calendar.isOfficeIp(HN, ip)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"8.8.8.8", "203.113.0.10", "", "  ", "localhost", "example.com", "not an ip"})
    void publicOrInvalidAddressesAreNotOfficeIp(String ip) {
        assertThat(calendar.isOfficeIp(HN, ip)).isFalse();
    }

    @Test
    void unknownOfficeGivesEmptyResultsInsteadOfErrors() {
        UUID unknown = UUID.randomUUID();
        assertThat(calendar.scheduleOf(unknown, MONDAY)).isEmpty();
        assertThat(calendar.isHoliday(unknown, NATIONAL_DAY)).isFalse();
        assertThat(calendar.isOfficeIp(unknown, "127.0.0.1")).isFalse();
        assertThat(calendar.zoneOf(unknown)).isEmpty();
    }
}
