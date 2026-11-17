package com.hrmworkforce.backend.modules.dashboard.spi;

import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.AttendanceToday;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.MissingOutPending;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.TeamLateness;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

/**
 * Số liệu chấm công tổng hợp cho nhiều người (3.6). Bản cài đặt: {@link TimesheetQuerySource}, đọc bảng công đã lưu qua
 * {@code TimesheetQueryService} (module {@code timesheet}).
 */
public interface TimesheetSource {

    /** Đi muộn của nhóm người trong [from, to]; rỗng = không có ngày đi làm nào. */
    Optional<TeamLateness> lateness(Collection<UUID> employeeIds, LocalDate from, LocalDate to);

    /** Chấm công ngày {@code day} (hôm nay) tính tới lúc gọi; rỗng = hôm đó không ai phải làm. */
    Optional<AttendanceToday> attendanceToday(Collection<EmployeeSummary> people, LocalDate day);

    /**
     * Ngày thiếu giờ ra chờ HR quyết của nhóm người trong [from, to], tách tháng của {@code to} / các tháng trước.
     * Không có ai thì cả hai bằng 0.
     */
    MissingOutPending missingOutPending(Collection<UUID> employeeIds, LocalDate from, LocalDate to);
}
