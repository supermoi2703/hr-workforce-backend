package com.hrmworkforce.backend.modules.worklog.service;

import com.hrmworkforce.backend.modules.worklog.enums.WorklogOtState;

import java.util.ArrayList;
import java.util.List;

/*
 Chia giờ log của một người trong một ngày (ot-kpi.md mục 1.5), hàm thuần. Các dòng theo thứ tự tạo lấp trần thường
 trước; phần vượt rơi vào dòng tạo sau. Phút OT được duyệt che phần vượt theo thứ tự đó: dòng che hết là OK, dòng còn
 phút chưa che là WAIT.
 */
final class WorklogDayCap {

    record Share(WorklogOtState state, int overCapMinutes) {
    }

    private WorklogDayCap() {
    }

    static List<Share> split(List<Integer> minutesInOrder, int baseCapMinutes, int overtimeMinutes) {
        List<Share> shares = new ArrayList<>(minutesInOrder.size());
        int used = 0;
        int overtimeLeft = overtimeMinutes;
        for (int minutes : minutesInOrder) {
            int within = Math.min(minutes, Math.max(baseCapMinutes - used, 0));
            used += minutes;
            int over = minutes - within;
            if (over == 0) {
                shares.add(new Share(WorklogOtState.NONE, 0));
                continue;
            }
            int covered = Math.min(over, overtimeLeft);
            overtimeLeft -= covered;
            shares.add(new Share(covered == over ? WorklogOtState.OK : WorklogOtState.WAIT, over));
        }
        return shares;
    }
}
