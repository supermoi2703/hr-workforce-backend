package com.hrmworkforce.backend.modules.contract;

import com.hrmworkforce.backend.common.time.BusinessTime;
import com.hrmworkforce.backend.modules.contract.dto.ContractDtos.CreateContractRequest;
import com.hrmworkforce.backend.modules.contract.dto.ContractDtos.EndContractRequest;
import com.hrmworkforce.backend.modules.contract.dto.ContractDtos.SalaryAmounts;
import com.hrmworkforce.backend.modules.contract.dto.ContractDtos.SalaryRequest;
import com.hrmworkforce.backend.modules.contract.enums.ContractType;
import com.hrmworkforce.backend.modules.contract.service.ContractAdminService;
import com.hrmworkforce.backend.modules.contract.service.ContractQueryService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import jakarta.persistence.EntityManager;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Lịch sử lương (1.5): mức đã hiệu lực bất biến, sửa nhầm bằng mức mới cùng ngày, audit không có số tiền. */
@Transactional
class ContractSalaryIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ContractAdminService contractService;
    @Autowired
    private ContractQueryService contractQueryService;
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
    private UUID contractId;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        UUID office = UUID.randomUUID();
        User hr = people.person("cs.hr@test.com", RoleCodes.HR, office);
        an = people.person("cs.an@test.com", RoleCodes.EMPLOYEE, office).getEmployeeId();
        people.login(hr);
        contractId = contractService.create(new CreateContractRequest(an, "CS-1", ContractType.INDEFINITE,
                today.minusDays(30), null, amounts(20_111_000))).contract().id();
    }

    @AfterEach
    void tearDown() {
        people.logout();
        rolePermissionService.evictAll();
    }

    @Test
    void futureRaiseDoesNotChangeTodaysSalary() {
        contractService.addSalary(contractId, new SalaryRequest(today.plusDays(10), amounts(25_222_000), null));

        assertThat(baseOn(today)).isEqualTo(20_111_000);
        assertThat(baseOn(today.plusDays(10))).isEqualTo(25_222_000);
    }

    @Test
    void salaryAlreadyInEffectCannotBeChangedOrDeleted() {
        UUID first = salaryId(today.minusDays(30));
        UUID future = contractService.addSalary(contractId,
                new SalaryRequest(today.plusDays(10), amounts(25_000_000), null)).salaries().getFirst().id();

        assertCode(ErrorCode.CONTRACT_SALARY_LOCKED, () -> contractService.updateSalary(contractId, first,
                new SalaryRequest(today.plusDays(1), amounts(1), null)));
        assertCode(ErrorCode.CONTRACT_SALARY_LOCKED, () -> contractService.deleteSalary(contractId, first));

        contractService.updateSalary(contractId, future, new SalaryRequest(today.plusDays(20), amounts(26_000_000), null));
        assertThat(baseOn(today.plusDays(10))).isEqualTo(20_111_000);
        assertThat(baseOn(today.plusDays(20))).isEqualTo(26_000_000);
        contractService.deleteSalary(contractId, future);
        assertThat(baseOn(today.plusDays(20))).isEqualTo(20_111_000);
    }

    @Test
    void backdatedSalaryNeedsAReason() {
        assertThatThrownBy(() -> contractService.addSalary(contractId,
                new SalaryRequest(today.minusDays(5), amounts(21_000_000), " ")))
                .isInstanceOf(BusinessException.class);

        contractService.addSalary(contractId, new SalaryRequest(today.minusDays(5), amounts(21_000_000), "Tăng hồi tố"));
        assertThat(baseOn(today.minusDays(6))).isEqualTo(20_111_000);
        assertThat(baseOn(today)).isEqualTo(21_000_000);
    }

    @Test
    void mistypedSalaryIsCorrectedWithANewOneOnTheSameDate() {
        var detail = contractService.addSalary(contractId,
                new SalaryRequest(today.minusDays(30), amounts(22_000_000), "Nhập sai số"));

        assertThat(baseOn(today)).isEqualTo(22_000_000);
        assertThat(detail.salaries()).hasSize(2);
        assertThat(detail.salaries()).filteredOn(s -> s.replaced()).singleElement()
                .satisfies(s -> assertThat(s.baseSalary()).isEqualByComparingTo("20111000"));
    }

    @Test
    void upcomingContractChangesItsFirstSalaryOnlyThroughTheContract() {
        LocalDate start = today.plusDays(10);
        contractService.end(contractId, new EndContractRequest(today, "Chuyển loại",
                contractService.get(contractId).version()));
        UUID next = contractService.create(new CreateContractRequest(an, "CS-2", ContractType.INDEFINITE, start, null,
                amounts(30_000_000))).contract().id();

        assertCode(ErrorCode.CONTRACT_SALARY_LOCKED, () -> contractService.addSalary(next,
                new SalaryRequest(start, amounts(31_000_000), null)));

        contractService.addSalary(next, new SalaryRequest(start.plusDays(1), amounts(31_000_000), null));
        assertThat(baseOn(start)).isEqualTo(30_000_000);
    }

    @Test
    void effectiveDateMustBeInsideTheContract() {
        assertCode(ErrorCode.CONTRACT_SALARY_OUT_OF_RANGE, () -> contractService.addSalary(contractId,
                new SalaryRequest(today.minusDays(31), amounts(21_000_000), "Sai ngày")));
    }

    @Test
    void auditHasNoAmounts() {
        contractService.addSalary(contractId, new SalaryRequest(today.plusDays(10), amounts(25_222_000), null));
        entityManager.flush();

        String audit = jdbcTemplate.queryForObject("""
                select string_agg(action || ' ' || metadata::text, ' ') from audit_logs where target_id = ?
                """, String.class, contractId.toString());
        assertThat(audit).contains("CONTRACT_CREATED", "CONTRACT_SALARY_ADDED", today.plusDays(10).toString())
                .doesNotContain("20111000", "25222000");
    }

    private long baseOn(LocalDate date) {
        return contractQueryService.salaryOn(an, date).orElseThrow().baseSalary().longValueExact();
    }

    private UUID salaryId(LocalDate effectiveFrom) {
        return jdbcTemplate.queryForObject(
                "select id from contract_salaries where contract_id = ? and effective_from = ?", UUID.class, contractId,
                effectiveFrom);
    }

    private static SalaryAmounts amounts(long base) {
        return new SalaryAmounts(BigDecimal.valueOf(base), null, null, null);
    }

    private static void assertCode(ErrorCode code, ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode()).isEqualTo(code);
    }
}
