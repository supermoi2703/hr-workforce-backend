package com.hrmworkforce.backend.modules.dashboard.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.BenchPerson;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.Bucket;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.DepartmentLoad;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.OverloadedPerson;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.PersonUtilization;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.ProjectLoad;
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
import com.hrmworkforce.backend.modules.project.service.AllocationQueryService;
import com.hrmworkforce.backend.modules.project.service.AllocationScopeQuery;
import com.hrmworkforce.backend.modules.project.service.CapacityCalculator;
import com.hrmworkforce.backend.modules.project.service.CapacityCalculator.PersonDays;
import com.hrmworkforce.backend.modules.project.service.CapacityService;
import com.hrmworkforce.backend.modules.project.service.ProjectQueryService;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.LoadAssessment;
import com.hrmworkforce.backend.modules.project.service.WorkloadService;
import com.hrmworkforce.backend.modules.project.service.WorkloadService.PersonWorkload;
import com.hrmworkforce.backend.modules.project.service.WorkloadViews;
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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.ToLongFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;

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
    static final int TOP_PROJECTS = 8;

    private final AllocationScopeQuery allocationScope;
    private final AllocationQueryService allocationQueryService;
    private final ProjectQueryService projectQueryService;
    private final CapacityService capacityService;
    private final WorkloadService workloadService;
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
        Snapshot snapshot = snapshot(officeId, departmentId, from, to);
        List<UUID> bench = snapshot.benchIds();
        return snapshot.toDashboard(bench.isEmpty() ? Map.of() : skillQueryService.skillsOf(bench));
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
        // Tải tính từ task (README module project mục 7.2) đọc một lần: vừa ra % theo dự án, vừa ra vùng của từng người.
        Map<UUID, PersonWorkload> workloads = workloadService.workload(people, from, to);
        Map<UUID, List<AllocationView>> rows = allocationQueryService.allocationsOf(workloads, from, to).stream()
                .collect(Collectors.groupingBy(AllocationView::employeeId));
        Map<UUID, ProjectSummary> projects = projectQueryService.findAll(rows.values().stream().flatMap(List::stream)
                        .map(AllocationView::projectId).distinct().toList()).stream()
                .collect(Collectors.toMap(ProjectSummary::id, Function.identity()));
        Set<UUID> billable = projects.values().stream().filter(ProjectSummary::billable).map(ProjectSummary::id)
                .collect(Collectors.toSet());
        Map<UUID, double[]> projectLoads = new HashMap<>();
        // Năng lực đọc trọn các tuần (lưới tải việc tính theo tuần); kế hoạch chỉ lấy ngày trong [from, to].
        Map<UUID, PersonDays> days = capacityService.availability(people, weeks.getFirst(),
                weeks.getLast().plusDays(6));
        // Thực tế tính trên 4 tuần đã qua, không theo [from, to] (README module dashboard mục 3).
        UtilizationCalculator.Period actualPeriod = UtilizationCalculator.actualPeriod(
                LocalDate.now(clock.withZone(OrgConstants.BUSINESS_ZONE)));
        Optional<Map<UUID, Integer>> logged = worklogSource.loggedMinutes(ids, actualPeriod.from(), actualPeriod.to());
        Map<UUID, PersonDays> pastDays = logged.isEmpty() ? Map.of()
                : capacityService.availability(people, actualPeriod.from(), actualPeriod.to());
        DashboardPeople.Refs refs = dashboardPeople.refs(people);

        List<Row> result = new ArrayList<>();
        for (EmployeeSummary person : people) {
            PersonDays personDays = days.get(person.id());
            // Chỉ những ngày người đó còn ở công ty: trước ngày vào / sau ngày nghỉ việc không phải ngày "trống".
            Set<LocalDate> workingDays = personDays == null ? Set.of()
                    : personDays.workingDays().stream()
                            .filter(day -> !day.isBefore(from) && !day.isAfter(to))
                            .filter(day -> HrDashboardService.employedOn(person, day))
                            .collect(Collectors.toSet());
            List<AllocationView> own = rows.getOrDefault(person.id(), List.of());
            PersonLoad load = UtilizationCalculator.of(workingDays, own, billable, weeks, limit);
            UtilizationCalculator.projectShares(workingDays, own).forEach((project, share) -> {
                double[] total = projectLoads.computeIfAbsent(project, id -> new double[2]);
                total[0] += 1;
                total[1] += share;
            });
            PersonWorkload workload = workloads.get(person.id());
            Integer actual = logged.map(minutes -> UtilizationCalculator.actualPercent(
                    minutes.getOrDefault(person.id(), 0), pastCapacity(person, pastDays.get(person.id()))))
                    .orElse(null);
            result.add(new Row(person, load, actual, workload.assessment(), workload.unscheduledMinutes()));
        }
        List<ProjectLoad> topProjects = projectLoads.entrySet().stream()
                .filter(entry -> projects.containsKey(entry.getKey()))
                .map(entry -> {
                    ProjectSummary project = projects.get(entry.getKey());
                    return new ProjectLoad(project.id(), project.code(), project.name(), project.billable(),
                            (int) entry.getValue()[0], Math.round(entry.getValue()[1] * 10) / 10.0);
                })
                .sorted(Comparator.comparingDouble(ProjectLoad::fte).reversed().thenComparing(ProjectLoad::code))
                .limit(TOP_PROJECTS)
                .toList();
        return new Snapshot(from, to, actualPeriod, limit, weeks, result, refs, topProjects);
    }

    /** Năng lực (phút) trong kỳ thực tế, chỉ những ngày người đó còn ở công ty. */
    private static int pastCapacity(EmployeeSummary person, PersonDays personDays) {
        if (personDays == null) {
            return 0;
        }
        return personDays.minutes().entrySet().stream()
                .filter(day -> HrDashboardService.employedOn(person, day.getKey()))
                .mapToInt(Map.Entry::getValue)
                .sum();
    }

    /**
     * @param assessment         vùng tải trong khoảng (README module project mục 7.2)
     * @param unscheduledMinutes giờ việc chưa lên lịch
     */
    record Row(EmployeeSummary person, PersonLoad load, Integer actual, LoadAssessment assessment,
               int unscheduledMinutes) {

        boolean overloaded() {
            return OverloadRule.overloaded(assessment);
        }

        boolean needsAgreement() {
            return OverloadRule.needsAgreement(assessment);
        }

        /** % của tuần nặng nhất; tuần không còn năng lực mà có việc thì lấy % lớn nhất theo dự án. */
        int peakPercent() {
            Integer percent = assessment.peakWeek() == null ? null : assessment.peakWeek().percent();
            return percent != null ? percent : load.maxDailyPercent();
        }
    }

    /** Kết quả tính của một lần xem. */
    public static final class Snapshot {

        private final LocalDate from;
        private final LocalDate to;
        private final UtilizationCalculator.Period actualPeriod;
        private final int limit;
        private final List<LocalDate> weeks;
        private final List<Row> rows;
        private final DashboardPeople.Refs refs;
        private final List<ProjectLoad> projects;

        Snapshot(LocalDate from, LocalDate to, UtilizationCalculator.Period actualPeriod, int limit,
                 List<LocalDate> weeks, List<Row> rows, DashboardPeople.Refs refs, List<ProjectLoad> projects) {
            this.from = from;
            this.to = to;
            this.actualPeriod = actualPeriod;
            this.limit = limit;
            this.weeks = weeks;
            this.rows = rows;
            this.refs = refs;
            this.projects = projects;
        }

        public LocalDate from() {
            return from;
        }

        public LocalDate to() {
            return to;
        }

        /** Kỳ của tỷ lệ sử dụng thực tế (4 tuần đã qua). */
        public LocalDate actualFrom() {
            return actualPeriod.from();
        }

        public LocalDate actualTo() {
            return actualPeriod.to();
        }

        public boolean hasActual() {
            return rows.stream().anyMatch(row -> row.actual() != null);
        }

        /** Một dòng mỗi người, sắp theo phòng rồi tên (file Excel, khối đội). */
        /** Dòng tính của từng người (khối Của tôi đọc kế hoạch từng tuần). */
        List<Row> rows() {
            return rows;
        }

        public List<PersonUtilization> people() {
            return people(refs);
        }

        /** Như {@link #people()}, kèm link ảnh (khối đội hiện ảnh; file Excel thì không cần). */
        public List<PersonUtilization> peopleWithAvatars() {
            return people(refs.withAvatars(rows.stream().map(row -> row.person().id()).toList()));
        }

        private List<PersonUtilization> people(DashboardPeople.Refs refs) {
            return rows.stream()
                    .sorted(Comparator.comparing((Row row) -> departmentName(row.person().departmentId()))
                            .thenComparing(row -> row.person().fullName()))
                    .map(row -> new PersonUtilization(refs.person(row.person()), row.load().plannedPercent(),
                            row.actual(), row.load().billablePercent(), row.peakPercent(),
                            !row.load().allocated(), row.assessment().zone()))
                    .toList();
        }

        int plannedPercent() {
            return mean(rows, row -> row.load().plannedPercent());
        }

        /** Người chưa có dự án trong khoảng (để đọc kỹ năng theo lô). */
        List<UUID> benchIds() {
            return rows.stream().filter(row -> !row.load().allocated()).map(row -> row.person().id()).toList();
        }

        ResourceDashboard toDashboard(Map<UUID, List<EmployeeSkillView>> skills) {
            List<Row> bench = rows.stream().filter(row -> !row.load().allocated()).toList();
            List<Row> overloaded = rows.stream().filter(Row::overloaded)
                    .sorted(Comparator.comparingInt(Row::peakPercent).reversed()
                            .thenComparing(row -> row.person().fullName()))
                    .toList();
            ResourceSummary summary = new ResourceSummary(rows.size(), plannedPercent(), actualMean(rows),
                    mean(rows, row -> row.load().billablePercent()), bench.size(), overloaded.size(),
                    (int) rows.stream().filter(Row::needsAgreement).count());
            // Ảnh chỉ cho người có tên trong hai danh sách trả về, không cho cả phạm vi
            DashboardPeople.Refs shown = refs.withAvatars(Stream.concat(bench.stream(), overloaded.stream())
                    .map(row -> row.person().id()).distinct().toList());
            List<OverloadedPerson> overloadedPeople = overloaded.stream()
                    .map(row -> new OverloadedPerson(shown.person(row.person()), row.peakPercent(),
                            OverloadRule.firstOverDay(row.assessment()), row.assessment().reasons(),
                            OverloadRule.overWeeks(row.assessment()).stream().map(WorkloadViews::week).toList()))
                    .toList();
            return new ResourceDashboard(from, to, actualPeriod.from(), actualPeriod.to(), limit, summary, weeks, trend(), departments(), distribution(),
                    benchPeople(bench, skills, shown), overloadedPeople, projects);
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

        private List<BenchPerson> benchPeople(Collection<Row> bench, Map<UUID, List<EmployeeSkillView>> skills,
                                              DashboardPeople.Refs shown) {
            return bench.stream().map(row -> new BenchPerson(shown.person(row.person()),
                    skills.getOrDefault(row.person().id(), List.of()).stream()
                            .sorted(Comparator.comparing(EmployeeSkillView::confirmed).reversed()
                                    .thenComparing(Comparator.comparingInt(EmployeeSkillView::level).reversed()))
                            .limit(BENCH_SKILLS).map(EmployeeSkillView::skillName).toList(),
                    row.unscheduledMinutes())).toList();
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
