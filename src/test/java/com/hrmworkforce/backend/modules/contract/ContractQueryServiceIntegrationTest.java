package com.hrmworkforce.backend.modules.contract;

import com.hrmworkforce.backend.common.time.BusinessTime;
import com.hrmworkforce.backend.modules.contract.dto.ContractDtos.CreateContractRequest;
import com.hrmworkforce.backend.modules.contract.dto.ContractDtos.SalaryAmounts;
import com.hrmworkforce.backend.modules.contract.dto.ContractDtos.SalaryRequest;
import com.hrmworkforce.backend.modules.contract.dto.ContractSummary;
import com.hrmworkforce.backend.modules.contract.dto.SalaryPeriod;
import com.hrmworkforce.backend.modules.contract.enums.ContractType;
import com.hrmworkforce.backend.modules.contract.service.ContractAdminService;
import com.hrmworkforce.backend.modules.contract.service.ContractQueryService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** ContractQueryService trên DB thật: mức lương theo ngày, chia đoạn, theo lô. Chi tiết tính đoạn ở SalaryTimelineTest. */
@Transactional
class ContractQueryServiceIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ContractAdminService contractService;
    @Autowired
    private ContractQueryService queryService;
    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private RolePermissionService rolePermissionService;

    private final LocalDate today = LocalDate.now(BusinessTime.ZONE);
    private UUID an;
    private UUID binh;
    private UUID noContract;
    private UUID anContract;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        UUID office = UUID.randomUUID();
        people.login(people.person("cq.hr@test.com", RoleCodes.HR, office));
        an = people.person("cq.an@test.com", RoleCodes.EMPLOYEE, office).getEmployeeId();
        binh = people.person("cq.binh@test.com", RoleCodes.EMPLOYEE, office).getEmployeeId();
        noContract = people.person("cq.none@test.com", RoleCodes.EMPLOYEE, office).getEmployeeId();
        anContract = contractService.create(new CreateContractRequest(an, "CQ-1", ContractType.FIXED_TERM,
                today.minusDays(40), today.plusDays(10), new SalaryAmounts(BigDecimal.valueOf(20_000_000),
                BigDecimal.valueOf(1_200_000), BigDecimal.valueOf(500_000), BigDecimal.valueOf(18_000_000))))
                .contract().id();
        contractService.addSalary(anContract, new SalaryRequest(today.plusDays(5),
                new SalaryAmounts(BigDecimal.valueOf(25_000_000), null, null, null), null));
        contractService.create(new CreateContractRequest(binh, "CQ-2", ContractType.INDEFINITE, today.minusDays(40),
                null, new SalaryAmounts(BigDecimal.valueOf(30_000_000), null, null, null)));
    }

    @AfterEach
    void tearDown() {
        people.logout();
        rolePermissionService.evictAll();
    }

    @Test
    void salaryOnReturnsTheTermsOfThatDay() {
        var terms = queryService.salaryOn(an, today).orElseThrow();

        assertThat(terms.baseSalary()).isEqualByComparingTo("20000000");
        assertThat(terms.lunchAllowance()).isEqualByComparingTo("1200000");
        assertThat(terms.otherAllowance()).isEqualByComparingTo("500000");
        assertThat(terms.insuranceSalary()).isEqualByComparingTo("18000000");
        assertThat(terms.contractId()).isEqualTo(anContract);
        assertThat(terms.contractType()).isEqualTo(ContractType.FIXED_TERM);
        assertThat(queryService.salaryOn(an, today.minusDays(41))).isEmpty();
        assertThat(queryService.salaryOn(an, today.plusDays(11))).isEmpty(); // hợp đồng đã hết
        assertThat(queryService.salaryOn(noContract, today)).isEmpty();
    }

    @Test
    void salaryPeriodsSplitAtTheRaise() {
        List<SalaryPeriod> periods = queryService.salaryPeriods(an, today, today.plusDays(20));

        assertThat(periods).extracting(SalaryPeriod::from, SalaryPeriod::to).containsExactly(
                org.assertj.core.groups.Tuple.tuple(today, today.plusDays(4)),
                org.assertj.core.groups.Tuple.tuple(today.plusDays(5), today.plusDays(10)));
    }

    @Test
    void salaryPeriodsOfManyEmployeesIncludesPeopleWithoutAContract() {
        Map<UUID, List<SalaryPeriod>> periods = queryService.salaryPeriodsOf(List.of(an, binh, noContract), today,
                today.plusDays(20));

        assertThat(periods.get(an)).hasSize(2);
        assertThat(periods.get(binh)).hasSize(1);
        assertThat(periods.get(noContract)).isEmpty();
        assertThat(queryService.salaryPeriodsOf(List.of(), today, today)).isEmpty();
    }

    @Test
    void contractOnAndExpiringHaveNoAmounts() {
        assertThat(queryService.contractOn(binh, today)).map(ContractSummary::contractNumber).contains("CQ-2");
        assertThat(queryService.contractOn(noContract, today)).isEmpty();
        assertThat(queryService.expiringBetween(today, today.plusDays(30))).extracting(ContractSummary::id)
                .contains(anContract);
    }
}
