package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeAvatarService;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.organization.dto.response.OrgUnitRefResponse;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.project.dto.response.ProjectListItemResponse;
import com.hrmworkforce.backend.modules.project.dto.response.ProjectPermissionsResponse;
import com.hrmworkforce.backend.modules.project.dto.response.ProjectPersonResponse;
import com.hrmworkforce.backend.modules.project.dto.response.ProjectResponse;
import com.hrmworkforce.backend.modules.project.dto.response.ProjectTaskSummaryResponse;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.project.repository.TaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Dựng response dự án: gom PM, đơn vị, số người, vai trò của người xem theo lô để không truy vấn từng dòng.
 */
@Component
@RequiredArgsConstructor
class ProjectResponses {

    private final ProjectMemberRepository memberRepository;
    private final EmployeeQueryService employeeQueryService;
    private final EmployeeAvatarService avatars;
    private final OrgQueryService orgQueryService;
    private final ProjectAccessService accessService;
    private final CurrentUserProvider currentUserProvider;
    private final TaskRepository taskRepository;

    ProjectResponse detail(Project project, LocalDate today) {
        Context context = context(List.of(project), today);
        Set<ProjectAction> allowed = accessService.allowedActions(project.getId());
        ProjectPermissionsResponse can = new ProjectPermissionsResponse(
                !project.isClosed() && allowed.contains(ProjectAction.EDIT_DETAILS),
                !project.isClosed() && allowed.contains(ProjectAction.MANAGE_SETTINGS),
                !project.isClosed() && allowed.contains(ProjectAction.MANAGE_OBSERVERS),
                !project.isClosed() && allowed.contains(ProjectAction.CLOSE),
                allowed.contains(ProjectAction.VIEW_TASK_CONTENT),
                allowed.contains(ProjectAction.VIEW_ALLOCATION),
                !project.isClosed() && allowed.contains(ProjectAction.MANAGE_MEMBERS),
                !project.isClosed() && allowed.contains(ProjectAction.CREATE_TASK),
                !project.isClosed() && allowed.contains(ProjectAction.EDIT_ANY_TASK),
                !project.isClosed() && allowed.contains(ProjectAction.MANAGE_SPRINT),
                !project.isClosed() && allowed.contains(ProjectAction.LOG_WORK));
        // Mô tả là chữ tự do, có thể chứa thông tin khách hàng: cùng nhóm người xem với nội dung task
        String description = allowed.contains(ProjectAction.VIEW_TASK_CONTENT) ? project.getDescription() : null;
        return new ProjectResponse(project.getId(), project.getCode(), project.getName(), description,
                project.getType(), project.isBillable(), context.departments.get(project.getOwnerDepartmentId()),
                context.offices.get(project.getOfficeId()), context.pmOf(project), project.getStartDate(),
                project.getEndDate(), project.getStatus(), project.isSprintEnabled(), project.getClosedOn(),
                context.counts.getOrDefault(project.getId(), 0L), context.myRoles.get(project.getId()), can,
                project.getVersion());
    }

    List<ProjectListItemResponse> listItems(List<Project> projects, LocalDate today) {
        if (projects.isEmpty()) {
            return List.of();
        }
        Context context = context(projects, today);
        Map<UUID, ProjectTaskSummaryResponse> summaries = taskSummaries(projects, today);
        return projects.stream()
                .map(project -> new ProjectListItemResponse(project.getId(), project.getCode(), project.getName(),
                        project.getType(), project.isBillable(),
                        context.departments.get(project.getOwnerDepartmentId()),
                        context.offices.get(project.getOfficeId()), context.pmOf(project), project.getStartDate(),
                        project.getEndDate(), project.getStatus(), project.isSprintEnabled(), context.counts.getOrDefault(project.getId(), 0L),
                        context.myRoles.get(project.getId()), summaries.get(project.getId())))
                .toList();
    }

