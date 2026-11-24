package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveDay;
import com.hrmworkforce.backend.modules.timesheet.enums.PaidUnitsSource;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetDayResolver.DayOverride;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetDayResolver.IncidentCoverage;
import com.hrmworkforce.backend.modules.timesheet.service.WorkScheduleService.AppliedSchedule;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/*
 Nạp theo lô các nguồn ghi đè công của một hay nhiều nhân viên trong [from, to] (thiết kế L2 mục 2): giải trình đã
 duyệt, quyết định HR, HR sửa công, sự cố. Mỗi loại đúng một truy vấn cho cả lô (không N+1), chỉ đọc, đọc thẳng bảng
 bằng SQL vì 4 bảng chưa có entity. Chỉ lấy bản ghi còn hiệu lực:
  - quyết định, sửa công: dòng hiện hành (is_current, chưa bị thay bằng dòng mới);
  - giải trình: trạng thái APPROVED và hiện hành (PENDING / REJECTED / WITHDRAWN không dùng);
  - sự cố: ACTIVE và hiện hành (CANCELLED không dùng), theo văn phòng.
 Giả định: sự cố áp cho ngày làm việc khi khoảng của sự cố giao với khung giờ làm (bắt đầu buổi sáng tới kết thúc buổi
 chiều, theo múi giờ văn phòng); resolver còn tự giới hạn ở kết quả ABSENT / MISSING_OUT.
 Quyết định HR là công phần làm; ngày có nghỉ nửa ngày thì cộng thêm phần nghỉ có lương (G5, TS-25) để DayOverride
 mang tổng công của ngày. Sửa công HR đặt tổng công, dùng nguyên giá trị.
 Không inject TimesheetService (tránh vòng phụ thuộc).
 */
@Component
@RequiredArgsConstructor
public class DayOverrideSource {

    private static final String DECISIONS = """
            select id, employee_id, work_date, paid_units
            from timesheet_day_decisions
            where employee_id = any(?) and work_date between ? and ? and is_current and superseded_by is null
            order by created_at
            """;

    private static final String EXPLANATIONS = """
            select id, employee_id, work_date, claimed_in, claimed_out
            from attendance_explanations
            where employee_id = any(?) and work_date between ? and ? and status = 'APPROVED' and is_current
              and superseded_by is null and (claimed_in is not null or claimed_out is not null)
            order by created_at
            """;

    private static final String ADJUSTMENTS = """
            select id, employee_id, work_date, new_paid_units, new_in, new_out
            from timesheet_manual_adjustments
            where employee_id = any(?) and work_date between ? and ? and is_current and superseded_by is null
              and not cleared
            order by created_at, id
            """;

    private static final String INCIDENTS = """
            select id, office_id, start_at, end_at
            from attendance_incidents
            where office_id = any(?) and end_at > ? and start_at < ? and status = 'ACTIVE' and is_current
              and superseded_by is null
            order by start_at, id
            """;

    private final JdbcTemplate jdbcTemplate;

    Map<UUID, Map<LocalDate, UUID>> currentAdjustmentIds(Object[] employeeIds, LocalDate from, LocalDate to) {
        Map<UUID, Map<LocalDate, UUID>> ids = new HashMap<>();
        query("""
                select id, employee_id, work_date from timesheet_manual_adjustments
                where employee_id = any(?) and work_date between ? and ? and is_current and superseded_by is null
                order by created_at, id
                """, employeeIds, from, to, rs -> ids
                .computeIfAbsent(rs.getObject("employee_id", UUID.class), key -> new HashMap<>())
                .put(rs.getObject("work_date", LocalDate.class), rs.getObject("id", UUID.class)));
        return ids;
    }

    // Kết quả: nhân viên -> ngày -> nguồn -> ghi đè. Nhân viên / ngày không có ghi đè thì không có key.
    public Map<UUID, Map<LocalDate, Map<PaidUnitsSource, DayOverride>>> load(
            List<EmployeeSummary> employees, Map<UUID, Map<LocalDate, AppliedSchedule>> schedules,
            Map<UUID, Map<LocalDate, LeaveDay>> leaves, LocalDate from, LocalDate to, Map<UUID, ZoneId> zones) {
        Map<UUID, Map<LocalDate, Map<PaidUnitsSource, DayOverride>>> result = new HashMap<>();
        if (employees.isEmpty()) {
            return result;
        }
        Object[] employeeIds = employees.stream().map(EmployeeSummary::id).distinct().toArray();

        query(DECISIONS, employeeIds, from, to, rs -> {
            UUID employeeId = rs.getObject("employee_id", UUID.class);
            LocalDate day = rs.getObject("work_date", LocalDate.class);
            BigDecimal units = rs.getBigDecimal("paid_units");
            LeaveDay leave = leaves.getOrDefault(employeeId, Map.of()).get(day);
            if (leave != null && !leave.fullDay() && isWorking(schedules, employeeId, day)) {
                units = units.add(leave.paidUnits());
            }
            put(result, employeeId, day, PaidUnitsSource.HR_DECISION,
                    new DayOverride(null, null, units, null, rs.getObject("id", UUID.class)));
        });

        query(EXPLANATIONS, employeeIds, from, to, rs -> put(result, rs.getObject("employee_id", UUID.class),
                rs.getObject("work_date", LocalDate.class), PaidUnitsSource.EXPLANATION,
                new DayOverride(instant(rs.getObject("claimed_in", OffsetDateTime.class)),
                        instant(rs.getObject("claimed_out", OffsetDateTime.class)), null, null,
                        rs.getObject("id", UUID.class))));

        query(ADJUSTMENTS, employeeIds, from, to, rs -> put(result, rs.getObject("employee_id", UUID.class),
                rs.getObject("work_date", LocalDate.class), PaidUnitsSource.HR_ADJUST,
                new DayOverride(instant(rs.getObject("new_in", OffsetDateTime.class)),
                        instant(rs.getObject("new_out", OffsetDateTime.class)), rs.getBigDecimal("new_paid_units"),
                        null, rs.getObject("id", UUID.class))));

        loadIncidents(employees, schedules, leaves, from, to, zones, result);
        return result;
    }

