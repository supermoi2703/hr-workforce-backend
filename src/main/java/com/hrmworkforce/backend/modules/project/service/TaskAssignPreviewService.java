package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.AssignPreview;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.AssignPreviewRequest;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.Sprint;
import com.hrmworkforce.backend.modules.project.entity.Task;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.repository.SprintRepository;
import com.hrmworkforce.backend.modules.project.repository.TaskRepository;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.LoadAssessment;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.LoadItem;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Xem trước tải của một người nếu nhận một việc (workload bước 3, README mục 7.2): form việc và hộp giao lại gọi khi PM
 * chọn người. <b>Không chặn</b>: vàng chỉ cảnh báo "cần thỏa thuận", đỏ thì giao diện hỏi xác nhận; server vẫn cho lưu.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TaskAssignPreviewService {

    private final ProjectWorkAccess access;
    private final TaskRepository taskRepository;
    private final SprintRepository sprintRepository;
    private final WorkloadService workloadService;
    private final ProjectPeople people;
    private final Clock clock;

    /**
     * Khoảng ngày theo {@link TaskSchedule} với giá trị đang có trên form (ngày trống lấy theo sprint). Lượng tính: việc đã
     * có thì phần còn lại theo ước lượng trên form (trừ giờ đã log), việc mới thì ước lượng. Việc chưa có hạn: chưa lên
     * lịch, không xét vùng.
     */
    public AssignPreview preview(UUID projectId, AssignPreviewRequest request) {
        Project project = access.load(projectId);
        access.require(project, ProjectAction.CREATE_TASK);
        Task task = request.taskId() == null ? null : taskRepository.findById(request.taskId())
                .filter(found -> found.getProjectId().equals(projectId))
                .orElseThrow(() -> new BusinessException(ErrorCode.TASK_NOT_FOUND));
        EmployeeSummary person = people.summaries(List.of(request.employeeId())).stream().findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.PROJECT_EMPLOYEE_INVALID));
        Sprint sprint = request.sprintId() == null ? null : sprintRepository.findById(request.sprintId())
                .filter(found -> found.getProjectId().equals(projectId))
                .orElseThrow(() -> new BusinessException(ErrorCode.SPRINT_NOT_FOUND));

        TaskSchedule schedule = TaskSchedule.of(request.startDate(), request.dueDate(),
                sprint == null ? null : sprint.getStartDate(), sprint == null ? null : sprint.getEndDate());
        if (schedule.end() == null) {
            return new AssignPreview(false, null);
        }
        LocalDate today = LocalDate.now(clock);
        LocalDate from = schedule.start() == null || schedule.start().isBefore(today) ? today : schedule.start();
        LocalDate to = schedule.end().isBefore(from) ? from : schedule.end();
        LoadItem item = new LoadItem(task == null ? UUID.randomUUID() : task.getId(), projectId,
                minutes(task, request.estimateMinutes()), schedule);
        LoadAssessment assessment = workloadService.preview(person, item, from, to);
        return new AssignPreview(true, WorkloadViews.summary(assessment, 0, true));
    }

    private static int minutes(Task task, Integer estimate) {
        if (task == null) {
            return estimate == null ? 0 : estimate;
        }
        return estimate == null ? task.remaining() : Math.max(0, estimate - task.getLoggedMinutes());
    }
}
