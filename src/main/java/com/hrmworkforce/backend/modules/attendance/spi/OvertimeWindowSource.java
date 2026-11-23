package com.hrmworkforce.backend.modules.attendance.spi;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

/*
 Gán ngày công cho lần chấm sau nửa đêm (ot-kpi.md mục 1.3). Module overtime cài đặt: lần chấm trước end_at + độ trễ
 cho phép của một phiếu làm thêm đang hiệu lực của ngày hôm trước thì thuộc ngày hôm trước. Module chấm công chỉ gọi
 qua interface này nên không phụ thuộc ngược module overtime. Không có bản cài đặt thì giữ ngày lịch.
 */
public interface OvertimeWindowSource {

    // Ngày công khác ngày lịch cho lần chấm này, rỗng = giữ ngày lịch.
    Optional<LocalDate> carryOverDay(UUID employeeId, Instant punchedAt, LocalDate calendarDay);
}
