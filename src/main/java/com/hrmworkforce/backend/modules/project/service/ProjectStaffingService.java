package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Candidate;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Person;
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
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/*
 Chọn người cho đề xuất phân bổ (3.4) và dọn việc khi người rời dự án. Không có bảng đội: PM chọn nguồn là team tổ chức
 hoặc dự án cũ, rồi tick từng người; người được chọn vào dự án qua đề xuất phân bổ có duyệt (AllocationRequestService).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectStaffingService {

    private final ProjectWorkAccess access;
    private final ProjectMemberRepository memberRepository;
    private final TaskRepository taskRepository;
    private final EmployeeQueryService employees;
    private final TaskEventRecorder events;
    private final ProjectPeople people;
    private final WorkloadService workloadService;

    /** Không có {@code to}: xem tải 4 tuần. */
    private static final int OPEN_LOAD_DAYS = 27;

    /**
     * Ứng viên từ một team tổ chức hoặc một dự án khác, người đã ở dự án này được đánh dấu. Có {@code from} thì kèm tải
     * của từng người trong [from, to] tính từ task (vùng, tuần nặng nhất; README mục 7.2), đọc một lần cho cả danh sách.
     */
    public List<Candidate> candidates(UUID projectId, UUID sourceTeamId, UUID sourceProjectId, LocalDate from,
                                      LocalDate to) {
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
        LocalDate today = access.today();
        LocalDate start = from == null ? null : (from.isBefore(today) ? today : from);
        List<EmployeeSummary> available = people.summaries(ids).stream()
                .filter(ProjectPeople::isAvailable)
                .sorted(Comparator.comparing(EmployeeSummary::fullName))
                .toList();
        boolean withLoad = start != null && (to == null || !to.isBefore(start));
        Map<UUID, WorkloadService.PersonWorkload> loads = withLoad
                ? workloadService.workload(available, start, to == null ? start.plusDays(OPEN_LOAD_DAYS) : to)
                : Map.of();
        Map<UUID, Person> persons = people.persons(available);
        return available.stream()
                .map(e -> new Candidate(persons.get(e.id()), inProject.contains(e.id()),
                        withLoad ? WorkloadViews.summary(loads.get(e.id()), false) : null))
                .toList();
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

    // Kết thúc hôm qua để hôm nay người đó đã hết quyền; dòng chưa bắt đầu thì xoá.
    private void endRow(ProjectMember row) {
        LocalDate today = access.today();
        if (row.getFromDate().isBefore(today)) {
            row.setToDate(today.minusDays(1));
        } else {
            memberRepository.delete(row);
        }
        memberRepository.flush();
    }
}
