package com.hrmworkforce.backend.modules.kpi.service;

import com.hrmworkforce.backend.modules.employee.dto.EmployeeSearchCriteria;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.kpi.calc.KpiCalculator;
import com.hrmworkforce.backend.modules.kpi.calc.KpiCalculator.KpiResult;
import com.hrmworkforce.backend.modules.kpi.calc.KpiCalculator.RatingInput;
import com.hrmworkforce.backend.modules.kpi.calc.KpiCalculator.TaskInput;
import com.hrmworkforce.backend.modules.kpi.calc.KpiParams;
import com.hrmworkforce.backend.modules.kpi.entity.KpiProjectRating;
import com.hrmworkforce.backend.modules.kpi.enums.KpiPeriodStatus;
import com.hrmworkforce.backend.modules.kpi.enums.KpiReviewStatus;
import com.hrmworkforce.backend.modules.kpi.repository.KpiProjectRatingRepository;
import com.hrmworkforce.backend.modules.project.dto.KpiTaskRef;
import com.hrmworkforce.backend.modules.project.service.TaskQueryService;
import com.hrmworkforce.backend.modules.timesheet.dto.MonthAttendance;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetQueryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.sql.Types;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/*
 Tính KPI máy cho một tháng (bước K2, ot-kpi.md mục 2.2, 2.3). Đọc theo lô, không truy vấn từng người:
 task được tính (TaskQueryService.kpiTasksOf), chuyên cần W / N (TimesheetQueryService.attendanceOf), điểm PM đã có
 của kỳ, tham số theo ngày cuối tháng (mức đạt theo văn phòng). Ghi bằng upsert theo lô:
  - Kỳ của tháng tự mở (OPEN) nếu chưa có. Kỳ LOCKED thì không ghi gì.
  - Mỗi người một dòng kpi_reviews: chỉ ghi phần máy, chỉ khi dòng chưa LOCKED và số liệu khác lần trước (tính lại
    nhiều lần cho cùng kết quả, không tăng version, không đụng phần sếp sửa).
  - Danh sách task đã tính (kpi_review_tasks) của dòng chưa khóa được chụp lại.
  - Chỉ tính người có làm việc ít nhất một ngày trong tháng (ngày vào làm / nghỉ việc).
 Người PM cần chấm = dự án có task được tính của người đó trong tháng; trọng số điểm PM = phút mốc của task đã xong ở
 dự án đó (phiếu kpi.md K2). Không có số tiền nào ở đây.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KpiComputeService {

    private static final int CHUNK = 1000;

    private static final String UPSERT_REVIEW = """
            insert into kpi_reviews (period_id, employee_id, office_id, status, task_minutes, on_time_minutes,
                                     no_baseline_tasks, on_time_ratio, on_time_score, paid_units, standard_days,
                                     attendance_ratio, attendance_score, rating_projects, rated_projects, rating_score,
                                     machine_coefficient, computed_at, created_at, updated_at)
            values (?, ?, ?, 'IN_REVIEW', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            on conflict (period_id, employee_id) do update
            set office_id = excluded.office_id, task_minutes = excluded.task_minutes,
                on_time_minutes = excluded.on_time_minutes, no_baseline_tasks = excluded.no_baseline_tasks,
                on_time_ratio = excluded.on_time_ratio, on_time_score = excluded.on_time_score,
                paid_units = excluded.paid_units, standard_days = excluded.standard_days,
                attendance_ratio = excluded.attendance_ratio, attendance_score = excluded.attendance_score,
                rating_projects = excluded.rating_projects, rated_projects = excluded.rated_projects,
                rating_score = excluded.rating_score, machine_coefficient = excluded.machine_coefficient,
                computed_at = excluded.computed_at, updated_at = excluded.updated_at,
                version = kpi_reviews.version + 1
            where kpi_reviews.status <> 'LOCKED'
              and (kpi_reviews.office_id, kpi_reviews.task_minutes, kpi_reviews.on_time_minutes,
                   kpi_reviews.no_baseline_tasks, kpi_reviews.on_time_ratio, kpi_reviews.on_time_score,
                   kpi_reviews.paid_units, kpi_reviews.standard_days, kpi_reviews.attendance_ratio,
                   kpi_reviews.attendance_score, kpi_reviews.rating_projects, kpi_reviews.rated_projects,
                   kpi_reviews.rating_score, kpi_reviews.machine_coefficient)
                  is distinct from
                  (excluded.office_id, excluded.task_minutes, excluded.on_time_minutes, excluded.no_baseline_tasks,
                   excluded.on_time_ratio, excluded.on_time_score, excluded.paid_units, excluded.standard_days,
                   excluded.attendance_ratio, excluded.attendance_score, excluded.rating_projects,
                   excluded.rated_projects, excluded.rating_score, excluded.machine_coefficient)
            """;
    private static final int[] UPSERT_TYPES = {Types.OTHER, Types.OTHER, Types.OTHER, Types.INTEGER, Types.INTEGER,
            Types.INTEGER, Types.NUMERIC, Types.NUMERIC, Types.NUMERIC, Types.INTEGER, Types.NUMERIC, Types.NUMERIC,
            Types.INTEGER, Types.INTEGER, Types.NUMERIC, Types.NUMERIC, Types.TIMESTAMP,
            Types.TIMESTAMP, Types.TIMESTAMP};

    private static final String INSERT_TASK = """
            insert into kpi_review_tasks (review_id, task_id, task_key, project_id, baseline_minutes, no_baseline,
                                          baseline_due_date, completed_at, on_time)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;
    private static final int[] TASK_TYPES = {Types.OTHER, Types.OTHER, Types.VARCHAR, Types.OTHER, Types.INTEGER,
            Types.BOOLEAN, Types.DATE, Types.TIMESTAMP, Types.BOOLEAN};

    private final KpiProjectRatingRepository ratingRepository;
    private final KpiParamsProvider paramsProvider;
    private final TaskQueryService taskQueryService;
    private final TimesheetQueryService timesheetQueryService;
    private final EmployeeQueryService employeeQueryService;
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate namedJdbc;
    private final Clock clock;

    /*
     computed: số người được tính (có làm việc trong tháng, dòng chưa khóa); changed: số dòng thật sự đổi;
     lockedSkipped: số dòng đã khóa được giữ nguyên; notEmployed: số id không có hồ sơ hoặc không làm ngày nào trong
     tháng. periodLocked = true thì không ghi gì.
     */
    public record ComputeResult(YearMonth month, boolean periodLocked, int computed, int changed, int lockedSkipped,
                                int notEmployed) {
    }

    // Cả công ty: mọi hồ sơ có làm việc ít nhất một ngày trong tháng.
    @Transactional
    public ComputeResult computeAll(YearMonth month) {
        List<UUID> ids = employeeQueryService.search(EmployeeSearchCriteria.all(), Pageable.unpaged()).stream()
                .filter(e -> employedIn(e, month))
                .map(EmployeeSummary::id)
                .toList();
        return compute(month, ids);
    }

    @Transactional
    public ComputeResult compute(YearMonth month, Collection<UUID> employeeIds) {
        PeriodRef period = openPeriod(month);
        Set<UUID> wanted = new LinkedHashSet<>(employeeIds);
        if (period.status() == KpiPeriodStatus.LOCKED) {
            return new ComputeResult(month, true, 0, 0, 0, 0);
        }
        Map<UUID, EmployeeSummary> employees = new LinkedHashMap<>();
        employeeQueryService.findByIds(wanted).stream()
                .filter(e -> employedIn(e, month))
                .forEach(e -> employees.put(e.id(), e));
        int notEmployed = wanted.size() - employees.size();
        Set<UUID> locked = lockedReviews(period.id(), employees.keySet());
        locked.forEach(employees::remove);
        if (employees.isEmpty()) {
            return new ComputeResult(month, false, 0, 0, locked.size(), notEmployed);
        }

        List<UUID> ids = List.copyOf(employees.keySet());
        Map<UUID, List<KpiTaskRef>> tasksOf = new HashMap<>();
        for (KpiTaskRef task : taskQueryService.kpiTasksOf(ids, month)) {
            tasksOf.computeIfAbsent(task.assigneeEmployeeId(), k -> new ArrayList<>()).add(task);
        }
        Map<UUID, MonthAttendance> attendance = timesheetQueryService.attendanceOf(employees.values(), month);
        Map<UUID, List<KpiProjectRating>> ratingsOf = new HashMap<>();
        for (List<UUID> chunk : chunks(ids)) {
            ratingRepository.findByPeriodIdAndEmployeeIdIn(period.id(), chunk)
                    .forEach(r -> ratingsOf.computeIfAbsent(r.getEmployeeId(), k -> new ArrayList<>()).add(r));
        }
        Map<UUID, KpiParams> paramsByOffice = new HashMap<>();

        Instant now = clock.instant();
        Timestamp at = Timestamp.from(now);
        List<Object[]> reviewRows = new ArrayList<>();
        for (EmployeeSummary employee : employees.values()) {
            KpiParams params = paramsByOffice.computeIfAbsent(employee.officeId(),
                    office -> paramsProvider.resolve(month, office));
            List<KpiTaskRef> tasks = tasksOf.getOrDefault(employee.id(), List.of());
            MonthAttendance days = attendance.get(employee.id());
            Map<UUID, Long> doneMinutesByProject = new LinkedHashMap<>();
            for (KpiTaskRef task : tasks) {
                long minutes = task.firstCompletedAt() == null || task.baselineEstimateMinutes() == null ? 0
                        : Math.max(0, task.baselineEstimateMinutes());
                doneMinutesByProject.merge(task.projectId(), minutes, Long::sum);
            }
            List<RatingInput> ratings = ratingsOf.getOrDefault(employee.id(), List.of()).stream()
                    .filter(r -> doneMinutesByProject.containsKey(r.getProjectId()))
                    .map(r -> new RatingInput(r.getRating(), doneMinutesByProject.get(r.getProjectId())))
                    .toList();
            KpiResult result = KpiCalculator.calculate(
                    tasks.stream().map(t -> new TaskInput(t.baselineEstimateMinutes(), t.onTime())).toList(),
                    days == null ? null : days.paidUnits(), days == null ? null : days.standardDays(), ratings, params);
            int noBaseline = (int) tasks.stream().filter(KpiTaskRef::noBaseline).count();
            reviewRows.add(new Object[]{period.id(), employee.id(), employee.officeId(), result.taskMinutes(),
                    result.onTimeMinutes(), noBaseline, result.onTimeRatio(), result.onTimeScore(),
                    days == null ? null : days.paidUnits(), days == null ? null : days.standardDays(),
                    result.attendanceRatio(), result.attendanceScore(), doneMinutesByProject.size(), ratings.size(),
                    result.ratingScore(), result.coefficient(), at, at, at});
        }
        int changed = 0;
        for (int count : jdbc.batchUpdate(UPSERT_REVIEW, reviewRows, UPSERT_TYPES)) {
            changed += Math.max(count, 0);
        }
        replaceTaskSnapshots(period.id(), ids, tasksOf);
        jdbc.update("update kpi_periods set computed_at = ? where id = ?", at, period.id());
        log.info("KPI computed for {}: {} employee(s), {} changed, {} locked kept, {} not employed", month, ids.size(),
                changed, locked.size(), notEmployed);
        return new ComputeResult(month, false, ids.size(), changed, locked.size(), notEmployed);
    }

    private record PeriodRef(UUID id, KpiPeriodStatus status) {
    }

    /*
     Kỳ của tháng, tạo OPEN nếu chưa có. Đọc bằng JDBC kèm FOR UPDATE: thấy trạng thái mới nhất, hai lần tính cùng tháng
     chạy lần lượt, và việc khóa kỳ (bước K3) phải chờ lần tính này xong.
     */
    private PeriodRef openPeriod(YearMonth month) {
        LocalDate first = month.atDay(1);
        jdbc.update("insert into kpi_periods (period_month) values (?) on conflict (period_month) do nothing", first);
        return jdbc.queryForObject("select id, status from kpi_periods where period_month = ? for update",
                (rs, n) -> new PeriodRef(rs.getObject("id", UUID.class),
                        KpiPeriodStatus.valueOf(rs.getString("status"))), first);
    }

    private Set<UUID> lockedReviews(UUID periodId, Collection<UUID> employeeIds) {
        Set<UUID> locked = new LinkedHashSet<>();
        for (List<UUID> chunk : chunks(List.copyOf(employeeIds))) {
            locked.addAll(namedJdbc.queryForList("""
                    select employee_id from kpi_reviews
                    where period_id = :period and employee_id in (:ids) and status = :locked
                    """, new MapSqlParameterSource("period", periodId).addValue("ids", chunk)
                    .addValue("locked", KpiReviewStatus.LOCKED.name()), UUID.class));
        }
        return locked;
    }

    // Thay danh sách task của các dòng chưa khóa (dòng bị khóa giữa chừng thì giữ nguyên bản chụp cũ).
    private void replaceTaskSnapshots(UUID periodId, List<UUID> employeeIds, Map<UUID, List<KpiTaskRef>> tasksOf) {
        for (List<UUID> chunk : chunks(employeeIds)) {
            Map<UUID, UUID> reviewOf = new HashMap<>();
            namedJdbc.query("""
                    select id, employee_id from kpi_reviews
                    where period_id = :period and employee_id in (:ids) and status <> :locked
                    """, new MapSqlParameterSource("period", periodId).addValue("ids", chunk)
                    .addValue("locked", KpiReviewStatus.LOCKED.name()),
                    rs -> {
                        reviewOf.put(rs.getObject("employee_id", UUID.class), rs.getObject("id", UUID.class));
                    });
            if (reviewOf.isEmpty()) {
                continue;
            }
            namedJdbc.update("delete from kpi_review_tasks where review_id in (:reviews)",
                    new MapSqlParameterSource("reviews", reviewOf.values()));
            List<Object[]> rows = new ArrayList<>();
            reviewOf.forEach((employee, review) -> tasksOf.getOrDefault(employee, List.of()).forEach(t ->
                    rows.add(new Object[]{review, t.taskId(), t.taskKey(), t.projectId(), t.baselineEstimateMinutes(),
                            t.noBaseline(), t.baselineDueDate(),
                            t.firstCompletedAt() == null ? null : Timestamp.from(t.firstCompletedAt()), t.onTime()})));
            if (!rows.isEmpty()) {
                jdbc.batchUpdate(INSERT_TASK, rows, TASK_TYPES);
            }
        }
    }

    private static boolean employedIn(EmployeeSummary employee, YearMonth month) {
        return (employee.hireDate() == null || !employee.hireDate().isAfter(month.atEndOfMonth()))
                && (employee.terminationDate() == null || !employee.terminationDate().isBefore(month.atDay(1)));
    }

    private static List<List<UUID>> chunks(List<UUID> ids) {
        List<List<UUID>> result = new ArrayList<>();
        for (int i = 0; i < ids.size(); i += CHUNK) {
            result.add(ids.subList(i, Math.min(ids.size(), i + CHUNK)));
        }
        return result;
    }
}
