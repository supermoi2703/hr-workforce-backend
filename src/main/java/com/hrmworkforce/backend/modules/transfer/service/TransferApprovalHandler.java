package com.hrmworkforce.backend.modules.transfer.service;

import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.spi.ApprovalHandler;
import com.hrmworkforce.backend.modules.approval.spi.ApprovalOutcome;
import com.hrmworkforce.backend.modules.transfer.entity.EmployeeTransfer;
import com.hrmworkforce.backend.modules.transfer.enums.TransferStatus;
import com.hrmworkforce.backend.modules.transfer.repository.EmployeeTransferRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;

/**
 * Áp kết quả duyệt điều chuyển. Duyệt xong: đã tới ngày hiệu lực thì đổi hồ sơ ngay (cùng transaction với lần duyệt cuối),
 * chưa thì chờ TransferEffectiveJob. Từ chối / rút: hồ sơ giữ nguyên.
 */
@Component
@RequiredArgsConstructor
public class TransferApprovalHandler implements ApprovalHandler {

    private final EmployeeTransferRepository repository;
    private final TransferApplier applier;
    private final Clock clock;

    @Override
    public ApprovalType type() {
        return ApprovalType.TRANSFER;
    }

    @Override
    public void onApproved(ApprovalOutcome outcome) {
        applier.approved(load(outcome), LocalDate.now(clock));
    }

    @Override
    public void onRejected(ApprovalOutcome outcome) {
        close(outcome, TransferStatus.REJECTED);
    }

    @Override
    public void onWithdrawn(ApprovalOutcome outcome) {
        close(outcome, TransferStatus.WITHDRAWN);
    }

    private void close(ApprovalOutcome outcome, TransferStatus status) {
        EmployeeTransfer transfer = load(outcome);
        transfer.setStatus(status);
        repository.saveAndFlush(transfer);
    }

    private EmployeeTransfer load(ApprovalOutcome outcome) {
        return repository.findById(outcome.refId())
                .orElseThrow(() -> new IllegalStateException("Transfer not found: " + outcome.refId()));
    }
}
