package com.hrmworkforce.backend.modules.payroll.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApprovalSummary;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.service.ApprovalService;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.organization.dto.response.OrgUnitRefResponse;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.ApprovalSummaryResponse;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.ApprovalTotals;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.InputSummary;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.OfficeSummary;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.WarningSummary;
import com.hrmworkforce.backend.modules.payroll.entity.PayrollPeriod;
import com.hrmworkforce.backend.modules.payroll.repository.PayrollInputRepository;
import com.hrmworkforce.backend.modules.payroll.repository.PayrollPeriodRepository;
import com.hrmworkforce.backend.modules.payroll.repository.PayslipRepository;
import com.hrmworkforce.backend.modules.user.service.UserDirectoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/*
 Trang người duyệt (M-L5, phiếu F4). Cần payroll:approve hoặc payroll:manage và phạm vi dữ liệu toàn công ty của quyền đó
 (người chỉ có phạm vi văn phòng: 403). Mọi tổng lấy bằng truy vấn group by trên payslips và payroll_inputs, không tải phiếu.
 Kỳ trước (tháng liền trước) chỉ dùng khi có phiếu, không thì prevTotals và prevNet là null. note lấy từ đơn duyệt
 gần nhất của kỳ qua ApprovalService. canDecide: người gọi có payroll:approve, khác người gửi, đơn đang PENDING.
 Ghi audit khi xem tổng hợp, chỉ lưu tháng và loại màn hình.
 */
@Service
@RequiredArgsConstructor
public class PayrollApprovalSummaryService {

    static final String APPROVE_PERMISSION = "payroll:approve";
    static final String MANAGE_PERMISSION = "payroll:manage";
    private static final UUID NIL = new UUID(0L, 0L);

    private final PayrollPeriodRepository periodRepository;
    private final PayslipRepository payslipRepository;
    private final PayrollInputRepository inputRepository;
    private final ApprovalService approvalService;
    private final OrgQueryService orgQueryService;
    private final UserDirectoryService userDirectoryService;
    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUserProvider;
    private final PayrollQueryService queryService;

    @Transactional
    public ApprovalSummaryResponse summary(YearMonth month) {
        AuthenticatedUser me = currentUserProvider.require();
        boolean canApprove = currentUserProvider.hasPermission(APPROVE_PERMISSION);
        if (!canApprove && !currentUserProvider.hasPermission(MANAGE_PERMISSION)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        if (dataScopeService.visibleEmployeeIds(canApprove ? APPROVE_PERMISSION : MANAGE_PERMISSION).isPresent()) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        PayrollPeriod period = periodRepository.findByPeriodMonth(month.atDay(1))
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYROLL_PERIOD_NOT_FOUND));

        ApprovalTotals totals = totalsOf(period.getId());
        Optional<PayrollPeriod> previous = periodRepository.findByPeriodMonth(month.minusMonths(1).atDay(1));
        ApprovalTotals prevTotals = previous.map(p -> totalsOf(p.getId())).filter(t -> t.employees() > 0)
                .orElse(null);

        Map<UUID, BigDecimal> prevNetByOffice = new HashMap<>();
        if (prevTotals != null) {
            payslipRepository.officeTotals(previous.get().getId())
                    .forEach(o -> prevNetByOffice.put(o.getOffice(), o.getNet()));
        }
        var offices = payslipRepository.officeTotals(period.getId());
        Map<UUID, OrgUnitRefResponse> refs = orgQueryService.officeRefs(offices.stream()
                .map(PayslipRepository.OfficeTotals::getOffice).filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet()));
        List<OfficeSummary> byOffice = offices.stream().map(o -> new OfficeSummary(o.getOffice(),
                o.getOffice() == null || refs.get(o.getOffice()) == null ? null : refs.get(o.getOffice()).name(),
                o.getEmployees(), o.getNet(), prevTotals == null ? null : prevNetByOffice.get(o.getOffice())))
                .sorted(java.util.Comparator.comparing(OfficeSummary::officeName,
                        java.util.Comparator.nullsLast(String::compareToIgnoreCase)))
                .toList();

        List<WarningSummary> warnings = payslipRepository.warningCounts(period.getId(), true, NIL, true, Set.of(NIL)).stream()
                .map(w -> new WarningSummary(w.getCode(), w.getCnt())).toList();
        List<InputSummary> inputs = inputRepository.summaryByCode(period.getId()).stream()
                .map(i -> new InputSummary(i.getCode(), i.getLines(), i.getAmount())).toList();

        UUID submittedBy = period.getSubmittedBy();
        String submittedByName = submittedBy == null ? null
                : userDirectoryService.displayNames(Set.of(submittedBy)).get(submittedBy);
        Optional<ApprovalSummary> request = period.getApprovalRequestId() == null ? Optional.empty()
                : approvalService.findActiveOrLatest(ApprovalType.PAYROLL_APPROVAL, period.getId());
        String note = request.map(ApprovalSummary::summary).filter(n -> !n.isBlank()).orElse(null);
        boolean pending = request.map(r -> r.status() == ApprovalStatus.PENDING).orElse(false);
        boolean canDecide = canApprove && pending && submittedBy != null && !submittedBy.equals(me.userId());

        queryService.auditSheetView(month, "approval-summary", null);
        return new ApprovalSummaryResponse(month.toString(), period.getStatus(), totals, prevTotals, byOffice,
                warnings, inputs, submittedBy, submittedByName, period.getSubmittedAt(), note,
                period.getApprovalRequestId(), canDecide);
    }

    private ApprovalTotals totalsOf(UUID periodId) {
        var t = payslipRepository.sheetTotals(periodId, true, NIL, true, Set.of(NIL), "ALL", true, "");
        return new ApprovalTotals(t.getLines(), t.getGross(), t.getSi(), t.getPit(), t.getNet());
    }
}