    private void loadIncidents(List<EmployeeSummary> employees, Map<UUID, Map<LocalDate, AppliedSchedule>> schedules,
                               Map<UUID, Map<LocalDate, LeaveDay>> leaves, LocalDate from, LocalDate to,
                               Map<UUID, ZoneId> zones,
                               Map<UUID, Map<LocalDate, Map<PaidUnitsSource, DayOverride>>> result) {
        Object[] officeIds = employees.stream().map(EmployeeSummary::officeId).filter(Objects::nonNull)
                .distinct().toArray();
        if (officeIds.length == 0) {
            return;
        }
        // Cận rộng hơn một ngày mỗi phía để khỏi phụ thuộc múi giờ từng văn phòng; so khớp chính xác làm trong Java.
        Instant lower = from.minusDays(1).atStartOfDay(ZoneId.of("UTC")).toInstant();
        Instant upper = to.plusDays(2).atStartOfDay(ZoneId.of("UTC")).toInstant();
        record Incident(UUID id, Instant start, Instant end) {
            boolean contains(Instant at) {
                return !at.isBefore(start) && at.isBefore(end);
            }
        }
        Map<UUID, List<Incident>> byOffice = new HashMap<>();
        jdbcTemplate.query(con -> {
            PreparedStatement ps = con.prepareStatement(INCIDENTS);
            ps.setArray(1, con.createArrayOf("uuid", officeIds));
            ps.setTimestamp(2, Timestamp.from(lower));
            ps.setTimestamp(3, Timestamp.from(upper));
            return ps;
        }, (RowCallbackHandler) rs -> byOffice.computeIfAbsent(rs.getObject("office_id", UUID.class),
                k -> new ArrayList<>()).add(new Incident(rs.getObject("id", UUID.class),
                rs.getObject("start_at", OffsetDateTime.class).toInstant(),
                rs.getObject("end_at", OffsetDateTime.class).toInstant())));
        if (byOffice.isEmpty()) {
            return;
        }
        for (EmployeeSummary employee : employees) {
            List<Incident> incidents = byOffice.get(employee.officeId());
            if (incidents == null) {
                continue;
            }
            ZoneId zone = zones.get(employee.officeId());
            Map<LocalDate, AppliedSchedule> days = schedules.getOrDefault(employee.id(), Map.of());
            days.forEach((day, applied) -> {
                if (day.isBefore(from) || day.isAfter(to) || !applied.schedule().isWorkingDay()) {
                    return;
                }
                LeaveDay leave = leaves.getOrDefault(employee.id(), Map.of()).get(day);
                WorkSchedule schedule = applied.schedule();
                Instant windowStart = day.atTime(leave != null && leave.morning() ? WorkSchedule.LUNCH_END
                        : schedule.morningStart()).atZone(zone).toInstant();
                Instant windowEnd = day.atTime(leave != null && leave.afternoon() ? WorkSchedule.LUNCH_START
                        : schedule.afternoonEnd()).atZone(zone).toInstant();
                UUID overlapping = null;
                UUID absence = null;
                UUID checkout = null;
                // Sự cố buổi sáng không bù lần chấm ra vào cuối ca.
                for (Incident incident : incidents) {
                    if (!incident.start().isAfter(windowEnd) && incident.end().isAfter(windowStart)) {
                        if (overlapping == null) {
                            overlapping = incident.id();
                        }
                        if (checkout == null && incident.contains(windowEnd)) {
                            checkout = incident.id();
                        }
                        if (absence == null && (incident.contains(windowStart) || incident.contains(windowEnd))) {
                            absence = incident.id();
                        }
                    }
                }
                if (overlapping != null) {
                    put(result, employee.id(), day, PaidUnitsSource.INCIDENT, new DayOverride(null, null, null, null,
                            overlapping, new IncidentCoverage(absence, checkout)));
                }
            });
        }
    }

    private static boolean isWorking(Map<UUID, Map<LocalDate, AppliedSchedule>> schedules, UUID employeeId,
                                     LocalDate day) {
        AppliedSchedule applied = schedules.getOrDefault(employeeId, Map.of()).get(day);
        return applied != null && applied.schedule().isWorkingDay();
    }

    private void query(String sql, Object[] employeeIds, LocalDate from, LocalDate to, RowCallbackHandler handler) {
        jdbcTemplate.query(con -> {
            PreparedStatement ps = con.prepareStatement(sql);
            ps.setArray(1, con.createArrayOf("uuid", employeeIds));
            ps.setObject(2, from);
            ps.setObject(3, to);
            return ps;
        }, handler);
    }

    // Dòng sau (mới hơn theo created_at) ghi đè dòng trước cùng nguồn, cùng ngày.
    private static void put(Map<UUID, Map<LocalDate, Map<PaidUnitsSource, DayOverride>>> result, UUID employeeId,
                            LocalDate day, PaidUnitsSource source, DayOverride override) {
        result.computeIfAbsent(employeeId, k -> new HashMap<>())
                .computeIfAbsent(day, k -> new EnumMap<>(PaidUnitsSource.class))
                .put(source, override);
    }

    private static Instant instant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }
}
