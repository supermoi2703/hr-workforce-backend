package com.hrmworkforce.backend.modules.payroll.service;

import com.hrmworkforce.backend.modules.payroll.calc.PayrollParams;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/*
 Kịch bản rút từ docs/policies/payroll-formula.md mục 4 và đặc tả lương v1 (tham số resolve theo ngày cuối kỳ,
 tham số đủ cho tháng mới tính được). Dữ liệu thêm trong transaction của test, rollback sau test.
 */
@Transactional
class PayrollParamsProviderIntegrationTest extends AbstractIntegrationTest {

    private static final LocalDate OCT_31 = LocalDate.of(2026, 10, 31);
    private static final LocalDate DEC_1 = LocalDate.of(2026, 12, 1);

    @Autowired
    private PayrollParamsProvider provider;
    @Autowired
    private PolicySettings policySettings;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    @AfterEach
    void evictCache() {
        policySettings.evict();
    }

    @Test
    void seededValuesMatchTheSpecDefaults() {
        PayrollParams resolved = provider.resolve(OCT_31);

        assertThat(resolved).usingRecursiveComparison()
                .withComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .isEqualTo(PayrollParams.defaults());
    }

    @Test
    void newValueAppliesOnlyFromItsEffectiveDate() {
        jdbcTemplate.update("INSERT INTO policy_values (policy_key, office_id, value, valid_from) "
                + "VALUES ('payroll.personal_deduction', NULL, '17000000', ?)", DEC_1);
        policySettings.evict();

        assertThat(provider.resolve(DEC_1.minusDays(1)).personalDeduction())
                .isEqualByComparingTo("15500000");
        assertThat(provider.resolve(DEC_1).personalDeduction()).isEqualByComparingTo("17000000");
    }

    @Test
    void newBaseSalaryChangesTheSocialHealthCapFromItsDate() {
        jdbcTemplate.update("INSERT INTO policy_values (policy_key, office_id, value, valid_from) "
                + "VALUES ('payroll.base_salary', NULL, '2600000', ?)", DEC_1);
        policySettings.evict();

        assertThat(provider.resolve(OCT_31).socialHealthCap()).isEqualByComparingTo("50600000");
        assertThat(provider.resolve(DEC_1).socialHealthCap()).isEqualByComparingTo("52000000");
        assertThat(provider.resolve(DEC_1).unemploymentCap()).isEqualByComparingTo("106200000");
    }

    @Test
    void periodBeforeAnyEffectiveDateFailsClearly() {
        // lương cơ sở và hạn mức ăn trưa chỉ có hiệu lực từ 01/07/2026
        assertThatThrownBy(() -> provider.resolve(LocalDate.of(2026, 6, 30)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("2026-06-30")
                .hasMessageContaining("payroll.");
    }

    @Test
    void missingKeyFailsInsteadOfFallingBackToDefaults() {
        jdbcTemplate.update("DELETE FROM policy_values WHERE policy_key = 'payroll.tax_bracket_3_upto'");
        policySettings.evict();

        assertThatThrownBy(() -> provider.resolve(OCT_31))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("payroll.tax_bracket_3_upto");
    }

    @Test
    void noPayrollKeyAllowsOfficeOverride() {
        Integer overridable = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM policy_definitions WHERE key LIKE 'payroll.%' AND office_overridable",
                Integer.class);

        assertThat(overridable).isZero();
    }
}
