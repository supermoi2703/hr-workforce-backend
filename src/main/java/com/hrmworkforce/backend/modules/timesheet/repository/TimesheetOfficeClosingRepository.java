package com.hrmworkforce.backend.modules.timesheet.repository;

import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.OfficeRef;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class TimesheetOfficeClosingRepository {

    private static final String ROSTER = """
            with roster as (
                select e.id, coalesce(c.office_id, e.office_id) as office_id,
                       f.closing_id is not null as frozen
                from employees e
                left join timesheet_office_closing_employees f on f.employee_id = e.id and f.period_month = :start
                left join timesheet_office_closings c on c.id = f.closing_id
                where f.closing_id is not null
                   or (e.hire_date <= :end and (e.termination_date is null or e.termination_date >= :start))
            )
            """;
    private static final String BLOCKERS = """
            select
                (select count(*) from timesheet_days d join targets t on t.id = d.employee_id
                 where d.work_date between :start and :end and d.status = 'MISSING_OUT' and d.paid_units is null)
                    as missing_out,
                (select count(*) from overtime_requests r join targets t on t.id = r.employee_id
                 where r.work_date between :start and :end and r.status in ('WAIT_EMPLOYEE', 'WAIT_APPROVAL'))
                    as pending_overtime,
                (select count(*) from timesheet_confirmations c join targets t on t.id = c.employee_id
                 where c.period_month = :start and c.kind = 'DISPUTE' and c.handled_at is null) as open_disputes
            """;
    private static final String WORK_RANGE = """
            greatest(e.hire_date, :start) as work_from,
            least(coalesce(e.termination_date, :end), :end) as work_to
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public record BlockerCounts(long missingOut, long pendingOvertime, long openDisputes) {
        public boolean any() {
            return missingOut + pendingOvertime + openDisputes > 0;
        }
    }

    public record OfficeData(UUID officeId, String officeName, UUID closingId, long employees, long closedEmployees,
                             BlockerCounts blockers, long notResponded, Instant closedAt, String closedByName,
                             Instant reopenedAt, String reopenedByName, String reopenReason) {
    }

    public record EmployeeRange(UUID employeeId, LocalDate from, LocalDate to) {
    }

    public List<OfficeData> offices(YearMonth month, UUID officeId, boolean includeEmpty) {
        String officeFilter = officeId == null ? "" : " and o.id = :office";
        String population = includeEmpty ? "true" : "counts.employees > 0";
        return jdbc.query(ROSTER + """
                , office_counts as (
                    select r.office_id, count(*) as employees, count(*) filter (where r.frozen) as closed_employees,
                           count(*) filter (where cf.id is null) as not_responded,
                           count(*) filter (where not r.frozen and cf.kind = 'DISPUTE' and cf.handled_at is null)
                               as open_disputes
                    from roster r
                    left join timesheet_confirmations cf on cf.employee_id = r.id and cf.period_month = :start
                    group by r.office_id
                ), missing as (
                    select r.office_id, count(*) as total from roster r join timesheet_days d on d.employee_id = r.id
                    where not r.frozen and d.work_date between :start and :end
                      and d.status = 'MISSING_OUT' and d.paid_units is null group by r.office_id
                ), overtime as (
                    select r.office_id, count(*) as total from roster r join overtime_requests ot on ot.employee_id = r.id
                    where not r.frozen and ot.work_date between :start and :end
                      and ot.status in ('WAIT_EMPLOYEE', 'WAIT_APPROVAL') group by r.office_id
                )
                select o.id, o.name, c.id as closing_id, c.closed_at, c.reopened_at, c.reopen_reason,
                       case when c.reopened_at is null then coalesce(ce.full_name, cu.email) end as closed_by_name,
                       coalesce(re.full_name, ru.email) as reopened_by_name, counts.employees, counts.closed_employees,
                       counts.not_responded, counts.open_disputes, m.total as missing_out, ot.total as pending_overtime
                from offices o
                left join office_counts counts on counts.office_id = o.id
                left join missing m on m.office_id = o.id
                left join overtime ot on ot.office_id = o.id
                left join lateral (
                    select * from timesheet_office_closings h
                    where h.period_month = :start and h.office_id = o.id
                    order by (h.reopened_at is null) desc, h.reopened_at desc, h.id desc limit 1
                ) c on true
                left join users cu on cu.id = c.closed_by
                left join employees ce on ce.id = cu.employee_id
                left join users ru on ru.id = c.reopened_by
                left join employees re on re.id = ru.employee_id
                where %s%s order by o.name, o.id
                """.formatted(population, officeFilter), params(month).addValue("office", officeId), (rs, n) -> {
            Instant reopenedAt = instant(rs, "reopened_at");
            return new OfficeData(rs.getObject("id", UUID.class), rs.getString("name"),
                    reopenedAt == null ? rs.getObject("closing_id", UUID.class) : null, rs.getLong("employees"),
                    rs.getLong("closed_employees"), blockerCounts(rs), rs.getLong("not_responded"),
                    reopenedAt == null ? instant(rs, "closed_at") : null, rs.getString("closed_by_name"), reopenedAt,
                    rs.getString("reopened_by_name"), rs.getString("reopen_reason"));
        });
    }

    public List<OfficeRef> unclosedOffices(YearMonth month, UUID officeId) {
        String officeFilter = officeId == null ? "" : " and o.id = :office";
        return jdbc.query(ROSTER + """
                select distinct o.id, o.name from roster r join offices o on o.id = r.office_id
                where not r.frozen
                """ + officeFilter + " order by o.name, o.id", params(month).addValue("office", officeId),
                (rs, n) -> new OfficeRef(rs.getObject("id", UUID.class), rs.getString("name")));
    }

    public List<EmployeeRange> unfrozenEmployees(YearMonth month, UUID officeId) {
        return jdbc.query(ROSTER + """
                select r.id as employee_id, %s
                from roster r join employees e on e.id = r.id
                where not r.frozen and r.office_id = :office order by r.id
                """.formatted(WORK_RANGE), params(month).addValue("office", officeId),
                (rs, n) -> employeeRange(rs));
    }

    public BlockerCounts blockers(YearMonth month, List<UUID> employees) {
        return jdbc.queryForObject("with targets as (select id from employees where id in (:employees)) " + BLOCKERS,
                params(month).addValue("employees", employees), (rs, n) -> blockerCounts(rs));
    }

    public UUID create(YearMonth month, UUID officeId, UUID actor) {
        return jdbc.queryForObject("""
                insert into timesheet_office_closings (period_month, office_id, closed_by)
                values (:start, :office, :actor) returning id
                """, params(month).addValue("office", officeId).addValue("actor", actor), UUID.class);
    }

    public void freeze(YearMonth month, UUID closingId, List<UUID> employees) {
        jdbc.update("""
                insert into timesheet_office_closing_employees (period_month, employee_id, closing_id)
                select :start, e.id, :closing from employees e where e.id in (:employees)
                """, params(month).addValue("closing", closingId).addValue("employees", employees));
    }

    public List<EmployeeRange> reopen(YearMonth month, UUID closingId, UUID actor, String reason) {
        MapSqlParameterSource params = params(month).addValue("closing", closingId);
        jdbc.update("""
                update timesheet_office_closings set reopened_by = :actor, reopened_at = clock_timestamp(),
                    reopen_reason = :reason where id = :closing
                """, params.addValue("actor", actor).addValue("reason", reason));
        return jdbc.query("""
                delete from timesheet_office_closing_employees f using employees e
                where f.closing_id = :closing and e.id = f.employee_id returning f.employee_id, %s
                """.formatted(WORK_RANGE), params, (rs, n) -> employeeRange(rs));
    }

    private static MapSqlParameterSource params(YearMonth month) {
        return new MapSqlParameterSource("start", month.atDay(1)).addValue("end", month.atEndOfMonth());
    }

    private static BlockerCounts blockerCounts(ResultSet rs) throws SQLException {
        return new BlockerCounts(rs.getLong("missing_out"), rs.getLong("pending_overtime"), rs.getLong("open_disputes"));
    }

    private static EmployeeRange employeeRange(ResultSet rs) throws SQLException {
        return new EmployeeRange(rs.getObject("employee_id", UUID.class), rs.getObject("work_from", LocalDate.class),
                rs.getObject("work_to", LocalDate.class));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
