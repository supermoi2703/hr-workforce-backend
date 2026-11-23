package com.hrmworkforce.backend.modules.payroll.service;

import com.hrmworkforce.backend.modules.payroll.calc.PayrollParams;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/*
 Dựng PayrollParams từ các khóa payroll.* của PolicySettings, theo NGÀY CUỐI KỲ (toàn công ty, không ghi đè theo
 văn phòng). Thiếu khóa hoặc chưa có giá trị hiệu lực vào ngày đó thì ném IllegalStateException nêu rõ ngày và khóa:
 đặc tả yêu cầu "tham số đủ cho tháng" mới tính được, không âm thầm dùng mặc định.
 Trần BHXH/BHYT = bội số x lương cơ sở; trần BHTN = bội số x lương tối thiểu vùng.
 */
@Service
@RequiredArgsConstructor
public class PayrollParamsProvider {

    private static final int BRACKETS = 5;

    private final PolicySettings policySettings;

    public PayrollParams resolve(LocalDate periodEnd) {
        try {
            return build(periodEnd);
        } catch (IllegalStateException e) {
            throw new IllegalStateException(
                    "Payroll parameters are incomplete for the period ending " + periodEnd + ": " + e.getMessage(), e);
        }
    }

    private PayrollParams build(LocalDate date) {
        BigDecimal minWage = decimal("payroll.region_min_wage", date);
        BigDecimal multiple = decimal("payroll.insurance_cap_multiple", date);
        List<PayrollParams.Bracket> brackets = new ArrayList<>();
        for (int i = 1; i <= BRACKETS; i++) {
            BigDecimal upTo = i < BRACKETS ? decimal("payroll.tax_bracket_" + i + "_upto", date) : null;
            brackets.add(new PayrollParams.Bracket(upTo, decimal("payroll.tax_bracket_" + i + "_rate", date)));
        }
        return new PayrollParams(
                decimal("payroll.rate_social", date), decimal("payroll.rate_health", date),
                decimal("payroll.rate_unemployment", date),
                decimal("payroll.base_salary", date).multiply(multiple), minWage.multiply(multiple), minWage,
                decimal("payroll.personal_deduction", date), decimal("payroll.dependent_deduction", date), brackets,
                decimal("payroll.lunch_exempt_cap", date), decimal("payroll.hours_per_day", date),
                decimal("payroll.ot_rate_normal", date), decimal("payroll.ot_rate_weekly_off", date),
                decimal("payroll.ot_rate_holiday", date), decimal("payroll.ot_night_rate_normal", date),
                decimal("payroll.ot_night_rate_weekly_off", date), decimal("payroll.ot_night_rate_holiday", date),
                decimal("payroll.ot_monthly_hour_cap", date),
                decimal("payroll.round_unit", date));
    }

    private BigDecimal decimal(String key, LocalDate date) {
        return policySettings.getDecimal(key, null, date);
    }
}
