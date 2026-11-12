package com.hrmworkforce.backend.modules.approval.repository;

import com.hrmworkforce.backend.modules.approval.entity.ApprovalRequest;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ApprovalRequestRepository extends JpaRepository<ApprovalRequest, UUID>,
        JpaSpecificationExecutor<ApprovalRequest> {

    /**
     * SELECT ... FOR UPDATE: hai người duyệt cùng lúc chạy lần lượt, nên một bước chỉ kết thúc (và handler / event
     * chỉ chạy) MỘT lần.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from ApprovalRequest r where r.id = :id")
    Optional<ApprovalRequest> findByIdForUpdate(@Param("id") UUID id);

    /** Yêu cầu đang chờ nói về nhân viên này (người được đề xuất). */
    @Query("""
            select r.id from ApprovalRequest r
            where r.subjectEmployeeId = :employeeId
              and r.status = com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus.PENDING
            """)
    List<UUID> findPendingIdsBySubject(@Param("employeeId") UUID employeeId);

    boolean existsByTypeAndRefIdAndStatus(ApprovalType type, UUID refId, ApprovalStatus status);

    Optional<ApprovalRequest> findFirstByTypeAndRefIdOrderBySubmittedAtDesc(ApprovalType type, UUID refId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from ApprovalRequest r where r.type = :type and r.refId = :refId and r.status = :status")
    Optional<ApprovalRequest> findForUpdateByTypeAndRefIdAndStatus(@Param("type") ApprovalType type,
                                                                   @Param("refId") UUID refId,
                                                                   @Param("status") ApprovalStatus status);
}
