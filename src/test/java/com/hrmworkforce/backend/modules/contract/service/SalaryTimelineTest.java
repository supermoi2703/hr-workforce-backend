package com.hrmworkforce.backend.modules.contract.service;

import com.hrmworkforce.backend.modules.contract.dto.SalaryPeriod;
import com.hrmworkforce.backend.modules.contract.entity.ContractSalary;
import com.hrmworkforce.backend.modules.contract.entity.EmploymentContract;
import com.hrmworkforce.backend.modules.contract.enums.ContractType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SalaryTimelineTest {

    private static final LocalDate NOV_1 = LocalDate.of(2026, 11, 1);
    private static final LocalDate NOV_30 = LocalDate.of(2026, 11, 30);

    @Test
    void oneRateCoversTheWholeMonth() {
        EmploymentContract contract = contract(LocalDate.of(2026, 1, 1), null);

        List<SalaryPeriod> periods = periods(List.of(contract), rate(contract, "2026-01-01", 10));

        assertThat(summary(periods)).containsExactly("2026-11-01..2026-11-30:10");
    }

    @Test
    void raiseInTheMiddleOfTheMonthMakesTwoPeriods() {
        EmploymentContract contract = contract(LocalDate.of(2026, 1, 1), null);

        List<SalaryPeriod> periods = periods(List.of(contract), rate(contract, "2026-01-01", 10),
                rate(contract, "2026-11-15", 12));

        assertThat(summary(periods)).containsExactly("2026-11-01..2026-11-14:10", "2026-11-15..2026-11-30:12");
    }

    @Test
    void newContractInTheMiddleOfTheMonthMakesTwoPeriods() {
        EmploymentContract probation = contract(LocalDate.of(2026, 9, 10), LocalDate.of(2026, 11, 9));
        EmploymentContract official = contract(LocalDate.of(2026, 11, 10), null);

        List<SalaryPeriod> periods = periods(List.of(official, probation), rate(probation, "2026-09-10", 8),
                rate(official, "2026-11-10", 10));

        assertThat(summary(periods)).containsExactly("2026-11-01..2026-11-09:8", "2026-11-10..2026-11-30:10");
        assertThat(periods.getFirst().terms().contractId()).isEqualTo(probation.getId());
    }

    @Test
    void gapBetweenContractsHasNoPeriod() {
        EmploymentContract first = contract(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 11, 5));
        EmploymentContract second = contract(LocalDate.of(2026, 11, 20), null);

        List<SalaryPeriod> periods = periods(List.of(first, second), rate(first, "2026-01-01", 10),
                rate(second, "2026-11-20", 11));

        assertThat(summary(periods)).containsExactly("2026-11-01..2026-11-05:10", "2026-11-20..2026-11-30:11");
    }

    @Test
    void contractEndingInTheMiddleOfTheMonthCutsThePeriod() {
        EmploymentContract contract = contract(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 11, 20));

        assertThat(summary(periods(List.of(contract), rate(contract, "2026-01-01", 10))))
                .containsExactly("2026-11-01..2026-11-20:10");
    }

    @Test
    void sameDateTheRateCreatedLaterWins() {
        EmploymentContract contract = contract(LocalDate.of(2026, 1, 1), null);
        ContractSalary wrong = rate(contract, "2026-11-01", 99);
        ContractSalary corrected = rate(contract, "2026-11-01", 11);

        List<ContractSalary> inCreationOrder = List.of(rate(contract, "2026-01-01", 10), wrong, corrected);

        assertThat(summary(SalaryTimeline.periods(List.of(contract), inCreationOrder, NOV_1, NOV_30)))
                .containsExactly("2026-11-01..2026-11-30:11");
        assertThat(SalaryTimeline.replacedIds(inCreationOrder)).containsExactly(wrong.getId());
    }

    @Test
    void futureRateDoesNotAffectThePeriodAsked() {
        EmploymentContract contract = contract(LocalDate.of(2026, 1, 1), null);

        assertThat(summary(periods(List.of(contract), rate(contract, "2026-01-01", 10),
                rate(contract, "2026-12-01", 12)))).containsExactly("2026-11-01..2026-11-30:10");
    }

    @Test
    void noContractNoPeriod() {
        assertThat(SalaryTimeline.periods(List.of(), List.of(), NOV_1, NOV_30)).isEmpty();
    }

    private static List<SalaryPeriod> periods(List<EmploymentContract> contracts, ContractSalary... rates) {
        return SalaryTimeline.periods(contracts, List.of(rates), NOV_1, NOV_30);
    }

    private static List<String> summary(List<SalaryPeriod> periods) {
        return periods.stream().map(p -> p.from() + ".." + p.to() + ":" + p.terms().baseSalary()).toList();
    }

    private static EmploymentContract contract(LocalDate start, LocalDate end) {
        EmploymentContract contract = new EmploymentContract();
        contract.setId(UUID.randomUUID());
        contract.setType(ContractType.FIXED_TERM);
        contract.setStartDate(start);
        contract.setEndDate(end);
        return contract;
    }

    private static ContractSalary rate(EmploymentContract contract, String effectiveFrom, long base) {
        ContractSalary salary = new ContractSalary();
        salary.setId(UUID.randomUUID());
        salary.setContractId(contract.getId());
        salary.setEffectiveFrom(LocalDate.parse(effectiveFrom));
        salary.setBaseSalary(BigDecimal.valueOf(base));
        salary.setLunchAllowance(BigDecimal.ZERO);
        salary.setOtherAllowance(BigDecimal.ZERO);
        salary.setInsuranceSalary(BigDecimal.valueOf(base));
        return salary;
    }
}
