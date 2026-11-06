package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.project.dto.TaskRef;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.entity.Task;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.TaskEventKind;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.project.repository.TaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/*
 Service public của module project cho module khác (worklog, sau này dashboard 3.6, AI-3). Các hàm require* kiểm tra quyền
 của người đang đăng nhập; activeMembers không lọc quyền, người gọi tự kiểm tra.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectQueryService {

    private final TaskRepository taskRepository;
    private final ProjectMemberRepository memberRepository;
    private final TaskService taskService;
    private final ProjectAccessService access;
    private final TaskEventRecorder events;

    public TaskRef requireVisibleTask(UUID taskId) {
        Task task = taskService.load(taskId);
        taskService.requireVisible(access.load(task.getProjectId()));
        return ref(task);
    }

    public TaskRef requireLoggableTask(UUID taskId) {
        Task task = taskService.load(taskId);
        Project project = access.load(task.getProjectId());
        taskService.requireVisible(project);
        access.requireWrite(project, ProjectAction.LOG_WORK);
        return ref(task);
    }

    public List<UUID> activeMembers(UUID projectId) {
        return memberRepository.findByProjectIdAndLeftOnIsNull(projectId).stream().map(ProjectMember::getEmployeeId).toList();
    }

    /*
     Cộng giờ vào việc khi log hoặc xoá log (delta âm). Giờ còn lại tự trừ, hoặc lấy remainingOverride nếu người log nhập.
     Phải chạy trong transaction của người gọi để giờ và worklog cùng lưu hoặc cùng huỷ.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void applyLogged(UUID taskId, int delta, Integer remainingOverride) {
        Task task = taskRepository.findById(taskId).orElseThrow(() -> new BusinessException(ErrorCode.TASK_NOT_FOUND));
        int before = task.getLoggedMinutes();
        task.setLoggedMinutes(Math.max(before + delta, 0));
        if (remainingOverride != null) {
            task.setRemainingMinutes(remainingOverride);
        } else if (task.getRemainingMinutes() != null) {
            task.setRemainingMinutes(Math.max(task.getRemainingMinutes() - delta, 0));
        }
        events.record(task, TaskEventKind.WORK_LOGGED, String.valueOf(before), String.valueOf(task.getLoggedMinutes()));
    }

    private static TaskRef ref(Task task) {
        return new TaskRef(task.getId(), task.getProjectId(), task.getTaskKey());
    }
}
