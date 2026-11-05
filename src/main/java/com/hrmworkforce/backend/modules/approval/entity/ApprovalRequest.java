package com.hrmworkforce.backend.modules.approval.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Một yêu cầu duyệt gắn với bản ghi của module gốc (type + refId). Chỉ ApprovalService được đổi trạng thái. */
@Getter
@Setter
@Entity
@Table(name = "approval_requests")
public class ApprovalRequest extends BaseEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 40)
    private ApprovalType type;

    @Column(name = "ref_id", nullable = false)
    private UUID refId;

    @Column(name = "requester_user_id", nullable = false)
    private UUID requesterUserId;

    @Column(name = "requester_employee_id")
    private UUID requesterEmployeeId;

    /** Người được đề xuất (= người tạo nếu module không truyền); null với tài khoản không có hồ sơ. */
    @Column(name = "subject_employee_id")
    private UUID subjectEmployeeId;

    /** Văn phòng của người được đề xuất lúc gửi. */
    @Column(name = "office_id")
    private UUID officeId;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "summary", length = 1000)
    private String summary;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ApprovalStatus status = ApprovalStatus.PENDING;

    @Column(name = "current_step_no")
    private Integer currentStepNo;

    @Column(name = "submitted_at", nullable = false)
    private Instant submittedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @OrderBy("stepNo ASC")
    @OneToMany(mappedBy = "request", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<ApprovalStep> steps = new ArrayList<>();

    public void addStep(ApprovalStep step) {
        step.setRequest(this);
        steps.add(step);
    }

    public Optional<ApprovalStep> currentStep() {
        return currentStepNo == null ? Optional.empty() : step(currentStepNo);
    }

    public Optional<ApprovalStep> step(int stepNo) {
        return steps.stream().filter(s -> s.getStepNo() == stepNo).findFirst();
    }

    public boolean isPending() {
        return status == ApprovalStatus.PENDING;
    }
}
