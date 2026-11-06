package com.hrmworkforce.backend.modules.project.repository;

import com.hrmworkforce.backend.modules.project.entity.TaskLink;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface TaskLinkRepository extends JpaRepository<TaskLink, UUID> {

    boolean existsByBlockerTaskIdAndBlockedTaskId(UUID blockerTaskId, UUID blockedTaskId);

    List<TaskLink> findByBlockerTaskId(UUID blockerTaskId);

    List<TaskLink> findByBlockedTaskId(UUID blockedTaskId);

    List<TaskLink> findByBlockerTaskIdIn(Collection<UUID> blockerTaskIds);

    // Việc nào trong danh sách đang bị một việc chưa xong chặn.
    @Query("""
            select distinct l.blockedTaskId from TaskLink l, Task t
            where l.blockerTaskId = t.id and l.blockedTaskId in :ids
              and t.status in ('TODO', 'IN_PROGRESS', 'IN_REVIEW')
            """)
    Set<UUID> blockedAmong(@Param("ids") Collection<UUID> taskIds);
}
