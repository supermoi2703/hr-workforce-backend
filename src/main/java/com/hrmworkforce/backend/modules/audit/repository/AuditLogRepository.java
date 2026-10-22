package com.hrmworkforce.backend.modules.audit.repository;

import com.hrmworkforce.backend.modules.audit.entity.AuditLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.UUID;

public interface AuditLogRepository extends JpaRepository<AuditLog, UUID>, JpaSpecificationExecutor<AuditLog> {

    /**
     * Xóa tối đa {@code batchSize} bản ghi quá hạn của một nhóm (theo lô: không khóa bảng lâu,
     * autovacuum dọn kịp). Native query vì JPQL không hỗ trợ DELETE ... LIMIT.
     */
    @Modifying
    @Query(value = """
            delete from audit_logs where id in (
                select id from audit_logs where category = :category and created_at < :cutoff limit :batchSize)
            """, nativeQuery = true)
    int deleteBatchOlderThan(@Param("category") String category, @Param("cutoff") Instant cutoff,
                             @Param("batchSize") int batchSize);
}
