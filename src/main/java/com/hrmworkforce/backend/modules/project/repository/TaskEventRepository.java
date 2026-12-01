package com.hrmworkforce.backend.modules.project.repository;

import com.hrmworkforce.backend.modules.project.entity.TaskEvent;
import com.hrmworkforce.backend.modules.project.enums.TaskEventKind;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface TaskEventRepository extends JpaRepository<TaskEvent, UUID> {

    List<TaskEvent> findByTaskIdOrderByOccurredAtDesc(UUID taskId);

    List<TaskEvent> findByProjectIdOrderByOccurredAtDesc(UUID projectId, Pageable pageable);

    /** Số lần đổi người làm (bỏ lần giao đầu: from rỗng) từ {@code since}. Chạy trên index (project_id, occurred_at). */
    long countByProjectIdAndKindAndFromValueIsNotNullAndOccurredAtGreaterThanEqual(UUID projectId, TaskEventKind kind,
                                                                                  Instant since);

    /**
     * Giờ trung bình một lần ở mỗi trạng thái, tính trong DB thay vì tải hết lịch sử lên: với từng việc, lấy các sự kiện tạo
     * và đổi trạng thái từ {@code since}, mỗi lần đổi trạng thái là một khoảng từ sự kiện trước đó tới nay, gắn với trạng
     * thái vừa rời (from_value). Khoảng bắt đầu trước {@code since} không có sự kiện trước trong cửa sổ nên bị bỏ.
     */
    @Query(value = """
            SELECT x.from_value AS status, avg(extract(epoch FROM x.occurred_at - x.prev) / 3600.0) AS hours
            FROM (SELECT h.kind, h.from_value, h.occurred_at,
                         lag(h.occurred_at) OVER (PARTITION BY h.work_item_id ORDER BY h.occurred_at, h.id) AS prev
                  FROM work_item_history h
                  WHERE h.project_id = :projectId
                    AND h.kind IN ('CREATED', 'STATUS_CHANGED')
                    AND h.occurred_at >= :since) x
            WHERE x.kind = 'STATUS_CHANGED' AND x.from_value IS NOT NULL AND x.prev IS NOT NULL
            GROUP BY x.from_value
            """, nativeQuery = true)
    List<StatusHours> averageHoursInStatus(@Param("projectId") UUID projectId, @Param("since") Instant since);

    interface StatusHours {
        String getStatus();

        Double getHours();
    }
}
