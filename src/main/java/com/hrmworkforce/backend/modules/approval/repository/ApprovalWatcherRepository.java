package com.hrmworkforce.backend.modules.approval.repository;

import com.hrmworkforce.backend.modules.approval.entity.ApprovalWatcher;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ApprovalWatcherRepository extends JpaRepository<ApprovalWatcher, UUID> {

    List<ApprovalWatcher> findByRequestId(UUID requestId);

    boolean existsByRequestIdAndUserId(UUID requestId, UUID userId);
}
