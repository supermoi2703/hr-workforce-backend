package com.hrmworkforce.backend.modules.approval.repository;

import com.hrmworkforce.backend.modules.approval.entity.ApprovalStepApprover;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ApprovalStepApproverRepository extends JpaRepository<ApprovalStepApprover, UUID> {

    /** Người này là người duyệt ở bất kỳ bước nào của yêu cầu (quyền xem). */
    boolean existsByStep_Request_IdAndApproverUserId(UUID requestId, UUID approverUserId);
}
