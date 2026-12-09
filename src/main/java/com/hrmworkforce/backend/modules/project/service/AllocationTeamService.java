package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSearchCriteria;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.organization.dto.response.OrgUnitRefResponse;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.project.dto.AllocationDtos.TeamLoadResponse;
import com.hrmworkforce.backend.modules.project.dto.AllocationDtos.TeamLoadRow;
import com.hrmworkforce.backend.modules.project.dto.AllocationDtos.TeamLoadWeek;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.WorkloadZone;
import com.hrmworkforce.backend.modules.project.service.CapacityCalculator.PersonDays;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.WorkloadWeek;
import com.hrmworkforce.backend.modules.project.service.WorkloadService.PersonWorkload;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Lịch tải cả nhóm ({@code GET /api/allocations/team}, workload bước 5, README mục 8.6): bảng tải theo tuần của những
 * người người xem được xem lịch (cùng luật {@code /allocations}), lọc theo văn phòng / phòng / team / tên, nặng nhất
 * trước.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AllocationTeamService {

    /** Quá số người này (sau lọc) thì nhờ lọc thêm, để giữ API dưới 1 giây. */
    static final int MAX_PEOPLE = 300;
    /** Số dòng trả về, nặng nhất trước. */
    static final int MAX_ROWS = 100;
    private static final Locale NAME_LOCALE = Locale.forLanguageTag("vi");

    private final AllocationViewerScope viewerScope;
    private final CurrentUserProvider currentUserProvider;
    private final EmployeeQueryService employeeQueryService;
    private final OrgQueryService orgQueryService;
    private final WorkloadService workloadService;
    private final ProjectWorkAccess access;
    private final ProjectPeople projectPeople;
    private final Clock clock;

    public TeamLoadResponse team(UUID officeId, UUID departmentId, UUID teamId, String keyword, LocalDate from,
                                 LocalDate to) {
        ProjectTimelineService.Range range = ProjectTimelineService.range(from, to, LocalDate.now(clock));
        String trimmed = keyword == null || keyword.isBlank() ? null : keyword.trim();
        List<EmployeeSummary> people = candidates(officeId, departmentId, teamId, trimmed);
        if (people.size() > MAX_PEOPLE) {
            throw new BusinessException(ErrorCode.ALLOCATION_TEAM_TOO_MANY);
        }
        return build(people, range);
    }

    /**
     * Tải theo tuần của người đang làm trong một dự án (PM, thành viên; không có người quan sát), cho trợ lý phân bổ AI
     * (README mục 7.6). Quyền {@code VIEW_ALLOCATION} của dự án, cùng luật tab Thành viên: ai có quyền này xem tải
     * của mọi người trong dự án.
     */
    public TeamLoadResponse forProject(UUID projectId, LocalDate from, LocalDate to) {
        Project project = access.load(projectId);
        access.require(project, ProjectAction.VIEW_ALLOCATION);
        ProjectTimelineService.Range range = ProjectTimelineService.range(from, to, LocalDate.now(clock));
        Set<UUID> ids = access.workers(projectId).stream().map(ProjectMember::getEmployeeId)
                .collect(Collectors.toSet());
        List<EmployeeSummary> people = projectPeople.summaries(ids).stream().filter(ProjectPeople::isWorking).toList();
        return build(people, range);
    }

    private TeamLoadResponse build(List<EmployeeSummary> people, ProjectTimelineService.Range range) {
        Map<UUID, PersonWorkload> loads = workloadService.workload(people, range.from(), range.to());
        Map<UUID, OrgUnitRefResponse> teams = orgQueryService.teamRefs(people.stream().map(EmployeeSummary::teamId)
                .filter(Objects::nonNull).collect(Collectors.toSet()));

        Map<WorkloadZone, Integer> counts = new EnumMap<>(WorkloadZone.class);
        for (WorkloadZone zone : WorkloadZone.values()) {
            counts.put(zone, 0);
        }
        List<TeamLoadRow> rows = new ArrayList<>();
        for (EmployeeSummary person : people) {
            PersonWorkload load = loads.get(person.id());
            if (load == null) {
                continue;
            }
            counts.merge(load.assessment().zone(), 1, Integer::sum);
            OrgUnitRefResponse team = person.teamId() == null ? null : teams.get(person.teamId());
            rows.add(row(person, team == null ? null : team.name(), load));
        }
        rows.sort(Comparator.comparingDouble(AllocationTeamService::peakRatio).reversed()
                .thenComparing(row -> row.person().fullName().toLowerCase(NAME_LOCALE)));
        List<TeamLoadRow> shown = rows.size() > MAX_ROWS ? rows.subList(0, MAX_ROWS) : rows;
        // Ký link ảnh sau khi cắt: chỉ cho những dòng trả về
        Map<UUID, String> avatarUrls = projectPeople.avatarUrls(shown.stream().map(row -> row.person().id()).toList());
        return new TeamLoadResponse(range.from(), range.to(), rows.size(), counts, shown.stream()
                .map(row -> row.withPerson(row.person().withAvatarUrl(avatarUrls.get(row.person().id()))))
                .toList());
    }

    /**
     * Người người xem được xem lịch, khớp bộ lọc, còn làm việc. Người xem chỉ xem được chính mình thì không có màn cả
     * nhóm (403, như {@code /allocations} với người khác).
     */
    private List<EmployeeSummary> candidates(UUID officeId, UUID departmentId, UUID teamId, String keyword) {
        Optional<Set<UUID>> viewable = viewerScope.viewableEmployees();
        List<EmployeeSummary> found;
        if (viewable.isEmpty()) {
            Page<EmployeeSummary> page = employeeQueryService.search(
                    new EmployeeSearchCriteria(officeId, departmentId, teamId, null, keyword),
                    PageRequest.of(0, MAX_PEOPLE * 2));
            if (page.getTotalElements() > MAX_PEOPLE * 2L) {
                throw new BusinessException(ErrorCode.ALLOCATION_TEAM_TOO_MANY);
            }
            found = page.getContent();
        } else {
            Set<UUID> others = new HashSet<>(viewable.get());
            currentUserProvider.employeeId().ifPresent(others::remove);
            if (others.isEmpty()) {
                throw new BusinessException(ErrorCode.FORBIDDEN);
            }
            Set<UUID> ids = new HashSet<>(viewable.get());
            if (keyword != null) {
                ids.retainAll(employeeQueryService.idsMatching(keyword));
            }
            found = employeeQueryService.findByIds(ids).stream()
                    .filter(e -> officeId == null || officeId.equals(e.officeId()))
                    .filter(e -> departmentId == null || departmentId.equals(e.departmentId()))
                    .filter(e -> teamId == null || teamId.equals(e.teamId()))
                    .toList();
        }
        return found.stream().filter(ProjectPeople::isWorking).toList();
    }

    static TeamLoadRow row(EmployeeSummary person, String teamName, PersonWorkload load) {
        List<TeamLoadWeek> weeks = load.assessment().weeks().stream()
                .map(week -> week(week, load.days()))
                .toList();
        WorkloadWeek peak = load.assessment().peakWeek();
        return new TeamLoadRow(ProjectPeople.toPerson(person), teamName == null ? null : person.teamId(), teamName,
                load.assessment().zone(), peak == null ? null : peak.weekStart(), weeks);
    }

    /** Tuần nghỉ trọn: có ngày làm việc của văn phòng, tất cả đều nghỉ cả ngày, không có OT. */
    static TeamLoadWeek week(WorkloadWeek week, PersonDays days) {
        LocalDate end = week.weekStart().plusDays(6);
        Collection<LocalDate> working = days.workingDays().stream()
                .filter(day -> !day.isBefore(week.weekStart()) && !day.isAfter(end)).toList();
        boolean fullLeave = !working.isEmpty() && days.fullLeaveDays().containsAll(working)
                && week.overtimeMinutes() == 0;
        return new TeamLoadWeek(week.weekStart(), week.capacityMinutes(), week.loadMinutes(), week.percent(),
                week.zone(), week.overtimeMinutes(), fullLeave);
    }

    /** Tỉ lệ tuần nặng nhất để xếp: năng lực 0 mà có tải là nặng nhất. */
    static double peakRatio(TeamLoadRow row) {
        return row.weeks().stream().mapToDouble(week -> week.capacityMinutes() == 0
                        ? (week.loadMinutes() == 0 ? 0 : Double.POSITIVE_INFINITY)
                        : (double) week.loadMinutes() / week.capacityMinutes())
                .max().orElse(0);
    }
}
