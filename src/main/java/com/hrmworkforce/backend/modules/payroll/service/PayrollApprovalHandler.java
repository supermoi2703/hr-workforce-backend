package com.hrmworkforce.backend.modules.payroll.service;

import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.spi.ApprovalHandler;
import com.hrmworkforce.backend.modules.approval.spi.ApprovalOutcome;
import com.hrmworkforce.backend.modules.payroll.entity.PayrollPeriod;
import com.hrmworkforce.backend.modules.payroll.repository.PayrollPeriodRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.YearMonth;

/*
 Áp kết quả duyệt PAYROLL_APPROVAL (ref_id = id kỳ lương) vào kỳ. Chạy trong giao dịch của lần duyệt:
  - Duyệt: PayrollPeriodService.approve (CALCULATED -> APPROVED; kiểm payroll:approve và người duyệt khác người gửi).
    Lỗi thì cả quyết định quay lại, đơn vẫn PENDING.
  - Từ chối: kiểm lại quyền duyệt; rút: theo quyền của người gửi. Kỳ vẫn CALCULATED; "đang chờ duyệt" được suy ra từ trạng thái đơn
    (PayrollPeriodRepository.hasPendingApproval), đơn hết PENDING thì kỳ tính lại và gửi lại được.
 */
@Component
@RequiredArgsConstructor
public class PayrollApprovalHandler implements ApprovalHandler {

    private final PayrollPeriodRepository periodRepository;
    private final PayrollPeriodService periodService;

    @Override
    public ApprovalType type() {
        return ApprovalType.PAYROLL_APPROVAL;
    }

    @Override
    public void onApproved(ApprovalOutcome outcome) {
        PayrollPeriod period = periodRepository.findById(outcome.refId())
                .orElseThrow(() -> new IllegalStateException("Payroll period not found: " + outcome.refId()));
        periodService.approve(YearMonth.from(period.getPeriodMonth()));
    }

    @Override
    public void onRejected(ApprovalOutcome outcome) {
        periodService.requireCompanyWide(PayrollPeriodService.APPROVE_PERMISSION);
    }
}
