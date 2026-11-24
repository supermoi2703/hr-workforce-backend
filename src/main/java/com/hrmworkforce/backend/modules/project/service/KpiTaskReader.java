package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.time.BusinessTime;
import com.hrmworkforce.backend.modules.calendar.service.OfficeCalendarService;
import com.hrmworkforce.backend.modules.project.dto.KpiTaskRef;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/*
 Việc được tính KPI của nhiều người trong một tháng (bước K0), một truy vấn cho mỗi 1.000 người.
 Mỗi việc chỉ tính đúng một tháng: tháng xong lần đầu, trừ khi tới hết tháng của hạn vẫn chưa xong thì tính trễ ở tháng
 của hạn (không phạt lại ở tháng xong). Ngày theo múi giờ văn phòng của dự án.
 */
@Component
@RequiredArgsConstructor
class KpiTaskReader {

    private static final int CHUNK = 1000;

    // Việc lá, không phải việc chung, chưa huỷ, có hạn; xong lần đầu quanh tháng hoặc hạn trong tháng.
    private static final String SQL = """
            SELECT t.id, t.project_id, t.task_key, t.assignee_employee_id, t.estimate_minutes, t.due_date,
                   t.baseline_estimate_minutes, t.baseline_due_date, t.baseline_set_at, p.office_id,
                   coalesce(fd.done_at, t.completed_at) AS first_done_at,
                   CASE WHEN ad.found THEN ad.assignee ELSE t.assignee_employee_id END AS done_assignee
            FROM work_items t
            JOIN projects p ON p.id = t.project_id
            LEFT JOIN LATERAL (SELECT min(h.occurred_at) AS done_at
                               FROM work_item_history h
                               WHERE h.work_item_id = t.id AND h.kind = 'STATUS_CHANGED' AND h.to_value = 'DONE') fd
                   ON true
            LEFT JOIN LATERAL (SELECT true AS found, h.to_value::uuid AS assignee
                               FROM work_item_history h
                               WHERE h.work_item_id = t.id AND h.kind = 'ASSIGNEE_CHANGED'
                                 AND h.occurred_at <= fd.done_at
                               ORDER BY h.occurred_at DESC, h.id DESC
                               LIMIT 1) ad ON true
            WHERE NOT t.is_common AND t.status <> 'CANCELLED'
              AND NOT EXISTS (SELECT 1 FROM work_items c WHERE c.parent_id = t.id)
              AND coalesce(t.baseline_due_date, t.due_date) IS NOT NULL
              AND ((coalesce(fd.done_at, t.completed_at) >= :doneFrom AND coalesce(fd.done_at, t.completed_at) < :doneTo)
                   OR coalesce(t.baseline_due_date, t.due_date) BETWEEN :monthStart AND :monthEnd)
              AND (t.assignee_employee_id IN (:ids) OR ad.assignee IN (:ids))
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final OfficeCalendarService calendarService;
    private final Clock clock;

    List<KpiTaskRef> read(Collection<UUID> employeeIds, YearMonth month) {
        List<UUID> ids = new ArrayList<>(Set.copyOf(employeeIds));
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<UUID, ZoneId> zones = new HashMap<>();
        List<KpiTaskRef> result = new ArrayList<>();
        for (int i = 0; i < ids.size(); i += CHUNK) {
            List<UUID> chunk = ids.subList(i, Math.min(ids.size(), i + CHUNK));
            Set<UUID> wanted = Set.copyOf(chunk);
            MapSqlParameterSource params = new MapSqlParameterSource()
                    .addValue("ids", chunk)
                    .addValue("monthStart", month.atDay(1))
                    .addValue("monthEnd", month.atEndOfMonth())
                    // Rộng thêm hai ngày: lọc đúng tháng theo múi giờ văn phòng ở dưới
                    .addValue("doneFrom", utc(month.atDay(1).minusDays(1)))
                    .addValue("doneTo", utc(month.atEndOfMonth().plusDays(2)));
            jdbc.query(SQL, params, rs -> {
                KpiTaskRef ref = toRef(rs, month, zones, wanted);
                if (ref != null) {
                    result.add(ref);
                }
            });
        }
        return result;
    }

    private KpiTaskRef toRef(ResultSet rs, YearMonth month, Map<UUID, ZoneId> zones, Set<UUID> ids)
            throws SQLException {
        UUID officeId = rs.getObject("office_id", UUID.class);
        ZoneId zone = officeId == null ? BusinessTime.ZONE
                : zones.computeIfAbsent(officeId, id -> calendarService.zoneOf(id).orElse(BusinessTime.ZONE));
        LocalDate baselineDue = rs.getObject("baseline_due_date", LocalDate.class);
        LocalDate due = baselineDue != null ? baselineDue : rs.getObject("due_date", LocalDate.class);
        OffsetDateTime doneAt = rs.getObject("first_done_at", OffsetDateTime.class);
        Instant firstDone = doneAt == null ? null : doneAt.toInstant();
        LocalDate doneDay = firstDone == null ? null : LocalDate.ofInstant(firstDone, zone);
        YearMonth dueMonth = YearMonth.from(due);
        YearMonth doneMonth = doneDay == null ? null : YearMonth.from(doneDay);

        boolean doneInTime = doneMonth != null && !doneMonth.isAfter(dueMonth);
        YearMonth counted = doneInTime ? doneMonth : dueMonth;
        if (!counted.equals(month)) {
            return null;
        }
        UUID assignee;
        if (doneInTime) {
            assignee = rs.getObject("done_assignee", UUID.class);
        } else {
            // Chưa xong tới hết tháng của hạn: chỉ tính khi hạn đã qua, cho người đang giữ việc
            if (!due.isBefore(LocalDate.now(clock.withZone(zone)))) {
                return null;
            }
            assignee = rs.getObject("assignee_employee_id", UUID.class);
        }
        if (assignee == null || !ids.contains(assignee)) {
            return null;
        }
        boolean noBaseline = rs.getObject("baseline_set_at", OffsetDateTime.class) == null;
        Integer estimate = rs.getObject(noBaseline ? "estimate_minutes" : "baseline_estimate_minutes", Integer.class);
        boolean onTime = doneDay != null && !doneDay.isAfter(due);
        return new KpiTaskRef(rs.getObject("id", UUID.class), rs.getObject("project_id", UUID.class),
                rs.getString("task_key"), assignee, estimate, noBaseline, due, firstDone, onTime);
    }

    private static OffsetDateTime utc(LocalDate day) {
        return day.atStartOfDay().atOffset(ZoneOffset.UTC);
    }
}
