package com.hrmworkforce.backend.modules.project.repository;

import com.hrmworkforce.backend.modules.project.entity.TaskEvent;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface TaskEventRepository extends JpaRepository<TaskEvent, UUID> {

    List<TaskEvent> findByTaskIdOrderByOccurredAtDesc(UUID taskId);

    List<TaskEvent> findByProjectIdOrderByOccurredAtDesc(UUID projectId, Pageable pageable);

    List<TaskEvent> findByProjectIdOrderByOccurredAtAsc(UUID projectId);
}
