package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.project.dto.response.ProjectCreateScopeResponse;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.project.repository.ProjectRepository;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectAccessServiceImpl implements ProjectAccessService {

    private final ProjectRepository projectRepository;
    private final ProjectMemberRepository memberRepository;
    private final OrgQueryService orgQueryService;
    private final CurrentUserProvider currentUserProvider;
    private final AllocationViewerScope viewerScope;
    private final Clock clock;

    @Override
    public Optional<ProjectRole> roleOf(UUID projectId, UUID employeeId, LocalDate day) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(employeeId, "employeeId");
        Objects.requireNonNull(day, "day");
        return memberRepository.findEffective(projectId, employeeId, day).stream()
                .map(ProjectMember::getRole)
                .min(Comparator.naturalOrder());
    }

    @Override
    public boolean can(UUID projectId, ProjectAction action) {
        return projectRepository.findById(projectId)
                .map(project -> ProjectPermissionTable.allows(action, actorsOn(project)))
                .orElse(false);
    }

    @Override
    public void require(UUID projectId, ProjectAction action) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PROJECT_NOT_FOUND));
        if (!ProjectPermissionTable.allows(action, actorsOn(project))) {
            throw new BusinessException(ErrorCode.PROJECT_ACTION_FORBIDDEN);
        }
    }

    @Override
    public Set<ProjectAction> allowedActions(UUID projectId) {
        return projectRepository.findById(projectId)
                .map(project -> ProjectPermissionTable.allowedActions(actorsOn(project)))
                .orElse(Set.of());
    }

    @Override
    public Set<UUID> allowedAmong(Collection<Project> projects, ProjectAction... actions) {
        if (projects.isEmpty()) {
            return Set.of();
        }
        Viewer viewer = viewer();
        Map<UUID, List<ProjectMember>> rows = viewer.me().map(me -> memberRepository.findCurrent(
                        projects.stream().map(Project::getId).toList(), me, today()).stream()
                .collect(Collectors.groupingBy(ProjectMember::getProjectId)))
                .orElse(Map.of());
        Set<UUID> allowed = new HashSet<>();
        for (Project project : projects) {
            Set<ProjectActor> actors = viewer.actorsOn(project, rows.getOrDefault(project.getId(), List.of()));
            if (Arrays.stream(actions).anyMatch(action -> ProjectPermissionTable.allows(action, actors))) {
                allowed.add(project.getId());
            }
        }
        return allowed;
    }

    @Override
    public ProjectCreateScopeResponse createScope() {
        boolean admin = currentUserProvider.hasPermission(PermissionCodes.PROJECT_MANAGE);
        Optional<UUID> me = currentUserProvider.employeeId();
        boolean director = me.isPresent() && me.equals(orgQueryService.directorId());
        Set<UUID> headed = me.map(orgQueryService::departmentsHeadedBy).orElse(Set.of());
        return new ProjectCreateScopeResponse(admin || director, headed);
    }

    /** Tư cách của người đang đăng nhập. Vai trò tính trên dòng chưa kết thúc, gồm cả PM của dự án sắp bắt đầu. */
    private Set<ProjectActor> actorsOn(Project project) {
        Viewer viewer = viewer();
        List<ProjectMember> rows = viewer.me()
                .map(me -> memberRepository.findCurrent(List.of(project.getId()), me, today()))
                .orElse(List.of());
        return viewer.actorsOn(project, rows);
    }

    /** Phần tư cách không phụ thuộc dự án: tính một lần rồi dùng cho một hay nhiều dự án. */
    private Viewer viewer() {
        Optional<UUID> me = currentUserProvider.employeeId();
        return new Viewer(me,
                currentUserProvider.hasPermission(PermissionCodes.PROJECT_MANAGE),
                // Chỉ người xem được % của mọi người (HR toàn công ty): màn năng lực, đơn phân bổ hiện % của cả đội. HR
                // văn phòng xem % người văn phòng mình ở danh sách thành viên (ProjectMemberService) và lịch /allocations.
                currentUserProvider.hasPermission(PermissionCodes.ALLOCATION_READ)
                        && viewerScope.readsAllocationsCompanyWide(),
                me.isPresent() && me.equals(orgQueryService.directorId()),
                me.map(orgQueryService::departmentsHeadedBy).orElse(Set.of()));
    }

    private record Viewer(Optional<UUID> me, boolean admin, boolean allocationReader, boolean director,
                          Set<UUID> headedDepartments) {

        /** @param rows dòng thành viên chưa kết thúc của người xem trong dự án này */
        Set<ProjectActor> actorsOn(Project project, List<ProjectMember> rows) {
            Set<ProjectActor> actors = EnumSet.noneOf(ProjectActor.class);
            if (admin) {
                actors.add(ProjectActor.ADMIN);
            }
            if (allocationReader) {
                actors.add(ProjectActor.ALLOCATION_READER);
            }
            rows.forEach(row -> actors.add(ProjectActor.valueOf(row.getRole().name())));
            if (headedDepartments.contains(project.getOwnerDepartmentId())) {
                actors.add(ProjectActor.OWNER_HEAD);
            }
            if (director) {
                actors.add(ProjectActor.DIRECTOR);
            }
            return actors;
        }
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(OrgConstants.BUSINESS_ZONE));
    }
}
