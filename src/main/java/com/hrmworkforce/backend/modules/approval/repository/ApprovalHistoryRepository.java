package com.hrmworkforce.backend.modules.approval.repository;

import com.hrmworkforce.backend.modules.approval.entity.ApprovalHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ApprovalHistoryRepository extends JpaRepository<ApprovalHistory, UUID> {

    List<ApprovalHistory> findByRequestIdOrderByCreatedAtAsc(UUID requestId);
}
