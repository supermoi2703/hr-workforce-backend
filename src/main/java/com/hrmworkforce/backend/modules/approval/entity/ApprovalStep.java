package com.hrmworkforce.backend.modules.approval.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalMode;
import com.hrmworkforce.backend.modules.approval.enums.ApproverDecision;
import com.hrmworkforce.backend.modules.approval.enums.ApproverRule;
import com.hrmworkforce.backend.modules.approval.enums.StepStatus;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Một bước duyệt. Người duyệt (approvers) chỉ được tạo khi bước bắt đầu. */
@Getter
@Setter
@Entity
@Table(name = "approval_steps")
public class ApprovalStep extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "request_id", nullable = false)
    private ApprovalRequest request;

    @Column(name = "step_no", nullable = false)
    private int stepNo;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "rule", nullable = false, length = 30)
    private ApproverRule rule;

    @Enumerated(EnumType.STRING)
    @Column(name = "mode", nullable = false, length = 10)
    private ApprovalMode mode;

    @Column(name = "requester_counts_as_approval", nullable = false)
    private boolean requesterCountsAsApproval;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "specific_employee_ids", columnDefinition = "uuid[]")
    private UUID[] specificEmployeeIds;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private StepStatus status = StepStatus.WAITING;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @OneToMany(mappedBy = "step", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<ApprovalStepApprover> approvers = new ArrayList<>();

    public void addApprover(ApprovalStepApprover approver) {
        approver.setStep(this);
        approvers.add(approver);
    }

    public Optional<ApprovalStepApprover> approverOf(UUID userId) {
        return approvers.stream().filter(a -> a.getApproverUserId().equals(userId)).findFirst();
    }

    /**
     * ANY: một người đồng ý là đủ. ALL: mọi người tìm theo quy tắc phải đồng ý; nhóm được đẩy lên (cấp trên thay chỗ)
     * tính là MỘT chỗ — một người trong nhóm đồng ý là đủ cho chỗ đó. Người đã được giao lại cho người khác
     * (NOT_REQUIRED khi bước còn chạy) không còn giữ chỗ. Luôn cần ít nhất một người đồng ý.
     */
    public boolean isSatisfied() {
        boolean anyApproved = approvers.stream().anyMatch(a -> a.getDecision() == ApproverDecision.APPROVED);
        if (mode == ApprovalMode.ANY) {
            return anyApproved;
        }
        boolean regularDone = approvers.stream()
                .filter(a -> !a.getAssignment().isEscalated() && a.getDecision() != ApproverDecision.NOT_REQUIRED)
                .allMatch(a -> a.getDecision() == ApproverDecision.APPROVED);
        List<ApprovalStepApprover> escalated = approvers.stream().filter(a -> a.getAssignment().isEscalated()).toList();
        boolean escalatedDone = escalated.isEmpty()
                || escalated.stream().anyMatch(a -> a.getDecision() == ApproverDecision.APPROVED);
        return anyApproved && regularDone && escalatedDone;
    }

    /** Còn người phải quyết định ở bước này. */
    public boolean hasPendingApprover() {
        return approvers.stream().anyMatch(a -> a.getDecision() == ApproverDecision.PENDING);
    }

    /** Ai còn PENDING thì không cần quyết định nữa (bước đã xong hoặc yêu cầu đã kết thúc). */
    public void releasePendingApprovers() {
        approvers.stream()
                .filter(a -> a.getDecision() == ApproverDecision.PENDING)
                .forEach(a -> a.setDecision(ApproverDecision.NOT_REQUIRED));
    }
}
