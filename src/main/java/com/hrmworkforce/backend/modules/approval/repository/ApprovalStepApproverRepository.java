package com.hrmworkforce.backend.modules.approval.repository;

import com.hrmworkforce.backend.modules.approval.entity.ApprovalStepApprover;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface ApprovalStepApproverRepository extends JpaRepository<ApprovalStepApprover, UUID> {

    /** Người này là người duyệt ở bất kỳ bước nào của yêu cầu (quyền xem). */
    boolean existsByStep_Request_IdAndApproverUserId(UUID requestId, UUID approverUserId);

    /** Yêu cầu đang chờ mà tài khoản này còn phải quyết định ở bước đang chạy (giao lại khi bị khóa). */
    @Query("""
            select distinct s.request.id from ApprovalStepApprover a join a.step s
            where a.approverUserId = :userId
              and a.decision = com.hrmworkforce.backend.modules.approval.enums.ApproverDecision.PENDING
              and s.status = com.hrmworkforce.backend.modules.approval.enums.StepStatus.IN_PROGRESS
              and s.request.status = com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus.PENDING
            """)
    List<UUID> findPendingRequestIdsOfUser(@Param("userId") UUID userId);

    /** Như trên, theo hồ sơ nhân viên, bỏ bước SPECIFIC (người module chỉ định vẫn giữ khi đổi trưởng đơn vị). */
    @Query("""
            select distinct s.request.id from ApprovalStepApprover a join a.step s
            where a.approverEmployeeId = :employeeId
              and a.decision = com.hrmworkforce.backend.modules.approval.enums.ApproverDecision.PENDING
              and s.status = com.hrmworkforce.backend.modules.approval.enums.StepStatus.IN_PROGRESS
              and s.rule <> com.hrmworkforce.backend.modules.approval.enums.ApproverRule.SPECIFIC
              and s.request.status = com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus.PENDING
            """)
    List<UUID> findPendingRuleRequestIdsOfEmployee(@Param("employeeId") UUID employeeId);
}
