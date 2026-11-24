package com.hrmworkforce.backend.modules.worklog.service;

import com.hrmworkforce.backend.modules.worklog.enums.WorklogOtState;
import com.hrmworkforce.backend.modules.worklog.service.WorklogDayCap.Share;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class WorklogDayCapTest {

    @Test
    void excessGoesToTheLatestRowsAndOvertimeCoversInOrder() {
        // 5h + 3h + 2h, trần 8h, OT 1h: dòng 2 vượt 0, dòng 3 vượt 2h, OT che 1h -> còn chờ
        assertThat(WorklogDayCap.split(List.of(300, 180, 120), 480, 60)).containsExactly(
                new Share(WorklogOtState.NONE, 0), new Share(WorklogOtState.NONE, 0),
                new Share(WorklogOtState.WAIT, 120));
    }

    @Test
    void rowStraddlingTheCapCountsOnlyItsExcess() {
        assertThat(WorklogDayCap.split(List.of(300, 240, 60), 480, 120)).containsExactly(
                new Share(WorklogOtState.NONE, 0), new Share(WorklogOtState.OK, 60), new Share(WorklogOtState.OK, 60));
    }

    @Test
    void dayOffHasNoBaseCap() {
        assertThat(WorklogDayCap.split(List.of(180, 60), 0, 180)).containsExactly(
                new Share(WorklogOtState.OK, 180), new Share(WorklogOtState.WAIT, 60));
    }
}
