package com.hrmworkforce.backend.modules.worklog.repository;

import com.hrmworkforce.backend.modules.worklog.entity.Worklog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface WorklogRepository extends JpaRepository<Worklog, UUID> {

    List<Worklog> findByTaskIdOrderByWorkDateDescCreatedAtDesc(UUID taskId);
}
