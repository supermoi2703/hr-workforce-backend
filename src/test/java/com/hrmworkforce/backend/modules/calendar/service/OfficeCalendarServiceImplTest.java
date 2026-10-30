package com.hrmworkforce.backend.modules.calendar.service;

import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;
import com.hrmworkforce.backend.modules.calendar.enums.DayType;
import com.hrmworkforce.backend.modules.organization.service.OrgMockData;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Tuần 02/11/2026 (thứ Hai) – 08/11/2026 (Chủ nhật).
@Transactional
class OfficeCalendarServiceImplTest extends AbstractIntegrationTest {

    private static final LocalDate MON = LocalDate.of(2026, 11, 2);
    private static final LocalDate SUN = MON.plusDays(6);

    @Autowired
    private OfficeCalendarService calendar;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private PolicySettings policySettings;

    @AfterEach
    void tearDown() {
        // Giá trị chính sách thêm trong test bị rollback nhưng vẫn nằm trong bộ nhớ đệm.
        policySettings.evict();
    }

    @Test
    void weekdaysWorkAndWeekendsOffWithCompanyStart() {
        Map<LocalDate, WorkSchedule> week = calendar.schedulesOf(OrgMockData.OFFICE_HN, MON, SUN);
        assertThat(week).hasSize(7);
        assertThat(week.get(MON).dayType()).isEqualTo(DayType.WORKING_DAY);
        assertThat(week.get(MON).morningStart()).isEqualTo(LocalTime.of(8, 30));
        assertThat(week.get(MON).morningEnd()).isEqualTo(LocalTime.NOON);
        assertThat(week.get(MON).afternoonStart()).isEqualTo(LocalTime.of(13, 0));
        assertThat(week.get(MON).afternoonEnd()).isEqualTo(LocalTime.of(17, 30));
        assertThat(week.get(MON.plusDays(5)).dayType()).isEqualTo(DayType.WEEKLY_OFF);
        assertThat(week.get(SUN).dayType()).isEqualTo(DayType.WEEKLY_OFF);
    }

    @Test
    void officeRowOverridesCompanyRowOnTheSameDay() {
        specialDay(null, MON, "HOLIDAY");
        specialDay(OrgMockData.OFFICE_HN, MON, "WORKDAY");
        specialDay(null, MON.plusDays(5), "WORKDAY");

        assertThat(calendar.scheduleOf(OrgMockData.OFFICE_HN, MON).orElseThrow().dayType()).isEqualTo(DayType.WORKING_DAY);
        assertThat(calendar.scheduleOf(OrgMockData.OFFICE_DN, MON).orElseThrow().dayType()).isEqualTo(DayType.HOLIDAY);
        assertThat(calendar.isHoliday(OrgMockData.OFFICE_DN, MON)).isTrue();
        assertThat(calendar.scheduleOf(OrgMockData.OFFICE_DN, MON.plusDays(5)).orElseThrow().dayType())
                .isEqualTo(DayType.WORKING_DAY);
    }

    @Test
    void officeStartTimeHasAnEffectiveDate() {
        jdbcTemplate.update("insert into policy_values (policy_key, office_id, value, valid_from) values (?, ?, ?, ?)",
                "calendar.work_start", OrgMockData.OFFICE_HN, "09:00", MON.plusDays(2));
        policySettings.evict();

        assertThat(calendar.scheduleOf(OrgMockData.OFFICE_HN, MON.plusDays(1)).orElseThrow().morningStart())
                .isEqualTo(LocalTime.of(8, 30));
        WorkSchedule wednesday = calendar.scheduleOf(OrgMockData.OFFICE_HN, MON.plusDays(2)).orElseThrow();
        assertThat(wednesday.morningStart()).isEqualTo(LocalTime.of(9, 0));
        assertThat(wednesday.afternoonEnd()).isEqualTo(LocalTime.of(18, 0));
        assertThat(calendar.scheduleOf(OrgMockData.OFFICE_DN, MON.plusDays(2)).orElseThrow().morningStart())
                .isEqualTo(LocalTime.of(8, 30));
    }

    @Test
    void unknownOfficeHasNoScheduleButCompanyCalendarStillWorks() {
        UUID unknown = UUID.randomUUID();
        assertThat(calendar.scheduleOf(unknown, MON)).isEmpty();
        assertThat(calendar.zoneOf(unknown)).isEmpty();
        assertThat(calendar.schedulesOf(unknown, MON, MON).get(MON).dayType()).isEqualTo(DayType.WORKING_DAY);
        assertThat(calendar.schedulesOf(null, MON, MON).get(MON).morningStart()).isEqualTo(LocalTime.of(8, 30));
    }

    private void specialDay(UUID officeId, LocalDate day, String kind) {
        jdbcTemplate.update("insert into calendar_special_days (office_id, day, kind, name) values (?, ?, ?, ?)",
                officeId, day, kind, "Thử");
    }
}
