package com.hrmworkforce.backend.modules.dashboard.spi;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

/**
 * Số liệu chấm công tổng hợp cho nhiều người (3.6). {@code TimesheetService} hiện tính lại và ghi bảng công mỗi lần đọc,
 * không dùng được cho cả đội / công ty: chờ service đọc của module {@code timesheet}. Bản hiện tại: {@link PendingSources}.
 */
public interface TimesheetSource {

    /** Số lần đi muộn ÷ số ngày công trong [from, to], %; rỗng = chưa có nguồn. */
    Optional<Integer> lateRatePercent(Collection<UUID> employeeIds, LocalDate from, LocalDate to);

    /** Số người có chấm công (hoặc WFH, nghỉ có đơn) ÷ số người phải đi làm trong ngày, %; rỗng = chưa có nguồn. */
    Optional<Integer> attendanceRatePercent(Collection<UUID> employeeIds, LocalDate day);
}
