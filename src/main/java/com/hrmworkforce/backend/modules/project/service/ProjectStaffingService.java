package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Candidate;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.StaffingRequest;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.entity.Task;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.enums.TaskEventKind;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.project.repository.TaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/*
 Thêm thành viên trực tiếp: GIẢI PHÁP TẠM cho tới khi có phân bổ có duyệt (3.4). Khi 3.4 xong, API thêm người chuyển thành
 tạo đề xuất phân bổ, luật ở đây bỏ đi. Không có bảng đội: PM chọn nguồn là team tổ chức hoặc dự án cũ, rồi tick từng người.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectStaffingService {

    private static final int PERCENT_STEP = 5;
    private static final int MAX_PERCENT = 100;

    private final ProjectWorkAccess access;
    private final ProjectMemberRepository memberRepository;
    private final TaskRepository taskRepository;
    private final EmployeeQueryService employees;
    private final TaskEventRecorder events;
    private final ProjectPeople people;

    // Ứng viên từ một team tổ chức hoặc một dự án khác, người đã ở dự án này được đánh dấu.
    public List<Candidate> candidates(UUID projectId, UUID sourceTeamId, UUID sourceProjectId) {
        Project project = access.load(projectId);
        access.require(project, ProjectAction.MANAGE_MEMBERS);
        Set<UUID> ids = new HashSet<>();
        if (sourceTeamId != null) {
            ids.addAll(employees.idsInTeam(sourceTeamId));
        }
        if (sourceProjectId != null) {
            // Dự án đã đóng thì mọi người đã rời: lấy cả dòng cũ, bỏ người quan sát vì họ không làm việc.
            memberRepository.findAllByProjectId(sourceProjectId).stream()
                    .filter(row -> row.getRole() != ProjectRole.OBSERVER)
                    .forEach(row -> ids.add(row.getEmployeeId()));
        }
        Set<UUID> inProject = access.currentMembers(projectId).stream().map(ProjectMember::getEmployeeId)
                .collect(Collectors.toSet());
        return people.summaries(ids).stream()
                .filter(ProjectPeople::isAvailable)
                .sorted(Comparator.comparing(EmployeeSummary::fullName))
                .map(e -> new Candidate(ProjectPeople.toPerson(e), inProject.contains(e.id())))
                .toList();
    }

    @Transactional
    public int add(UUID projectId, StaffingRequest request) {
        Project project = access.load(projectId);
        access.requireWrite(project, ProjectAction.MANAGE_MEMBERS);
        requirePercent(request.allocationPercent());
        LocalDate today = access.today();
        LocalDate from = project.getStartDate().isAfter(today) ? project.getStartDate() : today;
        Set<UUID> inProject = access.currentMembers(projectId).stream().map(ProjectMember::getEmployeeId)
                .collect(Collectors.toSet());
        int added = 0;
        for (UUID employeeId : new HashSet<>(request.employeeIds())) {
            people.requireWorking(employeeId);
            if (inProject.contains(employeeId)) {
                continue;
            }
            ProjectMember row = new ProjectMember();
            row.setProjectId(projectId);
            row.setEmployeeId(employeeId);
            row.setRole(ProjectRole.MEMBER);
            row.setAllocationPercent(request.allocationPercent());
            row.setFromDate(from);
            // Luật của 3.2: dự án có ngày kết thúc thì thành viên phải nằm trong khoảng đó.
            row.setToDate(project.getEndDate());
            memberRepository.save(row);
            added++;
        }
        memberRepository.flush();
        return added;
    }

    @Transactional
    public void updatePercent(UUID projectId, UUID employeeId, int percent) {
        Project project = access.load(projectId);
        access.requireWrite(project, ProjectAction.MANAGE_MEMBERS);
        requirePercent(percent);
        memberRow(projectId, employeeId).setAllocationPercent(percent);
    }

    // Rời dự án: việc đang mở về "chưa giao" để PM thấy ngay ở thẻ Chưa giao.
    @Transactional
    public void remove(UUID projectId, UUID employeeId) {
        Project project = access.load(projectId);
        access.requireWrite(project, ProjectAction.MANAGE_MEMBERS);
        endRow(memberRow(projectId, employeeId));
        unassignOpenTasks(projectId, employeeId);
    }

    // Nghỉ việc: rời mọi dự án, trừ dòng PM vì dự án phải luôn có PM. Việc đang mở trên mọi dự án về "chưa giao".
    @Transactional
    public void employeeLeftCompany(UUID employeeId) {
        LocalDate today = access.today();
        memberRepository.findOverlapping(employeeId, today, LocalDate.of(9999, 12, 31)).stream()
                .filter(row -> row.getRole() != ProjectRole.PM)
                .forEach(this::endRow);
        for (Task task : taskRepository.openAssignedTo(List.of(employeeId))) {
            unassign(task, employeeId);
        }
    }

    @Transactional
    public void unassignOpenTasks(UUID projectId, UUID employeeId) {
        for (Task task : taskRepository.findByProjectIdAndAssigneeEmployeeId(projectId, employeeId)) {
            if (task.getStatus().isOpen()) {
                unassign(task, employeeId);
            }
        }
    }

    private void unassign(Task task, UUID employeeId) {
        task.setAssigneeEmployeeId(null);
        events.record(task, TaskEventKind.ASSIGNEE_CHANGED, employeeId.toString(), null);
    }

    // Kết thúc hôm qua để hôm nay người đó đã hết quyền; vào dự án hôm nay rồi rời ngay thì xoá dòng.
    private void endRow(ProjectMember row) {
        LocalDate today = access.today();
        if (row.getFromDate().isBefore(today)) {
            row.setToDate(today.minusDays(1));
        } else {
            memberRepository.delete(row);
        }
        memberRepository.flush();
    }

    // PM đổi bằng API của 3.2, người quan sát bớt bằng API observers: ở đây chỉ xử lý thành viên.
    private ProjectMember memberRow(UUID projectId, UUID employeeId) {
        return access.currentMembers(projectId).stream()
                .filter(row -> row.getEmployeeId().equals(employeeId) && row.getRole() == ProjectRole.MEMBER)
                .findFirst().orElseThrow(() -> new BusinessException(ErrorCode.PROJECT_MEMBER_INVALID));
    }

    private static void requirePercent(int percent) {
        if (percent < PERCENT_STEP || percent > MAX_PERCENT || percent % PERCENT_STEP != 0) {
            throw new BusinessException(ErrorCode.PROJECT_ALLOCATION_PERCENT_INVALID);
        }
    }
}
