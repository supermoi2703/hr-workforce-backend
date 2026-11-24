package com.hrmworkforce.backend.modules.payroll.service;

import com.hrmworkforce.backend.modules.payroll.entity.PayrollPeriod;
import com.hrmworkforce.backend.modules.payroll.enums.PayrollPeriodStatus;
import com.hrmworkforce.backend.modules.payroll.repository.PayrollPeriodRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.YearMonth;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

/*
 Service public của module payroll cho module khác (KPI mở khóa trong giai đoạn hiệu chỉnh, ot-kpi.md mục 2.4): bảng
 lương của tháng đã từng gửi duyệt chưa. Lần gửi duyệt kết thúc giai đoạn mở khóa KPI, kể cả khi phiếu duyệt bị trả lại.
 Kỳ đã APPROVED / PUBLISHED / CLOSED cũng được coi là đã gửi.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PayrollStageQueryService {

    private static final Set<PayrollPeriodStatus> PAST_APPROVAL = EnumSet.of(PayrollPeriodStatus.APPROVED,
            PayrollPeriodStatus.PUBLISHED, PayrollPeriodStatus.CLOSED);

    private final PayrollPeriodRepository periodRepository;

    public boolean submittedForApproval(YearMonth month) {
        return submittedForApproval(periodRepository.findByPeriodMonth(month.atDay(1)));
    }

    // Giữ khóa chia sẻ tới khi KPI mở khóa xong. Payroll submit giữ khóa ghi trên cùng kỳ.
    @Transactional
    public boolean submittedForApprovalWithLock(YearMonth month) {
        return submittedForApproval(periodRepository.shareLockByPeriodMonth(month.atDay(1)));
    }

    private boolean submittedForApproval(Optional<PayrollPeriod> period) {
        return period.filter(p -> p.getSubmittedAt() != null || p.getApprovalRequestId() != null
                || PAST_APPROVAL.contains(p.getStatus())).isPresent();
    }
}
