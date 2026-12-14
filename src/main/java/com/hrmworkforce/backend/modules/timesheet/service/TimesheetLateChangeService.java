package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.organization.dto.response.OrgUnitRefResponse;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.LateChangeRequest;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.LateChangeResponse;
import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetLateChange;
import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetChangeLog.Action;
import com.hrmworkforce.backend.modules.timesheet.enums.LateChangeSource;
import com.hrmworkforce.backend.modules.timesheet.enums.PaidUnitsSource;
import com.hrmworkforce.backend.modules.timesheet.repository.TimesheetLateChangeRepository;
import com.hrmworkforce.backend.modules.timesheet.service.PaidUnitsRule.Rounding;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetChangeLogService.Entry;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/*
 Cờ thay đổi muộn (timesheet_late_changes): việc xảy ra sau khi kỳ chứa ngày công đã LOCKED. Chỉ ghi nhận để lương tạo
 ADJUST kỳ sau; không sửa timesheet_days của kỳ đã khóa, không tính tiền, không mở lại kỳ (TS-48, TS-49).
 Bốn nguồn ghi: giải trình duyệt sau chốt (AttendanceExplanationApprovalHandler), đơn nghỉ / WFH đổi sau chốt
 (TimesheetLeaveListener), phiếu làm thêm hiệu lực sau chốt (TimesheetOvertimeListener), HR ghi tay (create, POST /api/timesheet-days/late-changes).
 Giả định: sự kiện đơn nghỉ không cho biết nghỉ hay WFH, nên nguồn lấy theo ngày: có WFH đã duyệt mà không có nghỉ
 thì WFH_APPROVED, còn lại LEAVE_APPROVED. Một ngày chỉ có một cờ chưa dùng cho mỗi nguồn tự động (chạy lại không
 sinh thêm dòng). Số công đề xuất của giải trình tính bằng PaidUnitsRule với mức làm tròn mặc định.
 */
@Service
@RequiredArgsConstructor
public class TimesheetLateChangeService {

    static final String MANAGE_PERMISSION = "attendance:manage";
    static final int MAX_REASON_LENGTH = 1000;
    static final int MAX_ROWS = 500;
    static final String REF_LEAVE_DAYS = "LEAVE_DAYS_CHANGED";
    static final String REF_LATE_CHANGE = "LATE_CHANGE";
    static final String REF_OVERTIME = "OVERTIME";

    private final JdbcTemplate jdbcTemplate;
    private final TimesheetLateChangeRepository repository;
    private final TimesheetChangeLogService changeLogService;
    private final EmployeeQueryService employeeQueryService;
    private final OrgQueryService organization;
    private final WorkScheduleService workScheduleService;
    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUserProvider;

    // Ghi một cờ cho ngày thuộc kỳ LOCKED (không làm gì nếu kỳ chưa LOCKED). Trả id dòng mới, null nếu bỏ qua.
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID record(UUID employeeId, LocalDate day, LateChangeSource source, String refType, UUID refId,
                       BigDecimal proposed, String reason, UUID createdBy) {
        UUID periodId = lockedPeriodId(day);
        if (periodId == null) {
            return null;
        }
        return jdbcTemplate.queryForObject("""
                insert into timesheet_late_changes (employee_id, work_date, period_id, source, ref_type, ref_id,
                                                    proposed_paid_units, reason, created_by)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?) returning id
                """, UUID.class, employeeId, day, periodId, source.name(), refType, refId, proposed, reason, createdBy);
    }

