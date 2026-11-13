package com.hrmworkforce.backend.modules.dashboard.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.BenchPerson;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.Bucket;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.DepartmentLoad;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.OverloadedPerson;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.PersonUtilization;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.ResourceDashboard;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.ResourceSummary;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.WeekPoint;
import com.hrmworkforce.backend.modules.dashboard.service.UtilizationCalculator.PersonLoad;
import com.hrmworkforce.backend.modules.dashboard.spi.WorklogSource;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.project.dto.AllocationView;
import com.hrmworkforce.backend.modules.project.dto.ProjectSummary;
import com.hrmworkforce.backend.modules.project.dto.WeekLoad;
import com.hrmworkforce.backend.modules.project.service.AllocationQueryService;
import com.hrmworkforce.backend.modules.project.service.AllocationScopeQuery;
import com.hrmworkforce.backend.modules.project.service.CapacityCalculator;
import com.hrmworkforce.backend.modules.project.service.CapacityCalculator.PersonDays;
import com.hrmworkforce.backend.modules.project.service.CapacityService;
import com.hrmworkforce.backend.modules.project.service.ProjectQueryService;
import com.hrmworkforce.backend.modules.skill.dto.EmployeeSkillView;
import com.hrmworkforce.backend.modules.skill.service.SkillQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.ToLongFunction;
import java.util.stream.Collectors;

/**
 * Khối Nguồn lực (3.6): utilization theo kế hoạch / thực tế, bench, billable, quá tải. Người được xem theo cùng luật với
 * lịch {@code /allocations} ({@link AllocationScopeQuery}); chỉ tính người đang làm ({@code ACTIVE}).
 */
@Service
@RequiredArgsConstructor
public class ResourceDashboardService {

    static final int DEFAULT_WEEKS = 8;
    static final int MAX_DAYS = 26 * 7;
    private static final int BENCH_SKILLS = 3;

    private final AllocationScopeQuery allocationScope;
    private final AllocationQueryService allocationQueryService;
    private final ProjectQueryService projectQueryService;
    private final CapacityService capacityService;
    private final SkillQueryService skillQueryService;
    private final WorklogSource worklogSource;
    private final DashboardPeople dashboardPeople;
    private final CurrentUserProvider currentUserProvider;
    private final Clock clock;

    /** Người xem có thấy ai ngoài chính mình không: không thì không có khối này. */
    public boolean available() {
        Optional<Set<UUID>> viewable = allocationScope.viewableEmployees();
        if (viewable.isEmpty()) {
            return true;
        }
        Optional<UUID> me = currentUserProvider.employeeId();
        return viewable.get().stream().anyMatch(id -> me.isEmpty() || !me.get().equals(id));
    }

    public ResourceDashboard dashboard(UUID officeId, UUID departmentId, LocalDate from, LocalDate to) {
        return snapshot(officeId, departmentId, from, to).toDashboard();
    }