    /**
     * Tiến độ việc cho những dự án người xem được xem số liệu (cùng quyền tab Tổng quan: nội dung việc hoặc phân bổ).
     * Dự án khác không có trong map, tức {@code taskSummary = null}. Một truy vấn quyền và một truy vấn đếm cho cả trang.
     */
    private Map<UUID, ProjectTaskSummaryResponse> taskSummaries(List<Project> projects, LocalDate today) {
        Set<UUID> visible = accessService.allowedAmong(projects, ProjectAction.VIEW_TASK_CONTENT,
                ProjectAction.VIEW_ALLOCATION);
        if (visible.isEmpty()) {
            return Map.of();
        }
        Map<UUID, ProjectTaskSummaryResponse> result = new HashMap<>();
        visible.forEach(id -> result.put(id, ProjectTaskSummaryResponse.EMPTY));
        taskRepository.summaryByProject(visible, today).forEach(row -> result.put(row.getProjectId(),
                new ProjectTaskSummaryResponse((int) row.getTotal(), (int) row.getDone(), (int) row.getOverdue())));
        return result;
    }

    static ProjectPersonResponse person(EmployeeSummary employee, String avatarUrl) {
        return new ProjectPersonResponse(employee.id(), employee.employeeCode(), employee.fullName(), avatarUrl);
    }

    private Context context(Collection<Project> projects, LocalDate today) {
        Set<UUID> ids = projects.stream().map(Project::getId).collect(Collectors.toSet());
        // PM đang giữ hoặc PM gần nhất: dòng có ngày bắt đầu muộn nhất của từng dự án
        Map<UUID, UUID> pmIds = memberRepository.findAllByProjectIdInAndRole(ids, ProjectRole.PM).stream()
                .collect(Collectors.groupingBy(ProjectMember::getProjectId,
                        Collectors.collectingAndThen(
                                Collectors.maxBy(Comparator.comparing(ProjectMember::getFromDate)),
                                row -> row.orElseThrow().getEmployeeId())));
        List<EmployeeSummary> pms = employeeQueryService.findByIds(pmIds.values());
        // Một lần ký link ảnh cho PM của cả trang
        Map<UUID, String> avatarUrls = avatars.urlsOf(pms.stream().map(EmployeeSummary::id).toList());
        Map<UUID, ProjectPersonResponse> people = pms.stream()
                .collect(Collectors.toMap(EmployeeSummary::id, e -> person(e, avatarUrls.get(e.id())), (left, right) -> left));
        Map<UUID, Long> counts = memberRepository.countCurrent(ids, today).stream()
                .collect(Collectors.toMap(ProjectMemberRepository.ProjectHeadcount::getProjectId,
                        ProjectMemberRepository.ProjectHeadcount::getTotal));
        Map<UUID, ProjectRole> myRoles = new HashMap<>();
        Optional<UUID> me = currentUserProvider.employeeId();
        me.ifPresent(employeeId -> memberRepository.findCurrent(ids, employeeId, today)
                .forEach(row -> myRoles.merge(row.getProjectId(), row.getRole(),
                        (left, right) -> left.compareTo(right) <= 0 ? left : right)));
        Map<UUID, OrgUnitRefResponse> departments = orgQueryService.departmentRefs(
                projects.stream().map(Project::getOwnerDepartmentId).collect(Collectors.toSet()));
        Map<UUID, OrgUnitRefResponse> offices = orgQueryService.officeRefs(
                projects.stream().map(Project::getOfficeId).collect(Collectors.toSet()));
        return new Context(pmIds, people, counts, myRoles, departments, offices);
    }

    private record Context(Map<UUID, UUID> pmIds, Map<UUID, ProjectPersonResponse> people, Map<UUID, Long> counts,
                           Map<UUID, ProjectRole> myRoles, Map<UUID, OrgUnitRefResponse> departments,
                           Map<UUID, OrgUnitRefResponse> offices) {

        ProjectPersonResponse pmOf(Project project) {
            return people.get(pmIds.get(project.getId()));
        }
    }
}
