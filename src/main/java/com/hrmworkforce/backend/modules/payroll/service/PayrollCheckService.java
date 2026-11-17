package com.hrmworkforce.backend.modules.payroll.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.CheckItem;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.ChecksResponse;
import com.hrmworkforce.backend.modules.payroll.entity.PayrollPeriod;
import com.hrmworkforce.backend.modules.payroll.enums.PayrollPeriodStatus;
import com.hrmworkforce.backend.modules.payroll.repository.PayrollPeriodRepository;
import com.hrmworkforce.backend.modules.payroll.repository.PayslipRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/*
 Hộp kiểm tra trước thao tác (M-L2, phiếu F3): chỉ đọc, không đổi trạng thái, không ghi audit. Quyền payroll:read; chỉ trả
 số đếm, không có tên hay mã người. Mã kiểm:
  - calculate: TIMESHEET_NOT_LOCKED (chặn), OFFICE_REGION_MISSING (chặn, số văn phòng có người có hợp đồng nhưng chưa khai
    vùng lương), INVALID_STATUS (chặn, kỳ không ở LOCKED hoặc CALCULATED), PENDING_APPROVAL (chặn, đang chờ duyệt),
    NO_CONTRACT_WITH_WORK (cảnh báo, người có công hoặc khoản nhập mà không có hợp đồng trong tháng);
  - submit: INVALID_STATUS (chặn, kỳ không ở CALCULATED), PENDING_APPROVAL (chặn), NO_APPROVER (chặn, không còn ai khác
    duyệt), SINGLE_APPROVER (cảnh báo khi có không quá một người khác duyệt), số phiếu theo từng mã cảnh báo của phiếu;
  - publish: INVALID_STATUS (chặn, kỳ không ở APPROVED), RECIPIENTS (thông tin: số người sẽ nhận phiếu).
 Số đếm theo phiếu cắt theo phạm vi dữ liệu của người gọi; NO_CONTRACT_WITH_WORK chỉ có với phạm vi toàn công ty.
 Giả định: INVALID_STATUS, NO_APPROVER và TIMESHEET_NOT_LOCKED ở kỳ đã quá bước này là bổ sung ngoài danh sách phiếu.
 */
@Service
@RequiredArgsConstructor
public class PayrollCheckService {

    static final String READ_PERMISSION = "payroll:read";
    private static final UUID NIL = new UUID(0L, 0L);

    private final PayrollPeriodService periodService;
    private final PayrollPeriodRepository periodRepository;
    private final PayrollSubmissionService submissionService;
    private final PayslipRepository payslipRepository;
    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUserProvider;
    private final JdbcTemplate jdbc;

