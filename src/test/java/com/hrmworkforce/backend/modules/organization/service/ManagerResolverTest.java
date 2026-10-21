package com.hrmworkforce.backend.modules.organization.service;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

class ManagerResolverTest {

    private final UUID employee = UUID.randomUUID();
    private final UUID teamLead = UUID.randomUUID();
    private final UUID departmentHead = UUID.randomUUID();

    @Test
    void teamMemberReportsToTeamLead() {
        assertThat(ManagerResolver.resolve(employee, teamLead, departmentHead)).contains(teamLead);
    }

    @Test
    void teamLeadReportsToDepartmentHead() {
        assertThat(ManagerResolver.resolve(teamLead, teamLead, departmentHead)).contains(departmentHead);
    }

    @Test
    void employeeWithoutTeamOrWithVacantTeamLeadReportsToDepartmentHead() {
        assertThat(ManagerResolver.resolve(employee, null, departmentHead)).contains(departmentHead);
    }

    @Test
    void departmentHeadHasNoManagerEvenWhenAlsoInATeam() {
        assertThat(ManagerResolver.resolve(departmentHead, null, departmentHead)).isEmpty();
        assertThat(ManagerResolver.resolve(departmentHead, teamLead, departmentHead)).isEmpty();
        assertThat(ManagerResolver.resolve(departmentHead, departmentHead, departmentHead)).isEmpty();
    }

    @Test
    void noManagerWhenDepartmentHasNoHead() {
        assertThat(ManagerResolver.resolve(employee, null, null)).isEmpty();
        assertThat(ManagerResolver.resolve(teamLead, teamLead, null)).isEmpty();
    }

    @Test
    void nullEmployeeIsRejected() {
        assertThatNullPointerException().isThrownBy(() -> ManagerResolver.resolve(null, teamLead, departmentHead));
    }
}
