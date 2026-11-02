package com.hrmworkforce.backend.modules.leave.service;

import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.spi.ApprovalHandler;
import com.hrmworkforce.backend.modules.approval.spi.ApprovalOutcome;
import com.hrmworkforce.backend.modules.leave.entity.LeaveRequest;
import com.hrmworkforce.backend.modules.leave.enums.LeaveRequestStatus;
import com.hrmworkforce.backend.modules.leave.event.LeaveDaysChangedEvent;
import com.hrmworkforce.backend.modules.leave.repository.LeaveRequestRepository;
import com.hrmworkforce.backend.modules.leave.repository.LeaveTypeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/*
 Áp kết quả yêu cầu hủy đơn nghỉ đã duyệt (leave.md mục 6). Duyệt: đơn thành CANCELLED, hoàn phép đã trừ, bảng công
 tính lại. Từ chối / rút: đơn vẫn là đơn đã duyệt, chỉ ghi lại trạng thái của yêu cầu hủy.
 Chưa có khóa kỳ công (2.6): khi có, hủy đơn của tháng đã chốt thì chênh lệch chuyển sang kỳ lương sau.
 */
@Component
@RequiredArgsConstructor
public class LeaveCancelApprovalHandler implements ApprovalHandler {

    private final LeaveRequestRepository requestRepository;
    private final LeaveTypeRepository typeRepository;
    private final LeaveBalanceService balanceService;
    private final ApplicationEventPublisher eventPublisher;

    @Override
    public ApprovalType type() {
        return ApprovalType.LEAVE_CANCEL;
    }

    @Override
    public void onApproved(ApprovalOutcome outcome) {
        LeaveRequest request = LeaveApprovalHandler.load(requestRepository, outcome);
        if (typeRepository.findById(request.getLeaveTypeCode()).orElseThrow().isDeductsBalance()) {
            balanceService.refund(request);
        }
        request.setStatus(LeaveRequestStatus.CANCELLED);
        request.setCancelStatus(ApprovalStatus.APPROVED);
        eventPublisher.publishEvent(new LeaveDaysChangedEvent(request.getEmployeeId(), request.getStartDate(),
                request.getEndDate()));
    }

    @Override
    public void onRejected(ApprovalOutcome outcome) {
        LeaveApprovalHandler.load(requestRepository, outcome).setCancelStatus(ApprovalStatus.REJECTED);
    }

    @Override
    public void onWithdrawn(ApprovalOutcome outcome) {
        LeaveApprovalHandler.load(requestRepository, outcome).setCancelStatus(ApprovalStatus.WITHDRAWN);
    }
}
