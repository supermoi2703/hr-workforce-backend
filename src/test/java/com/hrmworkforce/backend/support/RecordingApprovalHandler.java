package com.hrmworkforce.backend.support;

import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.spi.ApprovalHandler;
import com.hrmworkforce.backend.modules.approval.spi.ApprovalOutcome;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Handler chỉ dùng trong test cho loại {@link #TYPE}: ghi lại mọi lần được gọi; refId trong {@link #failOn} làm
 * onApproved ném lỗi (giả lập module gốc từ chối, vd không đủ phép).
 * Dùng SALARY_ADJUSTMENT vì chưa có module nào implement; khi có handler thật cho loại này thì đổi sang loại khác.
 */
@Component
public class RecordingApprovalHandler implements ApprovalHandler {

    public static final ApprovalType TYPE = ApprovalType.SALARY_ADJUSTMENT;

    private final List<ApprovalOutcome> outcomes = new CopyOnWriteArrayList<>();
    private final Set<UUID> failOn = ConcurrentHashMap.newKeySet();

    @Override
    public ApprovalType type() {
        return TYPE;
    }

    @Override
    public void onApproved(ApprovalOutcome outcome) {
        if (failOn.contains(outcome.refId())) {
            throw new IllegalStateException("Simulated business failure for " + outcome.refId());
        }
        outcomes.add(outcome);
    }

    @Override
    public void onRejected(ApprovalOutcome outcome) {
        outcomes.add(outcome);
    }

    @Override
    public void onWithdrawn(ApprovalOutcome outcome) {
        outcomes.add(outcome);
    }

    public List<ApprovalOutcome> outcomesOf(UUID refId) {
        return outcomes.stream().filter(o -> o.refId().equals(refId)).toList();
    }

    public long count(UUID refId, ApprovalStatus status) {
        return outcomesOf(refId).stream().filter(o -> o.status() == status).count();
    }

    public void failOnApprove(UUID refId) {
        failOn.add(refId);
    }

    public void reset() {
        outcomes.clear();
        failOn.clear();
    }
}
