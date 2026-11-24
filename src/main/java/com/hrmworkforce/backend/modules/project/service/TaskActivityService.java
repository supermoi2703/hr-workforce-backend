package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.CommentResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.EventResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.LinkDirection;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.LinkRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Person;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.Task;
import com.hrmworkforce.backend.modules.project.entity.TaskComment;
import com.hrmworkforce.backend.modules.project.entity.TaskEvent;
import com.hrmworkforce.backend.modules.project.entity.TaskLink;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.TaskEventKind;
import com.hrmworkforce.backend.modules.project.repository.TaskCommentRepository;
import com.hrmworkforce.backend.modules.project.repository.TaskEventRepository;
import com.hrmworkforce.backend.modules.project.repository.TaskLinkRepository;
import com.hrmworkforce.backend.modules.project.repository.TaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

// Bình luận, liên kết "chặn", lịch sử của việc.
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TaskActivityService {

    private final TaskService taskService;
    private final TaskRepository taskRepository;
    private final TaskCommentRepository commentRepository;
    private final TaskLinkRepository linkRepository;
    private final TaskEventRepository eventRepository;
    private final TaskEventRecorder events;
    private final ProjectWorkAccess access;
    private final ProjectPeople people;
    private final CurrentUserProvider currentUser;

    public List<CommentResponse> comments(UUID taskId) {
        Task task = taskService.load(taskId);
        taskService.requireVisible(access.load(task.getProjectId()));
        List<TaskComment> rows = commentRepository.findByTaskIdOrderByCreatedAtAsc(taskId);
        Map<UUID, Person> persons = people.of(rows.stream().map(TaskComment::getAuthorEmployeeId).toList());
        return rows.stream().map(c -> new CommentResponse(c.getId(), persons.get(c.getAuthorEmployeeId()), c.getBody(),
                c.getCreatedAt())).toList();
    }

    @Transactional
    public CommentResponse addComment(UUID taskId, String body) {
        Task task = taskService.load(taskId);
        access.requireWrite(access.load(task.getProjectId()), ProjectAction.COMMENT);
        TaskComment comment = new TaskComment();
        comment.setTaskId(taskId);
        comment.setAuthorEmployeeId(currentUser.employeeId().orElse(null));
        comment.setBody(body.trim());
        commentRepository.saveAndFlush(comment);
        events.record(task, TaskEventKind.COMMENTED, null, null);
        return new CommentResponse(comment.getId(), people.of(comment.getAuthorEmployeeId()), comment.getBody(),
                comment.getCreatedAt());
    }

    @Transactional
    public void addLink(UUID taskId, LinkRequest request) {
        Task task = taskService.load(taskId);
        Project project = access.load(task.getProjectId());
        access.requireEdit(project, task);
        Task target = taskRepository.findByTaskKey(request.targetKey().trim().toUpperCase())
                .orElseThrow(() -> new BusinessException(ErrorCode.TASK_LINK_INVALID));
        if (!target.getProjectId().equals(task.getProjectId()) || target.getId().equals(task.getId())) {
            throw new BusinessException(ErrorCode.TASK_LINK_INVALID);
        }
        UUID blocker = request.direction() == LinkDirection.BLOCKS ? task.getId() : target.getId();
        UUID blocked = request.direction() == LinkDirection.BLOCKS ? target.getId() : task.getId();
        if (linkRepository.existsByBlockerTaskIdAndBlockedTaskId(blocker, blocked)) {
            return;
        }
        if (reachable(blocked, blocker)) {
            throw new BusinessException(ErrorCode.TASK_LINK_CYCLE);
        }
        TaskLink link = new TaskLink();
        link.setBlockerTaskId(blocker);
        link.setBlockedTaskId(blocked);
        linkRepository.save(link);
        events.record(task, TaskEventKind.LINK_ADDED, null, target.getTaskKey());
    }

    @Transactional
    public void removeLink(UUID taskId, UUID linkId) {
        Task task = taskService.load(taskId);
        access.requireEdit(access.load(task.getProjectId()), task);
        TaskLink link = linkRepository.findById(linkId).orElseThrow(() -> new BusinessException(ErrorCode.TASK_LINK_INVALID));
        if (!taskId.equals(link.getBlockerTaskId()) && !taskId.equals(link.getBlockedTaskId())) {
            throw new BusinessException(ErrorCode.TASK_LINK_INVALID);
        }
        UUID otherId = taskId.equals(link.getBlockerTaskId()) ? link.getBlockedTaskId() : link.getBlockerTaskId();
        linkRepository.delete(link);
        events.record(task, TaskEventKind.LINK_REMOVED, taskService.load(otherId).getTaskKey(), null);
    }

    public List<EventResponse> events(UUID taskId) {
        Task task = taskService.load(taskId);
        taskService.requireVisible(access.load(task.getProjectId()));
        return toResponses(eventRepository.findByTaskIdOrderByOccurredAtDesc(taskId));
    }

    public List<EventResponse> recent(UUID projectId, int limit) {
        return toResponses(eventRepository.findByProjectIdOrderByOccurredAtDesc(projectId, PageRequest.of(0, limit)));
    }

    // Từ start đi theo chiều "chặn" có tới được target không: nếu có, thêm target → start sẽ tạo vòng.
    private boolean reachable(UUID start, UUID target) {
        Deque<UUID> queue = new ArrayDeque<>(List.of(start));
        Set<UUID> seen = new HashSet<>();
        while (!queue.isEmpty()) {
            UUID current = queue.poll();
            if (current.equals(target)) {
                return true;
            }
            if (seen.add(current)) {
                linkRepository.findByBlockerTaskId(current).forEach(l -> queue.add(l.getBlockedTaskId()));
            }
        }
        return false;
    }

    private List<EventResponse> toResponses(List<TaskEvent> rows) {
        Set<UUID> ids = new HashSet<>();
        rows.forEach(e -> {
            if (e.getActorEmployeeId() != null) {
                ids.add(e.getActorEmployeeId());
            }
            if (e.getKind() == TaskEventKind.ASSIGNEE_CHANGED) {
                Stream.of(e.getFromValue(), e.getToValue()).filter(Objects::nonNull).map(UUID::fromString).forEach(ids::add);
            }
        });
        Map<UUID, Person> persons = new HashMap<>(people.of(ids));
        Map<UUID, String> keys = new HashMap<>();
        taskRepository.findAllById(rows.stream().map(TaskEvent::getTaskId).distinct().toList())
                .forEach(t -> keys.put(t.getId(), t.getTaskKey()));
        List<EventResponse> out = new ArrayList<>(rows.size());
        for (TaskEvent e : rows) {
            boolean assignee = e.getKind() == TaskEventKind.ASSIGNEE_CHANGED;
            out.add(new EventResponse(e.getId(), keys.get(e.getTaskId()), persons.get(e.getActorEmployeeId()), e.getKind(),
                    assignee ? name(persons, e.getFromValue()) : e.getFromValue(),
                    assignee ? name(persons, e.getToValue()) : e.getToValue(), e.getOccurredAt(), e.getNote()));
        }
        return out;
    }

    private static String name(Map<UUID, Person> persons, String id) {
        if (id == null) {
            return null;
        }
        Person person = persons.get(UUID.fromString(id));
        return person == null ? null : person.fullName();
    }
}
