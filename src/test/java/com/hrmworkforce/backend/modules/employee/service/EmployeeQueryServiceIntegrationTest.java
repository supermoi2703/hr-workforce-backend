package com.hrmworkforce.backend.modules.employee.service;

import com.hrmworkforce.backend.modules.employee.dto.EmployeeSearchCriteria;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.entity.Employee;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.repository.EmployeeRepository;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Transactional
class EmployeeQueryServiceIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private EmployeeQueryService queryService;
    @Autowired
    private TestEmployeeFactory employees;
    @Autowired
    private EmployeeRepository employeeRepository;
    @PersistenceContext
    private EntityManager entityManager;

    @Test
    void employeeCodeGeneratedByDatabaseIsReadBackAfterSave() {
        Employee saved = employees.create("eq.code@test.com");

        assertThat(saved.getEmployeeCode()).matches("NV\\d{5,}");
        assertThat(queryService.findById(saved.getId()))
                .get().extracting(EmployeeSummary::employeeCode).isEqualTo(saved.getEmployeeCode());
    }

    @Test
    void employeeCodeCannotBeChangedFromCode() {
        Employee saved = employees.create("eq.immutable@test.com");
        String code = saved.getEmployeeCode();

        saved.setEmployeeCode("HACKED");
        saved.setFullName("Renamed");
        employeeRepository.saveAndFlush(saved);
        entityManager.clear(); // đọc lại từ DB, không lấy bản trong bộ nhớ

        EmployeeSummary reloaded = queryService.findById(saved.getId()).orElseThrow();
        assertThat(reloaded.fullName()).isEqualTo("Renamed");
        assertThat(reloaded.employeeCode()).isEqualTo(code);
    }

    @Test
    void findByIdsSkipsUnknownIds() {
        Employee a = employees.create("eq.a@test.com");
        Employee b = employees.create("eq.b@test.com");

        assertThat(queryService.findByIds(List.of(a.getId(), b.getId(), UUID.randomUUID())))
                .extracting(EmployeeSummary::id).containsExactlyInAnyOrder(a.getId(), b.getId());
        assertThat(queryService.findByIds(List.of())).isEmpty();
    }

    @Test
    void searchFiltersByOrganizationStatusAndKeyword() {
        UUID officeId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        Employee inTeam = employees.create("eq.team1@test.com", teamId, officeId);
        employees.create("eq.team2@test.com", teamId, officeId);
        Employee otherOffice = employees.create("eq.other@test.com");
        otherOffice.setStatus(EmployeeStatus.TERMINATED);
        otherOffice.setFullName("Zed Unique Person");
        employeeRepository.saveAndFlush(otherOffice);

        assertThat(search(new EmployeeSearchCriteria(officeId, null, null, null, null))).hasSize(2);
        assertThat(search(new EmployeeSearchCriteria(null, null, teamId, null, null))).hasSize(2);
        assertThat(search(new EmployeeSearchCriteria(null, null, null, EmployeeStatus.TERMINATED, "zed unique")))
                .extracting(EmployeeSummary::id).containsExactly(otherOffice.getId());
        assertThat(search(new EmployeeSearchCriteria(null, null, null, null, inTeam.getEmployeeCode())))
                .extracting(EmployeeSummary::id).containsExactly(inTeam.getId());
    }

    @Test
    void idsInTeamAndOffice() {
        UUID officeId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        Employee a = employees.create("eq.ids1@test.com", teamId, officeId);
        Employee b = employees.create("eq.ids2@test.com", null, officeId);

        assertThat(queryService.idsInTeam(teamId)).containsExactly(a.getId());
        assertThat(queryService.idsInOffice(officeId)).containsExactlyInAnyOrder(a.getId(), b.getId());
        assertThat(queryService.idsInTeam(null)).isEmpty();
        assertThat(queryService.exists(a.getId())).isTrue();
        assertThat(queryService.exists(UUID.randomUUID())).isFalse();
    }

    @Test
    void summaryDoesNotExposePersonalInformation() {
        assertThat(Arrays.stream(EmployeeSummary.class.getRecordComponents()).map(c -> c.getName()))
                .doesNotContain("phone", "personalEmail", "dateOfBirth", "gender", "address");
    }

    private List<EmployeeSummary> search(EmployeeSearchCriteria criteria) {
        return queryService.search(criteria, PageRequest.of(0, 50)).getContent();
    }
}
