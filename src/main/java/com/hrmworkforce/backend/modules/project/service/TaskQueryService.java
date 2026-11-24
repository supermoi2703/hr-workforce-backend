package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.project.dto.KpiTaskRef;
import com.hrmworkforce.backend.modules.project.dto.OvertimeTaskRef;
import com.hrmworkforce.backend.modules.project.dto.TaskRef;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.entity.Task;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.enums.TaskEventKind;
import com.hrmworkforce.backend.modules.project.enums.TaskStatus;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.project.repository.TaskRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/*
 Service public về việc cho module worklog. Các hàm require* kiểm tra quyền của người đang đăng nhập.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TaskQueryService {

    // Việc đã xong vẫn log được trong 7 ngày để kịp ghi nốt giờ, quá thì phải mở lại việc.
    private static final Duration LOG_AFTER_DONE = Duration.ofDays(7);

    private final TaskRepository taskRepository;
    private final ProjectMemberRepository memberRepository;
    private final TaskService taskService;
    private final ProjectWorkAccess access;
    private final TaskEventRecorder events;
    private final EntityManager entityManager;
    private final KpiTaskReader kpiTaskReader;
    private final Clock clock;

    public TaskRef requireVisibleTask(UUID taskId) {
        Task task = taskService.load(taskId);
        taskService.requireVisible(access.load(task.getProjectId()));
        return ref(task);
    }

    // Người log phải là PM hoặc thành viên đúng ngày làm việc đó, không chỉ hôm nay.
    public TaskRef requireLoggableTask(UUID taskId, UUID employeeId, LocalDate day) {
        Task task = taskService.load(taskId);
        Project project = access.load(task.getProjectId());
        taskService.requireVisible(project);
        access.requireWrite(project, ProjectAction.LOG_WORK);
        ProjectRole role = access.roleOn(project.getId(), employeeId, day).orElse(null);
        if (role == null || role == ProjectRole.OBSERVER) {
            throw new BusinessException(ErrorCode.WORKLOG_NOT_MEMBER_ON_DAY);
        }
        boolean doneTooLong = task.getStatus() == TaskStatus.DONE && task.getCompletedAt() != null
                && task.getCompletedAt().plus(LOG_AFTER_DONE).isBefore(clock.instant());
        if (task.getStatus() == TaskStatus.CANCELLED || doneTooLong) {
            throw new BusinessException(ErrorCode.WORKLOG_TASK_CLOSED);
        }
        return ref(task);
    }

    /*
     Kiểm việc cho phiếu làm thêm giờ (module overtime), không xét người đang đăng nhập: việc giao cho đúng người đó,
     chưa xong hoặc huỷ, không có việc con; người đó là PM hoặc thành viên (không phải quan sát) đúng ngày đó; dự án
     còn chạy. Trả kèm PM đúng ngày đó và PM hiện tại để module gọi kiểm người giao và chọn người duyệt.
     */
    public OvertimeTaskRef requireOvertimeTask(UUID taskId, UUID employeeId, LocalDate day) {
        Task task = taskService.load(taskId);
        Project project = access.load(task.getProjectId());
        if (project.isClosed()) {
            throw new BusinessException(ErrorCode.OVERTIME_PROJECT_INACTIVE);
        }
        if (!employeeId.equals(task.getAssigneeEmployeeId())) {
            throw new BusinessException(ErrorCode.OVERTIME_TASK_NOT_ASSIGNED);
        }
        if (!task.getStatus().isOpen()) {
            throw new BusinessException(ErrorCode.OVERTIME_TASK_CLOSED);
        }
        if (!taskRepository.findByParentId(taskId).isEmpty()) {
            throw new BusinessException(ErrorCode.OVERTIME_TASK_NOT_LEAF);
        }
        ProjectRole role = access.roleOn(project.getId(), employeeId, day).orElse(null);
        if (role == null || role == ProjectRole.OBSERVER) {
            throw new BusinessException(ErrorCode.OVERTIME_NOT_PROJECT_MEMBER);
        }
        return overtimeRef(task, project, day);
    }

    // Việc người đó khai làm thêm được trong ngày day (gợi ý ở màn khai báo), cùng luật với requireOvertimeTask.
    public List<OvertimeTaskRef> overtimeTasksOf(UUID employeeId, LocalDate day) {
        return taskRepository.openLoadAssignedTo(List.of(employeeId)).stream()
                .filter(task -> access.roleOn(task.getProjectId(), employeeId, day)
                        .filter(role -> role != ProjectRole.OBSERVER).isPresent())
                .map(task -> overtimeRef(task, access.load(task.getProjectId()), day))
                .toList();
    }

    private OvertimeTaskRef overtimeRef(Task task, Project project, LocalDate day) {
        LocalDate today = access.today();
        List<UUID> managers = memberRepository.findAllByProjectIdInAndRole(Set.of(project.getId()), ProjectRole.PM)
                .stream().filter(row -> row.isEffectiveOn(day) || row.isEffectiveOn(today))
                .map(ProjectMember::getEmployeeId).distinct().toList();
        return new OvertimeTaskRef(task.getId(), project.getId(), project.getCode(), project.getName(),
                task.getTaskKey(), task.getTitle(), managers);
    }

    public void requireOpenProject(UUID taskId) {
        access.requireOpen(access.load(taskService.load(taskId).getProjectId()));
    }

    // PM, trưởng phòng chủ quản, giám đốc, Admin. Ghi chú worklog chỉ những người này và chính người log đọc được.
    public boolean canManageTask(UUID taskId) {
        return access.can(access.load(taskService.load(taskId).getProjectId()), ProjectAction.EDIT_ANY_TASK);
    }

    /*
     Cộng giờ vào việc khi log hoặc xoá log (delta âm). Giờ còn lại tự trừ, hoặc lấy remainingOverride nếu người log nhập.
     Khoá dòng việc và đọc lại để hai người log cùng lúc không ghi đè nhau. Phải chạy trong transaction của người gọi để
     giờ và worklog cùng lưu hoặc cùng huỷ.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void applyLogged(UUID taskId, int delta, Integer remainingOverride) {
        Task task = taskRepository.findById(taskId).orElseThrow(() -> new BusinessException(ErrorCode.TASK_NOT_FOUND));
        entityManager.refresh(task, LockModeType.PESSIMISTIC_WRITE);
        int before = task.getLoggedMinutes();
        task.setLoggedMinutes(Math.max(before + delta, 0));
        if (remainingOverride != null) {
            if (!Objects.equals(task.getRemainingMinutes(), remainingOverride)) {
                events.record(task, TaskEventKind.REMAINING_CHANGED, Objects.toString(task.getRemainingMinutes(), null),
                        remainingOverride.toString());
            }
            task.setRemainingMinutes(remainingOverride);
        } else if (task.getRemainingMinutes() != null && task.getStatus() != TaskStatus.DONE) {
            task.setRemainingMinutes(Math.max(task.getRemainingMinutes() - delta, 0));
        }
        events.record(task, TaskEventKind.WORK_LOGGED, String.valueOf(before), String.valueOf(task.getLoggedMinutes()));
    }

    /*
     Việc tính KPI của nhiều người trong tháng (cho module kpi), đọc theo lô, không xét người đang đăng nhập.
     Chỉ việc lá, không phải việc chung, chưa huỷ, có hạn. Mỗi việc tính một lần: tháng xong lần đầu (cho người làm lúc
     xong), hoặc tháng của hạn nếu tới hết tháng đó vẫn chưa xong (trễ, cho người đang giữ việc). Luật: KpiTaskReader.
     */
    public List<KpiTaskRef> kpiTasksOf(Collection<UUID> employeeIds, YearMonth month) {
        return kpiTaskReader.read(employeeIds, month);
    }

    private static TaskRef ref(Task task) {
        return new TaskRef(task.getId(), task.getProjectId(), task.getTaskKey());
    }
}