    /*
     Đơn nghỉ / WFH của một người đổi trong [from, to] (listener, hệ thống): mỗi ngày làm việc thuộc kỳ LOCKED có dòng
     đã lưu thì ghi một cờ, nếu chưa có cờ chưa dùng cùng nguồn cho ngày đó.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int recordLeaveDaysChanged(UUID employeeId, LocalDate from, LocalDate to) {
        List<LocalDate> days = jdbcTemplate.query("""
                select d.work_date from timesheet_days d
                join timesheet_periods p on p.period_month = date_trunc('month', d.work_date)::date
                                        and p.status = 'LOCKED'
                where d.employee_id = ? and d.work_date between ? and ? and d.day_type = 'WORKING_DAY'
                order by d.work_date
                """, (rs, n) -> rs.getObject("work_date", LocalDate.class), employeeId, from, to);
        int recorded = 0;
        for (LocalDate day : days) {
            LateChangeSource source = remoteOnly(employeeId, day) ? LateChangeSource.WFH_APPROVED
                    : LateChangeSource.LEAVE_APPROVED;
            Integer open = jdbcTemplate.queryForObject("""
                    select count(*) from timesheet_late_changes
                    where employee_id = ? and work_date = ? and source = ? and consumed_payroll_period is null
                    """, Integer.class, employeeId, day, source.name());
            if (open != null && open > 0) {
                continue;
            }
            if (record(employeeId, day, source, REF_LEAVE_DAYS, null, null,
                    "Leave or remote work changed after the period was locked", null) != null) {
                recorded++;
            }
        }
        return recorded;
    }

    /*
     Phiếu làm thêm của ngày thuộc kỳ LOCKED vừa hiệu lực / tính xong (listener, hệ thống): một cờ chưa dùng cho mỗi
     phiếu, để lương trả phần làm thêm bằng ADJUST kỳ sau. Trả id dòng mới, null nếu bỏ qua.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID recordOvertimeApproved(UUID employeeId, LocalDate day, UUID overtimeId) {
        Integer open = jdbcTemplate.queryForObject("""
                select count(*) from timesheet_late_changes
                where source = ? and ref_id = ? and consumed_payroll_period is null
                """, Integer.class, LateChangeSource.OVERTIME_APPROVED.name(), overtimeId);
        if (open != null && open > 0) {
            return null;
        }
        return record(employeeId, day, LateChangeSource.OVERTIME_APPROVED, REF_OVERTIME, overtimeId, null,
                "Overtime approved after the period was locked", null);
    }

    /*
     Số công đề xuất của giải trình duyệt sau chốt: giờ khai (thiếu đầu nào thì lấy giờ chấm đã lưu) so với khung giờ
     đã lưu của ngày. Thiếu dữ liệu thì null (HR / lương tự quyết).
     */
    public BigDecimal proposedUnits(UUID employeeId, LocalDate day, Instant claimedIn, Instant claimedOut) {
        EmployeeSummary employee = employeeQueryService.findById(employeeId).orElse(null);
        if (employee == null) {
            return null;
        }
        List<BigDecimal> rows = jdbcTemplate.query("""
                select scheduled_start, scheduled_end, first_in, last_out from timesheet_days
                where employee_id = ? and work_date = ?
                """, (rs, n) -> {
            java.sql.Time start = rs.getTime("scheduled_start");
            java.sql.Time end = rs.getTime("scheduled_end");
            OffsetDateTime first = rs.getObject("first_in", OffsetDateTime.class);
            OffsetDateTime last = rs.getObject("last_out", OffsetDateTime.class);
            Instant in = claimedIn != null ? claimedIn : first == null ? null : first.toInstant();
            Instant out = claimedOut != null ? claimedOut : last == null ? null : last.toInstant();
            if (start == null || end == null || in == null || out == null) {
                return null;
            }
            long required = PaidUnitsRule.requiredSeconds(start.toLocalTime(), end.toLocalTime());
            long effective = PaidUnitsRule.effectiveSeconds(day, workScheduleService.zoneOf(employee), in, out,
                    start.toLocalTime(), end.toLocalTime());
            return PaidUnitsRule.units(effective, required, BigDecimal.ONE, Rounding.DEFAULT);
        }, employeeId, day);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /*
     HR ghi nhận đề xuất điều chỉnh cho ngày thuộc kỳ LOCKED (TS-48). Kỳ OPEN thì 409 PERIOD_NOT_LOCKED (dùng sửa công).
     Không cho chính chủ (G11). Ghi vết LATE_CHANGE_RECORDED.
     */
    @Transactional
    public LateChangeResponse create(LateChangeRequest request) {
        if (request == null || request.employeeId() == null || request.date() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Employee and date are required");
        }
        String reason = request.reason() == null ? "" : request.reason().strip();
        if (reason.isEmpty()) {
            throw new BusinessException(ErrorCode.REASON_REQUIRED);
        }
        if (reason.length() > MAX_REASON_LENGTH) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "Reason must be at most %d characters".formatted(MAX_REASON_LENGTH));
        }
        BigDecimal proposed = request.proposedPaidUnits();
        if (proposed != null && (proposed.signum() < 0 || proposed.compareTo(BigDecimal.ONE) > 0
                || proposed.stripTrailingZeros().scale() > 1)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "Proposed paid units must be between 0 and 1 in steps of 0.1");
        }
        requirePermission();
        UUID employeeId = request.employeeId();
        if (currentUserProvider.employeeId().filter(employeeId::equals).isPresent()) {
            throw new BusinessException(ErrorCode.SELF_ADJUST_FORBIDDEN);
        }
        dataScopeService.requireAccess(MANAGE_PERMISSION, employeeId);
        EmployeeSummary employee = employeeQueryService.findById(employeeId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Employee not found"));
        UUID actor = currentUserProvider.userId();
        UUID id = record(employeeId, request.date(), LateChangeSource.HR_REQUEST, REF_LATE_CHANGE, null, proposed,
                reason, actor);
        if (id == null) {
            throw new BusinessException(ErrorCode.PERIOD_NOT_LOCKED);
        }
        Map<String, Object> day = daySnapshot(employeeId, request.date());
        Map<String, Object> after = new LinkedHashMap<>(day == null ? Map.of() : day);
        after.put("proposed_paid_units", proposed);
        PaidUnitsSource source = daySource(employeeId, request.date());
        changeLogService.append(new Entry(employeeId, request.date(), employee.officeId(),
                Action.LATE_CHANGE_RECORDED, actor, day, after, source, source, reason, REF_LATE_CHANGE, id));
        Map<UUID, OrgUnitRefResponse> offices = employee.officeId() == null
                ? Map.of() : organization.officeRefs(List.of(employee.officeId()));
        return response(repository.findById(id).orElseThrow(), employee, offices);
    }

    // Cờ thay đổi muộn của một tháng trong phạm vi người xem (tối đa 500), chỉ chưa dùng nếu unconsumedOnly.
    @Transactional(readOnly = true)
    public List<LateChangeResponse> list(YearMonth month, boolean unconsumedOnly) {
        requirePermission();
        UUID periodId = jdbcTemplate.query("select id from timesheet_periods where period_month = ?",
                (rs, n) -> rs.getObject("id", UUID.class), month.atDay(1)).stream().findFirst().orElse(null);
        if (periodId == null) {
            return List.of();
        }
        Optional<Set<UUID>> visible = dataScopeService.visibleEmployeeIds(MANAGE_PERMISSION);
        if (visible.isPresent() && visible.get().isEmpty()) {
            return List.of();
        }
        var rows = repository.list(periodId, unconsumedOnly, visible.isEmpty(),
                visible.orElse(Set.of()), Limit.of(MAX_ROWS));
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<UUID, EmployeeSummary> employees = employeeQueryService
                .findByIds(rows.stream().map(TimesheetLateChange::getEmployeeId).distinct().toList())
                .stream().collect(Collectors.toMap(EmployeeSummary::id, Function.identity()));
        Map<UUID, OrgUnitRefResponse> offices = organization.officeRefs(employees.values().stream()
                .map(EmployeeSummary::officeId).filter(Objects::nonNull).distinct().toList());
        return rows.stream().map(row -> response(row, employees.get(row.getEmployeeId()), offices)).toList();
    }

    private static LateChangeResponse response(TimesheetLateChange row, EmployeeSummary employee,
                                               Map<UUID, OrgUnitRefResponse> offices) {
        OrgUnitRefResponse office = employee == null || employee.officeId() == null
                ? null : offices.get(employee.officeId());
        return LateChangeResponse.of(row, employee, office == null ? null : office.name());
    }

    private UUID lockedPeriodId(LocalDate day) {
        return jdbcTemplate.query("select id from timesheet_periods where period_month = ? and status = 'LOCKED'",
                (rs, n) -> rs.getObject("id", UUID.class), TimesheetPeriodGuard.monthStart(day)).stream().findFirst()
                .orElse(null);
    }

    private boolean remoteOnly(UUID employeeId, LocalDate day) {
        List<Boolean> rows = jdbcTemplate.query("""
                select leave_part is null and remote_part is not null as remote_only from timesheet_days
                where employee_id = ? and work_date = ?
                """, (rs, n) -> rs.getBoolean("remote_only"), employeeId, day);
        return !rows.isEmpty() && rows.getFirst();
    }

    private Map<String, Object> daySnapshot(UUID employeeId, LocalDate day) {
        List<Map<String, Object>> rows = jdbcTemplate.query("""
                select status, paid_units, first_in, last_out, late_minutes from timesheet_days
                where employee_id = ? and work_date = ?
                """, (rs, n) -> {
            Map<String, Object> values = new LinkedHashMap<>();
            values.put("status", rs.getString("status"));
            values.put("paid_units", rs.getBigDecimal("paid_units"));
            OffsetDateTime in = rs.getObject("first_in", OffsetDateTime.class);
            OffsetDateTime out = rs.getObject("last_out", OffsetDateTime.class);
            values.put("first_in", in == null ? null : in.toInstant().toString());
            values.put("last_out", out == null ? null : out.toInstant().toString());
            values.put("late_minutes", rs.getInt("late_minutes"));
            return values;
        }, employeeId, day);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private PaidUnitsSource daySource(UUID employeeId, LocalDate day) {
        List<String> rows = jdbcTemplate.queryForList(
                "select paid_units_source from timesheet_days where employee_id = ? and work_date = ?", String.class,
                employeeId, day);
        return rows.isEmpty() ? null : PaidUnitsSource.valueOf(rows.getFirst());
    }

    private void requirePermission() {
        if (!currentUserProvider.hasPermission(MANAGE_PERMISSION)) {
            currentUserProvider.require();
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }
}
