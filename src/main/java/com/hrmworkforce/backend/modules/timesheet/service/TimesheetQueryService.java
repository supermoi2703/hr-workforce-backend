package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;
import com.hrmworkforce.backend.modules.calendar.service.OfficeCalendarService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.timesheet.dto.MonthAttendance;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDayView;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.TimesheetDayResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.TimesheetSummary;
import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetDay;
import com.hrmworkforce.backend.modules.timesheet.enums.TimesheetStatus;
import com.hrmworkforce.backend.modules.timesheet.repository.TimesheetDayRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/*
 Service public của module timesheet cho module khác (lương, dashboard, worklog, notification, chốt kỳ).
 Chỉ đọc các dòng đã lưu trong timesheet_days, không tính lại và không ghi: dòng nào chưa được tính thì không có
 (bảng công chỉ lưu ngày đã tới và chỉ khi khoảng đó từng được mở / có lần chấm / đổi đơn), nên daysOf có thể thiếu ngày;
 bước chốt kỳ phải tính lại cả tháng trước khi đọc. Không tự lọc phạm vi dữ liệu: module gọi tới đã kiểm tra quyền.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TimesheetQueryService {

    private static final Set<TimesheetStatus> UNFINISHED = EnumSet.of(TimesheetStatus.MISSING_OUT,
            TimesheetStatus.IN_PROGRESS);

    private final TimesheetDayRepository repository;
    private final WorkScheduleService workScheduleService;
    private final TimesheetPeriodGuard periodGuard;
    private final OfficeCalendarService officeCalendarService;
    private final Clock clock;

    /*
     Các dòng đã lưu của từng người trong [from, to] (gồm hai đầu). Mọi id đều có key; người không có dòng thì map rỗng.
     Id rỗng trả Map.of(). Id null, from / to null hoặc from sau to thì báo lỗi tham số.
     */
    public Map<UUID, Map<LocalDate, TimesheetDayView>> daysOf(Collection<UUID> employeeIds, LocalDate from,
                                                              LocalDate to) {
        checkArguments(employeeIds, from, to);
        if (employeeIds.isEmpty()) {
            return Map.of();
        }
        Set<UUID> ids = new HashSet<>(employeeIds);
        Map<UUID, Map<LocalDate, TimesheetDayView>> result = new HashMap<>();
        ids.forEach(id -> result.put(id, new TreeMap<>()));
        for (TimesheetDay row : repository.findByEmployeeIdInAndWorkDateBetweenOrderByWorkDate(ids, from, to)) {
            result.get(row.getEmployeeId()).put(row.getWorkDate(), TimesheetDayView.of(row));
        }
        return result;
    }

    /*
     Số liệu tổng hợp của từng người trong [from, to], tính từ các dòng đã lưu. Mọi id đều có key (không có dòng thì
     toàn số 0). Ngày chờ quyết (MISSING_OUT) không cộng vào paidUnits vì dòng đang lưu 0 công.
     */
    public Map<UUID, TimesheetSummary> summaryOf(Collection<UUID> employeeIds, LocalDate from, LocalDate to) {
        Map<UUID, Map<LocalDate, TimesheetDayView>> days = daysOf(employeeIds, from, to);
        Map<UUID, TimesheetSummary> result = new HashMap<>();
        days.forEach((id, byDay) -> result.put(id,
                TimesheetSummarizer.summarize(byDay.values().stream().map(TimesheetQueryService::toResponse).toList())));
        return result;
    }

    /*
     Chuyên cần W / N của từng người trong tháng (cho KPI). Đọc theo lô: một truy vấn bảng công cho cả danh sách, lịch
     mỗi văn phòng một lần. N theo lịch văn phòng (ngày làm việc, trừ lễ, cộng ngày làm bù) như lương, nhưng chỉ trong
     thời gian làm việc của người đó trong tháng (người vào giữa tháng có N của mình, ot-kpi.md mục 2.8 dòng 2).
     Mọi người trong danh sách đều có key.
     */
    public Map<UUID, MonthAttendance> attendanceOf(Collection<EmployeeSummary> employees, YearMonth month) {
        if (employees == null || month == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "employees and month are required");
        }
        if (employees.isEmpty()) {
            return Map.of();
        }
        LocalDate start = month.atDay(1);
        LocalDate end = month.atEndOfMonth();
        Map<UUID, Map<LocalDate, TimesheetDayView>> days = daysOf(
                employees.stream().map(EmployeeSummary::id).toList(), start, end);
        Map<UUID, Map<LocalDate, WorkSchedule>> calendars = new HashMap<>();
        Map<UUID, MonthAttendance> result = new HashMap<>();
        for (EmployeeSummary employee : employees) {
            LocalDate from = employee.hireDate() == null || employee.hireDate().isBefore(start) ? start
                    : employee.hireDate();
            LocalDate to = employee.terminationDate() == null || employee.terminationDate().isAfter(end) ? end
                    : employee.terminationDate();
            if (from.isAfter(to)) {
                result.put(employee.id(), new MonthAttendance(BigDecimal.ZERO, 0));
                continue;
            }
            Map<LocalDate, WorkSchedule> calendar = calendars.computeIfAbsent(employee.officeId(),
                    office -> officeCalendarService.schedulesOf(office, start, end));
            int standard = (int) calendar.entrySet().stream()
                    .filter(e -> !e.getKey().isBefore(from) && !e.getKey().isAfter(to) && e.getValue().isWorkingDay())
                    .count();
            BigDecimal paid = days.getOrDefault(employee.id(), Map.of()).entrySet().stream()
                    .filter(e -> !e.getKey().isBefore(from) && !e.getKey().isAfter(to))
                    .map(e -> e.getValue().paidUnits())
                    .filter(Objects::nonNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            result.put(employee.id(), new MonthAttendance(paid, standard));
        }
        return result;
    }

    /*
     Người còn dòng chưa kết thúc của một ngày đã qua: MISSING_OUT chưa quyết và IN_PROGRESS. "Hôm nay" theo múi giờ
     của Clock ứng dụng (múi giờ nghiệp vụ); hôm nay và tương lai trả rỗng.
     */
    public List<UUID> missingCheckouts(LocalDate day) {
        if (day == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "day is required");
        }
        if (!day.isBefore(LocalDate.now(clock))) {
            return List.of();
        }
        return repository.findEmployeeIdsByWorkDateAndStatusIn(day, UNFINISHED);
    }

    // Giờ làm áp dụng của một người từng ngày trong [from, to] (giờ riêng đã đăng ký, không thì giờ văn phòng).
    public Map<LocalDate, WorkSchedule> schedulesOf(EmployeeSummary employee, LocalDate from, LocalDate to) {
        Map<LocalDate, WorkSchedule> result = new TreeMap<>();
        workScheduleService.schedulesOf(employee, from, to).forEach((day, applied) -> result.put(day,
                applied.schedule()));
        return result;
    }

    public WorkSchedule scheduleOn(EmployeeSummary employee, LocalDate day) {
        return workScheduleService.scheduleOn(employee, day).schedule();
    }

    // Múi giờ văn phòng của người đó (mặc định giờ Việt Nam).
    public ZoneId zoneOf(EmployeeSummary employee) {
        return workScheduleService.zoneOf(employee);
    }

    // Kỳ công chứa ngày này đã khóa chưa.
    public boolean isLocked(LocalDate day) {
        return periodGuard.isLocked(day);
    }

    // Đường tạo phiếu làm thêm giữ khóa kỳ đến hết giao dịch.
    public void assertOfficeUnfrozen(UUID employeeId, LocalDate day) {
        periodGuard.assertNotFrozen(employeeId, day, day);
    }

    // Trạng thái hiển thị cho API đọc. Quyết định ghi vẫn dùng isLocked để giữ khóa kỳ công.
    public boolean isPeriodLocked(LocalDate day) {
        return periodGuard.isLockedSnapshot(day);
    }

    private static void checkArguments(Collection<UUID> employeeIds, LocalDate from, LocalDate to) {
        if (employeeIds == null || from == null || to == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "employeeIds, from and to are required");
        }
        if (from.isAfter(to)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "from must not be after to");
        }
    }

    private static TimesheetDayResponse toResponse(TimesheetDayView v) {
        return new TimesheetDayResponse(v.workDate(), v.dayType(), v.status(), null, v.scheduledStart(),
                v.scheduledEnd(), v.firstIn(), v.lastOut(), v.lateMinutes(), v.earlyMinutes(), v.workedMinutes(),
                v.paidUnits(), v.leavePart(), v.leaveTypeCode(), v.remotePart(), v.outsideOffice(),
                v.currentAdjustmentId(), v.source(), v.needsReview());
    }
}
