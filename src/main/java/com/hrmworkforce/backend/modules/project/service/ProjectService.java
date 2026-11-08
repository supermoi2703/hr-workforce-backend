package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.project.constant.ProjectConstants;
import com.hrmworkforce.backend.modules.project.dto.request.ChangeProjectManagerRequest;
import com.hrmworkforce.backend.modules.project.dto.request.CreateProjectRequest;
import com.hrmworkforce.backend.modules.project.dto.request.ProjectSettingsRequest;
import com.hrmworkforce.backend.modules.project.dto.request.UpdateProjectRequest;
import com.hrmworkforce.backend.modules.project.dto.response.ProjectCreateScopeResponse;
import com.hrmworkforce.backend.modules.project.dto.response.ProjectResponse;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.enums.ProjectStatus;
import com.hrmworkforce.backend.modules.project.enums.SprintStatus;
import com.hrmworkforce.backend.modules.project.event.ProjectDetailsChangedEvent;
import com.hrmworkforce.backend.modules.project.event.ProjectManagerChangedEvent;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.project.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Tạo, sửa, đóng dự án và đổi PM. Luật: README module mục 3. Mọi thao tác ghi khóa dòng dự án trước.
 * Không có bước duyệt: người có thẩm quyền làm trực tiếp, mọi thay đổi ghi audit.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProjectService {

    private final com.hrmworkforce.backend.modules.project.repository.TaskRepository taskRepository;
    private final com.hrmworkforce.backend.modules.project.repository.SprintRepository sprintRepository;
    private final ProjectRepository projectRepository;
    private final ProjectMemberRepository memberRepository;
    private final ProjectAccessService accessService;
    private final ProjectResponses responses;
    private final OrgQueryService orgQueryService;
    private final EmployeeQueryService employeeQueryService;
    private final CurrentUserProvider currentUserProvider;
    private final AuditService auditService;
    private final ApplicationEventPublisher eventPublisher;
    private final AllocationLimitChecker limitChecker;
    private final AllocationRequestService allocationRequestService;
    private final Clock clock;

    @Transactional
    public ProjectResponse create(CreateProjectRequest request) {
        requireUnits(request.ownerDepartmentId(), request.officeId());
        ProjectCreateScopeResponse scope = accessService.createScope();
        if (!scope.allDepartments() && !scope.departmentIds().contains(request.ownerDepartmentId())) {
            throw new BusinessException(ErrorCode.PROJECT_CREATE_FORBIDDEN);
        }
        String code = ProjectConstants.normalizeCode(request.code());
        if (projectRepository.existsByCode(code)) {
            throw new BusinessException(ErrorCode.PROJECT_CODE_EXISTS, "Project code already exists: " + code);
        }
        requireDateRange(request.startDate(), request.endDate());
        requirePercent(request.pmAllocationPercent());
        EmployeeSummary pm = requirePresent(request.pmEmployeeId());
        // Gán PM cũng là một phân bổ: tính vào trần 100% (3.4)
        limitChecker.lock(pm.id());
        limitChecker.require(pm.id(), pm.employeeCode(), null, request.startDate(), request.endDate(),
                request.pmAllocationPercent(), true, today());

        Project project = new Project();
        project.setCode(code);
        project.setName(request.name().trim());
        project.setDescription(blankToNull(request.description()));
        project.setType(request.type());
        project.setBillable(request.billable());
        project.setOwnerDepartmentId(request.ownerDepartmentId());
        project.setOfficeId(request.officeId());
        project.setStartDate(request.startDate());
        project.setEndDate(request.endDate());
        project.setSprintEnabled(Boolean.TRUE.equals(request.sprintEnabled()));
        project.setAppointedByEmployeeId(currentUserProvider.employeeId().orElse(null));
        Project saved = projectRepository.saveAndFlush(project);
        memberRepository.saveAndFlush(pmRow(saved.getId(), request.pmEmployeeId(), request.pmAllocationPercent(),
                saved.getStartDate()));

        log.info("Project {} created", saved.getCode());
        auditService.record(event(AuditAction.PROJECT_CREATED, saved).meta("after", snapshot(saved))
                .meta("pm", request.pmEmployeeId().toString()));
        eventPublisher.publishEvent(new ProjectManagerChangedEvent(saved.getId(), saved.getCode(), null,
                request.pmEmployeeId(), saved.getStartDate()));
        return responses.detail(saved, today());
    }

    /** Tên, mô tả, thời gian: PM tự sửa, không cần duyệt; báo trưởng phòng chủ quản qua event. */
    @Transactional
    public ProjectResponse update(UUID id, UpdateProjectRequest request) {
        accessService.require(id, ProjectAction.EDIT_DETAILS);
        Project project = loadOpenForUpdate(id, request.version());
        requireDateRange(request.startDate(), request.endDate());
        alignMembersToDates(project, request.startDate(), request.endDate());

        Map<String, Object> before = snapshot(project);
        project.setName(request.name().trim());
        project.setDescription(blankToNull(request.description()));
        project.setStartDate(request.startDate());
        project.setEndDate(request.endDate());
        Project saved = projectRepository.saveAndFlush(project);
        Map<String, Object> after = snapshot(saved);
        if (!before.equals(after)) {
            auditService.record(event(AuditAction.PROJECT_UPDATED, saved).meta("before", before).meta("after", after));
            eventPublisher.publishEvent(new ProjectDetailsChangedEvent(saved.getId(), saved.getCode(),
                    saved.getOwnerDepartmentId(), currentUserProvider.employeeId().orElse(null)));
        }
        return responses.detail(saved, today());
    }

    /** Loại dự án, tính phí, phòng và văn phòng chủ quản: trưởng phòng chủ quản, giám đốc. */
    @Transactional
    public ProjectResponse updateSettings(UUID id, ProjectSettingsRequest request) {
        accessService.require(id, ProjectAction.MANAGE_SETTINGS);
        Project project = loadOpenForUpdate(id, request.version());
        requireUnits(request.ownerDepartmentId(), request.officeId());

        Map<String, Object> before = snapshot(project);
        project.setType(request.type());
        project.setBillable(request.billable());
        project.setOwnerDepartmentId(request.ownerDepartmentId());
        project.setOfficeId(request.officeId());
        Project saved = projectRepository.saveAndFlush(project);
        Map<String, Object> after = snapshot(saved);
        if (!before.equals(after)) {
            auditService.record(event(AuditAction.PROJECT_UPDATED, saved).meta("before", before).meta("after", after));
        }
        return responses.detail(saved, today());
    }

    /**
     * Đổi PM (hoặc chỉ đổi % nếu vẫn là người cũ). PM cũ giữ tới hôm qua, PM mới bắt đầu từ hôm nay, hoặc từ ngày bắt
     * đầu nếu dự án chưa chạy. Người đang quan sát trở thành PM thì kết thúc dòng quan sát.
     */
    @Transactional
    public ProjectResponse changeManager(UUID id, ChangeProjectManagerRequest request) {
        accessService.require(id, ProjectAction.MANAGE_SETTINGS);
        // Đổi sang người khác: đề xuất phân bổ đang chờ PM cũ duyệt bị rút, người tạo gửi lại để PM mới quyết định. Rút
        // TRƯỚC khi khóa dòng dự án: lúc duyệt, bộ máy duyệt khóa đơn rồi mới khóa dự án; cùng thứ tự thì không kẹt nhau.
        boolean newPerson = memberRepository.findByProjectIdAndRoleAndToDateIsNull(id, ProjectRole.PM)
                .filter(row -> !row.getEmployeeId().equals(request.employeeId()))
                .isPresent();
        if (newPerson) {
            allocationRequestService.withdrawPendingOfProject(id, "Dự án đổi PM");
        }
        Project project = loadOpenForUpdate(id, null);
        requirePercent(request.allocationPercent());
        ProjectMember current = memberRepository.findByProjectIdAndRoleAndToDateIsNull(id, ProjectRole.PM)
                .orElseThrow(() -> new IllegalStateException("Active project " + project.getCode() + " has no PM"));

        if (current.getEmployeeId().equals(request.employeeId())) {
            if (!Objects.equals(current.getAllocationPercent(), request.allocationPercent())) {
                EmployeeSummary pm = employeeQueryService.findById(current.getEmployeeId())
                        .orElseThrow(() -> new BusinessException(ErrorCode.PROJECT_EMPLOYEE_INVALID));
                limitChecker.lock(pm.id());
                limitChecker.require(pm.id(), pm.employeeCode(), id, latest(today(), current.getFromDate()),
                        project.getEndDate(), request.allocationPercent(), true, today());
                Integer previous = current.getAllocationPercent();
                current.setAllocationPercent(request.allocationPercent());
                memberRepository.saveAndFlush(current);
                auditService.record(event(AuditAction.PROJECT_PM_CHANGED, project)
                        .meta("percentBefore", previous).meta("percentAfter", request.allocationPercent()));
            }
            return responses.detail(project, today());
        }

        EmployeeSummary newPm = requirePresent(request.employeeId());
        LocalDate effectiveFrom = latest(today(), project.getStartDate());
        // Mọi dòng còn hiệu lực từ ngày PM mới bắt đầu, kể cả phân bổ có ngày kết thúc hoặc bắt đầu sau này
        List<ProjectMember> rows = memberRepository.findAllByProjectId(id).stream()
                .filter(row -> row.getEmployeeId().equals(request.employeeId()))
                .filter(row -> row.getToDate() == null || !row.getToDate().isBefore(effectiveFrom))
                .toList();
        if (rows.stream().anyMatch(row -> row.getRole() != ProjectRole.OBSERVER)) {
            throw new BusinessException(ErrorCode.PROJECT_EMPLOYEE_ALREADY_IN_PROJECT,
                    "End the allocation of this member before making them the PM");
        }
        limitChecker.lock(newPm.id());
        limitChecker.require(newPm.id(), newPm.employeeCode(), id, effectiveFrom, project.getEndDate(),
                request.allocationPercent(), true, today());
        rows.forEach(row -> endRow(row, effectiveFrom));
        endRow(current, effectiveFrom);
        // Hibernate chạy INSERT trước UPDATE / DELETE khi flush: đóng dòng cũ trước, không thì vướng index "đang giữ"
        memberRepository.flush();
        memberRepository.saveAndFlush(pmRow(id, request.employeeId(), request.allocationPercent(), effectiveFrom));

        project.setAppointedByEmployeeId(currentUserProvider.employeeId().orElse(null));
        Project saved = projectRepository.saveAndFlush(project);
        log.info("Project {} PM changed: {} -> {}", saved.getCode(), current.getEmployeeId(), request.employeeId());
        auditService.record(event(AuditAction.PROJECT_PM_CHANGED, saved)
                .meta("before", current.getEmployeeId().toString()).meta("after", request.employeeId().toString()));
        eventPublisher.publishEvent(new ProjectManagerChangedEvent(saved.getId(), saved.getCode(),
                current.getEmployeeId(), request.employeeId(), effectiveFrom));
        return responses.detail(saved, today());
    }

    /** Đóng dự án: chỉ đọc từ nay, mọi người rời dự án trong hôm nay. */
    @Transactional
    public ProjectResponse close(UUID id) {
        accessService.require(id, ProjectAction.CLOSE);
        // Rút đề xuất phân bổ đang chờ trước khi khóa dòng dự án (cùng thứ tự khóa với lúc duyệt, xem changeManager).
        // Không đóng được thì cả transaction quay lại, đề xuất vẫn chờ.
        allocationRequestService.withdrawPendingOfProject(id, "Dự án đã đóng");
        Project project = loadOpenForUpdate(id, null);
        // Việc chung (họp, đào tạo) luôn mở nên không tính.
        if (taskRepository.findByProjectId(id).stream().anyMatch(task -> task.getStatus().isOpen() && !task.isCommon())) {
            throw new BusinessException(ErrorCode.PROJECT_HAS_OPEN_TASKS);
        }
        sprintRepository.findByProjectIdAndStatus(id, SprintStatus.ACTIVE)
                .ifPresent(sprint -> sprint.setStatus(SprintStatus.CLOSED));
        LocalDate today = today();
        // Mọi người rời trong hôm nay, kể cả phân bổ có ngày kết thúc sau hôm nay (trước 3.4 chỉ cắt dòng không có ngày
        // kết thúc). Dòng chưa bắt đầu còn đúng một ngày để giữ lịch sử ai là PM.
        memberRepository.findAllByProjectId(id).stream()
                .filter(row -> row.getToDate() == null || row.getToDate().isAfter(today))
                .forEach(row -> row.setToDate(latest(today, row.getFromDate())));
        memberRepository.flush();
        project.setStatus(ProjectStatus.CLOSED);
        project.setClosedOn(today);
        Project saved = projectRepository.saveAndFlush(project);
        log.info("Project {} closed", saved.getCode());
        auditService.record(event(AuditAction.PROJECT_CLOSED, saved));
        return responses.detail(saved, today);
    }

    /**
     * Thành viên có phân bổ phải nằm trong thời gian mới, không thì chặn để PM kết thúc sớm phân bổ trước: kéo dài dự án
     * không tự kéo dài phân bổ, rút ngắn không tự cắt phân bổ. PM đi theo ngày bắt đầu của dự án.
     */
    private void alignMembersToDates(Project project, LocalDate start, LocalDate end) {
        LocalDate today = today();
        List<ProjectMember> current = memberRepository.findAllByProjectId(project.getId()).stream()
                .filter(row -> row.isCurrentOn(today))
                .toList();
        List<UUID> outside = current.stream()
                .filter(row -> row.getRole() != ProjectRole.OBSERVER)
                .filter(row -> isOutside(row, start, end))
                .map(ProjectMember::getEmployeeId)
                .toList();
        if (!outside.isEmpty()) {
            String codes = employeeQueryService.findByIds(outside).stream()
                    .map(EmployeeSummary::employeeCode)
                    .collect(Collectors.joining(", "));
            throw new BusinessException(ErrorCode.PROJECT_MEMBER_OUTSIDE_DATES,
                    "End these allocations first: " + codes);
        }
        current.stream()
                .filter(row -> row.getRole() == ProjectRole.PM && row.getToDate() == null)
                .filter(row -> row.getFromDate().equals(project.getStartDate()) || row.getFromDate().isBefore(start))
                .forEach(row -> row.setFromDate(start));
    }

    private static boolean isOutside(ProjectMember row, LocalDate start, LocalDate end) {
        if (row.getRole() == ProjectRole.PM) {
            return end != null && row.getFromDate().isAfter(end);
        }
        return row.getFromDate().isBefore(start)
                || (end != null && (row.getToDate() == null || row.getToDate().isAfter(end)));
    }

    /** Kết thúc một dòng trước ngày {@code nextStart}; dòng chưa kịp bắt đầu thì xóa, coi như chưa từng có. */
    private void endRow(ProjectMember row, LocalDate nextStart) {
        if (row.getFromDate().isBefore(nextStart)) {
            row.setToDate(nextStart.minusDays(1));
        } else {
            memberRepository.delete(row);
        }
    }

    private static ProjectMember pmRow(UUID projectId, UUID employeeId, int percent, LocalDate from) {
        ProjectMember row = new ProjectMember();
        row.setProjectId(projectId);
        row.setEmployeeId(employeeId);
        row.setRole(ProjectRole.PM);
        row.setAllocationPercent(percent);
        row.setFromDate(from);
        return row;
    }

    private Project loadOpenForUpdate(UUID id, Long expectedVersion) {
        Project project = projectRepository.findForUpdate(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.PROJECT_NOT_FOUND));
        if (project.isClosed()) {
            throw new BusinessException(ErrorCode.PROJECT_CLOSED);
        }
        if (expectedVersion != null && !expectedVersion.equals(project.getVersion())) {
            throw new BusinessException(ErrorCode.STALE_VERSION);
        }
        return project;
    }

    private void requireUnits(UUID departmentId, UUID officeId) {
        if (!orgQueryService.departmentExists(departmentId)) {
            throw new BusinessException(ErrorCode.PROJECT_DEPARTMENT_INVALID);
        }
        if (!orgQueryService.officeExists(officeId)) {
            throw new BusinessException(ErrorCode.PROJECT_OFFICE_INVALID);
        }
    }

    private EmployeeSummary requirePresent(UUID employeeId) {
        EmployeeSummary employee = employeeQueryService.findById(employeeId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PROJECT_EMPLOYEE_INVALID));
        if (employee.status() != EmployeeStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.PROJECT_EMPLOYEE_NOT_ACTIVE,
                    "Employee " + employee.employeeCode() + " is " + employee.status());
        }
        return employee;
    }

    private static void requireDateRange(LocalDate start, LocalDate end) {
        if (end != null && end.isBefore(start)) {
            throw new BusinessException(ErrorCode.PROJECT_DATE_RANGE_INVALID);
        }
    }

    private static void requirePercent(int percent) {
        if (!ProjectConstants.isValidAllocationPercent(percent)) {
            throw new BusinessException(ErrorCode.PROJECT_ALLOCATION_PERCENT_INVALID);
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static LocalDate latest(LocalDate left, LocalDate right) {
        return left.isAfter(right) ? left : right;
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(OrgConstants.BUSINESS_ZONE));
    }

    static AuditEvent event(AuditAction action, Project project) {
        return AuditEvent.of(action).target(AuditTargetType.PROJECT, project.getId().toString(), project.getCode());
    }

    private static Map<String, Object> snapshot(Project project) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("name", project.getName());
        snapshot.put("description", project.getDescription());
        snapshot.put("type", project.getType().name());
        snapshot.put("billable", project.isBillable());
        snapshot.put("ownerDepartmentId", project.getOwnerDepartmentId().toString());
        snapshot.put("officeId", project.getOfficeId().toString());
        snapshot.put("startDate", project.getStartDate().toString());
        snapshot.put("endDate", project.getEndDate() == null ? null : project.getEndDate().toString());
        return snapshot;
    }
}
