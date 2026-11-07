package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.SprintCloseRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.SprintPersonCapacity;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.SprintRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.SprintResponse;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.Sprint;
import com.hrmworkforce.backend.modules.project.entity.Task;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.SprintStatus;
import com.hrmworkforce.backend.modules.project.enums.TaskEventKind;
import com.hrmworkforce.backend.modules.project.enums.TaskStatus;
import com.hrmworkforce.backend.modules.project.repository.SprintRepository;
import com.hrmworkforce.backend.modules.project.repository.TaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SprintService {

    private final SprintRepository sprintRepository;
    private final TaskRepository taskRepository;
    private final CapacityService capacityService;
    private final ProjectWorkAccess access;
    private final TaskEventRecorder events;

    public List<SprintResponse> list(UUID projectId) {
        access.require(access.load(projectId), ProjectAction.VIEW_TASK_CONTENT);
        return sprintRepository.findByProjectIdOrderByStartDateDesc(projectId).stream().map(this::response).toList();
    }

    @Transactional
    public SprintResponse create(UUID projectId, SprintRequest request) {
        Project project = managed(projectId);
        if (request.endDate().isBefore(request.startDate())) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "End date is before start date");
        }
        Sprint sprint = new Sprint();
        sprint.setProjectId(project.getId());
        sprint.setName(request.name().trim());
        sprint.setGoal(request.goal());
        sprint.setStartDate(request.startDate());
        sprint.setEndDate(request.endDate());
        return response(sprintRepository.saveAndFlush(sprint));
    }

    @Transactional
    public SprintResponse start(UUID id) {
        Sprint sprint = load(id);
        managed(sprint.getProjectId());
        if (sprint.getStatus() != SprintStatus.PLANNED) {
            throw new BusinessException(ErrorCode.SPRINT_INVALID_STATE);
        }
        if (sprintRepository.findByProjectIdAndStatus(sprint.getProjectId(), SprintStatus.ACTIVE).isPresent()) {
            throw new BusinessException(ErrorCode.SPRINT_ALREADY_ACTIVE);
        }
        int committed = taskRepository.findBySprintId(id).stream()
                .filter(t -> t.getStatus() != TaskStatus.CANCELLED).mapToInt(SprintService::estimate).sum();
        sprint.setCommittedMinutes(committed);
        sprint.setStatus(SprintStatus.ACTIVE);
        sprintRepository.flush();
        return response(sprint);
    }

    // Việc chưa xong về backlog, hoặc sang sprint chỉ định còn ở trạng thái kế hoạch hay đang chạy.
    @Transactional
    public SprintResponse close(UUID id, SprintCloseRequest request) {
        Sprint sprint = load(id);
        managed(sprint.getProjectId());
        if (sprint.getStatus() != SprintStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.SPRINT_INVALID_STATE);
        }
        UUID target = request == null ? null : request.moveToSprintId();
        if (target != null) {
            Sprint next = load(target);
            if (!next.getProjectId().equals(sprint.getProjectId()) || next.getStatus() == SprintStatus.CLOSED) {
                throw new BusinessException(ErrorCode.SPRINT_INVALID_STATE);
            }
        }
        for (Task task : taskRepository.findBySprintId(id)) {
            if (task.getStatus().isOpen()) {
                events.record(task, TaskEventKind.SPRINT_CHANGED, id.toString(), target == null ? null : target.toString());
                task.setSprintId(target);
            }
        }
        sprint.setStatus(SprintStatus.CLOSED);
        sprintRepository.flush();
        return response(sprint);
    }

    public List<SprintPersonCapacity> capacity(UUID id) {
        Sprint sprint = load(id);
        access.require(access.load(sprint.getProjectId()), ProjectAction.VIEW_ALLOCATION);
        return capacityService.sprintCapacity(sprint);
    }

    @Transactional
    public void setEnabled(UUID projectId, boolean enabled) {
        Project project = access.load(projectId);
        access.requireWrite(project, ProjectAction.MANAGE_SPRINT);
        if (!enabled && sprintRepository.findByProjectIdAndStatus(projectId, SprintStatus.ACTIVE).isPresent()) {
            throw new BusinessException(ErrorCode.SPRINT_INVALID_STATE);
        }
        project.setSprintEnabled(enabled);
    }

    public SprintResponse active(UUID projectId) {
        return sprintRepository.findByProjectIdAndStatus(projectId, SprintStatus.ACTIVE).map(this::response).orElse(null);
    }

    private Sprint load(UUID id) {
        return sprintRepository.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.SPRINT_NOT_FOUND));
    }

    private Project managed(UUID projectId) {
        Project project = access.load(projectId);
        access.requireWrite(project, ProjectAction.MANAGE_SPRINT);
        if (!project.isSprintEnabled()) {
            throw new BusinessException(ErrorCode.SPRINT_DISABLED);
        }
        return project;
    }

    private SprintResponse response(Sprint s) {
        List<Task> tasks = taskRepository.findBySprintId(s.getId()).stream()
                .filter(t -> t.getStatus() != TaskStatus.CANCELLED).toList();
        List<Task> done = tasks.stream().filter(t -> t.getStatus() == TaskStatus.DONE).toList();
        return new SprintResponse(s.getId(), s.getName(), s.getGoal(), s.getStatus(), s.getStartDate(), s.getEndDate(),
                s.getCommittedMinutes(), tasks.size(), done.size(),
                tasks.stream().mapToInt(SprintService::estimate).sum(),
                done.stream().mapToInt(SprintService::estimate).sum());
    }

    private static int estimate(Task task) {
        return task.getEstimateMinutes() == null ? 0 : task.getEstimateMinutes();
    }
}