    @Transactional(readOnly = true)
    public ChecksResponse checks(YearMonth month, String step) {
        String clean = step == null ? "" : step.strip().toLowerCase();
        if (!List.of("calculate", "submit", "publish").contains(clean)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "step must be calculate, submit or publish");
        }
        PayrollPeriod period = periodService.get(month);
        List<CheckItem> blockers = new ArrayList<>();
        List<CheckItem> warnings = new ArrayList<>();
        switch (clean) {
            case "calculate" -> calculate(month, period, blockers, warnings);
            case "submit" -> submit(period, blockers, warnings);
            default -> publish(period, blockers, warnings);
        }
        return new ChecksResponse(clean, blockers, warnings);
    }

    private void calculate(YearMonth month, PayrollPeriod period, List<CheckItem> blockers, List<CheckItem> warnings) {
        PayrollPeriodStatus status = period.getStatus();
        if (!periodService.isTimesheetLocked(month)) {
            blockers.add(new CheckItem("TIMESHEET_NOT_LOCKED", 1, null));
        }
        if (status != PayrollPeriodStatus.LOCKED && status != PayrollPeriodStatus.CALCULATED) {
            blockers.add(new CheckItem("INVALID_STATUS", 1, Map.of("status", status.name())));
        } else if (periodRepository.hasPendingApproval(period.getId())) {
            blockers.add(new CheckItem("PENDING_APPROVAL", 1, null));
        }
        long noRegion = officesWithoutRegion(period.getStartDate(), period.getEndDate());
        if (noRegion > 0) {
            blockers.add(new CheckItem("OFFICE_REGION_MISSING", noRegion, null));
        }
        if (dataScopeService.visibleEmployeeIds(READ_PERMISSION).isEmpty()) {
            long noContract = withWorkButNoContract(period);
            if (noContract > 0) {
                warnings.add(new CheckItem("NO_CONTRACT_WITH_WORK", noContract, null));
            }
        }
    }

    private void submit(PayrollPeriod period, List<CheckItem> blockers, List<CheckItem> warnings) {
        if (period.getStatus() != PayrollPeriodStatus.CALCULATED) {
            blockers.add(new CheckItem("INVALID_STATUS", 1, Map.of("status", period.getStatus().name())));
        } else if (periodRepository.hasPendingApproval(period.getId())) {
            blockers.add(new CheckItem("PENDING_APPROVAL", 1, null));
        }
        Optional<Set<UUID>> visible = dataScopeService.visibleEmployeeIds(READ_PERMISSION);
        boolean all = visible.isEmpty();
        Set<UUID> ids = all || visible.get().isEmpty() ? Set.of(NIL) : visible.get();
        if (all || !visible.get().isEmpty()) {
            payslipRepository.warningCounts(period.getId(), all, ids)
                    .forEach(w -> warnings.add(new CheckItem(w.getCode(), w.getCnt(), null)));
        }
        int others = submissionService.otherApproverCount(currentUserProvider.userId());
        if (others == 0) {
            blockers.add(new CheckItem("NO_APPROVER", 1, null));
        }
        if (others <= 1) {
            warnings.add(new CheckItem("SINGLE_APPROVER", 1, Map.of("approvers", others)));
        }
    }

    private void publish(PayrollPeriod period, List<CheckItem> blockers, List<CheckItem> warnings) {
        if (period.getStatus() != PayrollPeriodStatus.APPROVED) {
            blockers.add(new CheckItem("INVALID_STATUS", 1, Map.of("status", period.getStatus().name())));
            return;
        }
        Optional<Set<UUID>> visible = dataScopeService.visibleEmployeeIds(READ_PERMISSION);
        boolean all = visible.isEmpty();
        Set<UUID> ids = all || visible.get().isEmpty() ? Set.of(NIL) : visible.get();
        long recipients = payslipRepository.countScoped(period.getId(), all, ids);
        warnings.add(new CheckItem("RECIPIENTS", recipients, Map.of("count", recipients)));
    }

    // Văn phòng có người có hợp đồng hiệu lực trong kỳ nhưng chưa khai vùng lương.
    private long officesWithoutRegion(LocalDate start, LocalDate end) {
        Long count = jdbc.queryForObject("""
                select count(distinct e.office_id) from employees e
                join employment_contracts c on c.employee_id = e.id
                join offices o on o.id = e.office_id
                where c.start_date <= ? and (c.end_date is null or c.end_date >= ?) and o.min_wage_region is null
                """, Long.class, end, start);
        return count == null ? 0 : count;
    }

    // Người có công hưởng lương hoặc khoản nhập hiện hành trong kỳ mà không có hợp đồng hiệu lực (bị bỏ qua khi tính).
    private long withWorkButNoContract(PayrollPeriod period) {
        Long count = jdbc.queryForObject("""
                select count(*) from (
                    select employee_id from timesheet_days where work_date between ? and ? and paid_units > 0
                    union
                    select employee_id from payroll_inputs where period_id = ? and is_current = true
                ) x
                where x.employee_id not in (
                    select employee_id from employment_contracts
                    where start_date <= ? and (end_date is null or end_date >= ?))
                """, Long.class, period.getStartDate(), period.getEndDate(), period.getId(), period.getEndDate(),
                period.getStartDate());
        return count == null ? 0 : count;
    }
}
