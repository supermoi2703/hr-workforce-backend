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
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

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
    public ProjectCreateScopeResponse createScope() {
        boolean admin = currentUserProvider.hasPermission(PermissionCodes.PROJECT_MANAGE);
        Optional<UUID> me = currentUserProvider.employeeId();
        boolean director = me.isPresent() && me.equals(orgQueryService.directorId());
        Set<UUID> headed = me.map(orgQueryService::departmentsHeadedBy).orElse(Set.of());
        return new ProjectCreateScopeResponse(admin || director, headed);
    }

    /** Tư cách của người đang đăng nhập. Vai trò tính trên dòng chưa kết thúc, gồm cả PM của dự án sắp bắt đầu. */
    private Set<ProjectActor> actorsOn(Project project) {
        Set<ProjectActor> actors = EnumSet.noneOf(ProjectActor.class);
        if (currentUserProvider.hasPermission(PermissionCodes.PROJECT_MANAGE)) {
            actors.add(ProjectActor.ADMIN);
        }
        // Chỉ người xem được % của mọi người (HR toàn công ty): màn năng lực, đơn phân bổ hiện % của cả đội. HR văn phòng
        // xem % người văn phòng mình ở danh sách thành viên (ProjectMemberService) và lịch /allocations.
        if (currentUserProvider.hasPermission(PermissionCodes.ALLOCATION_READ)
                && viewerScope.viewableEmployees().isEmpty()) {
            actors.add(ProjectActor.ALLOCATION_READER);
        }
        currentUserProvider.employeeId().ifPresent(me -> {
            List<ProjectMember> rows = memberRepository.findCurrent(List.of(project.getId()), me, today());
            rows.forEach(row -> actors.add(ProjectActor.valueOf(row.getRole().name())));
            if (orgQueryService.headOfDepartment(project.getOwnerDepartmentId()).filter(me::equals).isPresent()) {
                actors.add(ProjectActor.OWNER_HEAD);
            }
            if (orgQueryService.directorId().filter(me::equals).isPresent()) {
                actors.add(ProjectActor.DIRECTOR);
            }
        });
        return actors;
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(OrgConstants.BUSINESS_ZONE));
    }
}
