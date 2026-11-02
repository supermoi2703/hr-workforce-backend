package com.hrmworkforce.backend.modules.leave.service;

import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.BalanceEntryResponse;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveBalanceResponse;
import com.hrmworkforce.backend.modules.leave.entity.LeaveBalanceEntry;
import com.hrmworkforce.backend.modules.leave.entity.LeaveRequest;
import com.hrmworkforce.backend.modules.leave.enums.BalanceEntryKind;
import com.hrmworkforce.backend.modules.leave.repository.LeaveBalanceEntryRepository;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

/*
 Sổ phép năm dạng bút toán (docs/policies/leave.md mục 2, 5, 6). Số dư của một năm = tổng các bút toán của năm đó.
  - Cộng phép: leave.annual_days / 12 vào ngày đầu mỗi tháng làm việc. Cộng lười: mỗi lần xem số dư hoặc gửi đơn thì
    bù các tháng còn thiếu của năm hiện tại (index unique theo tháng nên gọi nhiều lần không cộng trùng).
  - Tháng vào làm được tính nếu vào làm từ ngày 15 trở về trước (làm ít nhất nửa tháng, theo tinh thần Nghị định
    145/2020 Điều 66). Nghỉ việc thì không cộng các tháng sau tháng nghỉ việc.
  - Chuyển phép tồn sang năm sau và hết hạn 31/3 chưa tự động: HR điều chỉnh tay (ADJUSTMENT).
 */
@Service
@RequiredArgsConstructor
public class LeaveBalanceService {

    static final String ANNUAL_DAYS = "leave.annual_days";
    static final int LAST_HIRE_DAY_COUNTED = 15;

    private static final String INSERT_ACCRUAL = """
            insert into leave_balance_entries (employee_id, leave_year, kind, days, period, note)
            values (?, ?, 'ACCRUAL', ?, ?, ?)
            on conflict (employee_id, period) where kind = 'ACCRUAL' do nothing
            """;

    private final LeaveBalanceEntryRepository entryRepository;
    private final PolicySettings policySettings;
    private final JdbcTemplate jdbcTemplate;

    // Bù các lần cộng phép còn thiếu từ đầu năm (hoặc tháng vào làm) tới tháng của today.
    @Transactional
    public void ensureAccrued(EmployeeSummary employee, LocalDate today) {
        LocalDate first = firstAccrualMonth(employee, today.getYear());
        if (first == null) {
            return;
        }
        LocalDate last = today.withDayOfMonth(1);
        if (employee.terminationDate() != null && employee.terminationDate().withDayOfMonth(1).isBefore(last)) {
            last = employee.terminationDate().withDayOfMonth(1);
        }
        for (LocalDate month = first; !month.isAfter(last); month = month.plusMonths(1)) {
            BigDecimal monthly = BigDecimal.valueOf(policySettings.getInt(ANNUAL_DAYS, employee.officeId(), month))
                    .divide(BigDecimal.valueOf(12), 2, RoundingMode.HALF_UP);
            jdbcTemplate.update(INSERT_ACCRUAL, employee.id(), month.getYear(), monthly, month,
                    "Cộng phép tháng %d/%d".formatted(month.getMonthValue(), month.getYear()));
        }
    }

    // Tháng đầu tiên được cộng phép trong năm; null nếu cả năm không có tháng nào.
    static LocalDate firstAccrualMonth(EmployeeSummary employee, int year) {
        LocalDate hire = employee.hireDate();
        LocalDate january = LocalDate.of(year, 1, 1);
        if (hire == null || hire.getYear() < year) {
            return january;
        }
        if (hire.getYear() > year) {
            return null;
        }
        LocalDate month = hire.withDayOfMonth(1);
        if (hire.getDayOfMonth() > LAST_HIRE_DAY_COUNTED) {
            month = month.plusMonths(1);
        }
        return month.getYear() == year ? month : null;
    }

    @Transactional(readOnly = true)
    public LeaveBalanceResponse balanceOf(EmployeeSummary employee, int year) {
        List<LeaveBalanceEntry> entries = entryRepository.findByEmployeeIdAndLeaveYearOrderByCreatedAtAsc(
                employee.id(), year);
        BigDecimal accrued = BigDecimal.ZERO, used = BigDecimal.ZERO, held = BigDecimal.ZERO;
        for (LeaveBalanceEntry e : entries) {
            switch (e.getKind()) {
                case ACCRUAL, ADJUSTMENT -> accrued = accrued.add(e.getDays());
                case DEDUCT, REFUND -> used = used.subtract(e.getDays());
                case HOLD, RELEASE -> held = held.subtract(e.getDays());
            }
        }
        BigDecimal annual = BigDecimal.valueOf(policySettings.getInt(ANNUAL_DAYS, employee.officeId(),
                LocalDate.of(year, 1, 1)));
        return new LeaveBalanceResponse(year, annual, accrued, used, held, accrued.subtract(used).subtract(held),
                entries.stream().map(BalanceEntryResponse::of).toList());
    }

    // Gửi đơn: tạm giữ số ngày xin nghỉ.
    void hold(LeaveRequest request) {
        add(request, BalanceEntryKind.HOLD, request.getDays().negate(), "Tạm giữ cho đơn chờ duyệt");
    }

    // Đơn bị từ chối / rút: trả phần tạm giữ.
    void release(LeaveRequest request, String note) {
        add(request, BalanceEntryKind.RELEASE, request.getDays(), note);
    }

    // Đơn được duyệt: trả tạm giữ rồi trừ chính thức.
    void deduct(LeaveRequest request) {
        release(request, "Trả tạm giữ khi đơn được duyệt");
        add(request, BalanceEntryKind.DEDUCT, request.getDays().negate(), "Trừ phép khi đơn được duyệt");
    }

    // Đơn đã duyệt được hủy: hoàn số ngày đã trừ.
    void refund(LeaveRequest request) {
        add(request, BalanceEntryKind.REFUND, request.getDays(), "Hoàn phép khi hủy đơn đã duyệt");
    }

    private void add(LeaveRequest request, BalanceEntryKind kind, BigDecimal days, String note) {
        LeaveBalanceEntry entry = new LeaveBalanceEntry();
        entry.setEmployeeId(request.getEmployeeId());
        entry.setLeaveYear(request.getStartDate().getYear());
        entry.setKind(kind);
        entry.setDays(days);
        entry.setRequestId(request.getId());
        entry.setNote(note);
        entryRepository.save(entry);
    }
}
