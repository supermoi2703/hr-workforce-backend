package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.project.entity.Task;
import com.hrmworkforce.backend.modules.project.entity.TaskEvent;
import com.hrmworkforce.backend.modules.project.enums.TaskEventKind;
import com.hrmworkforce.backend.modules.project.repository.TaskEventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;

// Ghi lịch sử việc: chỉ thêm, không sửa. Đây là nguồn của metric, nên mọi thay đổi đều phải đi qua đây.
@Component
@RequiredArgsConstructor
class TaskEventRecorder {

    private final TaskEventRepository repository;
    private final CurrentUserProvider currentUser;
    private final Clock clock;

    void record(Task task, TaskEventKind kind, String from, String to) {
        record(task, kind, from, to, null);
    }

    void record(Task task, TaskEventKind kind, String from, String to, String note) {
        TaskEvent event = new TaskEvent();
        event.setTaskId(task.getId());
        event.setProjectId(task.getProjectId());
        event.setActorEmployeeId(currentUser.employeeId().orElse(null));
        event.setKind(kind);
        event.setFromValue(from);
        event.setToValue(to);
        event.setOccurredAt(clock.instant());
        event.setNote(note);
        repository.save(event);
    }
}