    /** Kết quả tính của khối Nguồn lực; JSON và file Excel dựng từ đây. */
    public Snapshot snapshot(UUID officeId, UUID departmentId, LocalDate from, LocalDate to) {
        if (!available()) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        LocalDate today = LocalDate.now(clock.withZone(OrgConstants.BUSINESS_ZONE));
        LocalDate start = from != null ? from : CapacityCalculator.mondayOf(today);
        LocalDate end = to != null ? to : start.plusWeeks(DEFAULT_WEEKS).minusDays(1);
        if (end.isBefore(start) || ChronoUnit.DAYS.between(start, end) >= MAX_DAYS) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "from must not be after to, and the range must be at most " + MAX_DAYS + " days");
        }
        return compute(dashboardPeople.resolve(allocationScope.viewableEmployees(), officeId, departmentId,
                e -> e.status() == EmployeeStatus.ACTIVE), start, end);
    }

    /** Tính cho một tập người đã lọc sẵn (khối đội dùng lại). Mọi dữ liệu đọc theo lô, không gọi từng người. */
    Snapshot compute(List<EmployeeSummary> people, LocalDate from, LocalDate to) {
        List<LocalDate> weeks = new ArrayList<>();
        for (LocalDate week = CapacityCalculator.mondayOf(from); !week.isAfter(to); week = week.plusWeeks(1)) {
            weeks.add(week);
        }
        List<UUID> ids = people.stream().map(EmployeeSummary::id).toList();
        int limit = allocationQueryService.allocationLimitPercent();
        Map<UUID, List<AllocationView>> rows = allocationQueryService.allocationsOf(ids, from, to).stream()
                .collect(Collectors.groupingBy(AllocationView::employeeId));
        Set<UUID> billable = projectQueryService.findAll(rows.values().stream().flatMap(List::stream)
                        .map(AllocationView::projectId).distinct().toList()).stream()
                .filter(ProjectSummary::billable).map(ProjectSummary::id).collect(Collectors.toSet());
        // Năng lực đọc trọn các tuần (lưới tải việc tính theo tuần); kế hoạch chỉ lấy ngày trong [from, to].
        Map<UUID, PersonDays> days = capacityService.availability(people, weeks.getFirst(),
                weeks.getLast().plusDays(6));
        Map<UUID, List<WeekLoad>> loads = capacityService.weeklyLoad(people, days, weeks);
        Optional<Map<UUID, Integer>> logged = worklogSource.loggedMinutes(ids, from, to);
        DashboardPeople.Refs refs = dashboardPeople.refs(people);

        List<Row> result = new ArrayList<>();
        for (EmployeeSummary person : people) {
            PersonDays personDays = days.get(person.id());
            Set<LocalDate> workingDays = personDays == null ? Set.of()
                    : personDays.minutes().subMap(from, true, to, true).keySet();
            PersonLoad load = UtilizationCalculator.of(workingDays, rows.getOrDefault(person.id(), List.of()),
                    billable, weeks, limit);
            List<WeekLoad> over = OverloadRule.overCapacityWeeks(loads.getOrDefault(person.id(), List.of()));
            Integer actual = logged.map(minutes -> {
                int capacity = personDays == null ? 0 : personDays.capacity(from, to);
                return capacity == 0 ? 0 : (int) Math.round(100.0 * minutes.getOrDefault(person.id(), 0) / capacity);
            }).orElse(null);
            result.add(new Row(person, load, actual, over));
        }
        return new Snapshot(from, to, limit, weeks, result, refs, skillQueryService);
    }

    record Row(EmployeeSummary person, PersonLoad load, Integer actual, List<WeekLoad> overCapacity) {

        boolean overloaded() {
            return OverloadRule.overAllocated(load) || !overCapacity.isEmpty();
        }
    }

    /** Kết quả tính của một lần xem. */
    public static final class Snapshot {

        private final LocalDate from;
        private final LocalDate to;
        private final int limit;
        private final List<LocalDate> weeks;
        private final List<Row> rows;
        private final DashboardPeople.Refs refs;
        private final SkillQueryService skillQueryService;

        Snapshot(LocalDate from, LocalDate to, int limit, List<LocalDate> weeks, List<Row> rows,
                 DashboardPeople.Refs refs, SkillQueryService skillQueryService) {
            this.from = from;
            this.to = to;
            this.limit = limit;
            this.weeks = weeks;
            this.rows = rows;
            this.refs = refs;
            this.skillQueryService = skillQueryService;
        }

        public LocalDate from() {
            return from;
        }

        public LocalDate to() {
            return to;
        }

        public boolean hasActual() {
            return rows.stream().anyMatch(row -> row.actual() != null);
        }

        /** Một dòng mỗi người, sắp theo phòng rồi tên (file Excel, khối đội). */
        public List<PersonUtilization> people() {
            return rows.stream()
                    .sorted(Comparator.comparing((Row row) -> departmentName(row.person().departmentId()))
                            .thenComparing(row -> row.person().fullName()))
                    .map(row -> new PersonUtilization(refs.person(row.person()), row.load().plannedPercent(),
                            row.actual(), row.load().billablePercent(), row.load().maxDailyPercent(),
                            !row.load().allocated(), OverloadRule.overAllocated(row.load()),
                            !row.overCapacity().isEmpty()))
                    .toList();
        }

        int plannedPercent() {
            return mean(rows, row -> row.load().plannedPercent());
        }

        ResourceDashboard toDashboard() {
            List<Row> bench = rows.stream().filter(row -> !row.load().allocated()).toList();
            List<Row> overloaded = rows.stream().filter(Row::overloaded)
                    .sorted(Comparator.comparingInt((Row row) -> row.load().maxDailyPercent()).reversed()
                            .thenComparing(row -> row.person().fullName()))
                    .toList();
            ResourceSummary summary = new ResourceSummary(rows.size(), plannedPercent(), actualMean(rows),
                    mean(rows, row -> row.load().billablePercent()), bench.size(), overloaded.size());
            List<OverloadedPerson> overloadedPeople = overloaded.stream()
                    .map(row -> new OverloadedPerson(refs.person(row.person()), row.load().maxDailyPercent(),
                            row.load().firstOverDay(), row.overCapacity()))
                    .toList();
            return new ResourceDashboard(from, to, limit, summary, weeks, trend(), departments(), distribution(),
                    benchPeople(bench), overloadedPeople);
        }

        private List<WeekPoint> trend() {
            List<WeekPoint> points = new ArrayList<>();
            for (int i = 0; i < weeks.size(); i++) {
                int index = i;
                List<Row> working = rows.stream().filter(row -> row.load().weeks().get(index) != null).toList();
                points.add(new WeekPoint(weeks.get(i), mean(working, row -> row.load().weeks().get(index)),
                        (int) working.stream().filter(row -> !row.load().weeksAllocated().get(index)).count()));
            }
            return points;
        }

        private List<DepartmentLoad> departments() {
            Map<UUID, List<Row>> byDepartment = new LinkedHashMap<>();
            rows.forEach(row -> byDepartment.computeIfAbsent(row.person().departmentId(), id -> new ArrayList<>())
                    .add(row));
            return byDepartment.entrySet().stream().map(entry -> {
                List<Row> members = entry.getValue();
                List<Integer> weekly = new ArrayList<>();
                for (int i = 0; i < weeks.size(); i++) {
                    int index = i;
                    List<Row> working = members.stream().filter(row -> row.load().weeks().get(index) != null)
                            .toList();
                    weekly.add(working.isEmpty() ? null : mean(working, row -> row.load().weeks().get(index)));
                }
                return new DepartmentLoad(refs.department(entry.getKey()), members.size(),
                        mean(members, row -> row.load().plannedPercent()), actualMean(members), weekly);
            }).sorted(Comparator.comparing((DepartmentLoad load) -> load.department() == null ? ""
                    : load.department().name())).toList();
        }

        private List<Bucket> distribution() {
            Map<String, Long> counts = rows.stream().collect(Collectors.groupingBy(
                    row -> UtilizationCalculator.bucket(row.load().plannedPercent()), Collectors.counting()));
            return UtilizationCalculator.BUCKETS.stream()
                    .map(key -> new Bucket(key, counts.getOrDefault(key, 0L).intValue())).toList();
        }

        private List<BenchPerson> benchPeople(Collection<Row> bench) {
            if (bench.isEmpty()) {
                return List.of();
            }
            Map<UUID, List<EmployeeSkillView>> skills = skillQueryService.skillsOf(
                    bench.stream().map(row -> row.person().id()).toList());
            return bench.stream().map(row -> new BenchPerson(refs.person(row.person()),
                    skills.getOrDefault(row.person().id(), List.of()).stream()
                            .sorted(Comparator.comparing(EmployeeSkillView::confirmed).reversed()
                                    .thenComparing(Comparator.comparingInt(EmployeeSkillView::level).reversed()))
                            .limit(BENCH_SKILLS).map(EmployeeSkillView::skillName).toList())).toList();
        }

        private String departmentName(UUID departmentId) {
            return Optional.ofNullable(refs.department(departmentId)).map(ref -> ref.name()).orElse("");
        }

        private static int mean(List<Row> rows, ToLongFunction<Row> value) {
            return UtilizationCalculator.average(rows.stream().mapToLong(value).sum(), rows.size());
        }

        /** Trung bình thực tế; null khi chưa có nguồn giờ log. */
        private static Integer actualMean(List<Row> rows) {
            if (rows.stream().map(Row::actual).allMatch(Objects::isNull)) {
                return null;
            }
            return mean(rows, row -> row.actual() == null ? 0 : row.actual());
        }
    }
}
