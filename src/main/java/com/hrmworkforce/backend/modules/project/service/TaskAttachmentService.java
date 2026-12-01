package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.file.dto.response.StoredFileResponse;
import com.hrmworkforce.backend.modules.file.enums.FilePurpose;
import com.hrmworkforce.backend.modules.file.service.FileService;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Person;
import com.hrmworkforce.backend.modules.project.dto.TaskAttachmentDtos.AttachmentList;
import com.hrmworkforce.backend.modules.project.dto.TaskAttachmentDtos.AttachmentResponse;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.Task;
import com.hrmworkforce.backend.modules.project.entity.TaskAttachment;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.TaskEventKind;
import com.hrmworkforce.backend.modules.project.repository.TaskAttachmentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/*
 T2: file đính kèm của task. Ai xem được task thì xem / tải được file. Thêm và xóa chỉ dành cho người giao việc (người
 tạo task) và người sửa được mọi task của dự án (PM); người được giao chỉ tải về. Dự án đã đóng thì chỉ xem.
 File nằm ở module file (loại TASK_ATTACHMENT, trình duyệt tự tải lên qua presigned URL); ở đây chỉ nối file vào task.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TaskAttachmentService {

    static final int MAX_FILES = 10;
    // Cột from_value / to_value của lịch sử dài 100.
    private static final int EVENT_VALUE_LENGTH = 100;

    private final TaskService taskService;
    private final TaskAttachmentRepository repository;
    private final ProjectWorkAccess access;
    private final ProjectPeople people;
    private final TaskEventRecorder events;
    private final FileService fileService;
    private final CurrentUserProvider currentUser;

    public AttachmentList list(UUID taskId) {
        Task task = taskService.load(taskId);
        Project project = access.load(task.getProjectId());
        taskService.requireVisible(project);
        List<TaskAttachment> rows = repository.findByTaskIdOrderByCreatedAtAsc(taskId);
        // Ký link sau khi đã kiểm người xem được xem task (FileService không kiểm quyền ở hàm này).
        Map<UUID, String> urls = fileService.namedDownloadUrls(rows.stream().map(TaskAttachment::getFileId).toList());
        Map<UUID, Person> persons = people.of(rows.stream().map(TaskAttachment::getUploadedByEmployeeId).toList());
        return new AttachmentList(canManage(project, task), MAX_FILES,
                FilePurpose.TASK_ATTACHMENT.getMaxSizeBytes(),
                rows.stream().map(row -> toResponse(row, persons.get(row.getUploadedByEmployeeId()),
                        urls.get(row.getFileId()))).toList());
    }

    @Transactional
    public AttachmentResponse add(UUID taskId, UUID fileId) {
        Task task = taskService.load(taskId);
        Project project = access.load(task.getProjectId());
        requireManage(project, task);
        if (repository.existsByFileId(fileId)) {
            throw new BusinessException(ErrorCode.TASK_ATTACHMENT_DUPLICATE);
        }
        // Chỉ gắn file chính mình tải lên: không lấy được file của người khác bằng cách đoán id.
        UUID me = currentUser.userId();
        StoredFileResponse file = fileService.findActive(fileId, FilePurpose.TASK_ATTACHMENT)
                .filter(found -> me.equals(found.ownerUserId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.TASK_ATTACHMENT_INVALID));
        if (repository.countByTaskId(taskId) >= MAX_FILES) {
            throw new BusinessException(ErrorCode.TASK_ATTACHMENT_LIMIT);
        }
        TaskAttachment row = new TaskAttachment();
        row.setTaskId(taskId);
        row.setFileId(fileId);
        row.setUploadedByEmployeeId(currentUser.employeeId().orElse(null));
        row.setFileName(file.originalName() == null || file.originalName().isBlank() ? "file" : file.originalName());
        row.setContentType(file.contentType());
        row.setSizeBytes(file.sizeBytes());
        repository.saveAndFlush(row);
        events.record(task, TaskEventKind.ATTACHMENT_ADDED, null, shorten(row.getFileName()));
        return toResponse(row, people.of(row.getUploadedByEmployeeId()),
                fileService.namedDownloadUrls(List.of(fileId)).get(fileId));
    }

    @Transactional
    public void remove(UUID taskId, UUID attachmentId) {
        Task task = taskService.load(taskId);
        Project project = access.load(task.getProjectId());
        requireManage(project, task);
        TaskAttachment row = repository.findById(attachmentId).filter(found -> found.getTaskId().equals(taskId))
                .orElseThrow(() -> new BusinessException(ErrorCode.TASK_ATTACHMENT_NOT_FOUND));
        repository.delete(row);
        fileService.discard(row.getFileId(), FilePurpose.TASK_ATTACHMENT);
        events.record(task, TaskEventKind.ATTACHMENT_REMOVED, shorten(row.getFileName()), null);
    }

    // Người giao việc còn trong dự án (quyền tạo task, như ProjectWorkAccess.canEdit) hoặc PM.
    boolean canManage(Project project, Task task) {
        if (project.isClosed()) {
            return false;
        }
        if (access.can(project, ProjectAction.EDIT_ANY_TASK)) {
            return true;
        }
        UUID me = currentUser.employeeId().orElse(null);
        return me != null && me.equals(task.getReporterEmployeeId()) && access.can(project, ProjectAction.CREATE_TASK);
    }

    // Không xem được task → 404 như các API task khác; dự án đóng → 409; xem được mà không phải người giao việc → 403.
    private void requireManage(Project project, Task task) {
        taskService.requireVisible(project);
        access.requireOpen(project);
        if (!canManage(project, task)) {
            throw new BusinessException(ErrorCode.PROJECT_ACTION_FORBIDDEN);
        }
    }

    private static AttachmentResponse toResponse(TaskAttachment row, Person uploadedBy, String url) {
        return new AttachmentResponse(row.getId(), row.getFileId(), row.getFileName(), row.getContentType(),
                row.getSizeBytes(), uploadedBy, row.getCreatedAt(), url);
    }

    private static String shorten(String value) {
        return value.length() <= EVENT_VALUE_LENGTH ? value : value.substring(0, EVENT_VALUE_LENGTH);
    }
}
