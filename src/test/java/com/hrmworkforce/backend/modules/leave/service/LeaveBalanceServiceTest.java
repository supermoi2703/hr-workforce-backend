package com.hrmworkforce.backend.modules.leave.service;

import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeLevel;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.enums.EmploymentType;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Tháng đầu tiên được cộng phép trong năm (leave.md mục 2): vào làm từ ngày 15 trở về trước thì tháng đó được tính.
class LeaveBalanceServiceTest {

    @Test
    void hiredBeforeTheYearAccruesFromJanuary() {
        assertThat(LeaveBalanceService.firstAccrualMonth(hiredOn(LocalDate.of(2024, 6, 20)), 2026))
                .isEqualTo(LocalDate.of(2026, 1, 1));
    }

    @Test
    void hireMonthCountsUpToTheFifteenth() {
        assertThat(LeaveBalanceService.firstAccrualMonth(hiredOn(LocalDate.of(2026, 3, 15)), 2026))
                .isEqualTo(LocalDate.of(2026, 3, 1));
        assertThat(LeaveBalanceService.firstAccrualMonth(hiredOn(LocalDate.of(2026, 3, 16)), 2026))
                .isEqualTo(LocalDate.of(2026, 4, 1));
    }

    @Test
    void lateDecemberHireOrFutureHireAccruesNothingThisYear() {
        assertThat(LeaveBalanceService.firstAccrualMonth(hiredOn(LocalDate.of(2026, 12, 20)), 2026)).isNull();
        assertThat(LeaveBalanceService.firstAccrualMonth(hiredOn(LocalDate.of(2027, 1, 5)), 2026)).isNull();
    }

    private static EmployeeSummary hiredOn(LocalDate hireDate) {
        return new EmployeeSummary(UUID.randomUUID(), "E001", "An", "an@test.com", null, null, null, null,
                EmployeeLevel.JUNIOR, EmploymentType.FULL_TIME, EmployeeStatus.ACTIVE, hireDate, null);
    }
}
