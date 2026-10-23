package com.hrmworkforce.backend.modules.calendar.dto;

import com.hrmworkforce.backend.modules.calendar.enums.DayType;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNoException;

class WorkScheduleTest {

    @Test
    void continuousDayWithoutLunchBreakIsAllowed() {
        assertThatNoException().isThrownBy(() -> schedule("08:00", "12:00", "12:00", "16:00"));
    }

    @Test
    void unorderedHoursAreRejected() {
        assertThatIllegalArgumentException().isThrownBy(() -> schedule("12:00", "08:30", "13:30", "17:30"));
        assertThatIllegalArgumentException().isThrownBy(() -> schedule("08:30", "14:00", "13:30", "17:30"));
        assertThatIllegalArgumentException().isThrownBy(() -> schedule("08:30", "12:00", "17:30", "13:30"));
    }

    private static WorkSchedule schedule(String morningStart, String morningEnd, String afternoonStart, String afternoonEnd) {
        return new WorkSchedule(DayType.WORKING_DAY, LocalTime.parse(morningStart), LocalTime.parse(morningEnd),
                LocalTime.parse(afternoonStart), LocalTime.parse(afternoonEnd));
    }
}
