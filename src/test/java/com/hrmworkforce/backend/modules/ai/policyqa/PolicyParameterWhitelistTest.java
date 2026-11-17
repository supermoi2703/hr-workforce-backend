package com.hrmworkforce.backend.modules.ai.policyqa;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Danh sách trắng chỉ gồm quy định nhân viên được biết; tham số kỹ thuật, bảo mật, chống gian lận không được lọt vào. */
class PolicyParameterWhitelistTest {

    @Test
    void securityAndOperationalParametersAreNeverAllowed() {
        List<String> forbidden = List.of(
                "face.match_high", "face.match_low", "face.match_margin", "face.enroll_min_similarity",
                "attendance.duplicate_punch_window", "attendance.period_lock_batch_size",
                "attendance.period_lock_claim_timeout_minutes", "attendance.paid_units_rounding_mode",
                "attendance.paid_units_rounding_step", "contract.expiry_warning_days",
                "project.allocation_max_percent", "payroll.kpi_cap", "payroll.kpi_min_threshold",
                "payroll.round_unit", "payroll.employer_insurance_rate", "payroll.union_fee_rate");

        assertThat(forbidden).noneMatch(PolicyParameterWhitelist::allows);
    }

    @Test
    void everyAllowedKeyFollowsTheModuleKeyFormatAndNothingTechnicalSlipsIn() {
        assertThat(PolicyParameterWhitelist.keys())
                .allMatch(key -> key.matches("^[a-z][a-z0-9_]*\\.[a-z][a-z0-9_.]*$"))
                .noneMatch(key -> key.startsWith("face.") || key.startsWith("contract.") || key.startsWith("project."));
    }

    @Test
    void theEverydayEmployeeRulesAreAllowed() {
        assertThat(List.of("leave.annual_days", "remote.max_personal_days_per_week", "remote.allow_probation",
                "approval.leave_hr_step_min_days", "payroll.rate_social", "schedule.start_earliest"))
                .allMatch(PolicyParameterWhitelist::allows);
    }
}
