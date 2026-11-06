package com.hrmworkforce.backend.modules.contract;

import com.hrmworkforce.backend.common.time.BusinessTime;
import com.hrmworkforce.backend.modules.contract.dto.ContractDtos.CreateContractRequest;
import com.hrmworkforce.backend.modules.contract.dto.ContractDtos.SalaryAmounts;
import com.hrmworkforce.backend.modules.contract.dto.ContractDtos.SalaryRequest;
import com.hrmworkforce.backend.modules.contract.enums.ContractType;
import com.hrmworkforce.backend.modules.contract.service.ContractAdminService;
import com.hrmworkforce.backend.modules.contract.service.ContractEffectiveJob;
import com.hrmworkforce.backend.modules.contract.service.ContractQueryService;
import com.hrmworkforce.backend.modules.employee.dto.request.EmployeeStatusRequest;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.service.EmployeeAdminService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Hợp đồng và hồ sơ đi cùng nhau: nghỉ việc đóng hợp đồng, hợp đồng có hiệu lực đổi employment_type (kể cả qua job). */
@Transactional
class ContractEmployeeSyncIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ContractAdminService contractService;
    @Autowired
    private ContractQueryService queryService;
    @Autowired
    private ContractEffectiveJob job;
    @Autowired
    private EmployeeAdminService employeeService;
    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private EntityManager entityManager;

    private final LocalDate today = LocalDate.now(BusinessTime.ZONE);
    private UUID an;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        UUID office = UUID.randomUUID();
        people.login(people.person("cy.hr@test.com", RoleCodes.HR, office));
        an = people.person("cy.an@test.com", RoleCodes.EMPLOYEE, office).getEmployeeId();
    }

    @AfterEach
    void tearDown() {
        people.logout();
        rolePermissionService.evictAll();
    }

    @Test
    void terminationEndsTheContractAndDropsWhatComesAfter() {
        UUID current = create("CY-1", ContractType.FIXED_TERM, today.minusDays(30), today.plusDays(30));
        contractService.addSalary(current, new SalaryRequest(today.plusDays(20), amounts(30_000_000), null));
        UUID next = create("CY-2", ContractType.INDEFINITE, today.plusDays(31), null);

        employeeService.changeStatus(an, new EmployeeStatusRequest(EmployeeStatus.TERMINATED, today.plusDays(10), null,
                version()));

        assertThat(jdbcTemplate.queryForObject("select end_date from employment_contracts where id = ?",
                java.sql.Date.class, current).toLocalDate()).isEqualTo(today.plusDays(10));
        assertThat(jdbcTemplate.queryForObject("select count(*) from contract_salaries where contract_id = ?",
                Integer.class, current)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("select count(*) from employment_contracts where id = ?",
                Integer.class, next)).isZero();
        assertThat(queryService.salaryOn(an, today.plusDays(10))).isPresent();
        assertThat(queryService.salaryOn(an, today.plusDays(11))).isEmpty();
    }

    @Test
    void contractInEffectSetsTheEmploymentType() {
        create("CY-1", ContractType.PROBATION, today, today.plusDays(60));

        assertThat(employmentType()).isEqualTo("PROBATION");
    }

    @Test
    void upcomingContractChangesTheEmploymentTypeWhenTheJobReachesIt() {
        UUID id = create("CY-1", ContractType.INTERNSHIP, today.plusDays(5), today.plusDays(60));
        assertThat(employmentType()).isEqualTo("FULL_TIME");
        assertThat(job.run()).isZero();

        jdbcTemplate.update("update employment_contracts set start_date = ?, end_date = ? where id = ?",
                today, today.plusDays(60), id); // giả lập đã tới ngày
        entityManager.clear();
        assertThat(job.run()).isEqualTo(1);
        entityManager.flush();
        entityManager.clear();

        assertThat(employmentType()).isEqualTo("INTERN");
        assertThat(job.run()).isZero(); // chạy lại không làm gì
    }

    private UUID create(String number, ContractType type, LocalDate start, LocalDate end) {
        return contractService.create(new CreateContractRequest(an, number, type, start, end, amounts(20_000_000)))
                .contract().id();
    }

    private static SalaryAmounts amounts(long base) {
        return new SalaryAmounts(BigDecimal.valueOf(base), null, null, null);
    }

    private long version() {
        entityManager.flush();
        return jdbcTemplate.queryForObject("select version from employees where id = ?", Long.class, an);
    }

    private String employmentType() {
        entityManager.flush();
        return jdbcTemplate.queryForObject("select employment_type from employees where id = ?", String.class, an);
    }
}
