package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeAvatarService;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.organization.dto.response.OrgUnitRefResponse;
import com.hrmworkforce.backend.modules.organization.service.OrgChartService;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.project.dto.AllocationDtos.AllocationPeopleResponse;
import com.hrmworkforce.backend.modules.project.dto.response.ProjectPersonOptionResponse;
import com.hrmworkforce.backend.modules.project.enums.AllocationViewerReach;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Collator;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Ô chọn người của trang lịch phân bổ ({@code GET /api/allocations/people}): chỉ người mình xem được lịch
 * ({@link AllocationViewerScope}), không gồm chính mình, chỉ cột danh bạ, người đã nghỉ việc bị bỏ.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AllocationPeopleService {

    static final int MIN_KEYWORD_LENGTH = 2;
    /** Tìm cả công ty: như ô chọn người của dự án. */
    static final int MAX_SEARCH_RESULTS = 10;
    /** Danh sách có hạn (team, phòng, văn phòng): đủ cho một phòng, quá thì gõ để lọc. */
    static final int MAX_SCOPED_RESULTS = 50;
    private static final Locale NAME_LOCALE = Locale.forLanguageTag("vi");

    private final AllocationViewerScope viewerScope;
    private final CurrentUserProvider currentUserProvider;
    private final OrgChartService orgChartService;
    private final OrgQueryService orgQueryService;
    private final EmployeeQueryService employeeQueryService;
    private final EmployeeAvatarService avatars;

    /** @param keyword mã nhân viên hoặc một phần họ tên; có thể trống */
    public AllocationPeopleResponse search(String keyword) {
        String trimmed = keyword == null ? "" : keyword.trim();
        Optional<Set<UUID>> viewable = viewerScope.viewableEmployees();
        if (viewable.isEmpty()) {
            return new AllocationPeopleResponse(AllocationViewerReach.ALL, searchCompany(trimmed));
        }
        Set<UUID> others = new HashSet<>(viewable.get());
        currentUserProvider.employeeId().ifPresent(others::remove);
        if (others.isEmpty()) {
            return new AllocationPeopleResponse(AllocationViewerReach.SELF, List.of());
        }
        if (!trimmed.isEmpty()) {
            others.retainAll(employeeQueryService.idsMatching(trimmed));
        }
        return new AllocationPeopleResponse(AllocationViewerReach.SCOPED, options(others));
    }

    private List<ProjectPersonOptionResponse> searchCompany(String keyword) {
        if (keyword.length() < MIN_KEYWORD_LENGTH) {
            return List.of();
        }
        Optional<UUID> me = currentUserProvider.employeeId();
        return orgChartService.searchDirectory(keyword, MAX_SEARCH_RESULTS + 1).stream()
                .filter(member -> me.filter(member.id()::equals).isEmpty())
                .limit(MAX_SEARCH_RESULTS)
                .map(member -> new ProjectPersonOptionResponse(member.id(), member.employeeCode(), member.fullName(),
                        member.position(), member.department(), member.avatarUrl()))
                .toList();
    }

    private List<ProjectPersonOptionResponse> options(Set<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        Collator byName = Collator.getInstance(NAME_LOCALE);
        List<EmployeeSummary> employees = employeeQueryService.findByIds(ids).stream()
                .filter(ProjectPeople::isWorking)
                .sorted(Comparator.comparing(EmployeeSummary::fullName, byName))
                .limit(MAX_SCOPED_RESULTS)
                .toList();
        Map<UUID, OrgUnitRefResponse> departments = orgQueryService.departmentRefs(employees.stream()
                .map(EmployeeSummary::departmentId).filter(Objects::nonNull).distinct().toList());
        Map<UUID, String> avatarUrls = avatars.urlsOf(employees.stream().map(EmployeeSummary::id).toList());
        return employees.stream()
                .map(employee -> new ProjectPersonOptionResponse(employee.id(), employee.employeeCode(),
                        employee.fullName(), null,
                        employee.departmentId() == null ? null : departments.get(employee.departmentId()),
                        avatarUrls.get(employee.id())))
                .toList();
    }
}
