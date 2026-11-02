package com.hrmworkforce.backend.modules.organization.service;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

class ManagerResolverTest {

    private final UUID employee = UUID.randomUUID();
    private final UUID teamLead = UUID.randomUUID();
    private final UUID departmentHead = UUID.randomUUID();
    private final UUID director = UUID.randomUUID();

    @Test
    void teamMemberReportsToTeamLead() {
        assertThat(ManagerResolver.resolve(employee, teamLead, departmentHead, director)).contains(teamLead);
    }

    @Test
    void teamLeadReportsToDepartmentHead() {
        assertThat(ManagerResolver.resolve(teamLead, teamLead, departmentHead, director)).contains(departmentHead);
    }

    @Test
    void employeeWithoutTeamOrWithVacantTeamLeadReportsToDepartmentHead() {
        assertThat(ManagerResolver.resolve(employee, null, departmentHead, director)).contains(departmentHead);
    }

    @Test
    void departmentHeadReportsToTheDirectorEvenWhenAlsoInATeam() {
        assertThat(ManagerResolver.resolve(departmentHead, null, departmentHead, director)).contains(director);
        assertThat(ManagerResolver.resolve(departmentHead, teamLead, departmentHead, director)).contains(director);
        assertThat(ManagerResolver.resolve(departmentHead, departmentHead, departmentHead, director))
                .contains(director);
    }

    @Test
    void vacantDepartmentHeadMovesUpToTheDirector() {
        assertThat(ManagerResolver.resolve(employee, null, null, director)).contains(director);
        assertThat(ManagerResolver.resolve(teamLead, teamLead, null, director)).contains(director);
    }

    /** Thành viên Ban Giám đốc (phó giám đốc, trợ lý): trưởng phòng của họ chính là giám đốc. */
    @Test
    void executiveBoardMembersReportToTheDirectorWhoHasNoManager() {
        assertThat(ManagerResolver.resolve(employee, null, director, director)).contains(director);
        assertThat(ManagerResolver.resolve(director, null, director, director)).isEmpty();
    }

    @Test
    void withoutAnExecutiveBoardDepartmentHeadsHaveNoManager() {
        assertThat(ManagerResolver.resolve(departmentHead, teamLead, departmentHead, null)).isEmpty();
        assertThat(ManagerResolver.resolve(employee, null, null, null)).isEmpty();
        assertThat(ManagerResolver.resolve(teamLead, teamLead, null, null)).isEmpty();
    }

    @Test
    void nullEmployeeIsRejected() {
        assertThatNullPointerException()
                .isThrownBy(() -> ManagerResolver.resolve(null, teamLead, departmentHead, director));
    }
}
