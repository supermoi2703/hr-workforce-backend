package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetAdjustmentDtos.AdjustmentRequest;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetAdjustmentDtos.AdjustmentResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDayView;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.TimesheetDayResponse;
import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetChangeLog.Action;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetChangeLogService.Entry;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TimesheetAdjustmentService {

    private static final String MANAGE = MissingOutDecisionService.MANAGE_PERMISSION;

    private final JdbcTemplate jdbcTemplate;
    private final TimesheetService timesheetService;
    private final TimesheetPeriodGuard periodGuard;
    private final TimesheetChangeLogService changeLogService;
    private final EmployeeQueryService employeeQueryService;
    private final WorkScheduleService workScheduleService;
    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUserProvider;
    private final Clock clock;

    @Transactional
    public AdjustmentResponse adjust(AdjustmentRequest request) {
        if (!currentUserProvider.require().hasPermission(MANAGE)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        String reason = TimesheetChangeLogService.requiredReason(request.reason());
        validate(request);
        UUID employeeId = request.employeeId();
        LocalDate date = request.date();
        if (currentUserProvider.employeeId().filter(employeeId::equals).isPresent()) {
            throw new BusinessException(ErrorCode.SELF_ADJUST_FORBIDDEN);
        }
        if (!dataScopeService.canAccessEmployee(MANAGE, employeeId)) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        }
        EmployeeSummary employee = employeeQueryService.findById(employeeId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));

        periodGuard.assertOpen(employeeId, date);
        timesheetService.lockEmployee(employeeId);
        ZoneId zone = workScheduleService.zoneOf(employee);
        if (!date.isBefore(LocalDate.ofInstant(clock.instant(), zone))
                || !workScheduleService.scheduleOn(employee, date).schedule().isWorkingDay()) {
            throw new BusinessException(ErrorCode.DAY_NOT_ADJUSTABLE);
        }

        UUID currentId = jdbcTemplate.query("""
                select id from timesheet_manual_adjustments
                where employee_id = ? and work_date = ? and is_current and superseded_by is null
                order by created_at desc, id desc limit 1
                """, (rs, row) -> rs.getObject("id", UUID.class), employeeId, date)
                .stream().findFirst().orElse(null);
        if (!Objects.equals(currentId, request.currentAdjustmentId())) {
            throw new BusinessException(ErrorCode.ADJUSTMENT_CONFLICT);
        }

        OffsetDateTime checkIn = parseTime(request.checkIn(), date, zone);
        OffsetDateTime checkOut = parseTime(request.checkOut(), date, zone);
        if (checkIn != null && !checkOut.isAfter(checkIn)) {
            throw new BusinessException(ErrorCode.INVALID_ADJUSTMENT);
        }
        TimesheetDayResponse before = timesheetService.recomputeBatch(List.of(employee), date, date)
                .getFirst().days().getFirst();
        UUID actor = currentUserProvider.userId();
        UUID adjustmentId = jdbcTemplate.queryForObject("""
                insert into timesheet_manual_adjustments
                    (employee_id, work_date, new_paid_units, new_in, new_out, cleared, reason, created_by, updated_by)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?) returning id
                """, UUID.class, employeeId, date, request.paidUnits(), checkIn, checkOut,
                Boolean.TRUE.equals(request.clear()), reason, actor, actor);
        if (currentId != null) {
            jdbcTemplate.update("""
                    update timesheet_manual_adjustments
                    set is_current = false, superseded_by = ?, updated_at = now(), updated_by = ?, version = version + 1
                    where employee_id = ? and work_date = ? and is_current and superseded_by is null and id <> ?
                    """, adjustmentId, actor, employeeId, date, adjustmentId);
        }

        TimesheetDayResponse after = timesheetService.recomputeBatch(List.of(employee), date, date)
                .getFirst().days().getFirst();
        changeLogService.append(new Entry(employeeId, date, employee.officeId(), Action.MANUAL_ADJUST, actor,
                TimesheetChangeLogService.snapshot(before), TimesheetChangeLogService.snapshot(after),
                before.source(), after.source(), reason, "MANUAL_ADJUSTMENT", adjustmentId));
        return new AdjustmentResponse(adjustmentId, TimesheetDayView.of(after));
    }

    private static void validate(AdjustmentRequest request) {
        boolean units = request.paidUnits() != null;
        boolean times = request.checkIn() != null || request.checkOut() != null;
        boolean clear = Boolean.TRUE.equals(request.clear());
        int types = (units ? 1 : 0) + (times ? 1 : 0) + (clear ? 1 : 0);
        if (request.employeeId() == null || request.date() == null || types != 1
                || (times && (request.checkIn() == null || request.checkOut() == null))) {
            throw new BusinessException(ErrorCode.INVALID_ADJUSTMENT);
        }
        if (units && (request.paidUnits().signum() < 0 || request.paidUnits().compareTo(BigDecimal.ONE) > 0
                || request.paidUnits().stripTrailingZeros().scale() > 1)) {
            throw new BusinessException(ErrorCode.INVALID_PAID_UNITS);
        }
    }

    private static OffsetDateTime parseTime(String time, LocalDate date, ZoneId zone) {
        if (time == null) {
            return null;
        }
        if (!time.matches("[0-9]{2}:[0-9]{2}")) {
            throw new BusinessException(ErrorCode.INVALID_ADJUSTMENT);
        }
        try {
            return date.atTime(LocalTime.parse(time)).atZone(zone).toOffsetDateTime();
        } catch (DateTimeParseException e) {
            throw new BusinessException(ErrorCode.INVALID_ADJUSTMENT);
        }
    }
}
